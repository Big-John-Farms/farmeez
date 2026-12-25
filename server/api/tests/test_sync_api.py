"""WP-H4: sync push, pull, conflicts, photo idempotency and mapping fixtures."""

import hashlib
import io
import json
import uuid
from datetime import UTC, date, datetime, time
from pathlib import Path

from PIL import Image
from sqlalchemy import func, select

from app.db import SessionLocal
from app.models import Area, Asset, Log, Photo, SyncConflict, SyncDevice, SyncOp
from app.routers import auth as auth_router
from app.services import login_throttle
from app.services import sync_map

FIXTURES = Path(__file__).parent / "fixtures"


def jpeg_bytes(color=(40, 160, 60)) -> bytes:
    buf = io.BytesIO()
    Image.new("RGB", (400, 300), color).save(buf, "JPEG")
    return buf.getvalue()


async def _device(client, owner, name="Test phone") -> dict:
    await login_throttle.reset_all()
    r = await client.post("/api/pair/codes", headers=owner)
    assert r.status_code == 201, r.text
    code = r.json()["code"]
    r = await client.post(
        "/api/pair/complete",
        json={
            "code": code,
            "username": "farmowner",
            "password": "longpassword",
            "device_name": name,
            "platform": "android",
            "app_version": "1.0.0",
            "app_capabilities": ["tasks"],
        },
    )
    assert r.status_code == 200, r.text
    body = r.json()
    return {
        "headers": {"Authorization": f"Bearer {body['token']}"},
        "device_id": body["device_id"],
        "user_id": body["user"]["id"],
    }


def _asset_payload(asset_id: str | None = None, **overrides) -> dict:
    payload = json.loads((FIXTURES / "go" / "assets.json").read_text())[1]  # PLANT fixture
    payload = json.loads(json.dumps(payload))
    payload["id"] = asset_id or str(uuid.uuid4())
    payload["qrCodeId"] = "T" + uuid.uuid4().hex[:8].upper()
    payload["details"]["plantDate"] = 1767196800000
    payload["details"]["expectedHarvestDate"] = 1798732800000
    payload["details"]["lastHarvestDate"] = 1782000000000
    payload["parentAssetId"] = None
    payload["hubAreaId"] = None
    payload.update(overrides)
    return payload


def _activity_payload(asset_id: str, activity_id: str | None = None, **overrides) -> dict:
    payload = json.loads((FIXTURES / "go" / "activities.json").read_text())[0]  # PLANT
    payload = json.loads(json.dumps(payload))
    payload["id"] = activity_id or str(uuid.uuid4())
    payload["assetId"] = asset_id
    payload["relatedAssetIds"] = []
    payload["inventoryUsage"] = []
    payload.update(overrides)
    return payload


def _task_payload(task_id: str | None = None, **overrides) -> dict:
    due = int(datetime(2026, 6, 17, 8, 0, tzinfo=UTC).timestamp() * 1000)
    payload = {
        "id": task_id or str(uuid.uuid4()),
        "title": "Feed fish",
        "description": "Morning feed",
        "notes": None,
        "assetId": None,
        "priority": "NORMAL",
        "status": "OPEN",
        "assignedWorkerId": None,
        "assigneeUserId": None,
        "dueDate": due,
        "reminderDate": None,
        "completedAt": None,
        "completedByWorkerId": None,
    }
    payload.update(overrides)
    return payload


def _op(op_id: str | None = None, *, entity="asset", action="upsert", record_id=None, data=None, changed=None, base_rev=None) -> dict:
    return {
        "op_id": op_id or str(uuid.uuid4()),
        "entity": entity,
        "action": action,
        "id": record_id or str(uuid.uuid4()),
        "base_rev": base_rev,
        "changed": changed or [],
        "data": data or {},
        "client_ts": datetime.now(UTC).isoformat(),
    }


async def _push(client, device, ops) -> dict:
    r = await client.post(
        "/api/sync/push",
        headers=device["headers"],
        json={"device_id": device["device_id"], "ops": ops},
    )
    assert r.status_code == 200, r.text
    assert r.headers.get("X-Farmeez-Api") == "1"
    return r.json()


async def _pull(client, device, since: int = 0, limit: int = 500) -> dict:
    r = await client.get(f"/api/sync/pull?since={since}&limit={limit}", headers=device["headers"])
    assert r.status_code == 200, r.text
    assert r.headers.get("X-Farmeez-Api") == "1"
    return r.json()


async def _max_rev(client, device) -> int:
    seen = 0
    since = 0
    while True:
        page = await _pull(client, device, since=since, limit=1000)
        seen = max(seen, page["next_since"])
        if not page["has_more"]:
            return seen
        since = page["next_since"]


async def test_push_asset_upsert_and_pull(client, owner):
    device = await _device(client, owner)
    asset = _asset_payload()
    res = await _push(client, device, [_op(entity="asset", record_id=asset["id"], data=asset)])
    result = res["results"][0]
    assert result["status"] == "applied", result
    assert result["rev"] > 0
    assert result["record"]["id"] == asset["id"]
    assert result["record"]["name"] == asset["name"]
    page = await _pull(client, device, since=0, limit=1000)
    change = next(c for c in page["changes"] if c["id"] == asset["id"])
    assert change["entity"] == "asset" and not change["deleted"]
    assert change["data"]["name"] == asset["name"]
    assert change["data"]["details"]["species"] == asset["details"]["species"]
    assert page["next_since"] >= change["rev"]


async def test_bad_record_id_rejects_only_that_op(client, owner):
    device = await _device(client, owner)
    good = _asset_payload()
    bad = _asset_payload()
    bad["id"] = "seed-field-north"
    bad_op = _op(entity="asset", record_id="seed-field-north", data=bad)
    good_op = _op(entity="asset", record_id=good["id"], data=good)
    res = await _push(client, device, [bad_op, good_op])
    by_op = {r["op_id"]: r for r in res["results"]}
    assert by_op[bad_op["op_id"]]["status"] == "rejected"
    assert by_op[bad_op["op_id"]]["error"]["code"] == "invalid_op"
    assert by_op[good_op["op_id"]]["status"] == "applied"


