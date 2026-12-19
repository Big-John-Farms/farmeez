import io
import tarfile
from datetime import date, timedelta
from pathlib import Path

from app.db import SessionLocal
from app.models import Schedule
from app.services import sensors as sensor_svc
from app.services import texts
from app.services.scheduler import generate_tasks, local_today, occurs_on

from .conftest import jpeg_bytes

INGEST = {"X-Ingest-Key": "test-ingest"}


async def test_setup_only_once(client, owner):
    r = await client.post(
        "/api/setup", json={"farm_name": "X", "username": "other", "display_name": "O", "password": "longpassword"}
    )
    assert r.status_code == 409
    r = await client.get("/api/setup")
    assert r.json() == {"needs_setup": False, "farm_name": "Test Farm"}


async def test_login_rules(client, owner, worker):
    assert (await client.get("/api/auth/me")).status_code == 401
    r = await client.post("/api/auth/login", json={"username": "somchai", "pin": "999999"})
    assert r.status_code == 401
    me = (await client.get("/api/auth/me", headers=worker["headers"])).json()
    assert me["role"] == "worker" and me["has_pin"] and not me["has_password"]
    names = (await client.get("/api/auth/users")).json()
    assert {"username": "somchai", "display_name": "Somchai", "uses_pin": True} in names
    # workers cannot manage users or create tasks
    r = await client.post(
        "/api/users", headers=worker["headers"], json={"username": "x1", "display_name": "X", "pin": "111111"}
    )
    assert r.status_code == 403


async def test_item_photo_qr_and_logs(client, owner, worker):
    r = await client.post("/api/photos", headers=worker["headers"], files={"file": ("a.jpg", jpeg_bytes(), "image/jpeg")})
    assert r.status_code == 201, r.text
    photo = r.json()
    assert max(photo["width"], photo["height"]) == 2048

    r = await client.post(
        "/api/assets",
        headers=worker["headers"],
        json={"type": "plant", "name": "Mango tree 1", "name_th": "ต้นมะม่วง 1", "photo_id": photo["id"],
              "details": {"variety": "Nam Dok Mai", "planted": "2026-12-01"}},
    )
    assert r.status_code == 201, r.text
    asset = r.json()
    assert len(asset["code"]) == 6

    r = await client.get(f"/api/assets/by-code/{asset['code'].lower()}", headers=worker["headers"])
    assert r.json()["id"] == asset["id"]
    r = await client.get(f"/api/photos/{photo['id']}?thumb=true", headers=worker["headers"])
    assert r.status_code == 200 and r.headers["content-type"] == "image/jpeg"

    r = await client.get(f"/api/labels.pdf?ids={asset['id']}", headers=owner)
    assert r.status_code == 200 and r.content.startswith(b"%PDF")

    r = await client.post(
        "/api/logs",
        headers=worker["headers"],
        json={"type": "input", "title": "Fertilised", "asset_ids": [asset["id"]], "photo_ids": [photo["id"]],
              "quantities": [{"value": 2, "unit": "kg", "label": "compost"}]},
    )
    assert r.status_code == 201, r.text
    r = await client.get(f"/api/assets/{asset['id']}/logs", headers=worker["headers"])
    logs = r.json()
    assert len(logs) == 1 and logs[0]["photo_ids"] == [photo["id"]] and logs[0]["quantities"][0]["unit"] == "kg"

    r = await client.get("/api/assets?q=mango", headers=worker["headers"])
    assert [a["id"] for a in r.json()] == [asset["id"]]
    r = await client.patch(f"/api/assets/{asset['id']}", headers=owner, json={"status": "archived"})
    assert r.json()["status"] == "archived"
    assert (await client.get("/api/assets?q=mango", headers=worker["headers"])).json() == []


async def test_schedule_generates_tasks_once(client, owner, worker):
    today = local_today()
    r = await client.post(
        "/api/schedules",
        headers=owner,
        json={"title": "Feed tilapia", "repeat": "daily", "start_date": str(today - timedelta(days=2)),
              "due_time": "07:00", "assignee_id": worker["id"]},
    )
    assert r.status_code == 201, r.text
    async with SessionLocal() as session:
        assert await generate_tasks(session, today) == 0  # already generated on create
    r = await client.get("/api/tasks?mine=true", headers=worker["headers"])
    feed = [t for t in r.json() if t["title"] == "Feed tilapia"]
    # 2 days back + today; tomorrow is generated but not listed yet
    assert len(feed) == 3
    task = next(t for t in feed if t["due_date"] == str(today))

    photo = (await client.post("/api/photos", headers=worker["headers"], files={"file": ("b.jpg", jpeg_bytes(), "image/jpeg")})).json()
    body = {"notes": "All 4 tanks fed", "photo_ids": [photo["id"]], "quantities": [{"value": 3.5, "unit": "kg"}]}
    r1 = await client.post(f"/api/tasks/{task['id']}/complete", headers=worker["headers"], json=body)
    r2 = await client.post(f"/api/tasks/{task['id']}/complete", headers=worker["headers"], json=body)
    assert r1.status_code == r2.status_code == 200
    assert r2.json()["completed_at"] == r1.json()["completed_at"]
    assert r2.json()["photo_ids"] == [photo["id"]]

    r = await client.post("/api/tasks", headers=worker["headers"], json={"title": "x", "due_date": str(today)})
    assert r.status_code == 403


