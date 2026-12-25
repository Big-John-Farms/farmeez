"""B3 sensor card support: point names/units, latest interval and device labels."""

import asyncio
from datetime import UTC, datetime, timedelta

INGEST = {"X-Ingest-Key": "test-ingest"}


async def test_new_sensor_points_have_units_names_and_interval(client, owner):
    t0 = datetime.now(UTC) - timedelta(minutes=5)
    reading = {
        "serial": "DEMO_KIT_1", "kit_serial": "DEMO_KIT_1", "recorded_at": t0.isoformat(),
        "ph": 6.8, "do_mg_l": 5.1, "temp1_c": 27.9, "temp2_c": 31.2,
        "humidity_pct": 64, "soil_moisture": 36, "tank_level_pct": 72,
        "pump_on": 1, "flow_lpm": 12.4, "solar_battery_pct": 81, "solar_watts": 330,
        "wifi_rssi": -60, "firmware_ver": "demo-1.0",
    }
    r = await client.post("/api/sensors", headers=INGEST, json=reading)
    assert r.status_code == 201, r.text
    r = await client.post("/api/sensors", headers=INGEST, json={**reading, "recorded_at": (t0 + timedelta(seconds=60)).isoformat(), "temp1_c": 28.1})
    assert r.status_code == 201, r.text
    rows = {x["point"]: x for x in (await client.get("/api/sensors/latest", headers=owner)).json()
            if x["serial"] == "DEMO_KIT_1"}
    assert rows["temp1_c"]["label"] == "Pond temperature" and rows["temp1_c"]["unit"] == "°C"
    assert rows["temp2_c"]["label"] == "Greenhouse air temperature"
    assert rows["humidity_pct"]["label"] == "Greenhouse humidity"
    assert rows["tank_level_pct"]["unit"] == "%" and rows["tank_level_pct"]["label"] == "Water tank level"
    assert rows["pump_on"]["label"] == "Pump"
    assert rows["flow_lpm"]["unit"] == "L/min" and rows["flow_lpm"]["value"] == 12.4
    assert rows["solar_battery_pct"]["unit"] == "%"
    assert rows["solar_watts"]["unit"] == "W" and rows["solar_watts"]["value"] == 330
    assert rows["temp1_c"]["interval_s"] == 60.0 and rows["temp1_c"]["previous_at"]
    assert rows["temp1_c"]["value"] == 28.1
    bad = await client.post("/api/sensors", headers=INGEST, json={**reading, "recorded_at": "yesterday-ish"})
    assert bad.status_code == 422


async def test_previous_reading_is_the_second_distinct_timestamp(client, owner):
    t0 = datetime.now(UTC) - timedelta(minutes=10)
    for minutes, value in ((0, 6.1), (1, 6.2), (2, 6.3)):
        r = await client.post("/api/sensors", headers=INGEST, json={
            "serial": "PREV_KIT", "ph": value, "recorded_at": (t0 + timedelta(minutes=minutes)).isoformat(),
        })
        assert r.status_code == 201, r.text
    # A second reading at the newest timestamp must not become its own "previous".
    r = await client.post("/api/sensors", headers=INGEST, json={
        "serial": "PREV_KIT", "ph": 6.4, "recorded_at": (t0 + timedelta(minutes=2)).isoformat(),
    })
    assert r.status_code == 201, r.text
    rows = [x for x in (await client.get("/api/sensors/latest", headers=owner)).json()
            if x["serial"] == "PREV_KIT" and x["point"] == "ph"]
    # F1/A1 drops the repeated timestamp, so only the newest distinct reading is stored.
    assert len(rows) == 1, rows
    row = rows[0]
    assert row["value"] == 6.3 and row["recorded_at"].startswith((t0 + timedelta(minutes=2)).isoformat()[:19])
    assert row["previous_at"].startswith((t0 + timedelta(minutes=1)).isoformat()[:19])
    assert row["interval_s"] == 60.0

    # Legacy data can still contain two rows at the same newest timestamp (before the
    # F1/A1 guard). The query must return exactly one row per point, newest id first.
    from app.db import SessionLocal
    from app.models import Reading
    from app.services import sensors as sensor_service

    async with SessionLocal() as session:
        session.add(Reading(device_serial="PREV_KIT", point="ph", value=6.5,
                            recorded_at=t0 + timedelta(minutes=2)))
        await session.commit()
        deduped = [(r, prev) for r, prev in await sensor_service.latest_with_previous(session)
                   if r.device_serial == "PREV_KIT" and r.point == "ph"]
        assert len(deduped) == 1, deduped
        assert deduped[0][0].value == 6.5
        assert deduped[0][1] == t0 + timedelta(minutes=1)