async def test_rejected_op_retried_with_fixed_data_is_applied(client, owner):
    device = await _device(client, owner)
    asset = _asset_payload()
    log_id = str(uuid.uuid4())
    op = _op(entity="log", record_id=log_id, data={"id": log_id, "activityType": "NOTE", "assetId": "seed-field-north"})
    first = (await _push(client, device, [op]))["results"][0]
    assert first["status"] == "rejected"
    await _push(client, device, [_op(entity="asset", record_id=asset["id"], data=asset)])
    op["data"]["assetId"] = asset["id"]
    second = (await _push(client, device, [op]))["results"][0]
    assert second["status"] == "applied", second


async def test_same_op_id_twice_is_duplicate_and_one_row(client, owner):
    device = await _device(client, owner)
    asset = _asset_payload()
    op = _op(entity="asset", record_id=asset["id"], data=asset)
    first = (await _push(client, device, [op]))["results"][0]
    second = (await _push(client, device, [op]))["results"][0]
    assert first["status"] == "applied"
    assert second["status"] == "duplicate"
    assert second["rev"] == first["rev"]
    async with SessionLocal() as session:
        count = await session.scalar(select(func.count()).where(SyncOp.op_id == uuid.UUID(op["op_id"])))
        assert count == 1


async def test_log_upsert_twice_second_duplicate_unchanged(client, owner):
    device = await _device(client, owner)
    asset = _asset_payload()
    await _push(client, device, [_op(entity="asset", record_id=asset["id"], data=asset)])
    log_id = str(uuid.uuid4())
    first_data = _activity_payload(asset["id"], activity_id=log_id, notes="First note")
    r1 = (await _push(client, device, [_op(entity="log", record_id=log_id, data=first_data)]))["results"][0]
    assert r1["status"] == "applied" and r1["record"]["notes"] == "First note"
    second_data = {**first_data, "notes": "Changed note"}
    r2 = (await _push(client, device, [_op(entity="log", record_id=log_id, data=second_data)]))["results"][0]
    assert r2["status"] == "duplicate"
    assert r2["record"]["notes"] == "First note"
    async with SessionLocal() as session:
        row = await session.get(Log, uuid.UUID(log_id))
        assert row.notes == "First note"
        assert await session.scalar(select(func.count()).where(Log.id == uuid.UUID(log_id))) == 1



async def test_log_details_scalars_persist_nested_dropped(client, owner):
    """Phone log details ride into the row (scalar values); nested values are dropped."""
    device = await _device(client, owner)
    asset = _asset_payload()
    await _push(client, device, [_op(entity="asset", record_id=asset["id"], data=asset)])
    log_id = str(uuid.uuid4())
    data = _activity_payload(asset["id"], activity_id=log_id)
    data["activityType"] = "SALE"
    data["details"] = {"amount_thb": 1500, "buyer": "Som", "nested": {"x": 1}}
    result = (await _push(client, device, [_op(entity="log", record_id=log_id, data=data)]))["results"][0]
    assert result["status"] == "applied", result
    async with SessionLocal() as session:
        row = await session.get(Log, uuid.UUID(log_id))
        assert row.details["amount_thb"] == 1500
        assert row.details["buyer"] == "Som"
        assert "nested" not in row.details


async def test_supersede_chain_sets_superseded(client, owner):
    device = await _device(client, owner)
    asset = _asset_payload()
    await _push(client, device, [_op(entity="asset", record_id=asset["id"], data=asset)])
    a_id, b_id, c_id = (str(uuid.uuid4()) for _ in range(3))
    await _push(client, device, [_op(entity="log", record_id=a_id, data=_activity_payload(asset["id"], activity_id=a_id))])
    b = _activity_payload(asset["id"], activity_id=b_id, supersedesActivityId=a_id)
    rb = (await _push(client, device, [_op(entity="log_supersede", record_id=b_id, data=b)]))["results"][0]
    assert rb["status"] == "applied"
    c = _activity_payload(asset["id"], activity_id=c_id, supersedesActivityId=b_id)
    rc = (await _push(client, device, [_op(entity="log_supersede", record_id=c_id, data=c)]))["results"][0]
    assert rc["status"] == "applied"
    async with SessionLocal() as session:
        a = await session.get(Log, uuid.UUID(a_id))
        b_row = await session.get(Log, uuid.UUID(b_id))
        c_row = await session.get(Log, uuid.UUID(c_id))
        assert a.superseded and b_row.superseded and not c_row.superseded
        assert b_row.supersedes_id == uuid.UUID(a_id)
        assert c_row.supersedes_id == uuid.UUID(b_id)


async def test_complete_twice_appends_later_note_from_second_device(client, owner):
    d1 = await _device(client, owner, "Phone 1")
    d2 = await _device(client, owner, "Phone 2")
    task = _task_payload()
    r = (await _push(client, d1, [_op(entity="task", record_id=task["id"], data=task)]))["results"][0]
    assert r["status"] == "applied"
    first = (
        await _push(
            client,
            d1,
            [_op(entity="task", action="complete", record_id=task["id"], data={"notes": "first note"})],
        )
    )["results"][0]
    assert first["status"] == "applied"
    assert first["record"]["status"] == "COMPLETED"
    completed_at = first["record"]["completedAt"]
    assert completed_at is not None
    second = (
        await _push(
            client,
            d2,
            [_op(entity="task", action="complete", record_id=task["id"], data={"notes": "second note"})],
        )
    )["results"][0]
    assert second["status"] == "duplicate"
    assert second["record"]["completedAt"] == completed_at
    assert "first note" in second["record"]["description"]
    assert "second note" in second["record"]["description"]
    async with SessionLocal() as session:
        row = await session.get(Log, uuid.UUID(task["id"]))
        assert row.status == "done" and row.completed_at is not None


async def test_complete_after_cancel_wins_and_creates_conflict(client, owner):
    device = await _device(client, owner)
    task = _task_payload()
    await _push(client, device, [_op(entity="task", record_id=task["id"], data=task)])
    cancel = (
        await _push(client, device, [_op(entity="task", action="cancel", record_id=task["id"])])
    )["results"][0]
    assert cancel["status"] == "applied" and cancel["record"]["status"] == "CANCELLED"
    complete = (
        await _push(client, device, [_op(entity="task", action="complete", record_id=task["id"])])
    )["results"][0]
    assert complete["status"] == "conflict"
    assert complete["record"]["status"] == "COMPLETED"
    async with SessionLocal() as session:
        row = await session.get(Log, uuid.UUID(task["id"]))
        assert row.status == "done"
        conflict = (
            await session.execute(select(SyncConflict).where(SyncConflict.record_id == uuid.UUID(task["id"])))
        ).scalar_one()
        assert conflict.entity == "task" and conflict.fields == ["status"]


