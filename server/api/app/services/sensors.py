"""Sensor ingest, threshold alerts and device health.

A reading arrives as a flat JSON object from a device, over MQTT
(<root>/<serial>/sensors) or HTTP (POST /api/sensors). Every numeric field
becomes a point, so new sensor types need no code change."""

import logging
from datetime import UTC, datetime, timedelta

import uuid

from sqlalchemy import func, select, text, update
from sqlalchemy.ext.asyncio import AsyncSession

from ..extensions import hooks
from ..models import Alert, Asset, Device, Log, Photo, Reading, Threshold, User
from . import alarms, events, push, settings_store, texts

log = logging.getLogger("farmeez.sensors")

META_KEYS = {"serial", "kit_serial", "device", "firmware", "firmware_ver", "fw", "wifi_rssi", "ts", "time"}

# Known points: unit and Home Assistant device class. Unknown points still work.
POINTS: dict[str, dict] = {
    "ph": {"unit": "pH", "label": "pH"},
    "do_mg_l": {"unit": "mg/L", "label": "Dissolved oxygen"},
    "do_falling": {"unit": "mg/L", "label": "Oxygen is falling fast,"},  # an alarm, not a reading
    "temp1_c": {"unit": "°C", "label": "Pond temperature", "ha_class": "temperature"},
    "temp2_c": {"unit": "°C", "label": "Greenhouse air temperature", "ha_class": "temperature"},
    "tds_ppm": {"unit": "ppm", "label": "TDS"},
    "ec_us_cm": {"unit": "µS/cm", "label": "EC"},
    "humidity_pct": {"unit": "%", "label": "Greenhouse humidity", "ha_class": "humidity"},
    "soil_moisture": {"unit": "%", "label": "Soil moisture", "ha_class": "moisture"},
    "tank_level_pct": {"unit": "%", "label": "Water tank level"},
    "pump_on": {"unit": "", "label": "Pump"},
    "flow_lpm": {"unit": "L/min", "label": "Water flow"},
    "solar_battery_pct": {"unit": "%", "label": "Solar battery"},
    "solar_watts": {"unit": "W", "label": "Solar power"},
}

# Set by the MQTT service when connected: async fn(topic, payload_dict, retain)
publisher = None


def _numeric_points(data: dict) -> dict[str, float]:
    out = {}
    for k, v in data.items():
        if k in META_KEYS or isinstance(v, bool):
            continue
        if isinstance(v, (int, float)):
            out[str(k)[:64]] = float(v)
    return out


async def ingest(session: AsyncSession, serial: str, data: dict, recorded_at: datetime | None = None) -> dict[str, float]:
    serial = serial.strip()[:64]
    if not serial:
        raise ValueError("missing device serial")
    points = _numeric_points(data)
    if not points:
        raise ValueError("no numeric readings")
    now = recorded_at or datetime.now(UTC)
    firmware = data.get("firmware") or data.get("firmware_ver") or data.get("fw")

    # One writer per serial: a brand-new device has no row to lock, so two first
    # readings would both insert it and one would lose on the primary key (Muse P0).
    await session.execute(
        text("SELECT pg_advisory_xact_lock(hashtext(:key))"), {"key": f"sensor:{serial}"}
    )
    # Locked: two readings at the same moment must not raise the same alarm twice.
    device = await session.get(Device, serial, with_for_update=True)
    # F1/A1: only a reading newer than the last one may change alarms, last_seen or
    # online state. Late, repeated or out-of-order readings are dropped whole.
    if device is not None and device.last_seen is not None and now <= device.last_seen:
        await session.commit()
        return {}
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

    if "do_mg_l" in points:
        await _resolve(session, serial, "do_lost", now)
    fired = await _check_thresholds(session, serial, points, now)
    fired += await _check_falling(session, serial, points, now)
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


