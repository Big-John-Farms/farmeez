"""Sensor ingest, threshold alerts and device health.

A reading arrives as a flat JSON object from a device, over MQTT
(<root>/<serial>/sensors) or HTTP (POST /api/sensors). Every numeric field
becomes a point, so new sensor types need no code change."""

import logging
from datetime import UTC, datetime, timedelta

from sqlalchemy import select, update
from sqlalchemy.ext.asyncio import AsyncSession

from ..models import Alert, Device, Reading, Threshold, User
from . import events, push, texts

log = logging.getLogger("farmeez.sensors")

META_KEYS = {"serial", "kit_serial", "device", "firmware", "firmware_ver", "fw", "wifi_rssi", "ts", "time"}

# Known points: unit and Home Assistant device class. Unknown points still work.
POINTS: dict[str, dict] = {
    "ph": {"unit": "pH", "label": "pH"},
    "do_mg_l": {"unit": "mg/L", "label": "Dissolved oxygen"},
    "temp1_c": {"unit": "°C", "label": "Water temperature", "ha_class": "temperature"},
    "temp2_c": {"unit": "°C", "label": "Air temperature", "ha_class": "temperature"},
    "tds_ppm": {"unit": "ppm", "label": "TDS"},
    "ec_us_cm": {"unit": "µS/cm", "label": "EC"},
    "humidity_pct": {"unit": "%", "label": "Humidity", "ha_class": "humidity"},
    "soil_moisture": {"unit": "%", "label": "Soil moisture", "ha_class": "moisture"},
    # Power, pumps, aeration and feeders (monitoring only).
    "battery_soc_pct": {"unit": "%", "label": "Battery charge", "ha_class": "battery"},
    "battery_v": {"unit": "V", "label": "Battery voltage", "ha_class": "voltage"},
    "battery_w": {"unit": "W", "label": "Battery power", "ha_class": "power"},
    "battery_temp_c": {"unit": "°C", "label": "Battery temperature", "ha_class": "temperature"},
    "pv_w": {"unit": "W", "label": "Solar power now", "ha_class": "power"},
    "pv_kwh_today": {"unit": "kWh", "label": "Solar energy today", "ha_class": "energy", "ha_state": "total_increasing"},
    "load_w": {"unit": "W", "label": "Power in use", "ha_class": "power"},
    "load_kwh_today": {"unit": "kWh", "label": "Energy used today", "ha_class": "energy", "ha_state": "total_increasing"},
    "grid_w": {"unit": "W", "label": "Grid power", "ha_class": "power"},
    "grid_kwh_today": {"unit": "kWh", "label": "Grid energy today", "ha_class": "energy", "ha_state": "total_increasing"},
    "grid_on": {"label": "Grid supply", "kind": "state"},
    "pump1_on": {"label": "Pump 1", "kind": "state"},
    "pump2_on": {"label": "Pump 2", "kind": "state"},
    "pump1_w": {"unit": "W", "label": "Pump 1 power", "ha_class": "power"},
    "pump2_w": {"unit": "W", "label": "Pump 2 power", "ha_class": "power"},
    "aerator_on": {"label": "Aerator", "kind": "state"},
    "air_pressure_kpa": {"unit": "kPa", "label": "Air line pressure", "ha_class": "pressure"},
    "water_level_pct": {"unit": "%", "label": "Water level"},
    "flow_l_min": {"unit": "L/min", "label": "Water flow"},
    "feeder_on": {"label": "Feeder", "kind": "state"},
    "feeder_level_pct": {"unit": "%", "label": "Feed left in feeder"},
    "feed_today_kg": {"unit": "kg", "label": "Feed given today", "ha_state": "total_increasing"},
}


def is_state(point: str) -> bool:
    """True for on/off points such as pump1_on, stored as 1 or 0."""
    return POINTS.get(point, {}).get("kind") == "state"


# Set by the MQTT service when connected: async fn(topic, payload_dict, retain)
publisher = None


def _numeric_points(data: dict) -> dict[str, float]:
    out = {}
    for k, v in data.items():
        if k in META_KEYS:
            continue
        if isinstance(v, (bool, int, float)):  # true/false is stored as 1/0
            out[str(k)[:64]] = float(v)
    return out


async def ingest(session: AsyncSession, serial: str, data: dict) -> dict[str, float]:
    serial = serial.strip()[:64]
    if not serial:
        raise ValueError("missing device serial")
    points = _numeric_points(data)
    if not points:
        raise ValueError("no numeric readings")
    now = datetime.now(UTC)
    firmware = data.get("firmware") or data.get("firmware_ver") or data.get("fw")

    device = await session.get(Device, serial)
    new_points: list[str] = []
    if device is None:
        device = Device(serial=serial, points=[])
        session.add(device)
    known = set(device.points or [])
    new_points = [p for p in points if p not in known]
    if new_points:
        device.points = sorted(known | set(new_points))
    came_back = not device.online and device.last_seen is not None
    device.last_seen = now
    device.online = True
    if firmware:
        device.firmware = str(firmware)[:32]
    session.add_all(Reading(device_serial=serial, point=p, value=v, recorded_at=now) for p, v in points.items())
    if came_back:
        await _resolve(session, serial, "offline", now)

    fired = await _check_thresholds(session, serial, points, now)
    await session.commit()

    events.broadcast("reading", {"serial": serial, "recorded_at": now, "values": points})
    for alert in fired:
        events.broadcast("alert", {"id": alert.id, "serial": serial, "point": alert.point, "message": alert.message})
    if fired:
        await _push_alerts(session, fired)
    if publisher:
        try:
            if new_points:
                await _ha_discovery(serial, device.name, new_points)
            await publisher(f"state/{serial}", points, True)
        except Exception as exc:  # noqa: BLE001 - publishing is best effort
            log.warning("mqtt publish failed: %s", exc)
    return points