async def test_stale_base_rev_asset_edit_creates_conflict_with_fields(client, owner):
    device = await _device(client, owner)
    asset = _asset_payload()
    r1 = (await _push(client, device, [_op(entity="asset", record_id=asset["id"], data=asset)]))["results"][0]
    updated = {**asset, "name": "Server new name"}
    r2 = (
        await _push(
            client,
            device,
            [_op(entity="asset", record_id=asset["id"], data=updated, changed=["name"], base_rev=r1["rev"])],
        )
    )["results"][0]
    assert r2["status"] == "applied" and r2["record"]["name"] == "Server new name"
    stale = {**asset, "name": "Stale name"}
    r3 = (
        await _push(
            client,
            device,
            [_op(entity="asset", record_id=asset["id"], data=stale, changed=["name"], base_rev=r1["rev"])],
        )
    )["results"][0]
    assert r3["status"] == "conflict"
    assert r3["record"]["name"] == "Stale name"
    async with SessionLocal() as session:
        conflict = (
            await session.execute(select(SyncConflict).where(SyncConflict.record_id == uuid.UUID(asset["id"])))
        ).scalar_one()
        assert conflict.fields == ["name"]
        assert conflict.server_data["name"] == "Server new name"
        assert conflict.client_data["name"] == "Stale name"
    # Resolve keep_server: restores the overwritten server value with a new rev.
    cid = r3.get("conflict_id")  # not in result; fetch via API below
    r = await client.get("/api/sync/conflicts?open=true", headers=owner)
    assert r.status_code == 200 and r.headers.get("X-Farmeez-Api") == "1"
    conflicts = r.json()
    target = next(c for c in conflicts if c["record_id"] == asset["id"])
    r = await client.post(
        f"/api/sync/conflicts/{target['id']}/resolve", headers=owner, json={"resolution": "keep_server"}
    )
    assert r.status_code == 200, r.text
    assert r.json()["resolution"] == "keep_server"
    assert r.json()["record"]["name"] == "Server new name"


async def test_asset_code_collision_reassigned(client, owner):
    device = await _device(client, owner)
    a = _asset_payload(qrCodeId="COLLIDE1")
    b = _asset_payload(qrCodeId="COLLIDE1")
    await _push(client, device, [_op(entity="asset", record_id=a["id"], data=a)])
    rb = (await _push(client, device, [_op(entity="asset", record_id=b["id"], data=b)]))["results"][0]
    assert rb["status"] == "applied"
    assert rb["error"]["code"] == "code_reassigned"
    assert rb["record"]["qrCodeId"] != "COLLIDE1"
    long_code = _asset_payload(qrCodeId="THISCODEISWAYTOOLONG")
    rl = (await _push(client, device, [_op(entity="asset", record_id=long_code["id"], data=long_code)]))["results"][0]
    assert rl["error"]["code"] == "code_reassigned"
    assert len(rl["record"]["qrCodeId"]) <= 16


async def test_hub_only_fields_survive_phone_upsert(client, owner):
    device = await _device(client, owner)
    r = await client.post("/api/areas", headers=owner, json={"name": "Hub area", "kind": "field"})
    assert r.status_code == 201, r.text
    area_id = r.json()["id"]
    asset = _asset_payload(hubAreaId=area_id, nameTh="ชื่อจากฮับ")
    await _push(client, device, [_op(entity="asset", record_id=asset["id"], data=asset)])
    update = {**asset, "name": "Phone rename", "nameTh": "changed", "hubAreaId": None}
    r = (
        await _push(
            client,
            device,
            [_op(entity="asset", record_id=asset["id"], data=update, changed=["name"])],
        )
    )["results"][0]
    assert r["record"]["name"] == "Phone rename"
    async with SessionLocal() as session:
        row = await session.get(Asset, uuid.UUID(asset["id"]))
        assert str(row.area_id) == area_id
        assert row.name_th == "ชื่อจากฮับ"


async def test_core_applies_assignee_id_in_task_op(client, owner):
    device = await _device(client, owner)
    me = (await client.get("/api/auth/me", headers=owner)).json()
    task = _task_payload(assignee_id=me["id"], assigneeUserId=me["id"])
    r = (
        await _push(
            client,
            device,
            [
                _op(
                    entity="task",
                    record_id=task["id"],
                    data=task,
                    changed=["title", "assignee_id", "assigneeUserId"],
                )
            ],
        )
    )["results"][0]
    assert r["status"] == "applied"
    assert r["record"]["assigneeUserId"] == me["id"]
    async with SessionLocal() as session:
        row = await session.get(Log, uuid.UUID(task["id"]))
        assert str(row.assignee_id) == me["id"]


async def test_pull_pagination_limit_2_across_5_rows(client, owner):
    device = await _device(client, owner)
    baseline = await _max_rev(client, device)
    ids = []
    ops = []
    for _ in range(5):
        asset = _asset_payload()
        ids.append(asset["id"])
        ops.append(_op(entity="asset", record_id=asset["id"], data=asset))
    results = (await _push(client, device, ops))["results"]
    assert all(r["status"] == "applied" for r in results)
    seen = []
    revs = []
    since = baseline
    pages = 0
    while True:
        page = await _pull(client, device, since=since, limit=2)
        pages += 1
        for change in page["changes"]:
            seen.append(change["id"])
            revs.append(change["rev"])
        since = page["next_since"]
        assert page["next_since"] == (page["changes"][-1]["rev"] if page["changes"] else since)
        if not page["has_more"]:
            break
        assert pages < 20
    assert seen == ids
    assert revs == sorted(revs) and len(set(revs)) == 5
    assert pages == 3


