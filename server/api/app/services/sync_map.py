"""Mapping between Farmeez Go payloads and Hub sync records (plan section 6).

Pure functions here have no database access so the round-trip fixtures under
``api/tests/fixtures/go/`` can be tested without a server. All IDs are strings
on the wire; timestamps are epoch milliseconds on the Go side and UTC datetimes
or local date/time values on the Hub side.
"""

from __future__ import annotations

import json
import math
import uuid
from datetime import UTC, date, datetime, time
from typing import Any
from zoneinfo import ZoneInfo

from ..config import get_settings
from ..models import ASSET_TYPES, LOG_TYPES

GO_ASSET_TYPES = (
    "FIELD",
    "PLANT",
    "ANIMAL",
    "EQUIPMENT",
    "BUILDING",
    "INFRASTRUCTURE",
    "INVENTORY_ITEM",
    "LOCATION",
)

ASSET_TYPE_TO_HUB = {
    "FIELD": "land",
    "PLANT": "plant",
    "ANIMAL": "animal",
    "EQUIPMENT": "equipment",
    "BUILDING": "structure",
    "INFRASTRUCTURE": "structure",
    "INVENTORY_ITEM": "inventory",
    "LOCATION": "location",
}

ASSET_TYPE_FROM_HUB = {
    "land": "FIELD",
    "plant": "PLANT",
    "animal": "ANIMAL",
    "group": "ANIMAL",
    "equipment": "EQUIPMENT",
    "structure": "BUILDING",
    "water": "INFRASTRUCTURE",
    "inventory": "INVENTORY_ITEM",
    "location": "LOCATION",
}

ACTIVITY_TYPE_TO_HUB = {
    "PLANT": "activity",
    "HARVEST": "harvest",
    "WATER": "activity",
    "FERTILIZE": "input",
    "SPRAY": "input",
    "PRUNE": "activity",
    "FEED": "feeding",
    "VACCINATE": "treatment",
    "HEALTH_CHECK": "observation",
    "WEIGHT": "observation",
    "BREEDING": "activity",
    "BIRTH": "birth",
    "HATCH": "birth",
    "BUTCHER": "slaughter",
    "SALE": "sale",
    "WATER_CHANGE": "maintenance",
    "CLEAN": "maintenance",
    "MAINTENANCE": "maintenance",
    "FUEL": "input",
    "PURCHASE": "input",
    "INVENTORY_ADJUSTMENT": "activity",
    "SPOILAGE": "activity",
    "NOTE": "observation",
    "INSPECTION": "observation",
    "DEATH": "death",
    "MOVEMENT": "movement",
}

ACTIVITY_TYPE_FROM_HUB = {
    "activity": "NOTE",
    "observation": "INSPECTION",
    "feeding": "FEED",
    "input": "FERTILIZE",
    "treatment": "HEALTH_CHECK",
    "harvest": "HARVEST",
    "birth": "BIRTH",
    "death": "DEATH",
    "slaughter": "BUTCHER",
    "sale": "SALE",
    "maintenance": "MAINTENANCE",
    "movement": "MOVEMENT",
}

ACTIVITY_LABELS = {
    "PLANT": "Plant",
    "HARVEST": "Harvest",
    "WATER": "Water",
    "FERTILIZE": "Fertilize",
    "SPRAY": "Spray",
    "PRUNE": "Prune",
    "FEED": "Feed",
    "VACCINATE": "Vaccinate",
    "HEALTH_CHECK": "Health check",
    "WEIGHT": "Weight",
    "BREEDING": "Breeding",
    "BIRTH": "Birth",
    "HATCH": "Hatch",
    "BUTCHER": "Butcher",
    "SALE": "Sale",
    "WATER_CHANGE": "Water change",
    "CLEAN": "Clean",
    "MAINTENANCE": "Maintenance",
    "FUEL": "Fuel",
    "PURCHASE": "Purchase",
    "INVENTORY_ADJUSTMENT": "Inventory adjustment",
    "SPOILAGE": "Spoilage",
    "NOTE": "Note",
    "INSPECTION": "Inspection",
    "DEATH": "Death",
    "MOVEMENT": "Movement",
}