async def test_latest_readings_use_one_query_regardless_of_point_count(client, owner):
    from sqlalchemy import event

    from app.db import engine

    now = datetime.now(UTC)
    for i in range(12):
        r = await client.post("/api/sensors", headers=INGEST, json={
            "serial": f"BATCH_KIT_{i}", "ph": 6.0 + i / 100,
            "recorded_at": (now - timedelta(minutes=2)).isoformat(),
        })
        assert r.status_code == 201, r.text
    statements: list[str] = []

    def count_selects(conn, cursor, statement, parameters, context, executemany):
        if statement.lstrip().upper().startswith("SELECT"):
            statements.append(statement)

    event.listen(engine.sync_engine, "before_cursor_execute", count_selects)
    try:
        rows = (await client.get("/api/sensors/latest", headers=owner)).json()
    finally:
        event.remove(engine.sync_engine, "before_cursor_execute", count_selects)
    assert len([x for x in rows if x["serial"].startswith("BATCH_KIT_")]) == 12
    # auth + session setup + the single latest/previous statement; never one per point.
    assert len(statements) <= 5, statements


async def test_http_ingest_rejects_future_recorded_at(client, owner):
    now = datetime.now(UTC)
    r = await client.post("/api/sensors", headers=INGEST, json={
        "serial": "FUTURE_KIT", "ph": 7.0, "recorded_at": (now + timedelta(hours=1)).isoformat(),
    })
    assert r.status_code == 422 and "future" in r.text
    rows = [x for x in (await client.get("/api/sensors/latest", headers=owner)).json() if x["serial"] == "FUTURE_KIT"]
    assert rows == []
    # Slight clock skew is tolerated and older backfill timestamps still work.
    ok = await client.post("/api/sensors", headers=INGEST, json={
        "serial": "BACKFILL_KIT", "ph": 7.0, "recorded_at": (now - timedelta(days=2)).isoformat(),
    })
    assert ok.status_code == 201, ok.text


async def test_manager_edits_sensor_friendly_name_and_place(client, owner):
    r = await client.post("/api/areas", headers=owner, json={"name": "Sensor shed"})
    area_id = r.json()["id"]
    await client.post("/api/sensors", headers=INGEST, json={"serial": "DEMO_NAME_1", "ph": 7.1})
    r = await client.patch("/api/devices/DEMO_NAME_1", headers=owner, json={"name": "Pond kit", "area_id": area_id})
    assert r.status_code == 200, r.text
    assert r.json()["name"] == "Pond kit" and r.json()["area_id"] == area_id
    dev = next(d for d in (await client.get("/api/devices", headers=owner)).json() if d["serial"] == "DEMO_NAME_1")
    assert dev["name"] == "Pond kit" and dev["area_id"] == area_id


def test_demo_sensor_kit_refuses_live_ports():
    import subprocess
    import sys
    from pathlib import Path

    root = Path(__file__).resolve().parents[2]
    script = root / "tools" / "fake-sensors.py"
    for url in ("https://192.0.2.105:8080", "http://127.0.0.1:8081"):
        r = subprocess.run([sys.executable, str(script), "--hub", url], capture_output=True, text=True, timeout=30)
        assert r.returncode == 2 and "REFUSED" in r.stderr and "live Hub port" in r.stderr
    r = subprocess.run([sys.executable, str(script), "--hub", "http://127.0.0.1:8093", "--allow-live-hub"],
                       capture_output=True, text=True, timeout=30)
    assert r.returncode == 2 and "FARMEEZ_INGEST_KEY" in r.stderr


def test_demo_sensor_kit_modes():
    import importlib.util
    from pathlib import Path

    root = Path(__file__).resolve().parents[2]
    spec = importlib.util.spec_from_file_location("fake_sensors_kit", root / "tools" / "fake-sensors.py")
    kit = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(kit)
    now = datetime.now(UTC)
    normal = kit.readings_for("POND1", now, 0, "normal")
    assert normal["do_mg_l"] >= 4 and normal["pump_on"] in (0, 1)
    low = kit.readings_for("POND1", now, 0, "low-oxygen")
    assert low["do_mg_l"] < 4
    pump = kit.readings_for("POND1", now, 0, "pump-failure")
    assert pump["pump_on"] == 1 and pump["flow_lpm"] == 0
    assert kit.readings_for("GREEN1", now, 0, "normal")["temp2_c"] > 0
    assert kit.readings_for("TANK1", now, 0, "normal")["tank_level_pct"] > 0
    assert kit.readings_for("SOLAR1", now, 0, "normal")["solar_watts"] >= 0


async def test_two_first_readings_for_a_new_serial_do_not_collide(client):
    """A brand-new device has no row to lock: without the per-serial advisory
    lock both requests insert it and one loses on the primary key (Muse P0)."""
    t0 = datetime.now(UTC)
    first, second = await asyncio.gather(
        client.post("/api/sensors", headers=INGEST, json={
            "serial": "FIRST_RACE_KIT", "ph": 6.5, "recorded_at": t0.isoformat(),
        }),
        client.post("/api/sensors", headers=INGEST, json={
            "serial": "FIRST_RACE_KIT", "ph": 6.6, "recorded_at": (t0 + timedelta(seconds=1)).isoformat(),
        }),
    )
    assert (first.status_code, second.status_code) == (201, 201), (first.text, second.text)