async def test_pull_during_open_writer_transaction_does_not_skip_row(client, owner):
    device = await _device(client, owner)
    since = await _max_rev(client, device)
    area_id = uuid.uuid4()
    async with SessionLocal() as writer:
        writer.add(Area(id=area_id, name="Concurrent area", active=True))
        await writer.flush()  # holds the sync_state row lock until commit
        page = await _pull(client, device, since=since, limit=1000)
        assert all(c["id"] != str(area_id) for c in page["changes"])
        cursor = page["next_since"]
        await writer.commit()
        area_rev = await writer.scalar(select(Area.rev).where(Area.id == area_id))
    page2 = await _pull(client, device, since=cursor, limit=1000)
    assert any(c["id"] == str(area_id) and c["rev"] == area_rev for c in page2["changes"])


async def test_photo_upload_idempotent_by_id_and_sha256(client, owner):
    device = await _device(client, owner)
    raw = jpeg_bytes()
    digest = hashlib.sha256(raw).hexdigest()
    photo_id = str(uuid.uuid4())
    data = {
        "id": photo_id,
        "taken_at": "2026-12-01T10:00:00+00:00",
        "lat": "13.75",
        "lon": "100.5",
        "sha256": digest,
    }
    r1 = await client.post(
        "/api/photos", headers=device["headers"], files={"file": ("a.jpg", raw, "image/jpeg")}, data=data
    )
    assert r1.status_code == 201, r1.text
    assert r1.json()["id"] == photo_id
    r2 = await client.post(
        "/api/photos", headers=device["headers"], files={"file": ("a.jpg", raw, "image/jpeg")}, data=data
    )
    assert r2.status_code == 200 and r2.json()["id"] == photo_id
    r3 = await client.post(
        "/api/photos",
        headers=device["headers"],
        files={"file": ("a.jpg", raw, "image/jpeg")},
        data={"sha256": digest},
    )
    assert r3.status_code == 200 and r3.json()["id"] == photo_id
    async with SessionLocal() as session:
        count = await session.scalar(select(func.count()).where(Photo.id == uuid.UUID(photo_id)))
        assert count == 1
        row = await session.get(Photo, uuid.UUID(photo_id))
        assert row.sha256 == digest and row.lat == 13.75 and row.lon == 100.5 and row.taken_at is not None


async def test_photo_link_is_idempotent_and_touches_parent(client, owner):
    device = await _device(client, owner)
    asset = _asset_payload()
    r_asset = (await _push(client, device, [_op(entity="asset", record_id=asset["id"], data=asset)]))["results"][0]
    raw = jpeg_bytes((10, 20, 30))
    digest = hashlib.sha256(raw).hexdigest()
    photo_id = str(uuid.uuid4())
    r = await client.post(
        "/api/photos",
        headers=device["headers"],
        files={"file": ("a.jpg", raw, "image/jpeg")},
        data={"id": photo_id, "sha256": digest},
    )
    assert r.status_code == 201, r.text
    link1 = _op(entity="photo_link", record_id=str(uuid.uuid4()), data={"photo_id": photo_id, "asset_id": asset["id"]})
    link2 = _op(entity="photo_link", record_id=str(uuid.uuid4()), data={"photo_id": photo_id, "asset_id": asset["id"]})
    res1 = (await _push(client, device, [link1]))["results"][0]
    assert res1["status"] == "applied" and res1["rev"] > r_asset["rev"]
    res2 = (await _push(client, device, [link2]))["results"][0]
    assert res2["status"] == "duplicate"


async def test_ops_batch_of_101_is_413(client, owner):
    device = await _device(client, owner)
    ops = [_op(entity="asset", record_id=str(uuid.uuid4()), data=_asset_payload()) for _ in range(101)]
    r = await client.post(
        "/api/sync/push",
        headers=device["headers"],
        json={"device_id": device["device_id"], "ops": ops},
    )
    assert r.status_code == 413


async def test_sync_requires_device_token_and_rejects_revoked(client, owner):
    device = await _device(client, owner)
    r = await client.post(
        "/api/sync/push", headers=owner, json={"device_id": device["device_id"], "ops": []}
    )
    assert r.status_code == 401
    r = await client.get("/api/sync/pull", headers=owner)
    assert r.status_code == 401
    r = await client.post(f"/api/pair/devices/{device['device_id']}/revoke", headers=owner)
    assert r.status_code == 200
    r = await client.get("/api/sync/pull", headers=device["headers"])
    assert r.status_code == 401 and r.json()["detail"] == "device_revoked"


async def test_pull_users_are_brief_without_secrets(client, owner):
    device = await _device(client, owner)
    page = await _pull(client, device, since=0, limit=1000)
    users = [c for c in page["changes"] if c["entity"] == "user"]
    assert users
    for change in users:
        assert set(change["data"]) == {"id", "displayName", "nickname", "role"}
        assert "password" not in json.dumps(change).lower()
        assert "pin_hash" not in json.dumps(change).lower()


async def test_task_due_times_use_hub_timezone(client, owner):
    device = await _device(client, owner)
    t1 = _task_payload(title="Late task")
    # 2026-06-17 23:30 Bangkok (+07) and 00:30 Bangkok
    t1["dueDate"] = int(datetime(2026, 6, 17, 16, 30, tzinfo=UTC).timestamp() * 1000)
    t2 = _task_payload(title="Early task")
    t2["dueDate"] = int(datetime(2026, 6, 16, 17, 30, tzinfo=UTC).timestamp() * 1000)
    results = (
        await _push(
            client,
            device,
            [
                _op(entity="task", record_id=t1["id"], data=t1),
                _op(entity="task", record_id=t2["id"], data=t2),
            ],
        )
    )["results"]
    assert all(r["status"] == "applied" for r in results)
    async with SessionLocal() as session:
        row1 = await session.get(Log, uuid.UUID(t1["id"]))
        row2 = await session.get(Log, uuid.UUID(t2["id"]))
        assert row1.due_date == date(2026, 6, 17) and row1.due_time == time(23, 30)
        assert row2.due_date == date(2026, 6, 17) and row2.due_time == time(0, 30)
    # Pull maps back to the same epoch millisecond values.
    page = await _pull(client, device, since=0, limit=1000)
    by_id = {c["id"]: c for c in page["changes"]}
    assert by_id[t1["id"]]["entity"] == "task"
    assert by_id[t1["id"]]["data"]["dueDate"] == t1["dueDate"]
    assert by_id[t2["id"]]["data"]["dueDate"] == t2["dueDate"]