ACTIVE_STATUSES = ("HEALTHY", "ATTENTION", "MAINTENANCE_DUE")
ARCHIVED_STATUSES = ("ARCHIVED", "SOLD", "RETIRED")
TASK_PRIORITIES = ("LOW", "NORMAL", "HIGH", "URGENT")


class MappingError(ValueError):
    """Invalid Go-shaped payload."""


def tz() -> ZoneInfo:
    return ZoneInfo(get_settings().timezone)


def parse_uuid(value: Any, field: str = "id") -> str | None:
    if value is None or value == "":
        return None
    try:
        return str(uuid.UUID(str(value)))
    except (ValueError, AttributeError, TypeError) as exc:
        raise MappingError(f"invalid {field}") from exc


def parse_optional_uuid(value: Any, field: str) -> uuid.UUID | None:
    parsed = parse_uuid(value, field)
    return uuid.UUID(parsed) if parsed is not None else None


def ms_to_datetime(value: Any) -> datetime | None:
    if value is None:
        return None
    if isinstance(value, datetime):
        return value.astimezone(UTC)
    try:
        return datetime.fromtimestamp(float(value) / 1000.0, tz=UTC)
    except (TypeError, ValueError, OSError) as exc:
        raise MappingError("invalid timestamp") from exc


def datetime_to_ms(value: datetime | None) -> int | None:
    if value is None:
        return None
    if value.tzinfo is None:
        value = value.replace(tzinfo=UTC)
    return int(round(value.timestamp() * 1000))


def date_only_to_iso(value: Any) -> str | None:
    if value is None:
        return None
    if isinstance(value, str):
        return value
    dt = ms_to_datetime(value)
    return dt.astimezone(tz()).date().isoformat() if dt else None


def iso_to_date_ms(value: Any) -> int | None:
    if value is None:
        return None
    if isinstance(value, (int, float)):
        return int(value)
    if isinstance(value, datetime):
        return datetime_to_ms(value)
    try:
        d = date.fromisoformat(str(value))
    except ValueError as exc:
        raise MappingError("invalid date") from exc
    return int(datetime.combine(d, time.min, tz()).timestamp() * 1000)


def ms_to_local_due(value: Any) -> tuple[date | None, time | None]:
    dt = ms_to_datetime(value)
    if dt is None:
        return None, None
    local = dt.astimezone(tz())
    d = local.date()
    t = local.time().replace(tzinfo=None)
    if t == time(0, 0):
        t = None
    return d, t


def local_due_to_ms(due_date: date | None, due_time: time | None) -> int | None:
    if due_date is None:
        return None
    dt = datetime.combine(due_date, due_time or time.min, tz())
    return int(dt.timestamp() * 1000)


# ── Asset details ──────────────────────────────────────────────────────────