async def test_task_of_other_worker_is_protected(client, owner, worker):
    r = await client.post(
        "/api/users", headers=owner, json={"username": "nok", "display_name": "Nok", "pin": "567856"}
    )
    other = r.json()["id"]
    t = (await client.post("/api/tasks", headers=owner,
                           json={"title": "Check pumps", "due_date": str(local_today()), "assignee_id": other})).json()
    r = await client.post(f"/api/tasks/{t['id']}/complete", headers=worker["headers"], json={})
    assert r.status_code == 403
    r = await client.post(f"/api/tasks/{t['id']}/complete", headers=owner, json={})
    assert r.json()["status"] == "done"


def test_monthly_schedule_clamps_to_month_end():
    s = Schedule(title="t", repeat="monthly", interval=1, start_date=date(2027, 1, 31))
    assert occurs_on(s, date(2027, 2, 28))
    assert occurs_on(s, date(2027, 3, 31))
    assert not occurs_on(s, date(2027, 3, 30))
    w = Schedule(title="w", repeat="weekly", interval=2, start_date=date(2027, 1, 4))
    assert occurs_on(w, date(2027, 1, 18)) and not occurs_on(w, date(2027, 1, 11))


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


async def test_pump_power_and_feeder_points(client, owner):
    """On/off points are stored as 1/0, shown as states, and can raise an alert when off."""
    r = await client.put("/api/thresholds", headers=owner,
                         json={"device_serial": "PLANT1", "point": "pump1_on", "min_value": 1, "severity": "critical"})
    assert r.status_code == 200, r.text
    reading = {"serial": "PLANT1", "pump1_on": True, "grid_on": True, "battery_soc_pct": 82, "pv_w": 2150,
               "feeder_level_pct": 60}
    assert (await client.post("/api/sensors", headers=INGEST, json=reading)).json() == {"stored": 5}
    rows = (await client.get("/api/sensors/latest", headers=owner)).json()
    got = {x["point"]: x for x in rows if x["serial"] == "PLANT1"}
    assert got["pump1_on"]["value"] == 1 and got["pump1_on"]["kind"] == "state"
    assert got["battery_soc_pct"]["unit"] == "%" and got["pv_w"]["kind"] == "number"

    async def open_alerts():
        return [a for a in (await client.get("/api/alerts", headers=owner)).json() if a["device_serial"] == "PLANT1"]

    assert await open_alerts() == []
    await client.post("/api/sensors", headers=INGEST, json={**reading, "pump1_on": False})
    (alert,) = await open_alerts()
    assert alert["message"] == "Pump 1 is off (PLANT1)" and alert["severity"] == "critical"
    await client.post("/api/sensors", headers=INGEST, json=reading)
    assert await open_alerts() == []


def test_every_known_point_has_thai_and_english_names():
    assert set(sensor_svc.POINTS) == set(texts.POINT_NAMES)
    assert all(n["en"] and n["th"] for n in texts.POINT_NAMES.values())
    assert texts.alert_message("pump1_on", 0, 1, None, "P1", "th", state=True) == "ปั๊ม 1 ปิดอยู่ (P1)"


async def test_offline_alert_and_recovery(client, owner):
    await client.post("/api/sensors", headers=INGEST, json={"serial": "KIT2", "ph": 7})
    async with SessionLocal() as session:
        assert await sensor_svc.mark_offline(session, offline_minutes=-1) >= 1
    open_ = [a for a in (await client.get("/api/alerts", headers=owner)).json() if a["device_serial"] == "KIT2"]
    assert open_ and open_[0]["point"] == "offline"
    await client.post("/api/sensors", headers=INGEST, json={"serial": "KIT2", "ph": 7})
    open_ = [a for a in (await client.get("/api/alerts", headers=owner)).json() if a["device_serial"] == "KIT2"]
    assert open_ == []


