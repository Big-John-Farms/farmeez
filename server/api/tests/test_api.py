import io
import tarfile
import uuid
from pathlib import Path

from app.extensions import CORE_CAPABILITIES
from app.db import SessionLocal
from app.services import sensors as sensor_svc
from app.services import settings_store
from app.services.scheduler import local_today

from .conftest import jpeg_bytes

INGEST = {"X-Ingest-Key": "test-ingest"}


async def test_setup_only_once(client, owner):
    r = await client.post(
        "/api/setup", json={"farm_name": "X", "username": "other", "display_name": "O", "password": "longpassword"}
    )
    assert r.status_code == 409
    r = await client.get("/api/setup")
    assert r.json() == {
        "needs_setup": False,
        "farm_name": "Test Farm",
        "default_theme": "farmeez",
        "default_ui_mode": "dark",
        "test_no_login": False,
    }


async def test_core_owner_login_and_free_routes(client, owner):
    assert (await client.get("/api/auth/me")).status_code == 401
    assert (await client.post("/api/auth/login", json={"username": "farmowner", "password": "wrongpassword"})).status_code == 401
    r = await client.post("/api/auth/login", json={"username": "farmowner", "password": "longpassword"})
    assert r.status_code == 200 and r.json()["user"]["role"] == "owner"
    # names are hidden before sign-in; signed-in users still get the list.
    assert (await client.get("/api/auth/users")).status_code == 401
    login_users = (await client.get("/api/auth/users", headers=owner)).json()
    # Other tests may have made helpers in this shared database; the owner must be there.
    assert next(u for u in login_users if u["username"] == "farmowner") == {
        "username": "farmowner", "display_name": "Somchai", "nickname": None, "short_name": "Somchai",
        "login_flags": {"has_pin": False, "uses_pin": False},
    }
    users = (await client.get("/api/users", headers=owner)).json()
    assert "farmowner" in [u["username"] for u in users]
    farmowner = next(u for u in users if u["username"] == "farmowner")
    assert farmowner["login_flags"] == {"has_pin": False, "uses_pin": False} and farmowner["has_password"] is True
    # core owns schedules and helper user management.
    assert (await client.get("/api/schedules", headers=owner)).status_code == 200
    assert (await client.post("/api/users", headers=owner, json={"username": "x"})).status_code == 422
    # Extra credential fields are rejected unless a login method handles them.
    r = await client.patch("/api/auth/me", headers=owner, json={"extra_credential": "123412"})
    assert r.status_code == 422


async def test_core_assigns_task_to_helper(client, owner):
    helper = await client.post(
        "/api/users",
        headers=owner,
        json={"username": "m25helper", "display_name": "Helper", "role": "worker", "pin": "246810"},
    )
    assert helper.status_code == 201, helper.text
    helper_id = helper.json()["id"]
    assert helper.json()["login_flags"] == {"has_pin": True, "uses_pin": True}
    r = await client.post(
        "/api/tasks",
        headers=owner,
        json={"title": "Check pumps", "due_date": str(local_today()), "assignee_id": helper_id},
    )
    assert r.status_code == 201, r.text
    task = r.json()
    assert task["assignee_id"] == helper_id
    unknown = str(uuid.uuid4())
    r = await client.post(
        "/api/tasks",
        headers=owner,
        json={"title": "Bad helper", "due_date": str(local_today()), "assignee_id": unknown},
    )
    assert r.status_code == 422
    r = await client.patch(f"/api/tasks/{task['id']}", headers=owner, json={"assignee_id": unknown})
    assert r.status_code == 422
    r = await client.patch(f"/api/tasks/{task['id']}", headers=owner, json={"assignee_id": None})
    assert r.status_code == 200 and r.json()["assignee_id"] is None