async def test_mapping_roundtrip_fixtures_all_asset_and_activity_types():
    assets = json.loads((FIXTURES / "go" / "assets.json").read_text())
    activities = json.loads((FIXTURES / "go" / "activities.json").read_text())
    assert {a["type"] for a in assets} == set(sync_map.GO_ASSET_TYPES)
    assert {a["activityType"] for a in activities} == set(sync_map.ACTIVITY_TYPE_TO_HUB)
    for asset in assets:
        hub = sync_map.go_asset_to_hub(asset)
        assert sync_map.hub_asset_to_go(hub) == asset, asset["type"]
    for activity in activities:
        hub = sync_map.go_activity_to_hub(activity)
        assert sync_map.hub_activity_to_go(hub) == activity, activity["activityType"]


async def test_task_cancel_after_done_is_rejected_already_done(client, owner):
    device = await _device(client, owner)
    task = _task_payload()
    await _push(client, device, [_op(entity="task", record_id=task["id"], data=task)])
    done = (
        await _push(client, device, [_op(entity="task", action="complete", record_id=task["id"])])
    )["results"][0]
    assert done["status"] == "applied"
    cancelled = (
        await _push(client, device, [_op(entity="task", action="cancel", record_id=task["id"])])
    )["results"][0]
    assert cancelled["status"] == "rejected"
    assert cancelled["error"]["code"] == "already_done"
    assert cancelled["record"]["status"] == "COMPLETED"


async def test_task_start_sets_started_at_and_field_upsert(client, owner):
    device = await _device(client, owner)
    task = _task_payload()
    await _push(client, device, [_op(entity="task", record_id=task["id"], data=task)])
    started = (
        await _push(client, device, [_op(entity="task", action="start", record_id=task["id"])])
    )["results"][0]
    assert started["status"] == "applied"
    assert started["record"]["status"] == "IN_PROGRESS"
    updated = {**task, "title": "Updated title", "priority": "HIGH"}
    r = (
        await _push(
            client,
            device,
            [_op(entity="task", record_id=task["id"], data=updated, changed=["title", "priority"], base_rev=started["rev"])],
        )
    )["results"][0]
    assert r["status"] == "applied"
    assert r["record"]["title"] == "Updated title" and r["record"]["priority"] == "HIGH"


async def test_asset_archive_and_deleted_rejection(client, owner):
    device = await _device(client, owner)
    asset = _asset_payload()
    created = (await _push(client, device, [_op(entity="asset", record_id=asset["id"], data=asset)]))["results"][0]
    archived = (
        await _push(
            client,
            device,
            [_op(entity="asset", action="archive", record_id=asset["id"], data={"status": "SOLD"})],
        )
    )["results"][0]
    assert archived["status"] == "applied"
    assert archived["record"]["isArchived"] is True
    assert archived["record"]["status"] == "SOLD"
    assert archived["rev"] > created["rev"]
    async with SessionLocal() as session:
        row = await session.get(Asset, uuid.UUID(asset["id"]))
        row.deleted_at = datetime.now(UTC)
        await session.commit()
    rejected = (
        await _push(
            client,
            device,
            [_op(entity="asset", record_id=asset["id"], data={**asset, "name": "After delete"}, changed=["name"])],
        )
    )["results"][0]
    assert rejected["status"] == "rejected" and rejected["error"]["code"] == "deleted"


async def test_use_client_resolves_conflict_with_new_rev(client, owner):
    device = await _device(client, owner)
    asset = _asset_payload()
    r1 = (await _push(client, device, [_op(entity="asset", record_id=asset["id"], data=asset)]))["results"][0]
    first_edit = {**asset, "name": "Server edit"}
    await _push(
        client,
        device,
        [_op(entity="asset", record_id=asset["id"], data=first_edit, changed=["name"], base_rev=r1["rev"])],
    )
    stale = {**asset, "name": "Client edit"}
    r3 = (
        await _push(
            client,
            device,
            [_op(entity="asset", record_id=asset["id"], data=stale, changed=["name"], base_rev=r1["rev"])],
        )
    )["results"][0]
    assert r3["status"] == "conflict"
    conflicts = (await client.get("/api/sync/conflicts?open=true", headers=owner)).json()
    target = next(c for c in conflicts if c["record_id"] == asset["id"])
    r = await client.post(
        f"/api/sync/conflicts/{target['id']}/resolve", headers=owner, json={"resolution": "use_client"}
    )
    assert r.status_code == 200, r.text
    body = r.json()
    assert body["resolution"] == "use_client"
    assert body["record"]["name"] == "Client edit"
    assert body["rev"] > r3["rev"]
    r2 = await client.post(
        f"/api/sync/conflicts/{target['id']}/resolve", headers=owner, json={"resolution": "use_client"}
    )
    assert r2.status_code == 409


async def test_pull_updates_device_last_pull_rev(client, owner):
    device = await _device(client, owner)
    asset = _asset_payload()
    r = (await _push(client, device, [_op(entity="asset", record_id=asset["id"], data=asset)]))["results"][0]
    page = await _pull(client, device, since=0, limit=1000)
    assert page["next_since"] >= r["rev"]
    async with SessionLocal() as session:
        row = await session.get(SyncDevice, uuid.UUID(device["device_id"]))
        assert row.last_pull_rev >= r["rev"]


async def test_task_field_upsert_stale_base_rev_creates_conflict(client, owner):
    device = await _device(client, owner)
    task = _task_payload()
    r1 = (await _push(client, device, [_op(entity="task", record_id=task["id"], data=task)]))["results"][0]
    edited = {**task, "title": "Second title"}
    r2 = (
        await _push(
            client,
            device,
            [_op(entity="task", record_id=task["id"], data=edited, changed=["title"], base_rev=r1["rev"])],
        )
    )["results"][0]
    assert r2["status"] == "applied" and r2["record"]["title"] == "Second title"
    stale = {**task, "title": "Stale title"}
    r3 = (
        await _push(
            client,
            device,
            [_op(entity="task", record_id=task["id"], data=stale, changed=["title"], base_rev=r1["rev"])],
        )
    )["results"][0]
    assert r3["status"] == "conflict"
    async with SessionLocal() as session:
        conflict = (
            await session.execute(select(SyncConflict).where(SyncConflict.record_id == uuid.UUID(task["id"])))
        ).scalar_one()
        assert conflict.entity == "task" and conflict.fields == ["title"]


