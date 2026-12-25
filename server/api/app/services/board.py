"""TV board data: one read-only payload for the wall screen.

The board shows what a farmer needs from across the room: what needs
attention, today's work with people and done times, power and water, the
animals and crops, and the next harvest. It never shows money, pay, phone
numbers or private notes, and it skips a screen when there is no data for it.

Everything here is core and free. The payload is plain structured data; the
web board in ``web/src/pages/Board.tsx`` picks the language, symbols and
layout, so one request can serve a Thai or English screen.
"""

from __future__ import annotations

import uuid
from datetime import UTC, date, datetime, time, timedelta
from typing import Any
from zoneinfo import ZoneInfo

from sqlalchemy import func, select
from sqlalchemy.ext.asyncio import AsyncSession

from ..config import get_settings
from ..models import Alert, Area, Asset, Device, Log, Reading, Threshold, User
from . import alarms, sensors, settings_store, texts

BOARD_SCREENS = ("farm", "power", "animals", "cameras", "map", "work", "crops")
POWER_POINTS = ("solar_battery_pct", "solar_watts", "pump_on", "flow_lpm", "tank_level_pct")
MAX_CARDS = 24
MAX_JOBS = 40
MAX_NEEDS = 40
TREATMENT_DAYS = 14


def _iso(value: datetime | date | None) -> str | None:
    if value is None:
        return None
    if isinstance(value, datetime):
        return value.astimezone(UTC).isoformat()
    return value.isoformat()


def _area(a: Area | None, lang: str) -> str:
    if a is None:
        return ""
    if lang == "th" and a.name_th:
        return a.name_th
    return a.name or ""


def _asset_name(a: Asset | None, lang: str) -> str:
    if a is None:
        return ""
    if lang == "th" and a.name_th:
        return a.name_th
    return a.name or ""


def _details(a: Asset) -> dict:
    """The type block of an item's details ({"animal": {...}} or flat)."""
    raw = a.details if isinstance(a.details, dict) else {}
    for key in ("animal", "plant", "water", "equipment", "inventory", "field"):
        block = raw.get(key)
        if isinstance(block, dict):
            merged = {k: v for k, v in raw.items() if not isinstance(v, dict)}
            merged.update(block)
            return merged
    return raw


_AREA_SQM_PER_UNIT = {
    "rai": 1600.0, "ไร่": 1600.0,
    "ngan": 400.0, "งาน": 400.0,
    "sqwa": 4.0, "tarang wa": 4.0, "sq wah": 4.0, "ตร.ว.": 4.0,
    "ha": 10000.0, "hectare": 10000.0, "เฮกเตอร์": 10000.0,
}


def _field_block(a: Asset) -> dict:
    """The field block of an item's details, or {} when it is missing or malformed."""
    details = a.details if isinstance(a.details, dict) else {}
    block = details.get("field")
    return block if isinstance(block, dict) else {}


def _field_polygon(a: Asset) -> dict | None:
    polygon = _field_block(a).get("polygon")
    return polygon if isinstance(polygon, dict) else None


def _field_area_sqm(a: Asset) -> float | None:
    """Field area in square metres from the stored value and unit; None when unknown."""
    block = _field_block(a)
    value = block.get("area_value")
    unit = block.get("area_unit")
    if value is None or unit is None:
        return None
    try:
        number = float(value)
    except (TypeError, ValueError):
        return None
    return number * _AREA_SQM_PER_UNIT.get(str(unit).strip().lower(), 1.0)


def _parse_day(value: Any) -> date | None:
    if not value:
        return None
    try:
        return date.fromisoformat(str(value)[:10])
    except ValueError:
        return None


def _sensor_stale(row: dict, device: Device | None, now: datetime) -> bool:
    if device is not None and device.online is False:
        return True
    at = row.get("recorded_at")
    if not at:
        return True
    age = max(0.0, (now - at).total_seconds())
    expected = row.get("interval_s") or 300
    return age > max(10.0, float(expected) * 2)


