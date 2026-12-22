import uuid
from sqlalchemy import event, select
from app.db import SessionLocal, engine
from app.models import Area, Asset, SyncConflict
from tests.test_sync_api import _asset_payload, _device, _max_rev, _op, _pull, _push, _task_payload


async def test_a_retry_after_unknown_ref_is_applied(client, owner):
    d = await _device(client, owner)
    parent, child = _asset_payload(), _asset_payload()
    child["parentAssetId"] = parent["id"]
    op = _op(entity="asset", record_id=child["id"], data=child)
    assert (await _push(client, d, [op]))["results"][0]["error"]["code"] == "unknown_ref"
    await _push(client, d, [_op(entity="asset", record_id=parent["id"], data=parent)])
    r = (await _push(client, d, [op]))["results"][0]
    assert r["status"] == "applied", r


async def test_b_web_details_survive_phone_edit(client, owner):
    d = await _device(client, owner)
    r = await client.post("/api/assets", headers=owner, json={"type": "plant", "name": "Web tree", "details": {"species": "Mango", "supplier_row": "7"}})
    assert r.status_code in (200, 201), r.text
    aid = r.json()["id"]
    await _push(client, d, [_op(entity="asset", record_id=aid, changed=["details.variety"], data={"type": "PLANT", "details": {"variety": "X"}})])
    async with SessionLocal() as s:
        det = (await s.get(Asset, uuid.UUID(aid))).details
    assert det.get("supplier_row") == "7" and det.get("species") == "Mango", det


async def test_c_conflict_lists_only_fields_changed_on_server(client, owner):
    d = await _device(client, owner)
    a = _asset_payload(notes="n0")
    r1 = (await _push(client, d, [_op(entity="asset", record_id=a["id"], data=a)]))["results"][0]
    await _push(client, d, [_op(entity="asset", record_id=a["id"], data={**a, "name": "S"}, changed=["name"], base_rev=r1["rev"])])
    await _push(client, d, [_op(entity="asset", record_id=a["id"], data={**a, "name": "C", "notes": "n1"}, changed=["name", "notes"], base_rev=r1["rev"])])
    async with SessionLocal() as s:
        c = (await s.execute(select(SyncConflict).where(SyncConflict.record_id == uuid.UUID(a["id"])))).scalar_one()
    assert c.fields == ["name"], c.fields


async def test_d_keep_server_restores_cancelled(client, owner):
    d = await _device(client, owner)
    t = _task_payload()
    await _push(client, d, [_op(entity="task", record_id=t["id"], data=t)])
    await _push(client, d, [_op(entity="task", action="cancel", record_id=t["id"])])
    r = (await _push(client, d, [_op(entity="task", action="complete", record_id=t["id"])]))["results"][0]
    assert r["status"] == "conflict"
    c = next(c for c in (await client.get("/api/sync/conflicts?open=true", headers=owner)).json() if c["record_id"] == t["id"])
    r = await client.post(f"/api/sync/conflicts/{c['id']}/resolve", headers=owner, json={"resolution": "keep_server"})
    assert r.json()["record"]["status"] == "CANCELLED", r.json()["record"]["status"]


async def test_e_pull_is_one_snapshot(client, owner):
    """Area then asset commit while pull is between its area and asset queries."""
    d = await _device(client, owner)
    since = await _max_rev(client, d)
    area_id, fired = uuid.uuid4(), []
    from app.services import sync as svc
    orig = svc._apply_pull_filters

    async def hook(entity, stmt, user):
        if entity == "asset" and not fired:
            fired.append(1)
            async with SessionLocal() as w:
                w.add(Area(id=area_id, name="Race area", active=True)); await w.commit()
            async with SessionLocal() as w:
                w.add(Asset(id=uuid.uuid4(), code="R" + uuid.uuid4().hex[:8].upper(), type="plant", name="Race asset", details={})); await w.commit()
        return await orig(entity, stmt, user)

    svc._apply_pull_filters = hook
    try:
        p1 = await _pull(client, d, since=since)
    finally:
        svc._apply_pull_filters = orig
    p2 = await _pull(client, d, since=p1["next_since"])
    assert str(area_id) in [c["id"] for c in p1["changes"] + p2["changes"]]