async def test_item_photo_qr_and_logs(client, owner):
    r = await client.post(
        "/api/photos", headers=owner, files={"file": ("a.jpg", jpeg_bytes(), "image/jpeg")}
    )
    assert r.status_code == 201, r.text
    photo = r.json()
    assert max(photo["width"], photo["height"]) == 2048

    r = await client.post(
        "/api/assets",
        headers=owner,
        json={"type": "plant", "name": "Mango tree 1", "name_th": "ต้นมะม่วง 1", "photo_id": photo["id"],
              "details": {"variety": "Nam Dok Mai", "planted": "2026-12-01"}},
    )
    assert r.status_code == 201, r.text
    asset = r.json()
    assert len(asset["code"]) == 6

    r = await client.get(f"/api/assets/by-code/{asset['code'].lower()}", headers=owner)
    assert r.json()["id"] == asset["id"]
    r = await client.get(f"/api/photos/{photo['id']}?thumb=true", headers=owner)
    assert r.status_code == 200 and r.headers["content-type"] == "image/jpeg"

    r = await client.get(f"/api/labels.pdf?ids={asset['id']}", headers=owner)
    assert r.status_code == 200 and r.content.startswith(b"%PDF")

    r = await client.post(
        "/api/logs",
        headers=owner,
        json={"type": "input", "title": "Fertilised", "asset_ids": [asset["id"]], "photo_ids": [photo["id"]],
              "quantities": [{"value": 2, "unit": "kg", "label": "compost"}]},
    )
    assert r.status_code == 201, r.text
    r = await client.get(f"/api/assets/{asset['id']}/logs", headers=owner)
    logs = r.json()
    assert len(logs) == 1 and logs[0]["photo_ids"] == [photo["id"]] and logs[0]["quantities"][0]["unit"] == "kg"

    r = await client.get("/api/assets?q=mango", headers=owner)
    assert [a["id"] for a in r.json()] == [asset["id"]]
    r = await client.patch(f"/api/assets/{asset['id']}", headers=owner, json={"status": "archived"})
    assert r.json()["status"] == "archived"
    assert (await client.get("/api/assets?q=mango", headers=owner)).json() == []


async def test_log_filters(client, owner):
    a = (await client.post("/api/assets", headers=owner, json={"type": "plant", "name": "Mango"})).json()
    b = (await client.post("/api/assets", headers=owner, json={"type": "animal", "name": "Cow"})).json()
    for asset, day in ((a, "2026-12-01T08:00:00Z"), (b, "2026-12-10T08:00:00Z"), (a, "2026-12-15T08:00:00Z")):
        r = await client.post(
            "/api/logs",
            headers=owner,
            json={"type": "activity", "title": "work", "asset_ids": [asset["id"]], "timestamp": day},
        )
        assert r.status_code == 201, r.text
    mine = (await client.get(f"/api/logs?asset_id={a['id']}", headers=owner)).json()
    assert len(mine) == 2 and all(x["assets"][0]["id"] == a["id"] for x in mine)
    ranged = (
        await client.get(
            "/api/logs?since=2026-12-05T00:00:00Z&until=2026-12-11T00:00:00Z", headers=owner
        )
    ).json()
    assert len(ranged) == 1 and ranged[0]["assets"][0]["id"] == b["id"]


async def test_asset_qr_svg(client, owner):
    created = await client.post(
        "/api/assets", headers=owner, json={"type": "plant", "name": "Mango"}
    )
    asset = created.json()
    r = await client.get(f"/api/assets/{asset['id']}/qr.svg", headers=owner)
    assert r.status_code == 200
    assert r.headers["content-type"].startswith("image/svg+xml")
    assert "<svg" in r.text and "xmlns" in r.text
    missing = await client.get("/api/assets/00000000-0000-0000-0000-000000000000/qr.svg", headers=owner)
    assert missing.status_code == 404


async def test_hub_info(client, owner):
    r = await client.get("/api/hub/info")
    assert r.status_code == 200
    info = r.json()
    assert set(info) == {"hub_id", "name", "version", "api", "capabilities", "ca_sha256", "sync_epoch", "time"}
    assert info["hub_id"] and info["name"] == "Test Farm" and info["api"] == 1
    assert info["sync_epoch"]
    assert info["ca_sha256"] is None  # no Caddy CA in tests
    assert set(info["capabilities"]) == CORE_CAPABILITIES
    assert (await client.get("/api/hub/info")).json()["hub_id"] == info["hub_id"]