async def test_batch_failed_op_does_not_rollback_others_or_store_applied(client, owner):
    device = await _device(client, owner)
    good = _asset_payload()
    good_op = _op(entity="asset", record_id=good["id"], data=good)
    bad_parent = _asset_payload(parentAssetId=str(uuid.uuid4()))
    bad_op = _op(entity="asset", record_id=bad_parent["id"], data=bad_parent)
    unknown_op = _op(entity="mystery", record_id=str(uuid.uuid4()), data={})
    results = (
        await _push(client, device, [bad_op, good_op, unknown_op])
    )["results"]
    assert results[0]["status"] == "rejected" and results[0]["error"]["code"] == "unknown_ref"
    assert results[1]["status"] == "applied"
    assert results[2]["status"] == "rejected" and results[2]["error"]["code"] == "unknown_entity"
    async with SessionLocal() as session:
        assert await session.get(Asset, uuid.UUID(good["id"])) is not None
        assert await session.get(Asset, uuid.UUID(bad_parent["id"])) is None
        # unknown_ref is transient (plan 5.4 retries it), so it is not stored as a final op result.
        assert await session.get(SyncOp, uuid.UUID(bad_op["op_id"])) is None
        stored_unknown = await session.get(SyncOp, uuid.UUID(unknown_op["op_id"]))
        assert stored_unknown is not None and stored_unknown.status == "rejected"


async def test_sync_complete_runs_task_hooks(client, owner):
    from app.extensions import hooks

    called = []

    class Hook:
        async def before_complete(self, session, task, user):
            called.append(task.id)

    hook = Hook()
    hooks.task_hooks.append(hook)
    try:
        device = await _device(client, owner)
        task = _task_payload()
        await _push(client, device, [_op(entity="task", record_id=task["id"], data=task)])
        r = (await _push(client, device, [_op(entity="task", action="complete", record_id=task["id"])]))["results"][0]
        assert r["status"] == "applied"
        assert [str(v) for v in called] == [task["id"]]
    finally:
        hooks.task_hooks.remove(hook)


def test_detail_free_text_and_non_finite_values_become_null():
    from app.services import sync_map

    hub = {"plant": {"yield_total": "nan", "species": "Mango"}, "supplier_row": "7"}
    go = sync_map.hub_details_to_go("plant", hub)
    assert go["yieldTotal"] is None
    assert go["species"] == "Mango"
    assert sync_map.hub_details_to_go("plant", {"plant": {"yield_total": "inf"}})["yieldTotal"] is None
    assert sync_map.hub_details_to_go("plant", {"plant": {"plant_date": "March 2024"}})["plantDate"] is None
    assert sync_map.hub_details_to_go("plant", {"field": {"area_value": "2 rai"}})["yieldTotal"] is None
    assert hub["supplier_row"] == "7" and hub["plant"]["yield_total"] == "nan"  # original kept on Hub


async def test_sync_start_and_complete_use_offline_client_times(client, owner):
    from datetime import timedelta

    from app.models import Log
    from app.services import sync_map

    device = await _device(client, owner, "Offline times phone")
    task = _task_payload()
    await _push(client, device, [_op(entity="task", record_id=task["id"], data=task)])
    started = int(datetime(2026, 6, 15, 8, 0, tzinfo=UTC).timestamp() * 1000)
    r = (
        await _push(
            client,
            device,
            [_op(entity="task", action="start", record_id=task["id"], data={**task, "startedAt": started})],
        )
    )["results"][0]
    assert r["status"] == "applied", r
    async with SessionLocal() as session:
        row = await session.get(Log, uuid.UUID(task["id"]))
        assert sync_map.datetime_to_ms(row.started_at) == started

    completed = started + 3_600_000
    r = (
        await _push(
            client,
            device,
            [
                _op(
                    entity="task",
                    action="complete",
                    record_id=task["id"],
                    data={"status": "COMPLETED", "completedAt": completed},
                )
            ],
        )
    )["results"][0]
    assert r["status"] == "applied", r
    assert r["record"]["completedAt"] == completed

    # Future and invalid timestamps fall back to the Hub clock.
    task2 = _task_payload()
    await _push(client, device, [_op(entity="task", record_id=task2["id"], data=task2)])
    future = int((datetime.now(UTC) + timedelta(days=1)).timestamp() * 1000)
    before_ms = int(datetime.now(UTC).timestamp() * 1000)
    r = (
        await _push(
            client,
            device,
            [_op(entity="task", action="complete", record_id=task2["id"], data={"completedAt": future})],
        )
    )["results"][0]
    assert r["status"] == "applied", r
    assert r["record"]["completedAt"] != future
    assert before_ms - 5000 <= r["record"]["completedAt"] <= int(datetime.now(UTC).timestamp() * 1000) + 5000

    task3 = _task_payload()
    await _push(client, device, [_op(entity="task", record_id=task3["id"], data=task3)])
    r = (
        await _push(
            client,
            device,
            [_op(entity="task", action="start", record_id=task3["id"], data={"startedAt": future})],
        )
    )["results"][0]
    assert r["status"] == "applied", r
    async with SessionLocal() as session:
        row = await session.get(Log, uuid.UUID(task3["id"]))
        assert row.started_at is not None and row.started_at.year >= 2026


async def test_complete_note_substring_is_not_treated_as_duplicate(client, owner):
    device = await _device(client, owner, "Note lines phone")
    task = _task_payload(notes="book")
    await _push(client, device, [_op(entity="task", record_id=task["id"], data=task)])
    r = (
        await _push(
            client,
            device,
            [
                _op(
                    entity="task",
                    action="complete",
                    record_id=task["id"],
                    data={"status": "COMPLETED", "notes": "ok"},
                )
            ],
        )
    )["results"][0]
    assert r["status"] == "applied", r
    description = r["record"]["description"] or ""
    assert "book" in description and "\nok" in description, description