async def latest_with_previous(session: AsyncSession) -> list[tuple[Reading, datetime | None]]:
    """Latest reading per device point plus its previous timestamp, in one query.

    Replaces the per-row previous-reading lookups (N+1) used by the TV board and
    `/api/sensors/latest`; the interval is computed from the second-newest
    distinct timestamp for each (device, point)."""
    ranked = (
        select(
            Reading.id.label("reading_id"),
            Reading.device_serial.label("serial"),
            Reading.point.label("point"),
            Reading.recorded_at.label("at"),
            func.row_number()
            .over(
                partition_by=(Reading.device_serial, Reading.point),
                order_by=(Reading.recorded_at.desc(), Reading.id.desc()),
            )
            .label("rn"),
        )
        .subquery()
    )
    latest = select(ranked.c.reading_id, ranked.c.serial, ranked.c.point, ranked.c.at).where(
        ranked.c.rn == 1
    ).subquery()
    previous = (
        select(
            Reading.device_serial.label("serial"),
            Reading.point.label("point"),
            func.max(Reading.recorded_at).label("at"),
        )
        .join(
            latest,
            (Reading.device_serial == latest.c.serial)
            & (Reading.point == latest.c.point)
            & (Reading.recorded_at < latest.c.at),
        )
        .group_by(Reading.device_serial, Reading.point)
        .subquery()
    )
    rows = await session.execute(
        select(Reading, previous.c.at)
        .join(latest, Reading.id == latest.c.reading_id)
        .outerjoin(
            previous,
            (Reading.device_serial == previous.c.serial) & (Reading.point == previous.c.point),
        )
        .order_by(Reading.id)
    )
    return [(reading, previous_at) for reading, previous_at in rows]


async def _resolve(session: AsyncSession, serial: str, point: str, now: datetime) -> None:
    await session.execute(
        update(Alert)
        .where(Alert.device_serial == serial, Alert.point == point, Alert.resolved_at.is_(None))
        .values(resolved_at=now)
    )


async def latest_value(session: AsyncSession, serial: str, point: str) -> float | None:
    return (
        await session.execute(
            select(Reading.value)
            .where(Reading.device_serial == serial, Reading.point == point)
            .order_by(Reading.recorded_at.desc())
            .limit(1)
        )
    ).scalar_one_or_none()


async def close_alerts_limit_off(session: AsyncSession, serial: str, point: str, now: datetime) -> list[int]:
    """F1/A3: turning a limit off closes its open alerts and the message says why."""
    rows = (
        await session.execute(
            select(Alert).where(
                Alert.device_serial == serial, Alert.resolved_at.is_(None),
                Alert.point.in_([point, "do_falling", "do_lost"] if point == "do_mg_l" else [point]),
            )
        )
    ).scalars().all()
    closed: list[int] = []
    for alert in rows:
        alert.resolved_at = now
        if "limit turned off" not in alert.message:
            alert.message = f"{alert.message} (limit turned off)"
        closed.append(alert.id)
    return closed


async def _open_alert(session: AsyncSession, serial: str, point: str, now: datetime) -> Alert | None:
    """The one open alarm. A doubled one is closed here; it must never stop readings from being saved."""
    rows = (
        await session.execute(
            select(Alert)
            .where(Alert.device_serial == serial, Alert.point == point, Alert.resolved_at.is_(None))
            .order_by(Alert.id)
        )
    ).scalars().all()
    for extra in rows[1:]:
        extra.resolved_at = now
    return rows[0] if rows else None