async def test_sensor_alert_lifecycle(client, owner):
    assert (await client.post("/api/sensors?serial=KIT1", json={"ph": 7})).status_code == 401
    r = await client.put("/api/thresholds", headers=owner,
                         json={"device_serial": "KIT1", "point": "do_mg_l", "min_value": 4.0, "severity": "critical"})
    assert r.status_code == 200, r.text
    reading = {"kit_serial": "KIT1", "ph": 7.2, "do_mg_l": 3.1, "temp1_c": 28.5, "wifi_rssi": -60, "firmware_ver": "1.0.0"}
    assert (await client.post("/api/sensors", headers=INGEST, json=reading)).status_code == 201
    assert (await client.post("/api/sensors", headers=INGEST, json={**reading, "do_mg_l": 2.9})).status_code == 201
    alerts = (await client.get("/api/alerts", headers=owner)).json()
    assert len(alerts) == 1 and alerts[0]["value"] == 2.9 and alerts[0]["severity"] == "critical"

    await client.post("/api/sensors", headers=INGEST, json={**reading, "do_mg_l": 5.5})
    assert (await client.get("/api/alerts", headers=owner)).json() == []

    latest = {(x["point"]): x["value"] for x in (await client.get("/api/sensors/latest", headers=owner)).json()}
    assert latest["do_mg_l"] == 5.5 and "wifi_rssi" not in latest
    hist = (await client.get("/api/sensors/history?serial=KIT1&point=do_mg_l", headers=owner)).json()
    assert hist and isinstance(hist[0]["v"], float)
    dev = (await client.get("/api/devices", headers=owner)).json()[0]
    assert dev["firmware"] == "1.0.0" and dev["online"] and "ph" in dev["points"]


async def test_offline_alert_and_recovery(client, owner):
    await client.post("/api/sensors", headers=INGEST, json={"serial": "KIT2", "ph": 7})
    async with SessionLocal() as session:
        assert await sensor_svc.mark_offline(session, offline_minutes=-1) >= 1
    open_ = [a for a in (await client.get("/api/alerts", headers=owner)).json() if a["device_serial"] == "KIT2"]
    assert open_ and open_[0]["point"] == "offline"
    await client.post("/api/sensors", headers=INGEST, json={"serial": "KIT2", "ph": 7})
    open_ = [a for a in (await client.get("/api/alerts", headers=owner)).json() if a["device_serial"] == "KIT2"]
    assert open_ == []


async def test_export_csv_and_zip(client, owner):
    import io
    import zipfile

    r = await client.get("/api/export.csv?entity=assets", headers=owner)
    assert r.status_code == 200 and r.headers["content-type"].startswith("text/csv")
    assert r.text.lstrip("\ufeff").splitlines()[0].startswith("id,code,type")
    r = await client.get("/api/export.csv?entity=nope", headers=owner)
    assert r.status_code == 422
    r = await client.get("/api/export.csv?entity=assets")
    assert r.status_code == 401
    r = await client.get("/api/export.zip", headers=owner)
    assert r.status_code == 200 and r.content[:2] == b"PK"
    names = zipfile.ZipFile(io.BytesIO(r.content)).namelist()
    assert any(n.endswith("assets.csv") for n in names) and any(n.endswith("README.txt") for n in names)
    assert not any("password" in n for n in names)


async def test_settings_and_backup(client, owner):
    r = await client.put("/api/settings", headers=owner, json={"backup_subdir": "../escape"})
    assert r.status_code == 422
    r = await client.put("/api/settings", json={"farm_name": "Hacked"})
    assert r.status_code == 401
    r = await client.put("/api/settings", headers=owner, json={"farm_name": "Suan Thong Farm", "backup_keep": 2})
    assert r.json()["farm_name"] == "Suan Thong Farm"

    for _ in range(3):
        r = await client.post("/api/backups/run", headers=owner)
        assert r.json()["ok"], r.json()
    files = (await client.get("/api/backups", headers=owner)).json()["files"]
    assert len(files) == 2  # keep = 2
    mount = Path((await client.get("/api/backups", headers=owner)).json()["mount"])
    with tarfile.open(mount / settings_store.DEFAULTS["backup_subdir"] / files[0]["name"]) as tar:
        names = tar.getnames()
    assert "db.dump" in names and any(n.startswith("photos") for n in names)
    health = (await client.get("/api/health")).json()
    assert health["db"] and health["backup_age_hours"] is not None


