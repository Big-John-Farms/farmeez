"""Finishing an alert like a task (Hub feedback round 1, B1)."""

import asyncio
import uuid
from datetime import UTC, datetime, timedelta

import pytest
from sqlalchemy import select, update

from app.db import SessionLocal
from app.models import Alert, Log

from .conftest import jpeg_bytes

INGEST = {"X-Ingest-Key": "test-ingest"}


@pytest.fixture(autouse=True)
async def _close_alerts_after():
    """The database is shared by the whole suite: leave no open alerts behind."""
    yield
    async with SessionLocal() as s:
        await s.execute(update(Alert).where(Alert.resolved_at.is_(None)).values(resolved_at=datetime.now(UTC)))
        await s.commit()


async def _make_alert(client, owner, serial, value=2.9):
    await client.put("/api/thresholds", headers=owner,
                     json={"device_serial": serial, "point": "do_mg_l", "min_value": 4.0, "severity": "critical"})
    await client.post("/api/sensors", headers=INGEST, json={"serial": serial, "do_mg_l": value})
    alerts = [a for a in (await client.get("/api/alerts", headers=owner)).json() if a["device_serial"] == serial]
    assert len(alerts) == 1
    return alerts[0]


async def test_handle_keeps_critical_alert_open_and_makes_one_record(client, owner):
    alert = await _make_alert(client, owner, "ZHND1")
    assert alert["state"] == "open"
    photo = (await client.post("/api/photos", headers=owner, files={"file": ("a.jpg", jpeg_bytes(), "image/jpeg")})).json()
    rid = str(uuid.uuid4())
    body = {"action": "cleaned_sensor", "notes": "wiped the probe", "photo_ids": [photo["id"]], "request_id": rid}
    r = await client.post(f"/api/alerts/{alert['id']}/handle", headers=owner, json=body)
    assert r.status_code == 200, r.text
    a = r.json()
    # a note never makes a critical alert disappear while the reading is still bad
    assert a["resolved_at"] is None and a["state"] == "handled_waiting" and a["handled_by"] and a["handled_log_id"] == rid
    # sent twice, even with a different request id: still one record
    again = await client.post(f"/api/alerts/{alert['id']}/handle", headers=owner, json={**body, "request_id": str(uuid.uuid4())})
    assert again.status_code == 200 and again.json()["handled_log_id"] == rid
    again2 = await client.post(f"/api/alerts/{alert['id']}/handle", headers=owner, json=body)
    assert again2.json()["handled_log_id"] == rid
    async with SessionLocal() as s:
        logs = (await s.execute(select(Log).where(Log.details["alert_id"].astext == str(alert["id"])))).scalars().all()
    assert len(logs) == 1
    log = logs[0]
    assert log.type == "maintenance" and log.status == "done" and log.notes == "wiped the probe"
    assert "Cleaned sensor" in log.title and "2.9" in log.title and "Dissolved oxygen" in log.title
    assert len(log.photos) == 1 and log.details["action"] == "cleaned_sensor"
    # it shows in History
    hist = (await client.get("/api/logs?limit=50", headers=owner)).json()
    assert rid in [x["id"] for x in hist]
    # the reading recovers: the alert closes by itself
    await client.post("/api/sensors", headers=INGEST, json={"serial": "ZHND1", "do_mg_l": 6.0})
    done = [x for x in (await client.get("/api/alerts?open_only=false", headers=owner)).json() if x["id"] == alert["id"]][0]
    assert done["state"] == "resolved" and done["resolved_at"]


async def test_handle_returns_to_needs_you_after_an_hour(client, owner):
    alert = await _make_alert(client, owner, "ZHND2")
    r = await client.post(f"/api/alerts/{alert['id']}/handle", headers=owner, json={"action": "checked"})
    assert r.json()["state"] == "handled_waiting"
    async with SessionLocal() as s:
        row = await s.get(Alert, alert["id"])
        row.handled_at = datetime.now(UTC) - timedelta(minutes=61)
        await s.commit()
    now = [x for x in (await client.get("/api/alerts", headers=owner)).json() if x["id"] == alert["id"]][0]
    assert now["state"] == "open"
    # and it can be handled again, as a new record
    r2 = await client.post(f"/api/alerts/{alert['id']}/handle", headers=owner, json={"action": "fixed"})
    assert r2.json()["handled_log_id"] != r.json()["handled_log_id"] and r2.json()["state"] == "handled_waiting"