async def _check_falling(session: AsyncSession, serial: str, points: dict[str, float], now: datetime) -> list[Alert]:
    """Oxygen dropping fast is an alarm before the low limit is reached."""
    value = points.get("do_mg_l")
    if value is None:
        return []
    open_alert = await _open_alert(session, serial, "do_falling", now)
    threshold = (
        await session.execute(select(Threshold).where(Threshold.device_serial == serial, Threshold.point == "do_mg_l"))
    ).scalar_one_or_none()
    limits = alarms.limits_for("do_mg_l", threshold)
    # Alarm turned off, or the "too low" alarm has taken over.
    over = limits is None or (limits[0] is not None and value < limits[0])
    before = None
    if not over:
        before = (
            await session.execute(
                select(func.avg(Reading.value)).where(
                    Reading.device_serial == serial, Reading.point == "do_mg_l",
                    Reading.recorded_at >= now - timedelta(minutes=60),
                    Reading.recorded_at <= now - timedelta(minutes=30),
                )
            )
        ).scalar_one_or_none()
    if open_alert is not None:
        steady = before is not None and before - value < alarms.FALL_MG_L / 2
        if over or value >= alarms.FALL_BELOW or steady:
            open_alert.resolved_at = now
        else:
            open_alert.value = value
        return []
    if over or before is None or value >= alarms.FALL_BELOW or before - value < alarms.FALL_MG_L:
        return []
    before = round(float(before), 2)
    alert = Alert(
        device_serial=serial, point="do_falling", value=value, min_value=before, severity="critical",
        message=f"Dissolved oxygen is falling fast: {before:g} to {value:g} mg/L ({serial})", triggered_at=now,
    )
    session.add(alert)
    await session.flush()
    return [alert]


async def _check_thresholds(
    session: AsyncSession, serial: str, points: dict[str, float], now: datetime
) -> list[Alert]:
    rows = (
        await session.execute(
            select(Threshold).where(Threshold.device_serial == serial)
        )
    ).scalars()
    by_point = {t.point: t for t in rows}
    fired: list[Alert] = []
    for point, value in points.items():
        limits = alarms.limits_for(point, by_point.get(point))
        if limits is None:
            continue
        min_value, max_value, severity = limits
        low = min_value is not None and value < min_value
        high = max_value is not None and value > max_value
        open_alert = await _open_alert(session, serial, point, now)
        if low or high:
            if open_alert is None:  # one alert per excursion, not one per reading
                label = POINTS.get(point, {}).get("label", point)
                bound = f"below {min_value}" if low else f"above {max_value}"
                alert = Alert(
                    device_serial=serial,
                    point=point,
                    value=value,
                    min_value=min_value,
                    max_value=max_value,
                    severity=severity,
                    message=f"{label} {value:g} is {bound} ({serial})",
                    triggered_at=now,
                )
                session.add(alert)
                fired.append(alert)
            else:
                open_alert.value = value
                open_alert.severity = severity
                # A limit changed in the meantime counts from now on.
                open_alert.min_value, open_alert.max_value = min_value, max_value
        elif open_alert is not None:
            open_alert.resolved_at = now
    if fired:
        await session.flush()
    return fired


async def _push_alerts(session: AsyncSession, alerts: list[Alert]) -> None:
    roles = tuple(hooks.manage_roles())
    managers = (
        await session.execute(select(User.id).where(User.role.in_(roles), User.active.is_(True)))
    ).scalars().all()
    for a in alerts:
        body = texts.both(
            lambda lang, a=a: texts.alert_message(a.point, a.value, a.min_value, a.max_value, a.device_serial, lang)
        )
        await push.notify_users(session, list(managers), texts.both(lambda lang: texts.t("alert_title", lang)), body, "/sensors")


async def _lost_oxygen_probes(session: AsyncSession, cutoff: datetime, now: datetime) -> list[Alert]:
    """The box still sends, but its oxygen probe went silent: nobody is watching the pond."""
    last = (
        select(Reading.device_serial, func.max(Reading.recorded_at).label("at"))
        .where(Reading.point == "do_mg_l")
        .group_by(Reading.device_serial)
        .subquery()
    )
    rows = (
        await session.execute(
            select(Device, last.c.at)
            .join(last, last.c.device_serial == Device.serial)
            .where(Device.online.is_(True), Device.last_seen >= cutoff, last.c.at < cutoff)
        )
    ).all()
    fired = []
    for d, at in rows:
        threshold = (
            await session.execute(
                select(Threshold).where(Threshold.device_serial == d.serial, Threshold.point == "do_mg_l"))
        ).scalar_one_or_none()
        if alarms.limits_for("do_mg_l", threshold) is None:
            continue
        # One alarm for each time it goes silent; also not again after "no longer in use".
        told = (
            await session.execute(
                select(func.count()).select_from(Alert).where(
                    Alert.device_serial == d.serial, Alert.point == "do_lost", Alert.triggered_at > at)
            )
        ).scalar_one()
        if told:
            continue
        alert = Alert(
            device_serial=d.serial, point="do_lost", severity="critical", triggered_at=now,
            message=f"{d.name or d.serial}: the oxygen sensor stopped reporting (last reading {at:%Y-%m-%d %H:%M} UTC)",
        )
        session.add(alert)
        fired.append(alert)
    return fired