async def test_console_task_delete_is_soft_and_reaches_phone(client, owner):
    """IR1: a console task delete must be soft so the phone's next pull reports
    it deleted, and a late phone completion cannot resurrect the task."""
    device = await _device(client, owner, name="Delete phone")
    task_id = str(uuid.uuid4())
    payload = _task_payload(task_id)
    result = await _push(client, device, [_op(entity="task", record_id=task_id, data=payload)])
    assert result["results"][0]["status"] == "applied"

    r = await client.get("/api/tasks", headers=owner)
    assert any(t["id"] == task_id for t in r.json()), "task should be listed before delete"

    r = await client.delete(f"/api/tasks/{task_id}", headers=owner)
    assert r.status_code == 204, r.text

    async with SessionLocal() as session:
        row = await session.get(Log, uuid.UUID(task_id))
        assert row is not None and row.deleted_at is not None, "row must be soft-deleted, not dropped"

    page = await _pull(client, device, since=0)
    entry = [c for c in page["changes"] if c["id"] == task_id]
    assert entry and entry[-1]["deleted"] is True, "pull must report the delete"

    r = await client.get("/api/tasks", headers=owner)
    assert not any(t["id"] == task_id for t in r.json()), "console must not list deleted task"

    done = dict(payload, status="COMPLETED", completedAt=int(datetime.now(UTC).timestamp() * 1000))
    result = await _push(client, device, [_op(entity="task", record_id=task_id, data=done)])
    res = result["results"][0]
    assert res["status"] == "rejected" and res["error"]["code"] == "deleted", res


async def test_console_log_with_asset_reaches_phone(client, owner):
    """F1/F2: a console record created with an asset must carry primary_asset_id
    so paired phones receive it (activity assetId) instead of silently skipping it."""
    r = await client.post("/api/assets", json={"type": "animal", "name": "Sync test cow"}, headers=owner)
    assert r.status_code == 201, r.text
    asset_id = r.json()["id"]
    r = await client.post(
        "/api/logs",
        json={"type": "feeding", "title": "Console feed", "notes": "with asset", "asset_ids": [asset_id]},
        headers=owner,
    )
    assert r.status_code == 201, r.text
    log = r.json()
    assert log["primary_asset_id"] == asset_id, log

    device = await _device(client, owner, name="Console log phone")
    page = await _pull(client, device, since=0)
    entries = [c for c in page["changes"] if c["id"] == log["id"]]
    assert entries, "console record must be pulled"
    assert entries[-1]["entity"] == "log"
    assert entries[-1]["data"]["assetId"] == asset_id, entries[-1]


async def test_activity_mapping_falls_back_to_related_asset():
    """F1/F2: historical console logs saved with primary_asset_id NULL must still map
    to a Go activity assetId via their first related asset."""
    related = str(uuid.uuid4())
    activity = sync_map.hub_activity_to_go(
        {
            "id": str(uuid.uuid4()),
            "type": "feeding",
            "primary_asset_id": None,
            "related_asset_ids": [related],
            "timestamp": datetime.now(UTC),
        }
    )
    assert activity["assetId"] == related, activity

async def test_old_phone_minimal_payloads_apply(client, owner):
    """An older Go build sends only the original payload keys (no new optional fields,
    no changed list, no base_rev, no client_ts). It must still create asset, log and task."""
    device = await _device(client, owner, "Old phone")
    asset_id = str(uuid.uuid4())
    log_id = str(uuid.uuid4())
    task_id = str(uuid.uuid4())
    ops = [
        {
            "op_id": str(uuid.uuid4()),
            "entity": "asset",
            "action": "upsert",
            "id": asset_id,
            "data": {"id": asset_id, "type": "PLANT", "name": "Old phone mango"},
        },
        {
            "op_id": str(uuid.uuid4()),
            "entity": "log",
            "action": "upsert",
            "id": log_id,
            "data": {
                "id": log_id,
                "activityType": "NOTE",
                "assetId": asset_id,
                "notes": "Old phone note",
            },
        },
        {
            "op_id": str(uuid.uuid4()),
            "entity": "task",
            "action": "upsert",
            "id": task_id,
            "data": {"id": task_id, "title": "Old phone task"},
        },
    ]
    results = (await _push(client, device, ops))["results"]
    assert [r["status"] for r in results] == ["applied", "applied", "applied"], results
    assert results[0]["record"]["name"] == "Old phone mango"
    assert results[1]["record"]["notes"] == "Old phone note"
    assert results[2]["record"]["title"] == "Old phone task"
    # The old task had no due date: the Hub gives it its local date.
    assert results[2]["record"]["dueDate"] is not None
    async with SessionLocal() as session:
        assert await session.get(Asset, uuid.UUID(asset_id)) is not None
        assert await session.get(Log, uuid.UUID(log_id)) is not None
        assert await session.get(Log, uuid.UUID(task_id)) is not None


async def test_new_phone_unknown_fields_are_ignored(client, owner):
    """A newer phone build sends fields an older Hub does not know. The old Hub
    must ignore them (H45: new phone with old Hub) instead of refusing the batch."""
    device = await _device(client, owner, "New phone")
    asset_id = str(uuid.uuid4())
    data = {
        "id": asset_id,
        "type": "PLANT",
        "name": "New phone mango",
        "details": {"species": "mango"},
        # Fields a later phone build might add; the old Hub ignores them.
        "futureField": "ignored",
        "detailsFuture": {"aiHint": "ignored"},
    }
    results = (await _push(client, device, [_op(record_id=asset_id, data=data)]))["results"]
    assert results[0]["status"] == "applied", results
    assert results[0]["record"]["name"] == "New phone mango"