# Go detail key -> (Hub detail key, kind). Kinds: str, float, int, bool, date, json.
_DETAIL_FIELDS: dict[str, dict[str, tuple[str, str]]] = {
    "plant": {
        "species": ("species", "str"),
        "variety": ("variety", "str"),
        "plantDate": ("plant_date", "date"),
        "expectedHarvestDate": ("expected_harvest_date", "date"),
        "lastHarvestDate": ("last_harvest_date", "date"),
        "health": ("health", "str"),
        "yieldTotal": ("yield_total", "float"),
        "yieldUnit": ("yield_unit", "str"),
        "careScheduleEn": ("care_schedule_en", "str"),
        "careScheduleTh": ("care_schedule_th", "str"),
    },
    "animal": {
        "species": ("species", "str"),
        "breed": ("breed", "str"),
        "isGroup": ("is_group", "bool"),
        "groupCount": ("group_count", "int"),
        "birthDate": ("birth_date", "date"),
        "purchaseDate": ("purchase_date", "date"),
        "weightKg": ("weight_kg", "float"),
        "health": ("health", "str"),
        "expectedBirthDate": ("expected_birth_date", "date"),
        "expectedButcherDate": ("expected_butcher_date", "date"),
        "careScheduleEn": ("care_schedule_en", "str"),
        "careScheduleTh": ("care_schedule_th", "str"),
    },
    "equipment": {
        "equipmentType": ("equipment_type", "str"),
        "brand": ("brand", "str"),
        "model": ("model", "str"),
        "serial": ("serial", "str"),
        "purchaseDate": ("purchase_date", "date"),
        "runningHours": ("running_hours", "float"),
        "fuelType": ("fuel_type", "str"),
        "serviceIntervalDays": ("service_interval_days", "int"),
        "serviceIntervalHours": ("service_interval_hours", "int"),
        "nextServiceDate": ("next_service_date", "date"),
    },
    "inventory": {
        "category": ("category", "str"),
        "quantity": ("quantity", "float"),
        "unit": ("unit", "str"),
        "minimumStock": ("minimum_stock", "float"),
        "supplier": ("supplier", "str"),
        "unitCost": ("unit_cost", "float"),
        "expiryDate": ("expiry_date", "date"),
    },
    "field": {
        "areaValue": ("area_value", "float"),
        "areaUnit": ("area_unit", "str"),
        "polygonJson": ("polygon", "json"),
    },
}

_DETAIL_KEY_BY_GO_TYPE = {
    "PLANT": "plant",
    "ANIMAL": "animal",
    "EQUIPMENT": "equipment",
    "INVENTORY_ITEM": "inventory",
    "FIELD": "field",
}
_DETAIL_GO_TYPE_BY_KEY = {v: k for k, v in _DETAIL_KEY_BY_GO_TYPE.items()}

# Older Hub web entries stored details as flat fields (and used a few UI names).
_LEGACY_FLAT_ALIASES: dict[str, tuple[str, ...]] = {
    "plant_date": ("planted",),
    "birth_date": ("born",),
    "brand": ("make",),
    "running_hours": ("hours",),
    "area_value": ("size",),
}


def detail_key_for(hub_type: str, hub_details: dict | None = None) -> tuple[str | None, str]:
    """Return (hub detail key, Go type) for an asset."""
    hub_details = hub_details or {}
    go_type = hub_details.get("go_type") or ASSET_TYPE_FROM_HUB.get(hub_type, str(hub_type).upper())
    return _DETAIL_KEY_BY_GO_TYPE.get(go_type), go_type


def resolve_detail_field(hub_type: str, hub_details: dict | None, field_name: str) -> tuple[str, str, str, str] | None:
    """Map a Go/UI/Hub detail field name to (detail_key, go_key, hub_key, kind)."""
    key, go_type = detail_key_for(hub_type, hub_details)
    if key is None:
        return None
    specs = _DETAIL_FIELDS[key]
    name = field_name.split(".")[-1]
    if name in specs:
        go_key = name
    else:
        go_key = None
        for gk, (hk, _kind) in specs.items():
            if hk == name or name in _LEGACY_FLAT_ALIASES.get(hk, ()):
                go_key = gk
                break
        if go_key is None:
            return None
    hub_key, kind = specs[go_key]
    return key, go_key, hub_key, kind


def convert_go_detail_value(go_type: str, field_name: str, value: Any) -> tuple[str, str, Any] | None:
    """Return (detail_key, hub_key, converted) for one Go detail field."""
    key = _DETAIL_KEY_BY_GO_TYPE.get(go_type)
    if key is None:
        return None
    specs = _DETAIL_FIELDS[key]
    if field_name in specs:
        go_key = field_name
    else:
        go_key = None
        for gk, (hk, _kind) in specs.items():
            if hk == field_name or field_name in _LEGACY_FLAT_ALIASES.get(hk, ()):
                go_key = gk
                break
        if go_key is None:
            return None
    hub_key, kind = specs[go_key]
    return key, hub_key, _to_hub_detail_value(value, kind)