async def test_handle_a_false_alarm_is_an_observation(client, owner):
    alert = await _make_alert(client, owner, "ZHND3")
    r = await client.post(f"/api/alerts/{alert['id']}/handle", headers=owner, json={"action": "false_alarm"})
    assert r.json()["resolved_at"] is None  # the latest reading is still below the limit
    log = (await client.get(f"/api/logs/{r.json()['handled_log_id']}", headers=owner)).json()
    assert log["type"] == "observation" and log["details"]["alert_id"] == alert["id"]


async def test_handle_offline_alert_and_unknown_alert(client, owner):
    assert (await client.post("/api/alerts/999999/handle", headers=owner, json={"action": "checked"})).status_code == 404
    assert (await client.post("/api/alerts/1/handle", headers=owner, json={"action": "nope"})).status_code == 422
    await client.post("/api/sensors", headers=INGEST, json={"serial": "ZHND4", "ph": 7})
    from app.services import sensors as svc
    async with SessionLocal() as s:
        from app.models import Device
        d = await s.get(Device, "ZHND4")
        d.last_seen = datetime.now(UTC) - timedelta(hours=2)
        await s.commit()
        await svc.mark_offline(s, 15)
    a = [x for x in (await client.get("/api/alerts", headers=owner)).json() if x["device_serial"] == "ZHND4"][0]
    r = await client.post(f"/api/alerts/{a['id']}/handle", headers=owner, json={"action": "fixed", "notes": "power plug"})
    assert r.status_code == 200 and r.json()["state"] == "handled_waiting"
    await client.post("/api/sensors", headers=INGEST, json={"serial": "ZHND4", "ph": 7})
    gone = [x for x in (await client.get("/api/alerts", headers=owner)).json() if x["device_serial"] == "ZHND4"]
    assert gone == []


async def test_handle_parallel_taps_make_one_record(client, owner):
    alert = await _make_alert(client, owner, "ZHND5")
    rs = await asyncio.gather(*[
        client.post(f"/api/alerts/{alert['id']}/handle", headers=owner, json={"action": "checked", "request_id": str(uuid.uuid4())})
        for _ in range(4)
    ])
    assert all(r.status_code == 200 for r in rs)
    async with SessionLocal() as s:
        logs = (await s.execute(select(Log).where(Log.details["alert_id"].astext == str(alert["id"])))).scalars().all()
    assert len(logs) == 1


async def test_handle_request_id_is_scoped_to_its_alert(client, owner):
    first = await _make_alert(client, owner, "ZHND6", value=2.0)
    second = await _make_alert(client, owner, "ZHND7", value=2.5)
    rid = str(uuid.uuid4())
    r = await client.post(f"/api/alerts/{first['id']}/handle", headers=owner,
                          json={"action": "checked", "request_id": rid})
    assert r.status_code == 200 and r.json()["handled_log_id"] == rid
    # The same id cannot be reused to mark a different alert as handled.
    clash = await client.post(f"/api/alerts/{second['id']}/handle", headers=owner,
                              json={"action": "checked", "request_id": rid})
    assert clash.status_code == 422
    later = [a for a in (await client.get("/api/alerts", headers=owner)).json() if a["id"] == second["id"]][0]
    assert later["handled_at"] is None and later["state"] == "open"


async def test_a_second_person_keeps_their_own_notes(client, owner, worker):
    alert = await _make_alert(client, owner, "ZHND9")
    url = f"/api/alerts/{alert['id']}/handle"
    assert (await client.post(url, headers=owner, json={"action": "checked", "notes": "pump is off"})).status_code == 200
    # Only a tap adds nothing new; notes from somebody else do.
    assert (await client.post(url, headers=worker["headers"], json={"action": "checked"})).status_code == 200
    r = await client.post(url, headers=worker["headers"], json={"action": "fixed", "notes": "switched it on"})
    assert r.status_code == 200, r.text
    async with SessionLocal() as s:
        logs = (await s.execute(select(Log).where(Log.details["alert_id"].astext == str(alert["id"])))).scalars().all()
    assert sorted(x.notes for x in logs) == ["pump is off", "switched it on"]


async def test_an_open_alarm_takes_over_a_changed_limit(client, owner):
    alert = await _make_alert(client, owner, "ZHND10")
    await client.put("/api/thresholds", headers=owner,
                     json={"device_serial": "ZHND10", "point": "do_mg_l", "min_value": 5.0, "severity": "critical"})
    await client.post("/api/sensors", headers=INGEST, json={"serial": "ZHND10", "do_mg_l": 4.5})
    # 4.5 was fine under the old limit of 4; under the new one the alarm must stay.
    a = (await client.post(f"/api/alerts/{alert['id']}/handle", headers=owner, json={"action": "checked"})).json()
    assert a["resolved_at"] is None and float(a["min_value"]) == 5.0