async def test_repeated_batch_after_lost_response_is_idempotent(client, owner):
    """The phone repeats a whole batch after a lost response: every applied op replays
    as duplicate with the same rev, and no rows/revs/ops are added."""
    device = await _device(client, owner, "Retry phone")
    asset = _asset_payload()
    log_id = str(uuid.uuid4())
    task = _task_payload()
    ops = [
        _op(entity="asset", record_id=asset["id"], data=asset),
        _op(entity="log", record_id=log_id, data=_activity_payload(asset["id"], activity_id=log_id)),
        _op(entity="task", record_id=task["id"], data=task),
    ]
    first = (await _push(client, device, ops))["results"]
    assert [r["status"] for r in first] == ["applied", "applied", "applied"], first
    before_rev = await _max_rev(client, device)
    async with SessionLocal() as session:
        before_ops = await session.scalar(select(func.count()).where(SyncOp.op_id.in_([uuid.UUID(o["op_id"]) for o in ops])))
        before_logs = await session.scalar(select(func.count()).where(Log.id.in_([uuid.UUID(log_id), uuid.UUID(task["id"])])))
    second = (await _push(client, device, ops))["results"]
    assert [r["status"] for r in second] == ["duplicate", "duplicate", "duplicate"], second
    assert [r["rev"] for r in second] == [r["rev"] for r in first]
    assert await _max_rev(client, device) == before_rev
    async with SessionLocal() as session:
        after_ops = await session.scalar(select(func.count()).where(SyncOp.op_id.in_([uuid.UUID(o["op_id"]) for o in ops])))
        after_logs = await session.scalar(select(func.count()).where(Log.id.in_([uuid.UUID(log_id), uuid.UUID(task["id"])])))
    assert (before_ops, before_logs) == (after_ops, after_logs) == (3, 2)


async def test_wrong_phone_clock_falls_back_to_hub_time(client, owner):
    """Future client_ts and pre-2000 task times are ignored; the Hub clock fills in."""
    from datetime import timedelta

    from app.models import Log

    device = await _device(client, owner, "Wrong clock phone")
    task = _task_payload()
    create = _op(entity="task", record_id=task["id"], data=task)
    create["client_ts"] = "2099-01-01T00:00:00+00:00"
    before_create = int(datetime.now(UTC).timestamp() * 1000)
    r = (await _push(client, device, [create]))["results"][0]
    after_create = int(datetime.now(UTC).timestamp() * 1000)
    assert r["status"] == "applied", r
    async with SessionLocal() as session:
        created = await session.get(Log, uuid.UUID(task["id"]))
        created_ms = int(created.timestamp.timestamp() * 1000)
    # Future client_ts is never copied onto the record; the Hub clock is used.
    assert before_create - 5000 <= created_ms <= after_create + 5000

    old_1999 = int(datetime(1999, 12, 31, 23, 59, tzinfo=UTC).timestamp() * 1000)
    before_ms = int(datetime.now(UTC).timestamp() * 1000)
    r = (await _push(
        client, device,
        [_op(entity="task", action="start", record_id=task["id"], data={"startedAt": old_1999})],
    ))["results"][0]
    assert r["status"] == "applied", r
    after_ms = int(datetime.now(UTC).timestamp() * 1000)
    async with SessionLocal() as session:
        row = await session.get(Log, uuid.UUID(task["id"]))
        started_ms = int(row.started_at.timestamp() * 1000)
        assert before_ms - 5000 <= started_ms <= after_ms + 5000

    r = (await _push(
        client, device,
        [_op(entity="task", action="complete", record_id=task["id"], data={"completedAt": old_1999})],
    ))["results"][0]
    assert r["status"] == "applied", r
    done_ms = r["record"]["completedAt"]
    assert before_ms - 5000 <= done_ms <= int(datetime.now(UTC).timestamp() * 1000) + 5000
    assert done_ms != old_1999

async def test_wrong_phone_clock_log_times_are_clamped(client, owner):
    """A phone with a fast or broken clock cannot create future/pre-2000 log times."""
    from datetime import timedelta

    from app.models import Log

    device = await _device(client, owner, "Log clock phone")
    asset = _asset_payload()
    await _push(client, device, [_op(entity="asset", record_id=asset["id"], data=asset)])

    future = int((datetime.now(UTC) + timedelta(days=1)).timestamp() * 1000)
    log_future = str(uuid.uuid4())
    before_ms = int(datetime.now(UTC).timestamp() * 1000)
    r = (await _push(
        client, device,
        [_op(entity="log", record_id=log_future,
             data=_activity_payload(asset["id"], activity_id=log_future, startedAt=future, finishedAt=future))],
    ))["results"][0]
    after_ms = int(datetime.now(UTC).timestamp() * 1000)
    assert r["status"] == "applied", r
    assert before_ms - 5000 <= r["record"]["startedAt"] <= after_ms + 5000
    assert r["record"]["finishedAt"] is None
    async with SessionLocal() as session:
        row = await session.get(Log, uuid.UUID(log_future))
        assert row.finished_at is None
        assert before_ms - 5000 <= int(row.timestamp.timestamp() * 1000) <= after_ms + 5000

    old_1999 = int(datetime(1999, 12, 31, 23, 59, tzinfo=UTC).timestamp() * 1000)
    log_old = str(uuid.uuid4())
    before_ms = int(datetime.now(UTC).timestamp() * 1000)
    r = (await _push(
        client, device,
        [_op(entity="log", record_id=log_old,
             data=_activity_payload(asset["id"], activity_id=log_old, startedAt=old_1999, finishedAt=old_1999))],
    ))["results"][0]
    after_ms = int(datetime.now(UTC).timestamp() * 1000)
    assert r["status"] == "applied", r
    assert before_ms - 5000 <= r["record"]["startedAt"] <= after_ms + 5000
    assert r["record"]["startedAt"] != old_1999
    assert r["record"]["finishedAt"] is None


async def test_sync_epoch_and_cursor_ahead(client, owner):
    device = await _device(client, owner)
    info = (await client.get("/api/hub/info")).json()
    page = await _pull(client, device, since=0, limit=1000)
    assert page["sync_epoch"] == info["sync_epoch"] and page["sync_epoch"]
    # Restore generation changes without changing hub_id.
    from app.services.sync_epoch import get_sync_epoch, rotate_sync_epoch
    assert get_sync_epoch() == page["sync_epoch"]
    new_epoch = rotate_sync_epoch()
    assert new_epoch != page["sync_epoch"]
    assert (await client.get("/api/hub/info")).json()["sync_epoch"] == new_epoch
    assert (await _pull(client, device, since=0, limit=1000))["sync_epoch"] == new_epoch
    # A cursor above the Hub real counter is rejected clearly instead of echoing it.
    r = await client.get("/api/sync/pull?since=999999999&limit=10", headers=device["headers"])
    assert r.status_code == 409 and r.json()["detail"] == "cursor_ahead"