def _to_hub_detail_value(value: Any, kind: str) -> Any:
    if value is None:
        return None
    if kind == "date":
        return date_only_to_iso(value)
    if kind == "json":
        if isinstance(value, str):
            try:
                return json.loads(value)
            except json.JSONDecodeError as exc:
                raise MappingError("invalid polygon JSON") from exc
        return value
    if kind == "float":
        return float(value)
    if kind == "int":
        return int(value)
    if kind == "bool":
        return bool(value)
    return str(value)


def _to_go_detail_value(value: Any, kind: str) -> Any:
    """Convert one Hub detail value to Go shape; unconvertible free text becomes null.

    Old or web-entered free text (for example "2 rai" or "March 2024") must never
    break a sync pull; the original value stays unchanged on the Hub.
    """
    if value is None:
        return None
    try:
        if kind == "date":
            return iso_to_date_ms(value)
        if kind == "json":
            return json.dumps(value, separators=(",", ":")) if not isinstance(value, str) else value
        if kind == "float":
            number = float(value)
            return number if math.isfinite(number) else None
        if kind == "int":
            return int(value)
        if kind == "bool":
            return bool(value)
        return str(value)
    except (MappingError, ValueError, TypeError, OverflowError):
        return None


def go_details_to_hub(go_type: str, go_details: dict | None) -> dict:
    key = _DETAIL_KEY_BY_GO_TYPE.get(go_type)
    hub: dict = {}
    if go_type in ("BUILDING", "INFRASTRUCTURE"):
        hub["go_type"] = go_type
    if not isinstance(go_details, dict) or not go_details:
        return hub
    if key is None:
        return hub
    specs = _DETAIL_FIELDS[key]
    out = {}
    for go_key, (hub_key, kind) in specs.items():
        if go_key in go_details:
            out[hub_key] = _to_hub_detail_value(go_details[go_key], kind)
    hub[key] = out
    return hub


def hub_details_to_go(hub_type: str, hub_details: dict | None) -> dict:
    hub_details = hub_details or {}
    go_type = hub_details.get("go_type") or ASSET_TYPE_FROM_HUB.get(hub_type, hub_type.upper())
    key = _DETAIL_KEY_BY_GO_TYPE.get(go_type)
    if key is None:
        return {}
    specs = _DETAIL_FIELDS[key]
    nested = hub_details.get(key)
    source = nested if isinstance(nested, dict) else {}
    out = {}
    for go_key, (hub_key, kind) in specs.items():
        raw = source.get(hub_key) if hub_key in source else None
        if raw is None:
            top = hub_details.get(hub_key)
            if not isinstance(top, dict):
                raw = top
        if raw is None:
            for alias in _LEGACY_FLAT_ALIASES.get(hub_key, ()):
                if alias in hub_details and not isinstance(hub_details.get(alias), dict):
                    raw = hub_details[alias]
                    break
        if raw is None and hub_key in hub_details and not isinstance(hub_details.get(hub_key), dict):
            raw = hub_details[hub_key]
        out[go_key] = _to_go_detail_value(raw, kind)
    return out


# ── Asset mapping ──────────────────────────────────────────────────────────


def go_asset_to_hub(go: dict) -> dict:
    if not isinstance(go, dict):
        raise MappingError("asset data must be an object")
    go_type = str(go.get("type") or "").upper()
    if go_type not in ASSET_TYPE_TO_HUB:
        raise MappingError("unknown asset type")
    status = str(go.get("status") or "HEALTHY").upper()
    is_archived = bool(go.get("isArchived")) or status in ARCHIVED_STATUSES
    if is_archived:
        end_reason = status if status in ARCHIVED_STATUSES else "ARCHIVED"
        hub_status, condition = "archived", None
    else:
        end_reason = None
        hub_status = "active"
        condition = status if status in ACTIVE_STATUSES else "HEALTHY"
    code = go.get("qrCodeId", go.get("code"))
    if code is not None:
        code = str(code).replace(" ", "").upper()
    return {
        "id": parse_uuid(go.get("id"), "id"),
        "type": ASSET_TYPE_TO_HUB[go_type],
        "name": go.get("name"),
        "name_th": go.get("nameTh", go.get("name_th")),
        "code": code,
        "status": hub_status,
        "condition": condition,
        "end_reason": end_reason,
        "parent_id": parse_uuid(go.get("parentAssetId", go.get("parent_id")), "parentAssetId"),
        "area_id": parse_uuid(go.get("hubAreaId", go.get("area_id")), "hubAreaId"),
        "lat": go.get("latitude", go.get("lat")),
        "lon": go.get("longitude", go.get("lon")),
        "gps_accuracy_m": go.get("gpsAccuracyMeters", go.get("gps_accuracy_m")),
        "notes": go.get("notes"),
        "client_created_at": ms_to_datetime(go.get("createdAt", go.get("client_created_at"))),
        "details": go_details_to_hub(go_type, go.get("details")),
    }


