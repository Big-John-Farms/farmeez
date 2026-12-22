"""WP-H7: HA discovery payloads/diagnostics and Frigate events (fake MQTT)."""

import json
from datetime import UTC, datetime, timedelta
from types import SimpleNamespace

from sqlalchemy import select

from app.db import SessionLocal
from app.models import Alert, Log
from app.services import frigate, mqtt, sensors, settings_store


def test_ha_point_discovery_snapshot():
    assert sensors.ha_point_config("KIT1", "Pond kit", "temp1_c", "farm") == {
        "name": "Pond temperature",
        "unique_id": "farmeez_KIT1_temp1_c",
        "state_topic": "farm/state/KIT1",
        "value_template": "{{ value_json['temp1_c'] }}",
        "unit_of_measurement": "°C",
        "device_class": "temperature",
        "state_class": "measurement",
        "device": {
            "identifiers": ["farmeez_KIT1"],
            "name": "Pond kit",
            "manufacturer": "Farmeez Hub",
        },
    }
    # Unknown points still publish, without unit/class keys.
    cfg = sensors.ha_point_config("KIT1", None, "mystery", "farm")
    assert cfg["name"] == "mystery" and "unit_of_measurement" not in cfg and "device_class" not in cfg


def test_ha_diagnostic_configs_snapshot():
    configs = sensors.ha_diagnostic_configs("farm")
    assert configs == [
        (
            "sensor/farmeez_hub_open_alert_count/config",
            {
                "name": "Open alerts",
                "unique_id": "farmeez_hub_open_alert_count",
                "state_topic": "farm/state/hub",
                "value_template": "{{ value_json['open_alert_count'] }}",
                "state_class": "measurement",
                "entity_category": "diagnostic",
                "device": {
                    "identifiers": ["farmeez_hub"],
                    "name": "Farmeez Hub",
                    "manufacturer": "Farmeez Hub",
                },
            },
        ),
        (
            "sensor/farmeez_hub_backup_age_hours/config",
            {
                "name": "Last backup age",
                "unique_id": "farmeez_hub_backup_age_hours",
                "state_topic": "farm/state/hub",
                "value_template": "{{ value_json['backup_age_hours'] }}",
                "unit_of_measurement": "h",
                "device_class": "duration",
                "state_class": "measurement",
                "entity_category": "diagnostic",
                "device": {
                    "identifiers": ["farmeez_hub"],
                    "name": "Farmeez Hub",
                    "manufacturer": "Farmeez Hub",
                },
            },
        ),
    ]


async def test_publish_diagnostics_counts_open_alerts_and_backup_age():
    now = datetime.now(UTC)
    published = []

    async def fake_publisher(topic, payload, retain=False):
        published.append((topic, payload, retain))

    old = sensors.publisher
    sensors.publisher = fake_publisher
    try:
        async with SessionLocal() as session:
            session.add_all(
                [
                    Alert(device_serial="DIAG1", point="ph", severity="warning", message="open one", triggered_at=now),
                    Alert(device_serial="DIAG1", point="do_mg_l", severity="warning", message="open two", triggered_at=now),
                    Alert(
                        device_serial="DIAG1",
                        point="temp1_c",
                        severity="warning",
                        message="resolved",
                        triggered_at=now,
                        resolved_at=now,
                    ),
                ]
            )
            await settings_store.put(
                session, "_last_good_backup", {"at": (now - timedelta(hours=5)).isoformat(), "ok": True}
            )
            await session.commit()
            assert await sensors.publish_diagnostics(session, now) is True
    finally:
        sensors.publisher = old

    topics = [t for t, _, _ in published]
    assert "homeassistant_open" not in topics  # publisher receives logical topics
    assert "__ha__/sensor/farmeez_hub_open_alert_count/config" in topics
    assert "__ha__/sensor/farmeez_hub_backup_age_hours/config" in topics
    state_topic, state, retain = published[-1]
    assert state_topic == "state/hub" and retain is True
    # At least the two alerts added here are open (other tests may add more).
    assert state["open_alert_count"] >= 2
    assert state["backup_age_hours"] == 5.0


def _frigate_payload(label="person", event_id="evt-1", camera="front_door", msg_type="new"):
    payload = {
        "type": msg_type,
        "before": {"id": event_id, "label": label, "camera": camera},
        "after": {
            "id": event_id,
            "label": label,
            "camera": camera,
            "start_time": 1765900000.0,
            "score": 0.91,
        },
    }
    return payload


