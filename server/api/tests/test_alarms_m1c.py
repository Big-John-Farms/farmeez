"""Gate 1C F1 alarms (A1-A3, B4): only newer readings may change alarm state,
hand close needs a manager plus a reading back in range, turning a limit off
closes its alarm with a reason, and the TV "I am going" press is saved."""

from datetime import UTC, datetime, timedelta

import pytest
from sqlalchemy import func, select, update

from app.db import SessionLocal
from app.models import Alert, Device, Reading

INGEST = {"X-Ingest-Key": "test-ingest"}


@pytest.fixture(autouse=True)
async def _close_alerts_after():
    """The database is shared by the whole suite: leave no open alerts behind."""
    yield
    async with SessionLocal() as s:
        await s.execute(update(Alert).where(Alert.resolved_at.is_(None)).values(resolved_at=datetime.now(UTC)))
        await s.commit()


async def _alert(client, owner, serial):
    alerts = [a for a in (await client.get("/api/alerts", headers=owner)).json() if a["device_serial"] == serial]
    assert len(alerts) == 1, alerts
    return alerts[0]


async def _bad_alert(client, owner, serial, point="do_mg_l", value=2.0, bound=None):
    bound = bound if bound is not None else {"min_value": 4.0}
    await client.put("/api/thresholds", headers=owner,
                     json={"device_serial": serial, "point": point, "severity": "critical", **bound})
    r = await client.post("/api/sensors", headers=INGEST, json={"serial": serial, point: value})
    assert r.status_code == 201, r.text
    return await _alert(client, owner, serial)


async def _ingest(client, serial, point, value, at):
    return await client.post("/api/sensors", headers=INGEST, json={
        "serial": serial, point: value, "recorded_at": at.isoformat()})


async def test_old_and_repeated_readings_change_nothing(client, owner):
    serial = "M1CA1"
    t0 = datetime.now(UTC) - timedelta(minutes=30)
    await client.put("/api/thresholds", headers=owner, json={
        "device_serial": serial, "point": "do_mg_l", "min_value": 4.0, "severity": "critical"})
    assert (await _ingest(client, serial, "do_mg_l", 6.0, t0)).status_code == 201
    assert (await _ingest(client, serial, "do_mg_l", 2.0, t0 + timedelta(seconds=60))).status_code == 201
    alert = await _alert(client, owner, serial)
    assert alert["state"] == "open"
    # A good reading from 30 s BEFORE the bad one arrived late: alarm and last_seen stay.
    r = await _ingest(client, serial, "do_mg_l", 6.0, t0 + timedelta(seconds=30))
    assert r.status_code == 201 and r.json()["stored"] == 0
    assert (await _alert(client, owner, serial))["resolved_at"] is None
    async with SessionLocal() as s:
        device = await s.get(Device, serial)
        assert device.last_seen == t0 + timedelta(seconds=60)
        count = (await s.execute(select(func.count()).select_from(Reading)
                                 .where(Reading.device_serial == serial))).scalar_one()
        assert count == 2  # the late reading was not stored either
    # A repeat of the same bad reading at the same time also changes nothing.
    r = await _ingest(client, serial, "do_mg_l", 2.0, t0 + timedelta(seconds=60))
    assert r.json()["stored"] == 0
    async with SessionLocal() as s:
        assert (await s.execute(select(func.count()).select_from(Reading)
                                .where(Reading.device_serial == serial))).scalar_one() == 2
    # A genuinely newer good reading closes the alarm as before.
    assert (await _ingest(client, serial, "do_mg_l", 6.0, t0 + timedelta(seconds=120))).status_code == 201
    done = [a for a in (await client.get("/api/alerts?open_only=false", headers=owner)).json()
            if a["id"] == alert["id"]][0]
    assert done["state"] == "resolved"


async def test_manager_cannot_close_while_bad_but_can_when_back_in_range(client, owner):
    # The worker half of A2 lives in the ext suite (workers are an ext role).
    serial = "M1CA2"
    alert = await _bad_alert(client, owner, serial)
    # A manager is refused while the reading is still bad...
    r = await client.post(f"/api/alerts/{alert['id']}/resolve", headers=owner)
    assert r.status_code == 422, r.text
    assert (await _alert(client, owner, serial))["resolved_at"] is None
    # ...and may close once the latest reading is back in range (limit widened here).
    await client.put("/api/thresholds", headers=owner, json={
        "device_serial": serial, "point": "do_mg_l", "min_value": 1.0, "severity": "critical"})
    r = await client.post(f"/api/alerts/{alert['id']}/resolve", headers=owner)
    assert r.status_code == 200 and r.json()["resolved_at"], r.text


async def test_turning_limit_off_closes_alert_and_says_why(client, owner):
    serial = "M1CA3"
    alert = await _bad_alert(client, owner, serial)
    r = await client.put("/api/thresholds", headers=owner, json={
        "device_serial": serial, "point": "do_mg_l", "min_value": 4.0,
        "severity": "critical", "enabled": False})
    assert r.status_code == 200, r.text
    done = [a for a in (await client.get("/api/alerts?open_only=false", headers=owner)).json()
            if a["id"] == alert["id"]][0]
    assert done["resolved_at"] and "limit turned off" in done["message"], done


async def test_tv_going_press_is_saved_with_time(client, owner):
    serial = "M1CA4"
    alert = await _bad_alert(client, owner, serial)
    token = (await client.post("/api/board/token", headers=owner)).json()["token"]
    tv = {"Authorization": f"Bearer {token}"}
    # The board token may use this one narrow call, nothing else.
    r = await client.post(f"/api/board/alerts/{alert['id']}/going", headers=tv)
    assert r.status_code == 200, r.text
    assert r.json()["acknowledged_at"]
    again = await client.post(f"/api/board/alerts/{alert['id']}/going", headers=tv)
    assert again.json()["acknowledged_at"] == r.json()["acknowledged_at"]  # first press time kept
    assert (await client.post("/api/tasks", headers=tv, json={"title": "x"})).status_code == 403
    board = (await client.get("/api/board", headers=tv)).json()
    need = next(n for n in board["needs"] if n.get("alert_id") == alert["id"])
    assert need["acknowledged_at"] == r.json()["acknowledged_at"]
    assert "aerator" in need["first_step"].lower()


async def test_first_step_differs_by_sensor_type(client, owner):
    alert = await _bad_alert(client, owner, "M1CA5", point="soil_moisture", value=10.0,
                             bound={"min_value": 25.0})
    board = (await client.get("/api/board", headers=owner)).json()
    need = next(n for n in board["needs"] if n.get("alert_id") == alert["id"])
    assert "drip" in need["first_step"].lower()
    assert "aerator" not in need["first_step"].lower()