async def mark_offline(session: AsyncSession, offline_minutes: int) -> int:
    """Flag devices that stopped reporting and raise one 'offline' alert each."""
    now = datetime.now(UTC)
    cutoff = now - timedelta(minutes=offline_minutes)
    # Alarms from before "no signal" became critical.
    await session.execute(
        update(Alert)
        .where(Alert.point == "offline", Alert.resolved_at.is_(None), Alert.severity != "critical")
        .values(severity="critical")
    )
    stale = (
        await session.execute(
            select(Device).where(Device.online.is_(True), Device.last_seen < cutoff).with_for_update()
        )
    ).scalars().all()
    fired = []
    for d in stale:
        d.online = False
        await _resolve(session, d.serial, "do_lost", now)  # the whole box is silent now: one alarm
        alert = Alert(
            device_serial=d.serial,
            point="offline",
            severity=alarms.severity_for("offline", "warning"),
            message=f"{d.name or d.serial} stopped reporting (last seen {d.last_seen:%Y-%m-%d %H:%M} UTC)",
            triggered_at=now,
        )
        session.add(alert)
        fired.append(alert)
    fired += await _lost_oxygen_probes(session, cutoff, now)
    await session.commit()
    for a in fired:
        events.broadcast("alert", {"id": a.id, "serial": a.device_serial, "point": a.point, "message": a.message})
    if fired:
        await _push_alerts(session, fired)
    return len(fired)


def ha_point_config(serial: str, name: str | None, point: str, topic_root: str) -> dict:
    meta = POINTS.get(point, {})
    cfg = {
        "name": meta.get("label", point),
        "unique_id": f"farmeez_{serial}_{point}",
        "state_topic": f"{topic_root}/state/{serial}",
        "value_template": "{{ value_json['%s'] }}" % point,
        "unit_of_measurement": meta.get("unit"),
        "device_class": meta.get("ha_class"),
        "state_class": "measurement",
        "device": {"identifiers": [f"farmeez_{serial}"], "name": name or serial, "manufacturer": "Farmeez Hub"},
    }
    return {k: v for k, v in cfg.items() if v is not None}


def ha_diagnostic_configs(topic_root: str) -> list[tuple[str, dict]]:
    """Discovery payloads for the Hub diagnostic entities (open alerts, backup age)."""
    device = {"identifiers": ["farmeez_hub"], "name": "Farmeez Hub", "manufacturer": "Farmeez Hub"}
    state_topic = f"{topic_root}/state/hub"
    return [
        (
            "sensor/farmeez_hub_open_alert_count/config",
            {
                "name": "Open alerts",
                "unique_id": "farmeez_hub_open_alert_count",
                "state_topic": state_topic,
                "value_template": "{{ value_json['open_alert_count'] }}",
                "state_class": "measurement",
                "entity_category": "diagnostic",
                "device": device,
            },
        ),
        (
            "sensor/farmeez_hub_backup_age_hours/config",
            {
                "name": "Last backup age",
                "unique_id": "farmeez_hub_backup_age_hours",
                "state_topic": state_topic,
                "value_template": "{{ value_json['backup_age_hours'] }}",
                "unit_of_measurement": "h",
                "device_class": "duration",
                "state_class": "measurement",
                "entity_category": "diagnostic",
                "device": device,
            },
        ),
    ]


