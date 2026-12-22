"""Alarms that must not be quiet: oxygen and lost signal."""

import asyncio
import re
from datetime import UTC, datetime, timedelta
from pathlib import Path

import pytest
from sqlalchemy import select, update

from app.db import SessionLocal
from app.models import Alert, Device, Reading
from app.services import alarms
from app.services import sensors as svc

INGEST = {"X-Ingest-Key": "test-ingest"}


@pytest.fixture(autouse=True)
async def _close_alerts_after():
    yield
    async with SessionLocal() as s:
        await s.execute(update(Alert).where(Alert.resolved_at.is_(None)).values(resolved_at=datetime.now(UTC)))
        await s.commit()


async def _open(client, owner, serial):
    return [a for a in (await client.get("/api/alerts", headers=owner)).json() if a["device_serial"] == serial]


async def _read(serial, value, minutes_ago=0.0):
    async with SessionLocal() as s:
        await svc.ingest(s, serial, {"do_mg_l": value}, datetime.now(UTC) - timedelta(minutes=minutes_ago))


async def _limit(client, owner, serial, **body):
    r = await client.put("/api/thresholds", headers=owner, json={"device_serial": serial, "point": "do_mg_l", **body})
    assert r.status_code == 200, r.text


async def test_low_oxygen_rings_even_when_no_limit_was_set(client, owner):
    await _read("URG1", 1.8)
    (a,) = await _open(client, owner, "URG1")
    assert a["severity"] == "critical" and a["rings"] is True and a["min_value"] == 3.0
    assert "aerator" in a["first_step"]["en"] and a["first_step"]["th"]


async def test_low_oxygen_is_critical_even_when_the_limit_says_warning(client, owner):
    await _limit(client, owner, "URG2", min_value=4, severity="warning")
    await _read("URG2", 3.6)
    (a,) = await _open(client, owner, "URG2")
    assert a["severity"] == "critical" and a["min_value"] == 4.0


async def test_limit_turned_off_is_respected(client, owner):
    await _limit(client, owner, "URG3", enabled=False)
    await _read("URG3", 1.0)
    assert await _open(client, owner, "URG3") == []


async def test_fast_fall_rings_before_the_limit_then_becomes_one_low_alarm(client, owner):
    for ago, value in ((55, 7.0), (45, 7.2), (35, 7.1), (5, 4.4)):
        await _read("URG4", value, ago)
    (a,) = await _open(client, owner, "URG4")
    assert a["point"] == "do_falling" and a["rings"] and a["min_value"] == 7.1 and a["value"] == 4.4
    await _read("URG4", 2.5, 1)
    (b,) = await _open(client, owner, "URG4")
    assert b["point"] == "do_mg_l" and b["value"] == 2.5
    await _read("URG4", 6.5)
    assert await _open(client, owner, "URG4") == []


async def test_slow_night_drop_does_not_ring(client, owner):
    for ago, value in ((55, 5.2), (45, 5.1), (35, 5.0), (0, 4.4)):
        await _read("URG5", value, ago)
    assert await _open(client, owner, "URG5") == []


async def test_no_signal_is_critical_also_for_alarms_from_before(client, owner):
    await _read("URG6", 6.0, 30)
    async with SessionLocal() as s:
        s.add(Alert(device_serial="URG6-OLD", point="offline", severity="warning", message="old"))
        await s.commit()
        await svc.mark_offline(s, 10)
    for serial in ("URG6", "URG6-OLD"):
        (a,) = await _open(client, owner, serial)
        assert a["point"] == "offline" and a["severity"] == "critical" and a["rings"], serial
    await _read("URG6", 6.0)  # it reports again
    assert await _open(client, owner, "URG6") == []


async def test_going_stops_the_ringing_for_ten_minutes_only(client, owner, worker):
    await _read("URG7", 1.5)
    (a,) = await _open(client, owner, "URG7")
    r = await client.post(f"/api/alerts/{a['id']}/acknowledge", headers=worker["headers"], json={})
    assert r.status_code == 200 and r.json()["rings"] is False and r.json()["acknowledged_by"] == worker["id"]
    # A second person pressing keeps the first name.
    r = await client.post(f"/api/alerts/{a['id']}/acknowledge", headers=owner, json={})
    assert r.json()["acknowledged_by"] == worker["id"]
    async with SessionLocal() as s:
        row = await s.get(Alert, a["id"])
        row.acknowledged_at = datetime.now(UTC) - timedelta(minutes=11)
        await s.commit()
    (again,) = await _open(client, owner, "URG7")
    assert again["rings"] is True
    r = await client.post(f"/api/alerts/{a['id']}/acknowledge", headers=owner, json={})
    assert r.json()["rings"] is False and r.json()["acknowledged_by"] != worker["id"]


async def test_dealt_with_but_still_bad_rings_again_after_ten_minutes(client, owner):
    await _read("URG8", 1.5)
    (a,) = await _open(client, owner, "URG8")
    r = await client.post(f"/api/alerts/{a['id']}/handle", headers=owner, json={"action": "fixed"})
    assert r.json()["state"] == "handled_waiting" and r.json()["rings"] is False
    async with SessionLocal() as s:
        row = await s.get(Alert, a["id"])
        row.handled_at = row.acknowledged_at = datetime.now(UTC) - timedelta(minutes=11)
        await s.commit()
    (again,) = await _open(client, owner, "URG8")
    assert again["state"] == "open" and again["rings"] is True