def test_notification_texts():
    from app.services import texts
    assert texts.alert_message("do_mg_l", 3.1, 4.0, None, "KIT1", "th") == "ออกซิเจนละลายน้ำ 3.1 ต่ำกว่า 4 (KIT1)"
    assert texts.alert_message("ph", 9.0, None, 8.5, "KIT1", "en") == "pH 9 above 8.5 (KIT1)"
    assert texts.alert_message("offline", None, None, None, "KIT2", "en") == "KIT2 stopped reporting"
    assert texts.t("app_name", "en") == "Farmeez Hub" and texts.t("app_name", "th") == "ฟาร์มีซ ฮับ"
    from app.services.push import _pick
    assert _pick({"en": "a", "th": "ข"}, "th") == "ข" and _pick("x", "th") == "x"


async def test_settings_are_validated(client, owner):
    from app.schemas import SettingsUpdate
    from app.services.settings_store import DEFAULTS

    assert set(SettingsUpdate.model_fields) == set(DEFAULTS)
    for bad in ({"reminder_minutes_before": "soon"}, {"backup_hour": 24}, {"backup_hour": "x"},
                {"backup_keep": 0}, {"default_lang": "fr"}, {"_vapid": {}}, {"nope": 1},
                {"farm_lat": 91}, {"farm_lng": -181}):
        r = await client.put("/api/settings", headers=owner, json=bad)
        assert r.status_code == 422, (bad, r.text)
    r = await client.put("/api/settings", headers=owner, json={"farm_lat": 13.756331, "farm_lng": 100.501765})
    assert r.status_code == 200 and r.json()["farm_lat"] == 13.756331 and r.json()["farm_lng"] == 100.501765
    r = await client.put("/api/settings", headers=owner, json={"backup_enabled": False, "device_offline_minutes": 15})
    assert r.status_code == 200 and r.json()["backup_enabled"] is False and r.json()["device_offline_minutes"] == 15
    r = await client.put("/api/settings", headers=owner, json={"backup_enabled": True, "device_offline_minutes": 10})
    assert r.status_code == 200


async def test_owner_login_throttle(client, owner):
    from app.routers import auth as auth_router
    from app.services import login_throttle

    try:
        for _ in range(auth_router.FREE_TRIES):
            r = await client.post("/api/auth/login", json={"username": "farmowner", "password": "wrongpassword"})
            assert r.status_code == 401
        r = await client.post("/api/auth/login", json={"username": "FARMOWNER", "password": "longpassword"})
        assert r.status_code == 429 and int(r.headers["retry-after"]) > 0
        assert await login_throttle.state("farmowner") is not None
        await login_throttle.expire_lock("farmowner")  # lock expired
        r = await client.post("/api/auth/login", json={"username": "farmowner", "password": "longpassword"})
        assert r.status_code == 200
        assert await login_throttle.state("farmowner") is None
    finally:
        await login_throttle.reset_all()


async def test_nightly_backup_runs_once_per_local_day(monkeypatch):
    from datetime import UTC, datetime

    from app.services import backups as backup_svc
    from app.services import scheduler, settings_store

    calls = []
    outcome = {"ok": True}

    async def fake_run(session):
        calls.append(1)
        return {"ok": outcome["ok"], "at": datetime.now(UTC).isoformat()}

    monkeypatch.setattr(backup_svc, "run_backup", fake_run)
    async with SessionLocal() as session:
        await settings_store.put(session, "backup_hour", 2)
        await settings_store.put(session, "backup_enabled", True)
        # A manual backup earlier the same UTC date must not stand in for the nightly one.
        await settings_store.put(session, "_last_backup", {"at": "2026-12-04T03:00:00+00:00", "ok": True})
        await session.commit()

    night = datetime(2026, 12, 4, 19, 0, tzinfo=UTC)  # 02:00 on 5 Dec in Bangkok
    async with SessionLocal() as session:
        assert await scheduler.maybe_backup(session, night)
    async with SessionLocal() as session:
        assert not await scheduler.maybe_backup(session, night.replace(minute=30))
    assert len(calls) == 1

    # The next night: a failure is retried after 15 minutes, within the hour.
    outcome["ok"] = False
    next_night = datetime(2026, 12, 5, 19, 0, tzinfo=UTC)
    async with SessionLocal() as session:
        assert await scheduler.maybe_backup(session, next_night)
    async with SessionLocal() as session:
        assert not await scheduler.maybe_backup(session, next_night.replace(minute=5))
    outcome["ok"] = True
    async with SessionLocal() as session:
        assert await scheduler.maybe_backup(session, next_night.replace(minute=20))
    async with SessionLocal() as session:
        assert not await scheduler.maybe_backup(session, next_night.replace(minute=40))
    # Outside the backup hour nothing runs.
    async with SessionLocal() as session:
        assert not await scheduler.maybe_backup(session, datetime(2026, 12, 6, 12, 0, tzinfo=UTC))
    assert len(calls) == 3