async def publish_diagnostics(session: AsyncSession, now: datetime | None = None) -> bool:
    """Publish retained HA discovery + state for the Hub diagnostic entities.

    Called once a minute by the scheduler, so counts and backup age stay fresh
    without coupling them to a single code path. Returns False when MQTT
    discovery is unavailable (no publisher / disabled)."""
    from ..config import get_settings

    s = get_settings()
    if not s.ha_discovery or not publisher:
        return False
    now = now or datetime.now(UTC)
    count = (
        await session.execute(select(func.count()).select_from(Alert).where(Alert.resolved_at.is_(None)))
    ).scalar_one()
    age_hours: float | None = None
    last_good = await settings_store.get(session, "_last_good_backup")
    if isinstance(last_good, dict) and last_good.get("at"):
        try:
            at = datetime.fromisoformat(str(last_good["at"]))
        except ValueError:
            at = None
        if at is not None:
            if at.tzinfo is None:
                at = at.replace(tzinfo=UTC)
            age_hours = round(max((now - at).total_seconds(), 0) / 3600, 2)
    for suffix, cfg in ha_diagnostic_configs(s.mqtt_topic_root):
        await publisher(f"__ha__/{suffix}", cfg, True)
    await publisher("state/hub", {"open_alert_count": int(count), "backup_age_hours": age_hours}, True)
    return True


async def _ha_discovery(serial: str, name: str | None, new_points: list[str]) -> None:
    """Home Assistant MQTT discovery, so HA picks up Farmeez Hub sensors by itself."""
    from ..config import get_settings

    s = get_settings()
    if not s.ha_discovery or not publisher:
        return
    for p in new_points:
        cfg = ha_point_config(serial, name, p, s.mqtt_topic_root)
        await publisher(f"__ha__/sensor/farmeez_{serial}_{p}/config", cfg, True)


# ── Handling an alert like a task ──────────────────────────────────────────

OBSERVATION_ACTIONS = {"checked", "not_in_use", "false_alarm", "ordered", "other"}


def _still_bad(alert: Alert, latest: float | None, device: Device | None) -> bool:
    """Is the cause of this alert still there right now?"""
    if alert.point == "offline":
        return device is None or not device.online
    if alert.point in ("low_stock", "stock_expiry") or alert.device_serial.startswith("stock:"):
        return True  # the stock service resolves it when the item is restocked or the date clears
    if latest is None:
        return True
    low = alert.min_value is not None and latest < alert.min_value
    high = alert.max_value is not None and latest > alert.max_value
    return low or high