async def test_doubled_alarm_never_stops_readings_from_being_saved(client, owner):
    await _read("URG9", 1.5, 5)
    async with SessionLocal() as s:
        s.add(Alert(device_serial="URG9", point="do_mg_l", severity="critical", message="double"))
        await s.commit()
    await _read("URG9", 1.4)
    assert len(await _open(client, owner, "URG9")) == 1
    async with SessionLocal() as s:
        assert len((await s.execute(select(Reading).where(Reading.device_serial == "URG9"))).scalars().all()) == 2


async def test_two_readings_at_once_raise_one_alarm(client, owner):
    await _read("URG10", 6.0, 5)
    now = datetime.now(UTC)

    async def one(i):
        async with SessionLocal() as s:
            await svc.ingest(s, "URG10", {"do_mg_l": 1.0 + i / 10}, now + timedelta(milliseconds=i))

    await asyncio.gather(*(one(i) for i in range(5)))
    assert len(await _open(client, owner, "URG10")) == 1
    async with SessionLocal() as s:
        assert (await s.get(Device, "URG10")).online is True


async def test_the_tv_rings_and_calms_down(client, owner):
    await _read("URG11", 1.2)
    need = next(n for n in (await client.get("/api/board", headers=owner)).json()["needs"] if n.get("serial") == "URG11")
    assert need["severity"] == "critical" and need["rings"] is True
    await client.post(f"/api/board/alerts/{need['alert_id']}/going", headers=owner)
    need = next(n for n in (await client.get("/api/board", headers=owner)).json()["needs"] if n.get("serial") == "URG11")
    assert need["rings"] is False


def test_page_and_hub_use_the_same_built_in_limit():
    ts = (Path(__file__).parents[2] / "web/src/lib/alerts.ts").read_text()
    found = dict(re.findall(r"(\w+): ([\d.]+)", ts[ts.index("SAFE_MIN:"):].split("\n")[0]))
    assert {k: float(v) for k, v in found.items()} == alarms.SAFE_MIN


async def test_dead_oxygen_probe_rings_although_its_box_still_sends(client, owner):
    await _read("URG12", 6.0, 30)
    async with SessionLocal() as s:
        await svc.ingest(s, "URG12", {"temp1_c": 28.0})
        await svc.mark_offline(s, 10)
        await svc.mark_offline(s, 10)  # every minute: still one alarm
    (a,) = await _open(client, owner, "URG12")
    assert a["point"] == "do_lost" and a["severity"] == "critical" and a["rings"]
    r = await client.post(f"/api/alerts/{a['id']}/handle", headers=owner, json={"action": "checked"})
    assert r.json()["resolved_at"] is None
    await _read("URG12", 6.1)
    assert await _open(client, owner, "URG12") == []


async def test_no_probe_alarm_when_the_oxygen_limit_is_off(client, owner):
    await _read("URG13", 6.0, 30)
    async with SessionLocal() as s:
        await svc.ingest(s, "URG13", {"temp1_c": 28.0})
        await svc.mark_offline(s, 10)
    assert len(await _open(client, owner, "URG13")) == 1
    await _limit(client, owner, "URG13", enabled=False)
    assert await _open(client, owner, "URG13") == []
    async with SessionLocal() as s:
        await svc.mark_offline(s, 10)
    assert await _open(client, owner, "URG13") == []


async def test_sensor_taken_out_of_use_stops_ringing_until_it_reports_again(client, owner, worker):
    await _read("URG14", 6.0, 30)
    async with SessionLocal() as s:
        await svc.mark_offline(s, 10)
    (a,) = await _open(client, owner, "URG14")
    url = f"/api/alerts/{a['id']}/handle"
    assert (await client.post(url, headers=worker["headers"], json={"action": "not_in_use"})).status_code == 422
    assert len(await _open(client, owner, "URG14")) == 1
    r = await client.post(url, headers=owner, json={"action": "not_in_use"})
    assert r.status_code == 200 and r.json()["state"] == "resolved" and r.json()["handled_log_id"]
    async with SessionLocal() as s:
        await svc.mark_offline(s, 10)
    assert await _open(client, owner, "URG14") == []
    await _read("URG14", 6.0, 20)  # back in use, then lost again: it must ring
    async with SessionLocal() as s:
        await svc.mark_offline(s, 10)
    assert len(await _open(client, owner, "URG14")) == 1


async def test_a_bad_reading_cannot_be_closed_as_not_in_use(client, owner):
    await _read("URG15", 1.5)
    (a,) = await _open(client, owner, "URG15")
    r = await client.post(f"/api/alerts/{a['id']}/handle", headers=owner, json={"action": "not_in_use"})
    assert r.status_code == 422
    assert (await _open(client, owner, "URG15"))[0]["rings"] is True