async def build_board(session: AsyncSession, lang: str = "en") -> dict:
    lang = "th" if lang == "th" else "en"
    cfg = await settings_store.get_all(session)
    tz = ZoneInfo(get_settings().timezone)
    now = datetime.now(tz)
    today = now.date()
    day_start = datetime.combine(today, time.min, tzinfo=tz).astimezone(UTC)
    day_end = datetime.combine(today + timedelta(days=1), time.min, tzinfo=tz).astimezone(UTC)

    users = {u.id: u for u in (await session.execute(select(User))).scalars().all()}
    areas = {a.id: a for a in (await session.execute(select(Area))).scalars().all()}
    assets = list((await session.execute(
        select(Asset).where(Asset.deleted_at.is_(None), Asset.status == "active")
    )).scalars().all())
    asset_by = {a.id: a for a in assets}

    hide_names = bool(cfg.get("board_hide_names"))

    def person(user_id: uuid.UUID | None) -> dict | None:
        if user_id is None:
            return None
        u = users.get(user_id)
        if u is None:
            return {"id": str(user_id), "name": ""}
        return {
            "id": str(u.id),
            "name": "" if hide_names else u.display_name,
            "nickname": None if hide_names else getattr(u, "nickname", None),
        }

    # ── Today's jobs: late / due today, plus what was finished today ─────
    pending = list((await session.execute(
        select(Log)
        .where(Log.status == "pending", Log.deleted_at.is_(None), Log.due_date.is_not(None), Log.due_date <= today)
        .order_by(Log.due_date, Log.due_time.asc().nulls_last(), Log.title)
        .limit(60)
    )).scalars().all())
    # jobs are tasks (they carry a due date), not every record logged today.
    done_today = list((await session.execute(
        select(Log)
        .where(
            Log.status == "done",
            Log.deleted_at.is_(None),
            Log.due_date.is_not(None),
            func.coalesce(Log.completed_at, Log.timestamp) >= day_start,
            func.coalesce(Log.completed_at, Log.timestamp) < day_end,
        )
        .order_by(func.coalesce(Log.completed_at, Log.timestamp).desc())
        .limit(60)
    )).scalars().all())

    def job_row(log: Log, done: bool) -> dict:
        area = areas.get(log.area_id) if log.area_id else None
        when = log.completed_at or log.timestamp
        return {
            "id": str(log.id),
            "title": log.title,
            "type": log.type,
            "subtype": log.subtype,
            "person": person(log.completed_by if done else log.assignee_id),
            "area": _area(area, lang),
            "due_date": _iso(log.due_date),
            "due_time": log.due_time.strftime("%H:%M") if log.due_time else None,
            "done": done,
            "done_at": _iso(when) if done else None,
            "late": (not done) and bool(log.due_date and log.due_date < today),
        }

    jobs_pending = [job_row(x, False) for x in pending]
    jobs_done = [job_row(x, True) for x in done_today]

    # ── Sensors: latest value per device point ──────────────────────────
    reading_rows = await sensors.latest_with_previous(session)
    devices = {d.serial: d for d in (await session.execute(select(Device))).scalars().all()}
    thresholds = {(t.device_serial, t.point): t for t in (await session.execute(select(Threshold))).scalars().all()}
    sensor_rows: list[dict] = []
    for r, prev in reading_rows:
        device = devices.get(r.device_serial)
        limits = alarms.limits_for(r.point, thresholds.get((r.device_serial, r.point)))
        meta = sensors.POINTS.get(r.point, {})
        row = {
            "serial": r.device_serial,
            "point": r.point,
            "value": r.value,
            "recorded_at": r.recorded_at,
            "unit": meta.get("unit") or "",
            "label": meta.get("label") or r.point,
            "device": (device.name if device and device.name else r.device_serial),
            "place": _area(areas.get(device.area_id), lang) if device and device.area_id else "",
            "online": bool(device.online) if device else True,
            "min": limits[0] if limits else None,
            "max": limits[1] if limits else None,
            "severity": limits[2] if limits else None,
            "limits_on": limits is not None,
        }
        # interval first, then stale, then status — worked out once, in order.
        # (Before: stale used a 300 s default before the interval was known, and the
        # status was never recomputed after the interval arrived.)
        row["interval_s"] = (r.recorded_at - prev).total_seconds() if prev is not None else None
        row["stale"] = _sensor_stale(row, device, now)
        if row["stale"]:
            row["status"] = "nosignal"
        elif limits and (
            (limits[0] is not None and r.value < limits[0]) or (limits[1] is not None and r.value > limits[1])
        ):
            row["status"] = "bad" if limits[2] == "critical" else "watch"
        else:
            row["status"] = "good"
        sensor_rows.append(row)

    power_rows = [r for r in sensor_rows if r["point"] in POWER_POINTS]

    # ── Needs attention, most urgent first ──────────────────────────────
    needs: list[dict] = []
    open_alerts = list((await session.execute(
        select(Alert).where(Alert.resolved_at.is_(None)).order_by(Alert.triggered_at)
    )).scalars().all())
    stock_alert_names: set[str] = set()
    for a in open_alerts:
        device = devices.get(a.device_serial)
        waiting = alarms.is_waiting(a)
        if a.point == "low_stock" and a.device_serial.startswith("stock:"):
            # A low-stock alert is shown below as the item itself (same as Overview);
            # do not put the same item on the wall twice.
            continue
        device_name = device.name if device and device.name else a.device_serial
        place = _area(areas.get(device.area_id), lang) if device and device.area_id else ""
        if a.point in ("low_stock", "stock_expiry") and a.device_serial.startswith("stock:"):
            try:
                item = asset_by.get(uuid.UUID(a.device_serial.split(":", 1)[1]))
            except (ValueError, IndexError):
                item = None
            if item is not None:
                device_name = _asset_name(item, lang)
                stock_alert_names.add(device_name)
                place = _area(areas.get(item.area_id), lang) if item.area_id else ""
        needs.append({
            "key": f"alert:{a.id}",
            "kind": "alert",
            "severity": a.severity,
            "state": "handled_waiting" if waiting else "open",
            "rings": alarms.rings(a),
            "alert_id": a.id,
            "serial": a.device_serial,
            "point": a.point,
            "value": a.value,
            "min": a.min_value,
            "max": a.max_value,
            "unit": sensors.POINTS.get(a.point, {}).get("unit", ""),
            "device": device_name,
            "place": place,
            "since": _iso(a.triggered_at),
            "handled_at": _iso(a.handled_at),
            "acknowledged_at": _iso(a.acknowledged_at),
            "first_step": texts.first_step(a.point, lang),
        })
    for j in jobs_pending:
        if j["late"]:
            needs.append({
                "key": f"task:{j['id']}", "kind": "task", "severity": "warning", "state": "open",
                "title": j["title"], "person": j["person"], "due_date": j["due_date"], "since": j["due_date"],
            })
    low_stock: list[dict] = []
    for a in assets:
        if a.type != "inventory":
            continue
        d = _details(a)
        try:
            qty = float(d.get("quantity")) if d.get("quantity") is not None else None
            minimum = float(d.get("minimum_stock")) if d.get("minimum_stock") is not None else None
        except (TypeError, ValueError):
            continue
        if qty is not None and minimum is not None and qty < minimum:
            low_stock.append({"name": _asset_name(a, lang), "quantity": qty, "unit": d.get("unit") or "", "minimum": minimum})
    # The emptiest first; a zero limit is only passed by a count below zero.
    low_stock.sort(key=lambda item: item["quantity"] / item["minimum"] if item["minimum"] > 0 else -1)
    for item in low_stock[:3]:
        # Always show the item itself: a low-stock alert row is not guaranteed
        # to be on the board (it was skipped silently before).
        needs.append({"key": f"stock:{item['name']}", "kind": "stock", "severity": "warning", "state": "open", **item})
    last_backup = cfg.get("_last_good_backup") or {}
    if last_backup.get("at"):
        try:
            age_h = max(
                0.0,
                (datetime.now(UTC) - datetime.fromisoformat(last_backup["at"])).total_seconds() / 3600,
            )
        except (TypeError, ValueError):
            age_h = None
        if age_h is not None and age_h > 48:
            needs.append({"key": "backup", "kind": "backup", "severity": "warning", "state": "open", "age_hours": round(age_h, 1)})
    need_rank = {"alert": 0, "task": 1, "stock": 2, "backup": 3, "treatment": 4}
    needs.sort(key=lambda n: (0 if n.get("severity") == "critical" and n.get("state") == "open" else 1,
                              need_rank.get(n["kind"], 9)))

    # ── Next harvest ────────────────────────────────────────────────────
    harvest: list[dict] = []
    for a in assets:
        d = _details(a)
        day = _parse_day(d.get("expected_harvest_date"))
        if day is None or day < today - timedelta(days=7):
            continue
        qty = d.get("yield_total")
        harvest.append({
            "id": str(a.id),
            "name": _asset_name(a, lang),
            "type": a.type,
            "area": _area(areas.get(a.area_id), lang) if a.area_id else "",
            "photo_id": str(a.photo_id) if a.photo_id else None,
            "date": day.isoformat(),
            "days": (day - today).days,
            "quantity": qty,
            "unit": d.get("yield_unit") or "",
        })
    harvest.sort(key=lambda h: (h["date"], h["name"]))

    # ── Six-card pages for animals and crops ────────────────────────────
    cards: list[dict] = []
    for a in assets:
        if a.type not in ("animal", "group", "plant"):
            continue
        d = _details(a)
        expected = _parse_day(d.get("expected_harvest_date")) or _parse_day(d.get("expected_birth_date")) or _parse_day(d.get("expected_butcher_date"))
        progress = None
        planted = _parse_day(d.get("plant_date"))
        if a.type == "plant" and planted and expected and expected > planted:
            progress = max(0.0, min(1.0, (today - planted).days / (expected - planted).days))
        health = str(d.get("health") or "").lower()
        safe_keys = (
            "species", "species_en", "speciesEn", "variety", "breed", "kind", "category", "subtype",
            "equipment_type", "equipmentType", "weight_kg", "group_count", "health",
            "yield_total", "yield_unit",
        )
        safe_details = {
            k: d[k] for k in safe_keys
            if k in d and isinstance(d[k], (str, int, float, bool))
        }
        cards.append({
            "id": str(a.id),
            "name": _asset_name(a, lang),
            "type": a.type,
            "photo_id": str(a.photo_id) if a.photo_id else None,
            "details": {"animal": safe_details} if a.type in ("animal", "group") else safe_details,
            "species": d.get("species") or d.get("breed") or d.get("variety") or "",
            "area": _area(areas.get(a.area_id), lang) if a.area_id else "",
            "count": d.get("group_count"),
            "health": health or None,
            "expected": expected.isoformat() if expected else None,
            "days": (expected - today).days if expected else None,
            "progress": progress,
        })
    cards.sort(key=lambda c: (0 if c["type"] in ("animal", "group") else 1, c["name"]))
    cards = cards[:MAX_CARDS]

    counts = {
        "animals": sum(1 for a in assets if a.type in ("animal", "group")),
        "plants": sum(1 for a in assets if a.type == "plant"),
        "places": len(areas),
    }

    screens_cfg = cfg.get("board_screens") or list(BOARD_SCREENS)
    return {
        "farm_name": cfg.get("farm_name") or "Farmeez",
        "now": now.isoformat(),
        "today": today.isoformat(),
        "timezone": get_settings().timezone,
        "lang": lang,
        "needs": needs[:MAX_NEEDS],
        "jobs": {
            "total": len(jobs_pending) + len(jobs_done),
            "done": len(jobs_done),
            "late": sum(1 for j in jobs_pending if j["late"]),
            "rows": (jobs_pending + jobs_done)[:MAX_JOBS],
        },
        "sensors": sensor_rows,
        "power": power_rows,
        "harvest": harvest[:6],
        "cards": cards,
        "counts": counts,
        "cameras": [],  # cameras arrive with; the screen is skipped until then
        # The TV token is shared-room read-only: no farm or asset GPS here. The
        # console map page reads those from /api/settings and /api/assets.
        "map": {
            "fields": [
                {
                    "id": str(a.id),
                    "name": _asset_name(a, lang),
                    "polygon": _field_polygon(a),
                    "area_sqm": _field_area_sqm(a),
                }
                for a in assets
                if a.type == "land" and _field_block(a)
            ],
        },
        "board": {
            "screens": [x for x in screens_cfg if x in BOARD_SCREENS] or list(BOARD_SCREENS),
            "seconds": int(cfg.get("board_seconds") or 20),
            "hide_names": bool(cfg.get("board_hide_names")),
            "night_dim": bool(cfg.get("board_night_dim", True)),
            "sound": bool(cfg.get("board_sound", False)),
        },
    }