async def test_settings_and_backup(client, owner, worker):
    r = await client.put("/api/settings", headers=owner, json={"backup_subdir": "../escape"})
    assert r.status_code == 422
    r = await client.put("/api/settings", headers=worker["headers"], json={"farm_name": "Hacked"})
    assert r.status_code == 403
    r = await client.put("/api/settings", headers=owner, json={"farm_name": "Demo Farm", "backup_keep": 2})
    assert r.json()["farm_name"] == "Demo Farm"

    for _ in range(3):
        r = await client.post("/api/backups/run", headers=owner)
        assert r.json()["ok"], r.json()
    files = (await client.get("/api/backups", headers=owner)).json()["files"]
    assert len(files) == 2  # keep = 2
    mount = Path((await client.get("/api/backups", headers=owner)).json()["mount"])
    with tarfile.open(mount / "farmeez" / files[0]["name"]) as tar:
        names = tar.getnames()
    assert "db.dump" in names and any(n.startswith("photos") for n in names)
    health = (await client.get("/api/health")).json()
    assert health["db"] and health["backup_age_hours"] is not None


def test_notification_texts():
    from app.services import texts
    assert texts.alert_message("do_mg_l", 3.1, 4.0, None, "KIT1", "th") == "ออกซิเจนละลายน้ำ 3.1 ต่ำกว่า 4 (KIT1)"
    assert texts.alert_message("ph", 9.0, None, 8.5, "KIT1", "en") == "pH 9 above 8.5 (KIT1)"
    assert texts.alert_message("offline", None, None, None, "KIT2", "en") == "KIT2 stopped reporting"
    from app.services.push import _pick
    assert _pick({"en": "a", "th": "ข"}, "th") == "ข" and _pick("x", "th") == "x"


async def test_settings_are_validated(client, owner):
    from app.schemas import SettingsUpdate
    from app.services.settings_store import DEFAULTS

    assert set(SettingsUpdate.model_fields) == set(DEFAULTS)
    for bad in ({"reminder_minutes_before": "soon"}, {"backup_hour": 24}, {"backup_hour": "x"},
                {"backup_keep": 0}, {"default_lang": "fr"}, {"_vapid": {}}, {"nope": 1}):
        r = await client.put("/api/settings", headers=owner, json=bad)
        assert r.status_code == 422, (bad, r.text)
    r = await client.put("/api/settings", headers=owner, json={"backup_enabled": False, "device_offline_minutes": 15})
    assert r.status_code == 200 and r.json()["backup_enabled"] is False and r.json()["device_offline_minutes"] == 15
    r = await client.put("/api/settings", headers=owner, json={"backup_enabled": True, "device_offline_minutes": 10})
    assert r.status_code == 200


async def test_pin_only_for_workers(client, owner):
    for bad in ("1234", "12345678", "12a456"):
        r = await client.post("/api/users", headers=owner,
                              json={"username": "w6", "display_name": "W", "role": "worker", "pin": bad})
        assert r.status_code == 422, bad
    r = await client.post("/api/users", headers=owner,
                          json={"username": "mgr1", "display_name": "M", "role": "manager", "pin": "123412"})
    assert r.status_code == 422
    r = await client.post("/api/users", headers=owner,
                          json={"username": "mgr1", "display_name": "M", "role": "manager", "password": "managerpass"})
    assert r.status_code == 201
    mgr = r.json()
    r = await client.patch(f"/api/users/{mgr['id']}", headers=owner, json={"pin": "123412"})
    assert r.status_code == 422

    # Promoting a PIN-only worker needs a password, and drops the PIN.
    r = await client.post("/api/users", headers=owner,
                          json={"username": "wk2", "display_name": "W", "role": "worker", "pin": "432143"})
    wk = r.json()
    r = await client.patch(f"/api/users/{wk['id']}", headers=owner, json={"role": "manager"})
    assert r.status_code == 422
    r = await client.patch(f"/api/users/{wk['id']}", headers=owner, json={"role": "manager", "password": "promoted1"})
    assert r.status_code == 200 and not r.json()["has_pin"]
    r = await client.post("/api/auth/login", json={"username": "wk2", "pin": "432143"})
    assert r.status_code == 401
    names = {u["username"]: u for u in (await client.get("/api/auth/users")).json()}
    assert not names["wk2"]["uses_pin"] and not names["mgr1"]["uses_pin"]


async def test_login_throttle(client, owner):
    from app.routers import auth as auth_router

    r = await client.post("/api/users", headers=owner,
                          json={"username": "lockme", "display_name": "L", "role": "worker", "pin": "111111"})
    assert r.status_code == 201
    try:
        for _ in range(auth_router.FREE_TRIES):
            r = await client.post("/api/auth/login", json={"username": "lockme", "pin": "000000"})
            assert r.status_code == 401
        r = await client.post("/api/auth/login", json={"username": "LockMe", "pin": "111111"})
        assert r.status_code == 429 and int(r.headers["retry-after"]) > 0
        auth_router._failures["lockme"] = (auth_router.FREE_TRIES, 0.0)  # lock expired
        r = await client.post("/api/auth/login", json={"username": "lockme", "pin": "111111"})
        assert r.status_code == 200
        assert "lockme" not in auth_router._failures
    finally:
        auth_router._failures.clear()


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