async def handle_alert(session: AsyncSession, alert_id: int, user: User, body) -> tuple[Alert, Log | None, bool]:
    """Finish an alert like a task: one done work record, who and when on the alert.

    The alert only closes when the cause is gone. If the reading is still outside
    its limit the alert stays open as "handled, waiting" and comes back to
    "needs you now" after 60 minutes (10 for a critical one). Safe to send twice: the same request id, or a
    second tap while the first is still fresh, returns the first record.
    Returns (alert, log, created)."""
    alert = (await session.execute(select(Alert).where(Alert.id == alert_id).with_for_update())).scalar_one_or_none()
    if alert is None:
        return None, None, False  # type: ignore[return-value]
    now = datetime.now(UTC)
    if body.action == "not_in_use" and not (alert.point in alarms.NO_SIGNAL and hooks.can_manage(user.role)):
        raise ValueError("only a manager can take a silent sensor out of use")
    if body.request_id is not None:
        again = await session.get(Log, body.request_id)
        if again is not None:
            if isinstance(again.details, dict) and str(again.details.get("alert_id")) == str(alert.id):
                return alert, again, False
            raise ValueError("request_id already belongs to another record")
    if alert.handled_at is not None and alert.handled_log_id is not None:
        # Taking a sensor out of use must go through, also just after somebody checked it.
        fresh = body.action != "not_in_use" and now - alert.handled_at < timedelta(minutes=alarms.recheck_minutes(alert.severity))
        # What another person saw or did is never thrown away: it gets its own record.
        another = alert.handled_by != user.id and bool((body.notes or "").strip() or body.photo_ids)
        if (alert.resolved_at is not None or fresh) and not another:
            existing = await session.get(Log, alert.handled_log_id)
            if existing is not None:
                return alert, existing, False

    lang = user.lang if user.lang in texts.LANGS else "en"
    device = await session.get(Device, alert.device_serial)
    asset: Asset | None = None
    if alert.device_serial.startswith("stock:"):
        try:
            asset = await session.get(Asset, uuid.UUID(alert.device_serial[6:]))
        except ValueError:
            asset = None
    unit = ""
    if asset is not None:
        what = (asset.name_th if lang == "th" and asset.name_th else asset.name) + " · " + {"en": "low stock", "th": "สต็อกต่ำ"}[lang]
        unit = ""
        bound = f"{texts.t('below', lang)} {alert.min_value:g}" if alert.min_value is not None else ""
    elif alert.point == "offline":
        what = ((device.name if device else None) or alert.device_serial) + " · " + {"en": "no signal", "th": "ไม่มีสัญญาณ"}[lang]
        bound = ""
    else:
        name = (device.name if device and device.name else None)
        label = texts.point_name(alert.point, lang)
        what = f"{name} · {label}" if name else label
        unit = POINTS.get(alert.point, {}).get("unit") or ""
        low = alert.min_value is not None and alert.value is not None and alert.value < alert.min_value
        if low:
            bound = f"{texts.t('below', lang)} {alert.min_value:g}"
        elif alert.max_value is not None:
            bound = f"{texts.t('above', lang)} {alert.max_value:g}"
        else:
            bound = ""
    value = None if alert.point == "offline" else alert.value
    title = texts.alert_title(body.action, what=what, value=value, unit=unit, bound=bound, lang=lang)

    photos: list[Photo] = []
    if body.photo_ids:
        photos = list((await session.execute(select(Photo).where(Photo.id.in_(body.photo_ids)))).scalars())
        if len(photos) != len(set(body.photo_ids)):
            raise ValueError("unknown photo id")
    entry = Log(
        id=body.request_id or uuid.uuid4(),
        type="observation" if body.action in OBSERVATION_ACTIONS else "maintenance",
        status="done",
        title=title,
        notes=(body.notes or "").strip() or None,
        quantities=[],
        timestamp=now,
        area_id=(device.area_id if device else None) or (asset.area_id if asset else None),
        details={
            "alert_id": alert.id,
            "action": body.action,
            "device_serial": alert.device_serial,
            "point": alert.point,
            "value": alert.value,
            "severity": alert.severity,
        },
        created_by=user.id,
        completed_by=user.id,
        completed_at=now,
    )
    if asset is not None:
        entry.assets = [asset]
        entry.primary_asset_id = asset.id
    entry.photos = photos
    session.add(entry)
    await session.flush()
    await session.execute(update(Log).where(Log.id == entry.id).values(updated_at=func.now()))

    alert.handled_at = now
    alert.handled_by = user.id
    alert.handled_log_id = entry.id
    alarms.answer(alert, user.id, now)
    if alert.resolved_at is None:
        latest = None
        if alert.point not in ("offline", "low_stock", "stock_expiry") and not alert.device_serial.startswith("stock:"):
            latest = (
                await session.execute(
                    select(Reading.value)
                    .where(Reading.device_serial == alert.device_serial, Reading.point == alert.point)
                    .order_by(Reading.recorded_at.desc())
                    .limit(1)
                )
            ).scalar_one_or_none()
        if body.action == "not_in_use" or not _still_bad(alert, latest, device):
            alert.resolved_at = now
    for hook in hooks.log_created:
        await hook(session, entry, user)
    await session.commit()
    await session.refresh(entry)
    return alert, entry, True