def hub_asset_to_go(hub: dict) -> dict:
    hub_type = hub.get("type")
    details = hub.get("details") or {}
    go_type = details.get("go_type") or ASSET_TYPE_FROM_HUB.get(hub_type, str(hub_type).upper())
    # An item sold on the Hub has ended on the phone too; "healthy" would let the
    # phone sell it again.
    archived = hub.get("status") in ("archived", "sold")
    if archived:
        end_reason = "SOLD" if hub.get("status") == "sold" else hub.get("end_reason") or "ARCHIVED"
        status = end_reason if end_reason in ARCHIVED_STATUSES else "ARCHIVED"
    else:
        condition = hub.get("condition")
        status = condition if condition in ACTIVE_STATUSES else "HEALTHY"
    return {
        "id": str(hub.get("id")),
        "type": go_type,
        "name": hub.get("name"),
        "nameTh": hub.get("name_th"),
        "qrCodeId": hub.get("code"),
        "status": status,
        "parentAssetId": str(hub["parent_id"]) if hub.get("parent_id") else None,
        "latitude": hub.get("lat"),
        "longitude": hub.get("lon"),
        "gpsAccuracyMeters": hub.get("gps_accuracy_m"),
        "notes": hub.get("notes"),
        "isArchived": archived,
        "createdAt": datetime_to_ms(hub.get("client_created_at")),
        "hubAreaId": str(hub["area_id"]) if hub.get("area_id") else None,
        "details": hub_details_to_go(hub_type, details),
    }


# ── Activity / log mapping ─────────────────────────────────────────────────


def go_activity_to_hub(go: dict) -> dict:
    if not isinstance(go, dict):
        raise MappingError("activity data must be an object")
    activity_type = str(go.get("activityType") or "").upper()
    if activity_type not in ACTIVITY_TYPE_TO_HUB:
        raise MappingError("unknown activity type")
    quantities = []
    for q in go.get("quantities") or []:
        if not isinstance(q, dict):
            raise MappingError("invalid quantity")
        quantities.append(
            {
                "value": float(q.get("value", 0)),
                "unit": str(q.get("unit", "")),
                "label": q.get("measure", q.get("label")),
            }
        )
    usage = []
    for u in go.get("inventoryUsage") or go.get("inventory_usage") or []:
        if not isinstance(u, dict):
            raise MappingError("invalid inventory usage")
        usage.append(
            {
                "id": parse_uuid(u.get("id"), "inventoryUsage.id"),
                "asset_id": parse_uuid(u.get("inventoryAssetId", u.get("asset_id")), "inventoryAssetId"),
                "quantity": float(u.get("quantityUsed", u.get("quantity", 0))),
                "unit": str(u.get("unit", "")),
            }
        )
    # Phone-supplied log details (scalar values only) ride along into the
    # log row's details object, where extensions may read them.
    raw_details = go.get("details")
    details = {}
    if isinstance(raw_details, dict):
        for key, value in raw_details.items():
            if isinstance(key, str) and (value is None or isinstance(value, (str, int, float, bool))):
                details[key] = value
    related = [parse_uuid(v, "relatedAssetIds") for v in (go.get("relatedAssetIds") or [])]
    related = [r for r in related if r]
    primary = parse_uuid(go.get("assetId", go.get("primary_asset_id")), "assetId")
    return {
        "id": parse_uuid(go.get("id"), "id"),
        "type": ACTIVITY_TYPE_TO_HUB[activity_type],
        "subtype": activity_type,
        "timestamp": ms_to_datetime(go.get("startedAt", go.get("timestamp"))),
        "finished_at": ms_to_datetime(go.get("finishedAt", go.get("finished_at"))),
        "lat": go.get("latitude", go.get("lat")),
        "lon": go.get("longitude", go.get("lon")),
        "notes": go.get("notes"),
        "primary_asset_id": primary,
        "related_asset_ids": related,
        "worker_ref": str(go["workerId"]) if go.get("workerId") is not None else None,
        "supersedes_id": parse_uuid(go.get("supersedesActivityId", go.get("supersedes_id")), "supersedesActivityId"),
        "superseded": bool(go.get("isSuperseded", False)),
        "quantities": quantities,
        "inventory_usage": usage,
        "details": details,
    }