async def _resolve(session: AsyncSession, serial: str, point: str, now: datetime) -> None:
    await session.execute(
        update(Alert)
        .where(Alert.device_serial == serial, Alert.point == point, Alert.resolved_at.is_(None))
        .values(resolved_at=now)
    )


async def _check_thresholds(
    session: AsyncSession, serial: str, points: dict[str, float], now: datetime
) -> list[Alert]:
    rows = (
        await session.execute(
            select(Threshold).where(Threshold.device_serial == serial, Threshold.enabled.is_(True))
        )
    ).scalars()
    fired: list[Alert] = []
    for t in rows:
        if t.point not in points:
            continue
        value = points[t.point]
        low = t.min_value is not None and value < t.min_value
        high = t.max_value is not None and value > t.max_value
        open_alert = (
            await session.execute(
                select(Alert).where(
                    Alert.device_serial == serial, Alert.point == t.point, Alert.resolved_at.is_(None)
                )
            )
        ).scalar_one_or_none()
        if low or high:
            if open_alert is None:  # one alert per excursion, not one per reading
                label = POINTS.get(t.point, {}).get("label", t.point)
                if is_state(t.point):
                    message = f"{label} is {'on' if value else 'off'} ({serial})"
                else:
                    bound = f"below {t.min_value}" if low else f"above {t.max_value}"
                    message = f"{label} {value:g} is {bound} ({serial})"
                alert = Alert(
                    device_serial=serial,
                    point=t.point,
                    value=value,
                    min_value=t.min_value,
                    max_value=t.max_value,
                    severity=t.severity,
                    message=message,
                    triggered_at=now,
                )
                session.add(alert)
                fired.append(alert)
            else:
                open_alert.value = value
        elif open_alert is not None:
            open_alert.resolved_at = now
    if fired:
        await session.flush()
    return fired


async def _push_alerts(session: AsyncSession, alerts: list[Alert]) -> None:
    managers = (
        await session.execute(select(User.id).where(User.role.in_(("owner", "manager")), User.active.is_(True)))
    ).scalars().all()
    for a in alerts:
        body = texts.both(
            lambda lang, a=a: texts.alert_message(
                a.point, a.value, a.min_value, a.max_value, a.device_serial, lang, state=is_state(a.point)
            )
        )
        await push.notify_users(session, list(managers), texts.both(lambda lang: texts.t("alert_title", lang)), body, "/sensors")


async def mark_offline(session: AsyncSession, offline_minutes: int) -> int:
    """Flag devices that stopped reporting and raise one 'offline' alert each."""
    now = datetime.now(UTC)
    cutoff = now - timedelta(minutes=offline_minutes)
    stale = (
        await session.execute(select(Device).where(Device.online.is_(True), Device.last_seen < cutoff))
    ).scalars().all()
    fired = []
    for d in stale:
        d.online = False
        alert = Alert(
            device_serial=d.serial,
            point="offline",
            severity="warning",
            message=f"{d.name or d.serial} stopped reporting (last seen {d.last_seen:%Y-%m-%d %H:%M} UTC)",
            triggered_at=now,
        )
        session.add(alert)
        fired.append(alert)
    await session.commit()
    for a in fired:
        events.broadcast("alert", {"id": a.id, "serial": a.device_serial, "point": "offline", "message": a.message})
    if fired:
        await _push_alerts(session, fired)
    return len(fired)


async def _ha_discovery(serial: str, name: str | None, new_points: list[str]) -> None:
    """Home Assistant MQTT discovery, so HA picks up Farmeez sensors by itself."""
    from ..config import get_settings

    s = get_settings()
    if not s.ha_discovery or not publisher:
        return
    for p in new_points:
        meta = POINTS.get(p, {})
        cfg = {
            "name": meta.get("label", p),
            "unique_id": f"farmeez_{serial}_{p}",
            "state_topic": f"{s.mqtt_topic_root}/state/{serial}",
            "value_template": "{{ value_json['%s'] }}" % p,
            "unit_of_measurement": meta.get("unit"),
            "device_class": meta.get("ha_class"),
            "state_class": meta.get("ha_state", "measurement"),
            "device": {"identifiers": [f"farmeez_{serial}"], "name": name or serial, "manufacturer": "Farmeez"},
        }
        cfg = {k: v for k, v in cfg.items() if v is not None}
        await publisher(f"__ha__/sensor/farmeez_{serial}_{p}/config", cfg, True)