async def test_theme_preferences(client, owner):
    # per-user display preferences via PATCH /api/auth/me.
    r = await client.patch("/api/auth/me", headers=owner, json={"theme": "paddy", "ui_mode": "light"})
    assert r.status_code == 200, r.text
    assert r.json()["theme"] == "paddy" and r.json()["ui_mode"] == "light"
    r = await client.get("/api/auth/me", headers=owner)
    assert r.json()["theme"] == "paddy" and r.json()["ui_mode"] == "light"
    # Values outside the allowed sets are rejected.
    for theme in ("fun", "chalk", "buffalo"):  # new names, and an old name the phone app still sends
        r = await client.patch("/api/auth/me", headers=owner, json={"theme": theme})
        assert r.status_code == 200 and r.json()["theme"] == theme
    r = await client.patch("/api/auth/me", headers=owner, json={"theme": "tuktuk"})
    assert r.status_code == 200 and r.json()["theme"] == "fun"
    assert (await client.patch("/api/auth/me", headers=owner, json={"theme": "ocean"})).status_code == 422
    assert (await client.patch("/api/auth/me", headers=owner, json={"ui_mode": "sepia"})).status_code == 422
    # Farm-wide defaults are owner settings with the same allowed values.
    # the old `lotus` theme normalizes to its nearest new theme, orchid.
    r = await client.put("/api/settings", headers=owner, json={"default_theme": "pond", "default_ui_mode": "system"})
    assert r.status_code == 200, r.text
    assert r.json()["default_theme"] == "pond" and r.json()["default_ui_mode"] == "system"
    assert (await client.put("/api/settings", headers=owner, json={"default_theme": "ocean"})).status_code == 422
    r = await client.put("/api/settings", headers=owner, json={"default_theme": "lotus"})
    assert r.status_code == 200 and r.json()["default_theme"] == "orchid"
    r = await client.put("/api/settings", headers=owner, json={"default_theme": "pond"})
    assert r.status_code == 200
    # The unauthenticated setup status reports the farm defaults for the login screen.
    r = await client.get("/api/setup")
    assert r.json()["default_theme"] == "pond" and r.json()["default_ui_mode"] == "system"
    # Restore defaults so later tests see the documented starting state.
    assert (await client.put("/api/settings", headers=owner, json={"default_theme": "farmeez", "default_ui_mode": "dark"})).status_code == 200
    r = await client.patch("/api/auth/me", headers=owner, json={"theme": "farmeez", "ui_mode": "dark"})
    assert r.status_code == 200


async def test_task_start_is_idempotent(client, owner):
    from app.services.scheduler import local_today

    r = await client.post("/api/tasks", headers=owner, json={"title": "Startable", "due_date": str(local_today())})
    assert r.status_code == 201, r.text
    task = r.json()
    assert task["started_at"] is None
    r1 = await client.post(f"/api/tasks/{task['id']}/start", headers=owner)
    assert r1.status_code == 200 and r1.json()["started_at"] is not None and r1.json()["status"] == "pending"
    r2 = await client.post(f"/api/tasks/{task['id']}/start", headers=owner)
    assert r2.status_code == 200 and r2.json()["started_at"] == r1.json()["started_at"]
    r = await client.post(f"/api/tasks/{task['id']}/complete", headers=owner, json={})
    assert r.json()["status"] == "done" and r.json()["started_at"] == r1.json()["started_at"]
    r = await client.post(f"/api/tasks/{task['id']}/start", headers=owner)
    assert r.status_code == 200  # already started: unchanged, not an error


async def test_log_details_round_trip(client, owner):
    r = await client.post(
        "/api/logs",
        headers=owner,
        json={"type": "activity", "title": "With details", "details": {"amount_thb": "42", "ref": "x1"}},
    )
    assert r.status_code == 201, r.text
    assert r.json()["details"] == {"amount_thb": "42", "ref": "x1"}