def hub_activity_to_go(hub: dict) -> dict:
    hub_type = hub.get("type") or "activity"
    primary_asset = hub.get("primary_asset_id") or next(iter(hub.get("related_asset_ids") or []), None)
    activity_type = hub.get("subtype") or ACTIVITY_TYPE_FROM_HUB.get(hub_type, str(hub_type).upper())
    quantities = [
        {"measure": q.get("label"), "value": q.get("value"), "unit": q.get("unit", "")}
        for q in (hub.get("quantities") or [])
    ]
    usage = [
        {
            "id": str(u.get("id")),
            "inventoryAssetId": str(u.get("asset_id")),
            "quantityUsed": u.get("quantity"),
            "unit": u.get("unit", ""),
        }
        for u in (hub.get("inventory_usage") or [])
    ]
    return {
        "id": str(hub.get("id")),
        "activityType": activity_type,
        "assetId": str(primary_asset) if primary_asset else None,
        "relatedAssetIds": [str(v) for v in (hub.get("related_asset_ids") or [])],
        "startedAt": datetime_to_ms(hub.get("timestamp")),
        "finishedAt": datetime_to_ms(hub.get("finished_at")),
        "latitude": hub.get("lat"),
        "longitude": hub.get("lon"),
        "notes": hub.get("notes"),
        "workerId": hub.get("worker_ref"),
        "supersedesActivityId": str(hub["supersedes_id"]) if hub.get("supersedes_id") else None,
        "isSuperseded": bool(hub.get("superseded", False)),
        "quantities": quantities,
        "inventoryUsage": usage,
    }


def activity_title(activity_type: str | None, asset_name: str | None) -> str:
    label = ACTIVITY_LABELS.get(activity_type or "", activity_type or "Activity")
    title = f"{label} {asset_name}".strip() if asset_name else label
    return title[:255]


# ── Task mapping (logs with due_date) ──────────────────────────────────────


def combine_task_notes(description: Any, notes: Any) -> str | None:
    description = description if isinstance(description, str) and description else None
    notes = notes if isinstance(notes, str) and notes else None
    if description and notes:
        return f"{description}\n{notes}"
    return description or notes or None


def go_task_to_hub(go: dict) -> dict:
    if not isinstance(go, dict):
        raise MappingError("task data must be an object")
    due_date, due_time = ms_to_local_due(go.get("dueDate"))
    status = str(go.get("status") or "OPEN").upper()
    hub_status = {
        "OPEN": "pending",
        "IN_PROGRESS": "pending",
        "COMPLETED": "done",
        "CANCELLED": "cancelled",
    }.get(status, "pending")
    priority = str(go.get("priority") or "NORMAL").upper()
    asset_id = parse_uuid(go.get("assetId"), "assetId")
    return {
        "id": parse_uuid(go.get("id"), "id"),
        "title": go.get("title"),
        "notes": combine_task_notes(go.get("description"), go.get("notes")),
        "due_date": due_date,
        "due_time": due_time,
        "priority": priority if priority in TASK_PRIORITIES else "NORMAL",
        "status": hub_status,
        "started_at": None,
        "completed_at": ms_to_datetime(go.get("completedAt")),
        "completed_by": parse_uuid(go.get("completedByWorkerId"), "completedByWorkerId"),
        "primary_asset_id": asset_id,
        "asset_ids": [asset_id] if asset_id else [],
        "assignee_id": None,
        "remind_at": None,
    }