def test_frigate_parse_event():
    ev = frigate.parse_event(_frigate_payload())
    assert ev is not None and ev.label == "person" and ev.kind == "person"
    assert ev.event_id == "evt-1" and ev.camera == "front_door" and ev.score == 0.91
    assert ev.when == datetime.fromtimestamp(1765900000.0, UTC)
    assert frigate.parse_event(_frigate_payload(label="dog")).kind == "animal"
    assert frigate.parse_event(_frigate_payload(label="car")) is None
    assert frigate.parse_event(_frigate_payload(msg_type="update")) is None
    assert frigate.parse_event(_frigate_payload(msg_type="end")) is None
    assert frigate.parse_event("not a dict") is None
    # Simple payload without type/after.
    simple = frigate.parse_event({"label": "cat", "camera": "barn"})
    assert simple is not None and simple.kind == "animal" and simple.event_id is None


async def test_frigate_event_creates_observation_log_once(client, owner):
    async with SessionLocal() as session:
        assert await frigate.handle_event(session, _frigate_payload(event_id="evt-dup-1")) is not None
        # Same event id again: no duplicate log.
        assert await frigate.handle_event(session, _frigate_payload(event_id="evt-dup-1")) is None
        assert await frigate.handle_event(session, _frigate_payload(label="car", event_id="evt-car-1")) is None
        logs = (
            await session.execute(
                select(Log).where(Log.details["frigate_event_id"].astext == "evt-dup-1")
            )
        ).scalars().all()
    assert len(logs) == 1
    entry = logs[0]
    assert entry.type == "observation" and entry.status == "done"
    assert entry.title == "Person seen on front door"
    assert entry.details["frigate_camera"] == "front_door" and entry.details["frigate_score"] == 0.91
    listed = (await client.get("/api/logs?type=observation", headers=owner)).json()
    assert any(log["id"] == str(entry.id) for log in listed)


async def test_frigate_snapshot_fetcher_links_photo():
    from PIL import Image
    from io import BytesIO

    buf = BytesIO()
    Image.new("RGB", (8, 8), (10, 20, 30)).save(buf, "JPEG")
    jpeg = buf.getvalue()

    async def fake_fetcher(event):
        assert event.event_id == "evt-snap-1"
        return jpeg

    async with SessionLocal() as session:
        entry = await frigate.handle_event(
            session, _frigate_payload(event_id="evt-snap-1"), snapshot_fetcher=fake_fetcher
        )
        assert entry is not None
        assert entry.photo_ids if hasattr(entry, "photo_ids") else True
        assert len(entry.photos) == 1 and entry.photos[0].width == 8


async def test_mqtt_dispatch_frigate_and_settings_gate():
    payload = _frigate_payload(label="dog", event_id="evt-mqtt-1", camera="yard")
    message = SimpleNamespace(topic="frigate/events", payload=json.dumps(payload).encode())
    async with SessionLocal() as session:
        await settings_store.put(session, "frigate_enabled", False)
        await session.commit()
    await mqtt._handle(message, "farm")
    async with SessionLocal() as session:
        found = (
            await session.execute(select(Log).where(Log.details["frigate_event_id"].astext == "evt-mqtt-1"))
        ).scalar_one_or_none()
        assert found is None  # disabled: subscribed but not stored

        await settings_store.put(session, "frigate_enabled", True)
        await session.commit()
    await mqtt._handle(message, "farm")
    async with SessionLocal() as session:
        found = (
            await session.execute(select(Log).where(Log.details["frigate_event_id"].astext == "evt-mqtt-1"))
        ).scalar_one_or_none()
        assert found is not None and found.details["frigate_kind"] == "animal"
        await settings_store.put(session, "frigate_enabled", False)
        await session.commit()
    # Wrong topic is ignored entirely.
    other = SimpleNamespace(topic="frigate/other", payload=json.dumps(payload).encode())
    await mqtt._handle(other, "farm", "frigate")


async def test_frigate_settings_validation(client, owner):
    r = await client.put(
        "/api/settings", headers=owner, json={"frigate_topic_prefix": "bad+prefix"}
    )
    assert r.status_code == 422
    r = await client.put("/api/settings", headers=owner, json={"frigate_url": "ftp://x"})
    assert r.status_code == 422
    r = await client.put(
        "/api/settings",
        headers=owner,
        json={"frigate_enabled": True, "frigate_topic_prefix": "/cam/", "frigate_url": "http://frigate:5000/"},
    )
    assert r.status_code == 200, r.text
    values = r.json()
    assert values["frigate_topic_prefix"] == "cam" and values["frigate_url"] == "http://frigate:5000"
    # Restore defaults so later tests are unaffected.
    r = await client.put(
        "/api/settings",
        headers=owner,
        json={"frigate_enabled": False, "frigate_topic_prefix": "frigate", "frigate_url": ""},
    )
    assert r.status_code == 200