async def test_tv_board_token_is_read_only_and_revocable(client, owner):
    from app.db import SessionLocal
    from app.models import SyncDevice

    r = await client.post("/api/board/token", headers=owner)
    assert r.status_code == 201, r.text
    body = r.json()
    board = {"Authorization": f"Bearer {body['token']}"}
    # Board-scoped token can read the TV board and nothing else.
    assert (await client.get("/api/board", headers=board)).status_code == 200
    for path in ("/api/tasks", "/api/auth/me", "/api/logs", "/api/export.zip"):
        assert (await client.get(path, headers=board)).status_code == 403, path
    # It cannot POST anywhere (owner would normally be allowed to create a log).
    r = await client.post(
        "/api/logs", headers=board, json={"type": "activity", "title": "Board write should fail"}
    )
    assert r.status_code == 403 and r.json()["detail"] == "board_token_scope"
    r = await client.post("/api/tasks", headers=board, json={"title": "x", "due_date": "2026-12-18"})
    assert r.status_code == 403
    # Device shows in the devices list as platform tv; revoking kills the board token.
    async with SessionLocal() as session:
        dev = await session.get(SyncDevice, uuid.UUID(body["device_id"]))
        assert dev is not None and dev.platform == "tv"
    r = await client.post(f"/api/pair/devices/{body['device_id']}/revoke", headers=owner)
    assert r.status_code == 200, r.text
    assert (await client.get("/api/board", headers=board)).status_code == 401


async def test_helper_nickname_on_create_and_update(client, owner):
    """SL2: nickname on the user create/update API (trim, max 64, shared names allowed)."""
    suffix = uuid.uuid4().hex[:6]
    displays = [f"Nok Chaiyaporn {suffix}", f"Nok Siriporn {suffix}"]
    ids = []
    for i, display in enumerate(displays, 1):
        r = await client.post(
            "/api/users",
            headers=owner,
            json={
                "username": f"nok{i}{suffix}",
                "display_name": display,
                "nickname": "  Nok  ",
                "role": "worker",
                "pin": "123412",
            },
        )
        assert r.status_code == 201, r.text
        body = r.json()
        assert body["nickname"] == "Nok"  # trimmed
        assert body["short_name"] == "Nok"
        assert body["display_name"] == display  # full name stays in records
        ids.append(body["id"])
    assert len(set(ids)) == 2  # two people may share the same nickname

    long_thai = "สมชายบุญมีสุขใจดีมีทรัพย์มั่นคงเจริญรุ่งเรืองมั่งคั่งยั่งยืน"
    assert len(long_thai) == 60
    r = await client.post(
        "/api/users",
        headers=owner,
        json={"username": f"long{suffix}", "display_name": long_thai, "role": "worker", "pin": "123413"},
    )
    assert r.status_code == 201, r.text
    long_user = r.json()
    assert long_user["nickname"] is None and long_user["short_name"] == long_thai
    assert long_user["display_name"] == long_thai

    # Admin edit changes or clears the nickname; the full display name is untouched.
    uid = ids[0]
    r = await client.patch(f"/api/users/{uid}", headers=owner, json={"nickname": " Mai "})
    assert r.status_code == 200 and r.json()["nickname"] == "Mai" and r.json()["short_name"] == "Mai"
    assert r.json()["display_name"] == displays[0]
    r = await client.patch(f"/api/users/{uid}", headers=owner, json={"nickname": ""})
    assert r.status_code == 200 and r.json()["nickname"] is None and r.json()["short_name"] == "Nok"
    # 64 characters is the limit; 65 is rejected on update and create.
    assert (await client.patch(f"/api/users/{uid}", headers=owner, json={"nickname": "x" * 65})).status_code == 422
    r = await client.post(
        "/api/users",
        headers=owner,
        json={
            "username": f"nick65{suffix}",
            "display_name": "Long Nick",
            "nickname": "x" * 65,
            "role": "worker",
            "pin": "123414",
        },
    )
    assert r.status_code == 422
    users = {u["username"]: u for u in (await client.get("/api/users", headers=owner)).json()}
    assert users[f"nok2{suffix}"]["nickname"] == "Nok" and users[f"nok2{suffix}"]["short_name"] == "Nok"