def hub_task_to_go(hub: dict) -> dict:
    status = hub.get("status")
    if status == "cancelled":
        go_status = "CANCELLED"
    elif status == "done":
        go_status = "COMPLETED"
    elif hub.get("started_at") is not None:
        go_status = "IN_PROGRESS"
    else:
        go_status = "OPEN"
    asset_id = hub.get("primary_asset_id")
    if not asset_id and hub.get("asset_ids"):
        asset_id = hub["asset_ids"][0]
    return {
        "id": str(hub.get("id")),
        "title": hub.get("title"),
        "description": hub.get("notes"),
        "notes": None,
        "assetId": str(asset_id) if asset_id else None,
        "priority": hub.get("priority") or "NORMAL",
        "status": go_status,
        "assignedWorkerId": None,
        # Core ignores extension-owned task fields; sync_entities mappers add them.
        "assigneeUserId": None,
        "dueDate": local_due_to_ms(hub.get("due_date"), hub.get("due_time")),
        "reminderDate": None,
        "completedAt": datetime_to_ms(hub.get("completed_at")),
        "completedByWorkerId": str(hub["completed_by"]) if hub.get("completed_by") else None,
    }


# ── Other synced entities ──────────────────────────────────────────────────


def hub_area_to_go(area: dict) -> dict:
    return {
        "id": str(area.get("id")),
        "name": area.get("name"),
        "nameTh": area.get("name_th"),
        "kind": area.get("kind"),
        "active": bool(area.get("active", True)),
    }


def hub_user_to_go(user: dict) -> dict:
    """Only the brief user fields leave the Hub; secrets never map here."""
    return {
        "id": str(user.get("id")),
        "displayName": user.get("display_name"),
        "nickname": user.get("nickname"),
        "role": user.get("role"),
    }


def hub_photo_to_go(photo: dict) -> dict:
    return {
        "id": str(photo.get("id")),
        "sha256": photo.get("sha256"),
        "width": photo.get("width"),
        "height": photo.get("height"),
        "latitude": photo.get("lat"),
        "longitude": photo.get("lon"),
        "takenAt": datetime_to_ms(photo.get("taken_at")),
        "contentType": photo.get("content_type") or "image/jpeg",
    }


def whole_farm_placeholder_id(hub_id: str) -> str:
    return str(uuid.uuid5(uuid.NAMESPACE_URL, f"farmeez:{hub_id}:whole-farm"))


__all__ = [
    "ACTIVITY_LABELS",
    "ACTIVITY_TYPE_FROM_HUB",
    "ACTIVITY_TYPE_TO_HUB",
    "ASSET_TYPE_FROM_HUB",
    "ASSET_TYPE_TO_HUB",
    "GO_ASSET_TYPES",
    "MappingError",
    "_DETAIL_FIELDS",
    "activity_title",
    "combine_task_notes",
    "datetime_to_ms",
    "date_only_to_iso",
    "go_activity_to_hub",
    "go_asset_to_hub",
    "go_details_to_hub",
    "go_task_to_hub",
    "hub_activity_to_go",
    "hub_area_to_go",
    "hub_asset_to_go",
    "hub_details_to_go",
    "hub_photo_to_go",
    "hub_task_to_go",
    "hub_user_to_go",
    "iso_to_date_ms",
    "local_due_to_ms",
    "ms_to_datetime",
    "ms_to_local_due",
    "parse_optional_uuid",
    "parse_uuid",
    "whole_farm_placeholder_id",
]
