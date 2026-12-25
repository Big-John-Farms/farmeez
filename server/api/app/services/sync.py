"""Sync apply and pull engine (plan 5.4/5.5)."""

from __future__ import annotations

import copy
import inspect
import logging
import uuid
from datetime import UTC, datetime
from typing import Any
from zoneinfo import ZoneInfo

from fastapi import HTTPException
from sqlalchemy import BigInteger, false, func, or_, select, text, update
from sqlalchemy.dialects.postgresql import insert as pg_insert
from sqlalchemy.exc import IntegrityError
from sqlalchemy.ext.asyncio import AsyncSession
from sqlalchemy.orm import selectinload

from ..config import get_settings
from ..extensions import hooks
from ..models import (
    Area,
    Asset,
    CashEntry,
    Log,
    LogInventoryUsage,
    Photo,
    Setting,
    SyncConflict,
    SyncDevice,
    SyncOp,
    SyncState,
    TreatmentHold,
    User,
    WeighSample,
    asset_photos,
    log_photos,
)
from . import labels, money_gate, privacy, sync_core, sync_holds_weigh, sync_map
from .sync_epoch import get_sync_epoch
from .task_actions import complete_task as complete_task_record
from .task_actions import run_task_hook

log = logging.getLogger("farmeez.sync")

CORE_ENTITIES = {
    "asset", "log", "task", "log_supersede", "photo_link",
    "treatment_hold", "weigh_sample",
}
MAX_PUSH_OPS = 100


class SyncReject(Exception):
    """One op rejected; the savepoint is rolled back."""

    def __init__(self, code: str, detail: str | None = None, *, rev: int | None = None, record: dict | None = None):
        super().__init__(code)
        self.code = code
        self.detail = detail
        self.rev = rev
        self.record = record


async def touch(session: AsyncSession, model, record_id: uuid.UUID) -> None:
    """Bump a synced parent row when one of its join tables changes.

    Join tables have no rev of their own, so the parent row must be updated in
    the same transaction. The database trigger assigns the new rev and
    updated_at; passing updated_at here also makes the intent explicit and
    keeps the helper usable before the trigger exists in older databases.
    """
    await session.execute(update(model).where(model.id == record_id).values(updated_at=func.now()))


# ── Object to Go-shaped payload helpers ────────────────────────────────────


def _asset_hub_payload(asset: Asset) -> dict:
    return {
        "id": str(asset.id),
        "type": asset.type,
        "name": asset.name,
        "name_th": asset.name_th,
        "code": asset.code,
        "status": asset.status,
        "condition": asset.condition,
        "end_reason": asset.end_reason,
        "parent_id": str(asset.parent_id) if asset.parent_id else None,
        "area_id": str(asset.area_id) if asset.area_id else None,
        "lat": asset.lat,
        "lon": asset.lon,
        "gps_accuracy_m": asset.gps_accuracy_m,
        "notes": asset.notes,
        "client_created_at": asset.client_created_at,
        "details": asset.details or {},
    }


def asset_to_go(asset: Asset) -> dict:
    return sync_map.hub_asset_to_go(_asset_hub_payload(asset))


def _log_payload(log_obj: Log, asset_ids: list[str], usage: list[dict] | None = None) -> dict:
    primary = str(log_obj.primary_asset_id) if log_obj.primary_asset_id else None
    related = [aid for aid in asset_ids if aid != primary]
    details = log_obj.details if isinstance(log_obj.details, dict) else {}
    return {
        "id": str(log_obj.id),
        "type": log_obj.type,
        "subtype": log_obj.subtype,
        "timestamp": log_obj.timestamp,
        "finished_at": log_obj.finished_at,
        "lat": log_obj.lat,
        "lon": log_obj.lon,
        "notes": log_obj.notes,
        "primary_asset_id": primary,
        "related_asset_ids": related,
        "worker_ref": details.get("worker_ref"),
        "supersedes_id": str(log_obj.supersedes_id) if log_obj.supersedes_id else None,
        "superseded": bool(log_obj.superseded),
        "quantities": log_obj.quantities or [],
        "inventory_usage": usage or [],
    }


def activity_to_go(log_obj: Log, usage: list[dict] | None = None) -> dict:
    asset_ids = [str(a.id) for a in (log_obj.assets or [])]
    return sync_map.hub_activity_to_go(_log_payload(log_obj, asset_ids, usage))


def task_to_go(log_obj: Log) -> dict:
    asset_ids = [str(a.id) for a in (log_obj.assets or [])]
    payload = {
        "id": str(log_obj.id),
        "title": log_obj.title,
        "notes": log_obj.notes,
        "due_date": log_obj.due_date,
        "due_time": log_obj.due_time,
        "priority": log_obj.priority,
        "status": log_obj.status,
        "started_at": log_obj.started_at,
        "completed_at": log_obj.completed_at,
        "completed_by": str(log_obj.completed_by) if log_obj.completed_by else None,
        "primary_asset_id": str(log_obj.primary_asset_id) if log_obj.primary_asset_id else None,
        "asset_ids": asset_ids,
        "assignee_id": str(log_obj.assignee_id) if log_obj.assignee_id else None,
        "remind_at": log_obj.remind_at,
    }
    out = sync_map.hub_task_to_go(payload)
    _extend_pull("task", log_obj, out)
    return out


def _extend_pull(entity: str, record: Any, out: dict) -> None:
    for mapper in _mappers_for(entity):
        method = getattr(mapper, "extend_pull", None)
        if method:
            method(record, out)


def _mappers_for(entity: str) -> list[Any]:
    found = [m for m in sync_core.CORE_MAPPERS if entity in getattr(m, "entities", [])]
    for mapper in hooks.sync_entities:
        names = getattr(mapper, "entities", None)
        handles = getattr(mapper, "handles", None)
        if (names is not None and entity in names) or (handles and handles(entity)):
            found.append(mapper)
    return found


async def _apply_mappers(session: AsyncSession, user: User, op: dict, record: Any) -> None:
    for mapper in _mappers_for(op["entity"]):
        method = getattr(mapper, "apply_push", None)
        if method:
            result = method(session, user, op, record)
            if inspect.isawaitable(result):
                await result


async def _authorized(session: AsyncSession, user: User, op: dict) -> bool:
    if user.role == "owner":
        return True
    if await sync_core.worker_core_authorized(session, user, op):
        return True
    for authorizer in hooks.push_authorizer:
        result = authorizer(session, user, op)
        if inspect.isawaitable(result):
            result = await result
        if result:
            return True
    return False


async def _current_rev(session: AsyncSession, model, record_id: uuid.UUID) -> int:
    return int(await session.scalar(select(model.rev).where(model.id == record_id)))


# ── Conflict helpers ───────────────────────────────────────────────────────


def _get_path(obj: Any, path: str) -> Any:
    cur = obj
    for part in path.split("."):
        if isinstance(cur, dict) and part in cur:
            cur = cur[part]
        else:
            # Accept Hub's nested detail path (details.plant.species) as well.
            if path.startswith("details.") and isinstance(obj, dict):
                details = obj.get("details")
                last = path.split(".")[-1]
                if isinstance(details, dict) and last in details:
                    return details[last]
            return _MISSING
    return cur


_MISSING = object()


async def _snapshot_at(session: AsyncSession, record_id: uuid.UUID, base_rev: int | None) -> dict | None:
    """Return the stored Go-shaped record only when its rev is exactly base_rev.

    Web edits do not create sync_ops rows, so a missing snapshot means the
    previous field values are unknown and conflict review lists all changed fields.
    """
    if base_rev is None:
        return None
    rev_expr = SyncOp.result["rev"].astext.cast(BigInteger)
    id_expr = SyncOp.result["record"]["id"].astext
    stmt = (
        select(SyncOp.result)
        .where(id_expr == str(record_id), rev_expr == int(base_rev), rev_expr > 0)
        .order_by(SyncOp.received_at.desc())
        .limit(1)
    )
    result = (await session.execute(stmt)).scalar_one_or_none()
    if not isinstance(result, dict):
        return None
    record = result.get("record")
    return record if isinstance(record, dict) else None


def _changed_list(changed: list[str] | None, data: dict) -> list[str]:
    if changed:
        return [str(c) for c in changed]
    return list((data or {}).keys())


async def _conflict_fields(
    session: AsyncSession,
    record_id: uuid.UUID,
    base_rev: int | None,
    changed: list[str],
    current_server: dict,
) -> list[str]:
    snapshot = await _snapshot_at(session, record_id, base_rev)
    if snapshot is None:
        return list(changed)
    fields = []
    for field in changed:
        if _get_path(snapshot, field) != _get_path(current_server, field):
            fields.append(field)
    return fields


def _add_conflict(
    session: AsyncSession,
    entity: str,
    record_id: uuid.UUID,
    device_id: uuid.UUID,
    client_data: dict,
    server_data: dict,
    fields: list[str],
) -> None:
    session.add(
        SyncConflict(
            entity=entity,
            record_id=record_id,
            device_id=device_id,
            client_data=client_data,
            server_data=server_data,
            fields=fields,
        )
    )


def _conflict_row(conflict: SyncConflict) -> dict:
    return {
        "id": str(conflict.id),
        "entity": conflict.entity,
        "record_id": str(conflict.record_id) if conflict.record_id else None,
        "device_id": str(conflict.device_id) if conflict.device_id else None,
        "client_data": conflict.client_data,
        "server_data": conflict.server_data,
        "fields": conflict.fields or [],
        "created_at": conflict.created_at.isoformat() if conflict.created_at else None,
        "resolved_by": str(conflict.resolved_by) if conflict.resolved_by else None,
        "resolved_at": conflict.resolved_at.isoformat() if conflict.resolved_at else None,
        "resolution": conflict.resolution,
    }


# ── Asset apply ────────────────────────────────────────────────────────────


async def _validate_asset_ref(session: AsyncSession, value: Any, *, allow_missing: bool = True) -> uuid.UUID | None:
    ref = sync_map.parse_optional_uuid(value, "assetId")
    if ref is None:
        if allow_missing:
            return None
        raise SyncReject("invalid_data", "asset id required")
    if await session.get(Asset, ref) is None:
        raise SyncReject("unknown_ref", f"unknown asset {ref}")
    return ref


async def _validate_area_ref(session: AsyncSession, value: Any) -> uuid.UUID | None:
    ref = sync_map.parse_optional_uuid(value, "hubAreaId")
    if ref is None:
        return None
    if await session.get(Area, ref) is None:
        raise SyncReject("unknown_ref", f"unknown area {ref}")
    return ref


def _clean_code(value: Any) -> str | None:
    if value is None:
        return None
    cleaned = str(value).replace(" ", "").upper()
    return cleaned or None


async def _code_free(session: AsyncSession, asset_id: uuid.UUID | None, code: str) -> bool:
    stmt = select(Asset.id).where(Asset.code == code)
    if asset_id is not None:
        stmt = stmt.where(Asset.id != asset_id)
    return (await session.execute(stmt)).first() is None


async def _new_unique_code(session: AsyncSession, asset_id: uuid.UUID | None) -> str:
    for _ in range(20):
        code = labels.new_code()
        if await _code_free(session, asset_id, code):
            return code
    raise RuntimeError("could not allocate a label code")


async def _resolve_asset_code(
    session: AsyncSession, asset_id: uuid.UUID | None, wanted: str | None, current: str | None = None
) -> tuple[str, bool]:
    """Return (code, reassigned). Too-long, missing on create, or colliding codes get a new one."""
    if wanted is None:
        return await _new_unique_code(session, asset_id), False
    if len(wanted) > 16:
        return await _new_unique_code(session, asset_id), True
    if not await _code_free(session, asset_id, wanted):
        return await _new_unique_code(session, asset_id), True
    return wanted, False


def _apply_status_fields(asset: Asset, data: dict) -> None:
    status_raw = data.get("status")
    if isinstance(status_raw, str):
        status = status_raw.upper()
    else:
        status = "HEALTHY"
    is_archived = bool(data.get("isArchived")) or status in sync_map.ARCHIVED_STATUSES
    if is_archived:
        asset.status = "archived"
        asset.end_reason = status if status in sync_map.ARCHIVED_STATUSES else "ARCHIVED"
        asset.condition = None
        if asset.archived_at is None:
            asset.archived_at = datetime.now(UTC)
    else:
        asset.status = "active"
        asset.condition = status if status in sync_map.ACTIVE_STATUSES else "HEALTHY"
        asset.end_reason = None
        asset.archived_at = None


def _asset_go_type(asset: Asset) -> str:
    details = asset.details or {}
    return details.get("go_type") or sync_map.ASSET_TYPE_FROM_HUB.get(asset.type, asset.type.upper())


def _deep_merge(existing: Any, incoming: Any) -> dict:
    out = copy.deepcopy(existing) if isinstance(existing, dict) else {}
    if not isinstance(incoming, dict):
        return out
    for k, v in incoming.items():
        if isinstance(v, dict) and isinstance(out.get(k), dict):
            out[k] = _deep_merge(out[k], v)
        else:
            out[k] = copy.deepcopy(v)
    return out


def _apply_asset_detail(asset: Asset, data: dict, key: str) -> None:
    """Merge phone detail changes into the canonical nested Hub details shape.

    Existing keys (including older flat web entries and unknown/custom keys)
    are preserved; only the changed value is written.
    """
    go_type = _asset_go_type(asset)
    details_in = data.get("details") if isinstance(data.get("details"), dict) else {}
    existing = copy.deepcopy(asset.details or {})
    if key == "details":
        incoming = sync_map.go_details_to_hub(go_type, details_in)
        merged = _deep_merge(existing, incoming)
        if existing.get("go_type"):
            merged["go_type"] = existing["go_type"]
        asset.details = merged
        return
    if not key.startswith("details."):
        return
    sub = key.split(".")[-1]
    resolved = sync_map.resolve_detail_field(asset.type, existing, sub)
    if resolved is None:
        return
    detail_key, go_key, hub_key, kind = resolved
    if go_key in details_in:
        raw = details_in[go_key]
    elif sub in details_in:
        raw = details_in[sub]
    elif hub_key in details_in:
        raw = details_in[hub_key]
    else:
        for alias in sync_map._LEGACY_FLAT_ALIASES.get(hub_key, ()):
            if alias in details_in:
                raw = details_in[alias]
                break
        else:
            return
    nested = dict(existing.get(detail_key)) if isinstance(existing.get(detail_key), dict) else {}
    nested[hub_key] = sync_map._to_hub_detail_value(raw, kind)
    existing[detail_key] = nested
    if existing.get("go_type"):
        existing["go_type"] = existing["go_type"]
    asset.details = existing


async def _apply_asset_changes(
    session: AsyncSession, asset: Asset, data: dict, changed_keys: list[str], code_state: dict
) -> None:
    for key in changed_keys:
        if key in ("name",):
            if "name" in data:
                name = data.get("name")
                if not isinstance(name, str) or not name.strip():
                    raise SyncReject("invalid_data", "name is required")
                asset.name = name
        elif key in ("nameTh", "name_th"):
            asset.name_th = data.get("nameTh", data.get("name_th"))
        elif key in ("qrCodeId", "code"):
            wanted = _clean_code(data.get("qrCodeId", data.get("code")))
            code, reassigned = await _resolve_asset_code(session, asset.id, wanted, asset.code)
            asset.code = code
            code_state["reassigned"] = code_state.get("reassigned") or reassigned
        elif key in ("status", "isArchived"):
            merged = dict(data)
            if "isArchived" not in merged and "status" not in merged:
                continue
            _apply_status_fields(asset, merged)
        elif key == "condition":
            value = data.get("condition")
            if isinstance(value, str):
                value = value.upper()
            if value in sync_map.ACTIVE_STATUSES or value is None:
                asset.condition = value
                if asset.status == "active" and value is not None:
                    asset.condition = value
        elif key in ("parentAssetId", "parent_id"):
            parent = sync_map.parse_optional_uuid(data.get("parentAssetId", data.get("parent_id")), "parentAssetId")
            if parent is not None:
                if parent == asset.id:
                    raise SyncReject("invalid_data", "asset cannot be its own parent")
                if await session.get(Asset, parent) is None:
                    raise SyncReject("unknown_ref", f"unknown parent asset {parent}")
            asset.parent_id = parent
        elif key in ("hubAreaId", "area_id"):
            asset.area_id = await _validate_area_ref(session, data.get("hubAreaId", data.get("area_id")))
        elif key in ("latitude", "lat"):
            asset.lat = data.get("latitude", data.get("lat"))
        elif key in ("longitude", "lon"):
            asset.lon = data.get("longitude", data.get("lon"))
        elif key in ("gpsAccuracyMeters", "gps_accuracy_m"):
            asset.gps_accuracy_m = data.get("gpsAccuracyMeters", data.get("gps_accuracy_m"))
        elif key in ("notes",):
            asset.notes = data.get("notes")
        elif key in ("createdAt", "client_created_at"):
            asset.client_created_at = sync_map.ms_to_datetime(data.get("createdAt", data.get("client_created_at")))
        elif key == "details" or key.startswith("details."):
            _apply_asset_detail(asset, data, key)
        # Unknown fields are ignored by core (extensions may add mappers).


async def _create_asset(
    session: AsyncSession, user: User, record_id: uuid.UUID, data: dict
) -> tuple[Asset, bool]:
    try:
        hub = sync_map.go_asset_to_hub({**data, "id": str(record_id)})
    except sync_map.MappingError as exc:
        raise SyncReject("invalid_data", str(exc)) from exc
    if not isinstance(hub.get("name"), str) or not hub["name"].strip():
        raise SyncReject("invalid_data", "name is required")
    parent_id = hub.get("parent_id")
    if parent_id:
        if parent_id == str(record_id) or await session.get(Asset, uuid.UUID(parent_id)) is None:
            raise SyncReject("unknown_ref", f"unknown parent asset {parent_id}")
    area_id = hub.get("area_id")
    if area_id and await session.get(Area, uuid.UUID(area_id)) is None:
        raise SyncReject("unknown_ref", f"unknown area {area_id}")
    wanted = hub.get("code")
    code, reassigned = await _resolve_asset_code(session, record_id, wanted)
    asset = Asset(
        id=record_id,
        code=code,
        type=hub["type"],
        name=hub["name"],
        name_th=hub.get("name_th"),
        area_id=uuid.UUID(area_id) if area_id else None,
        parent_id=uuid.UUID(parent_id) if parent_id else None,
        details=hub.get("details") or {},
        notes=hub.get("notes"),
        status=hub["status"],
        condition=hub.get("condition"),
        end_reason=hub.get("end_reason"),
        lat=hub.get("lat"),
        lon=hub.get("lon"),
        gps_accuracy_m=hub.get("gps_accuracy_m"),
        client_created_at=hub.get("client_created_at"),
        created_by=user.id,
    )
    if asset.status == "archived":
        asset.archived_at = datetime.now(UTC)
    session.add(asset)
    await session.flush()
    await session.refresh(asset)
    return asset, reassigned


async def _op_asset(session: AsyncSession, user: User, device_id: uuid.UUID, op: dict) -> dict:
    record_id = op["id_uuid"]
    action = op["action"]
    data = op.get("data") or {}
    if privacy.is_restricted(user):
        # Device/phone writes from a worker carry only redacted details; never let
        # them overwrite hidden price/cost/supplier fields or smuggle them in.
        data = privacy.redact_value(data) if isinstance(data, dict) else {}
    asset = (
        await session.execute(
            select(Asset).where(Asset.id == record_id).options(selectinload(Asset.area)).with_for_update(of=Asset)
        )
    ).scalar_one_or_none()
    if asset is not None and asset.deleted_at is not None:
        raise SyncReject("deleted", "record was deleted on the hub", record=asset_to_go(asset))
    if action == "archive":
        if asset is None:
            raise SyncReject("unknown_ref", "unknown asset")
        status = str(data.get("status") or "ARCHIVED").upper()
        end_reason = data.get("endReason") or data.get("end_reason") or (
            status if status in sync_map.ARCHIVED_STATUSES else "ARCHIVED"
        )
        sold = "SOLD" in (status, str(end_reason).upper())
        keep = await money_gate.sale_stands(session, asset) or (sold and await money_gate.sale_waits(session, asset))
        if not keep:  # a phone never rewrites a sale, nor ends an item whose sale still waits
            asset.status = "archived"
            asset.end_reason = str(end_reason)[:16]
            asset.condition = None
            if asset.archived_at is None:
                asset.archived_at = datetime.now(UTC)
        await session.flush()
        await session.refresh(asset)
        return {
            "op_id": op["op_id"],
            "status": "applied",
            "rev": asset.rev,
            "record": asset_to_go(asset),
            "error": None,
        }
    if action != "upsert":
        raise SyncReject("unknown_action", f"unknown asset action {action}")

    if asset is None:
        asset, reassigned = await _create_asset(session, user, record_id, data)
        await _apply_mappers(session, user, op, asset)
        for hook in hooks.asset_changed:
            await hook(session, asset, None, user)
        await session.flush()
        await session.refresh(asset)
        error = {"code": "code_reassigned", "detail": "label code was reassigned"} if reassigned else None
        return {
            "op_id": op["op_id"],
            "status": "applied",
            "rev": asset.rev,
            "record": asset_to_go(asset),
            "error": error,
        }

    before = asset_to_go(asset)
    before_details = copy.deepcopy(asset.details or {})
    changed = _changed_list(op.get("changed"), data)
    says_sold = str(data.get("status") or "").upper() == "SOLD"
    if {"status", "isArchived"} & set(changed) and (
        await money_gate.sale_stands(session, asset) or (says_sold and await money_gate.sale_waits(session, asset))
    ):
        # A phone status never undoes or rewrites a sale, and never ends an animal whose
        # sale still waits for a decision. The other fields still apply.
        changed = [k for k in changed if k not in ("status", "isArchived", "condition")]
    code_state = {"reassigned": False}
    conflict_fields: list[str] = []
    status = "applied"
    if op.get("base_rev") is not None and int(op["base_rev"]) < asset.rev:
        conflict_fields = await _conflict_fields(session, record_id, int(op["base_rev"]), changed, before)
        _add_conflict(session, "asset", record_id, device_id, data, before, conflict_fields)
        status = "conflict"
    base_details = None
    if op.get("base_rev") is not None:
        snapshot = await _snapshot_at(session, record_id, int(op["base_rev"]))
        if isinstance(snapshot, dict) and isinstance(snapshot.get("details"), dict):
            try:
                mapped_base = sync_map.go_details_to_hub(str(snapshot.get("type") or ""), snapshot["details"])
                base_details = mapped_base if mapped_base else None
            except Exception:  # noqa: BLE001 - conflict fallback only
                base_details = None
    await _apply_asset_changes(session, asset, data, changed, code_state)
    await _apply_mappers(session, user, op, asset)
    for hook in hooks.asset_changed:
        if base_details is not None:
            await hook(session, asset, before_details, user, base_details=base_details)
        else:
            await hook(session, asset, before_details, user)
    await session.flush()
    await session.refresh(asset)
    error = {"code": "code_reassigned", "detail": "label code was reassigned"} if code_state["reassigned"] else None
    return {
        "op_id": op["op_id"],
        "status": status,
        "rev": asset.rev,
        "record": asset_to_go(asset),
        "error": error,
    }


# ── Log / activity apply ───────────────────────────────────────────────────


async def _resolve_placeholder(session: AsyncSession, value: Any) -> str | None:
    parsed = sync_map.parse_uuid(value, "assetId")
    if parsed is None:
        return None
    hub_id = await session.scalar(select(Setting.value).where(Setting.key == "hub_id"))
    if hub_id and parsed == sync_map.whole_farm_placeholder_id(str(hub_id)):
        return None
    return parsed


async def _load_log_assets(session: AsyncSession, primary: str | None, related: list[str]) -> list[Asset]:
    ids = []
    for value in [primary, *related]:
        if value and value not in ids:
            ids.append(value)
    if not ids:
        return []
    refs = [uuid.UUID(v) for v in ids]
    found = list((await session.execute(select(Asset).where(Asset.id.in_(refs)))).scalars())
    if len(found) != len(set(refs)):
        raise SyncReject("unknown_ref", "unknown asset reference")
    by_id = {str(a.id): a for a in found}
    ordered = [by_id[v] for v in ids if v in by_id]
    if primary and primary in by_id:
        ordered.sort(key=lambda a: 0 if str(a.id) == primary else 1)
    return ordered


async def _usage_rows(session: AsyncSession, log_id: uuid.UUID) -> list[dict]:
    rows = list(
        (await session.execute(select(LogInventoryUsage).where(LogInventoryUsage.log_id == log_id))).scalars()
    )
    return [
        {"id": str(r.id), "asset_id": str(r.asset_id), "quantity": r.quantity, "unit": r.unit}
        for r in rows
    ]


async def _insert_log_usage(
    session: AsyncSession, log_id: uuid.UUID, usage: list[dict]
) -> None:
    for item in usage:
        asset_id = item.get("asset_id")
        if not asset_id:
            raise SyncReject("unknown_ref", "inventory usage needs an asset")
        try:
            item_uuid = uuid.UUID(str(asset_id))
        except ValueError as exc:
            raise SyncReject("unknown_ref", "unknown inventory asset") from exc
        if await session.get(Asset, item_uuid) is None:
            raise SyncReject("unknown_ref", "unknown inventory asset")
        row_id = uuid.UUID(str(item["id"])) if item.get("id") else uuid.uuid4()
        session.add(
            LogInventoryUsage(
                id=row_id,
                log_id=log_id,
                asset_id=item_uuid,
                quantity=float(item.get("quantity", 0)),
                unit=str(item.get("unit", "")),
            )
        )


async def _create_log_from_go(
    session: AsyncSession, user: User, record_id: uuid.UUID, data: dict, *, supersede_old: bool = False
) -> Log:
    try:
        hub = sync_map.go_activity_to_hub({**data, "id": str(record_id)})
    except sync_map.MappingError as exc:
        raise SyncReject("invalid_data", str(exc)) from exc
    primary_raw = await _resolve_placeholder(session, hub.get("primary_asset_id"))
    related = []
    for value in hub.get("related_asset_ids") or []:
        resolved = await _resolve_placeholder(session, value)
        if resolved:
            related.append(resolved)
    if supersede_old and hub.get("supersedes_id"):
        old = await session.get(Log, uuid.UUID(hub["supersedes_id"]), with_for_update=True)
        if old is None or old.due_date is not None:
            raise SyncReject("unknown_ref", "unknown superseded log")
    assets = await _load_log_assets(session, primary_raw, related)
    supersedes = hub.get("supersedes_id")
    if supersedes and await session.get(Log, uuid.UUID(supersedes)) is None:
        raise SyncReject("unknown_ref", "unknown superseded log")
    now = datetime.now(UTC)
    timestamp = _valid_client_time(hub.get("timestamp")) or now
    finished_at = _valid_client_time(hub.get("finished_at"))
    asset_name = assets[0].name if assets else None
    details = dict(hub.get("details") or {})
    if hub.get("worker_ref") is not None:
        details["worker_ref"] = hub["worker_ref"]
    entry = Log(
        id=record_id,
        type=hub["type"],
        status="done",
        title=sync_map.activity_title(hub["subtype"], asset_name),
        notes=hub.get("notes"),
        quantities=hub.get("quantities") or [],
        timestamp=timestamp,
        finished_at=finished_at,
        lat=hub.get("lat"),
        lon=hub.get("lon"),
        primary_asset_id=uuid.UUID(primary_raw) if primary_raw else None,
        supersedes_id=uuid.UUID(supersedes) if supersedes else None,
        superseded=False,
        subtype=hub["subtype"],
        details=details,
        created_by=user.id,
        completed_by=user.id,
        completed_at=timestamp,
    )
    entry.assets = assets
    session.add(entry)
    await session.flush()
    await _insert_log_usage(session, record_id, hub.get("inventory_usage") or [])
    if supersedes:
        old = await session.get(Log, uuid.UUID(supersedes), with_for_update=True)
        if old is not None:
            old.superseded = True
            await session.flush()
            await session.refresh(old, attribute_names=["rev"])
    await session.flush()
    await session.refresh(entry, attribute_names=["rev"])
    for hook in hooks.log_created:
        await hook(session, entry, user)
    return entry


async def _op_log(session: AsyncSession, user: User, device_id: uuid.UUID, op: dict) -> dict:
    record_id = op["id_uuid"]
    action = op["action"]
    data = op.get("data") or {}
    if action != "upsert":
        raise SyncReject("unknown_action", f"unknown log action {action}")
    existing = await session.get(Log, record_id, options=[selectinload(Log.assets)])
    if existing is not None:
        if existing.deleted_at is not None:
            raise SyncReject("deleted", "record was deleted on the hub", rev=existing.rev, record=None)
        usage = await _usage_rows(session, record_id)
        return {
            "op_id": op["op_id"],
            "status": "duplicate",
            "rev": existing.rev,
            "record": activity_to_go(existing, usage),
            "error": None,
        }
    entry = await _create_log_from_go(session, user, record_id, data)
    usage = await _usage_rows(session, record_id)
    return {
        "op_id": op["op_id"],
        "status": "applied",
        "rev": entry.rev,
        "record": activity_to_go(entry, usage),
        "error": None,
    }


# ── Task apply ─────────────────────────────────────────────────────────────


def _extract_note(data: dict | None) -> str | None:
    data = data or {}
    for key in ("notes", "completionNotes", "completion_notes"):
        value = data.get(key)
        if isinstance(value, str) and value.strip():
            return value.strip()
    return None


def _valid_client_time(value: Any) -> datetime | None:
    """Parse a phone epoch-ms timestamp; accept only plausible, non-future times."""
    if value in (None, ""):
        return None
    try:
        dt = sync_map.ms_to_datetime(value)
    except sync_map.MappingError:
        return None
    if dt is None or dt.year < 2000:
        return None
    if dt > datetime.now(UTC):
        return None
    return dt


def _note_already_present(notes: str | None, note: str) -> bool:
    """Whole-line comparison so a new note like 'ok' is not lost inside 'book'."""
    existing = [line.strip() for line in (notes or "").splitlines() if line.strip()]
    new_lines = [line.strip() for line in note.splitlines() if line.strip()]
    if not new_lines:
        return True
    if len(new_lines) == 1:
        target = new_lines[0]
        return any(line == target or line.startswith(target + " (") for line in existing)
    return all(line in existing for line in new_lines)


def _task_hub_payload(task: Log) -> dict:
    asset_ids = [str(a.id) for a in (task.assets or [])]
    return {
        "id": str(task.id),
        "title": task.title,
        "notes": task.notes,
        "due_date": task.due_date,
        "due_time": task.due_time,
        "priority": task.priority,
        "status": task.status,
        "started_at": task.started_at,
        "completed_at": task.completed_at,
        "completed_by": str(task.completed_by) if task.completed_by else None,
        "primary_asset_id": str(task.primary_asset_id) if task.primary_asset_id else None,
        "asset_ids": asset_ids,
        "assignee_id": str(task.assignee_id) if task.assignee_id else None,
        "remind_at": task.remind_at,
    }


def task_hub_go(task: Log) -> dict:
    return sync_map.hub_task_to_go(_task_hub_payload(task))


async def _task_output(session: AsyncSession, task: Log) -> dict:
    if task.assets is None or not hasattr(task.assets, "__iter__"):
        await session.refresh(task, attribute_names=["assets"])
    out = task_hub_go(task)
    _extend_pull("task", task, out)
    return out


async def _load_task(session: AsyncSession, task_id: uuid.UUID) -> Log | None:
    task = (
        await session.execute(
            select(Log)
            .where(Log.id == task_id)
            .options(selectinload(Log.assets))
            .with_for_update()
        )
    ).scalar_one_or_none()
    return task


async def _task_assets(session: AsyncSession, data: dict) -> list[Asset]:
    asset_id = data.get("assetId", data.get("asset_id"))
    resolved = await _resolve_placeholder(session, asset_id)
    if not resolved:
        return []
    return await _load_log_assets(session, resolved, [])


def _hub_local_today():
    return datetime.now(ZoneInfo(get_settings().timezone)).date()


async def _create_task(session: AsyncSession, user: User, record_id: uuid.UUID, data: dict) -> Log:
    try:
        hub = sync_map.go_task_to_hub({**data, "id": str(record_id)})
    except sync_map.MappingError as exc:
        raise SyncReject("invalid_data", str(exc)) from exc
    title = hub.get("title")
    if not isinstance(title, str) or not title.strip():
        raise SyncReject("invalid_data", "title is required")
    if hub.get("due_date") is None:
        # Tolerate an old phone that sends no due date: a Hub task needs one, so use
        # the Hub's local date. New clients send their local date and take this back.
        hub["due_date"] = _hub_local_today()
    assets = await _task_assets(session, data)
    task = Log(
        id=record_id,
        type="activity",
        status=hub["status"],
        title=title,
        notes=hub.get("notes"),
        quantities=[],
        due_date=hub["due_date"],
        due_time=hub.get("due_time"),
        priority=hub.get("priority"),
        primary_asset_id=assets[0].id if assets else None,
        details={},
        created_by=user.id,
    )
    if task.status == "done":
        task.completed_at = hub.get("completed_at") or datetime.now(UTC)
        task.completed_by = user.id
    elif task.status == "pending" and str(data.get("status") or "").upper() == "IN_PROGRESS":
        task.started_at = datetime.now(UTC)
    task.assets = assets
    session.add(task)
    await session.flush()
    await session.refresh(task, attribute_names=["rev"])
    return task


_GO_TASK_STATUS = {
    "OPEN": "pending",
    "IN_PROGRESS": "pending",
    "COMPLETED": "done",
    "CANCELLED": "cancelled",
}


def _task_uuid(value: Any) -> uuid.UUID | None:
    if value in (None, ""):
        return None
    try:
        return uuid.UUID(str(value))
    except (ValueError, TypeError, AttributeError):
        return None


async def _apply_task_changes(
    session: AsyncSession,
    task: Log,
    data: dict,
    changed_keys: list[str],
    *,
    allow_status: bool = False,
) -> None:
    for key in changed_keys:
        if key == "title":
            if isinstance(data.get("title"), str) and data["title"].strip():
                task.title = data["title"]
        elif key in ("description", "notes"):
            task.notes = sync_map.combine_task_notes(data.get("description"), data.get("notes"))
        elif key in ("dueDate", "due_date"):
            due_date, due_time = sync_map.ms_to_local_due(data.get("dueDate"))
            if due_date is None:
                due_date = _hub_local_today()
            task.due_date = due_date
            task.due_time = due_time
        elif key == "priority":
            priority = str(data.get("priority") or "NORMAL").upper()
            task.priority = priority if priority in sync_map.TASK_PRIORITIES else "NORMAL"
        elif key in ("assetId", "primary_asset_id"):
            assets = await _task_assets(session, data)
            task.assets = assets
            task.primary_asset_id = assets[0].id if assets else None
        elif key == "status":
            if not allow_status:
                continue
            go_status = str(data.get("status") or "").upper()
            if go_status not in _GO_TASK_STATUS:
                continue
            task.status = _GO_TASK_STATUS[go_status]
            if "completedAt" in data:
                task.completed_at = sync_map.ms_to_datetime(data.get("completedAt"))
            elif task.status in ("pending", "cancelled"):
                task.completed_at = None
            if "completedByWorkerId" in data:
                task.completed_by = _task_uuid(data.get("completedByWorkerId"))
            elif task.status in ("pending", "cancelled"):
                task.completed_by = None
            if go_status == "OPEN":
                task.started_at = None
            elif go_status == "CANCELLED":
                task.started_at = data.get("startedAt") if isinstance(data.get("startedAt"), datetime) else None
        elif key == "completedAt":
            if allow_status:
                task.completed_at = sync_map.ms_to_datetime(data.get("completedAt"))
        elif key == "completedByWorkerId":
            if allow_status:
                task.completed_by = _task_uuid(data.get("completedByWorkerId"))


async def _op_task(session: AsyncSession, user: User, device_id: uuid.UUID, op: dict) -> dict:
    record_id = op["id_uuid"]
    action = op["action"]
    data = op.get("data") or {}
    task = await _load_task(session, record_id)
    if task is not None and task.deleted_at is not None:
        raise SyncReject("deleted", "record was deleted on the hub", rev=task.rev, record=task_to_go(task))

    if action == "upsert":
        if task is None:
            task = await _create_task(session, user, record_id, data)
            await _apply_mappers(session, user, op, task)
            await session.flush()
            await session.refresh(task, attribute_names=["rev"])
            return {
                "op_id": op["op_id"],
                "status": "applied",
                "rev": task.rev,
                "record": await _task_output(session, task),
                "error": None,
            }
        if task.due_date is None:
            raise SyncReject("invalid_data", "record is not a task")
        before = await _task_output(session, task)
        changed = _changed_list(op.get("changed"), data)
        status = "applied"
        if op.get("base_rev") is not None and int(op["base_rev"]) < task.rev:
            fields = await _conflict_fields(session, record_id, int(op["base_rev"]), changed, before)
            _add_conflict(session, "task", record_id, device_id, data, before, fields)
            status = "conflict"
        await _apply_task_changes(session, task, data, changed)
        await _apply_mappers(session, user, op, task)
        await session.flush()
        await session.refresh(task, attribute_names=["rev"])
        return {
            "op_id": op["op_id"],
            "status": status,
            "rev": task.rev,
            "record": await _task_output(session, task),
            "error": None,
        }

    if task is None or task.due_date is None:
        raise SyncReject("unknown_ref", "unknown task")

    if action == "complete":
        note = _extract_note(data)
        # Older clients resend the whole task in the complete payload; only append a
        # note that is not already present as a whole line.
        if note and _note_already_present(task.notes, note):
            note = None
        completed_at = _valid_client_time(data.get("completedAt"))
        now = datetime.now(UTC)
        if task.status == "done":
            if note:
                stamp = f"{user.display_name}, {now.isoformat()}"
                task.notes = f"{task.notes}\n{note} ({stamp})" if task.notes else f"{note} ({stamp})"
                await session.flush()
                await session.refresh(task, attribute_names=["rev"])
            return {
                "op_id": op["op_id"],
                "status": "duplicate",
                "rev": task.rev,
                "record": await _task_output(session, task),
                "error": None,
            }
        if task.status == "cancelled":
            before = await _task_output(session, task)
            _add_conflict(session, "task", record_id, device_id, data, before, ["status"])
            await complete_task_record(session, task, user, notes=note, completed_at=completed_at)
            await _apply_mappers(session, user, op, task)
            await session.flush()
            await session.refresh(task, attribute_names=["rev"])
            return {
                "op_id": op["op_id"],
                "status": "conflict",
                "rev": task.rev,
                "record": await _task_output(session, task),
                "error": None,
            }
        hub_quantities = None
        if isinstance(data.get("quantities"), list):
            hub_quantities = sync_map.go_activity_to_hub(
                {"activityType": "NOTE", "startedAt": sync_map.datetime_to_ms(now), "quantities": data["quantities"]}
            )["quantities"]
        await complete_task_record(
            session, task, user, notes=note, quantities=hub_quantities, completed_at=completed_at
        )
        await _apply_mappers(session, user, op, task)
        await session.flush()
        await session.refresh(task, attribute_names=["rev"])
        return {
            "op_id": op["op_id"],
            "status": "applied",
            "rev": task.rev,
            "record": await _task_output(session, task),
            "error": None,
        }

    if action == "cancel":
        if task.status == "done":
            raise SyncReject("already_done", "task is already done", rev=task.rev, record=await _task_output(session, task))
        if task.status == "cancelled":
            return {
                "op_id": op["op_id"],
                "status": "duplicate",
                "rev": task.rev,
                "record": await _task_output(session, task),
                "error": None,
            }
        task.status = "cancelled"
        await session.flush()
        await session.refresh(task, attribute_names=["rev"])
        return {
            "op_id": op["op_id"],
            "status": "applied",
            "rev": task.rev,
            "record": await _task_output(session, task),
            "error": None,
        }

    if action == "start":
        if task.status == "done":
            raise SyncReject("already_done", "task is already done", rev=task.rev, record=await _task_output(session, task))
        if task.status == "cancelled":
            raise SyncReject("cancelled", "task was cancelled", rev=task.rev, record=await _task_output(session, task))
        if task.started_at is None:
            await run_task_hook("before_start", session, task, user)
            started_at = _valid_client_time(data.get("startedAt"))
            task.started_at = started_at or datetime.now(UTC)
            await session.flush()
            await session.refresh(task, attribute_names=["rev"])
        return {
            "op_id": op["op_id"],
            "status": "applied",
            "rev": task.rev,
            "record": await _task_output(session, task),
            "error": None,
        }

    raise SyncReject("unknown_action", f"unknown task action {action}")


# ── Photo link apply ───────────────────────────────────────────────────────


async def _op_photo_link(session: AsyncSession, user: User, device_id: uuid.UUID, op: dict) -> dict:
    if op["action"] != "upsert":
        raise SyncReject("unknown_action", f"unknown photo_link action {op['action']}")
    data = op.get("data") or {}
    photo_id = sync_map.parse_optional_uuid(data.get("photo_id", data.get("photoId")), "photo_id")
    asset_id = sync_map.parse_optional_uuid(data.get("asset_id", data.get("assetId")), "asset_id")
    log_id = sync_map.parse_optional_uuid(data.get("log_id", data.get("logId")), "log_id")
    if photo_id is None or (asset_id is None and log_id is None):
        raise SyncReject("invalid_data", "photo_link needs photo_id and asset_id or log_id")
    photo = await session.get(Photo, photo_id)
    if photo is None:
        raise SyncReject("unknown_ref", "unknown photo")
    record = {
        "photo_id": str(photo_id),
        "asset_id": str(asset_id) if asset_id else None,
        "log_id": str(log_id) if log_id else None,
    }
    rev: int | None = None
    created = False
    if asset_id is not None:
        asset = await session.get(Asset, asset_id)
        if asset is None:
            raise SyncReject("unknown_ref", "unknown asset")
        if asset.deleted_at is not None:
            raise SyncReject("deleted", "asset was deleted on the hub", rev=asset.rev)
        stmt = pg_insert(asset_photos).values(asset_id=asset_id, photo_id=photo_id).on_conflict_do_nothing()
        result = await session.execute(stmt)
        created = bool(result.rowcount)
        if created:
            await touch(session, Asset, asset_id)
            await session.flush()
        rev = await _current_rev(session, Asset, asset_id)
    if log_id is not None:
        log_obj = await session.get(Log, log_id)
        if log_obj is None:
            raise SyncReject("unknown_ref", "unknown log")
        if log_obj.deleted_at is not None:
            raise SyncReject("deleted", "log was deleted on the hub", rev=log_obj.rev)
        stmt = pg_insert(log_photos).values(log_id=log_id, photo_id=photo_id).on_conflict_do_nothing()
        result = await session.execute(stmt)
        created = created or bool(result.rowcount)
        if result.rowcount:
            await touch(session, Log, log_id)
            await session.flush()
        log_rev = await _current_rev(session, Log, log_id)
        rev = log_rev if rev is None else max(rev, log_rev)
    return {
        "op_id": op["op_id"],
        "status": "applied" if created else "duplicate",
        "rev": rev,
        "record": record,
        "error": None,
    }


async def _process_op(session: AsyncSession, user: User, device_id: uuid.UUID, op: dict) -> dict:
    entity = op["entity"]
    if entity not in CORE_ENTITIES and not _mappers_for(entity):
        raise SyncReject("unknown_entity", f"unknown entity {entity}")
    if not await _authorized(session, user, op):
        raise SyncReject("forbidden", "not allowed to push this op")
    if entity == "asset":
        return await _op_asset(session, user, device_id, op)
    if entity == "log":
        return await _op_log(session, user, device_id, op)
    if entity == "log_supersede":
        if op["action"] != "upsert":
            raise SyncReject("unknown_action", f"unknown log_supersede action {op['action']}")
        record_id = op["id_uuid"]
        existing = await session.get(Log, record_id)
        if existing is not None:
            if existing.deleted_at is not None:
                raise SyncReject("deleted", "record was deleted on the hub", rev=existing.rev)
            usage = await _usage_rows(session, record_id)
            return {
                "op_id": op["op_id"],
                "status": "duplicate",
                "rev": existing.rev,
                "record": activity_to_go(existing, usage),
                "error": None,
            }
        entry = await _create_log_from_go(session, user, record_id, op.get("data") or {}, supersede_old=True)
        usage = await _usage_rows(session, record_id)
        return {
            "op_id": op["op_id"],
            "status": "applied",
            "rev": entry.rev,
            "record": activity_to_go(entry, usage),
            "error": None,
        }
    if entity == "task":
        return await _op_task(session, user, device_id, op)
    if entity == "photo_link":
        return await _op_photo_link(session, user, device_id, op)
    # Extension-owned entity: mappers handle apply_custom; otherwise rejected.
    for mapper in _mappers_for(entity):
        custom = getattr(mapper, "apply_custom", None)
        if custom:
            result = custom(session, user, op)
            if inspect.isawaitable(result):
                result = await result
            if result:
                return result
    raise SyncReject("unknown_entity", f"unknown entity {entity}")


def _normalize_op(raw: dict) -> dict:
    op_id = sync_map.parse_uuid(raw.get("op_id"), "op_id")
    record_id = sync_map.parse_uuid(raw.get("id"), "id")
    if not op_id:
        raise SyncReject("invalid_op", "op_id is required")
    if not record_id:
        raise SyncReject("invalid_data", "id is required")
    data = raw.get("data")
    if data is not None and not isinstance(data, dict):
        raise SyncReject("invalid_data", "data must be an object")
    changed = raw.get("changed") or []
    if not isinstance(changed, list):
        raise SyncReject("invalid_data", "changed must be a list")
    return {
        "op_id": op_id,
        "op_id_uuid": uuid.UUID(op_id),
        "id": record_id,
        "id_uuid": uuid.UUID(record_id),
        "entity": str(raw.get("entity") or ""),
        "action": str(raw.get("action") or ""),
        "base_rev": raw.get("base_rev"),
        "changed": [str(c) for c in changed],
        "data": data or {},
        "client_ts": raw.get("client_ts"),
    }


NON_FINAL_REJECT_CODES = {"unknown_ref", "error"}


def _is_final_result(result: dict | None) -> bool:
    result = result or {}
    if result.get("status") != "rejected":
        return True
    code = (result.get("error") or {}).get("code")
    return code not in NON_FINAL_REJECT_CODES


def _is_replayable(result: dict | None) -> bool:
    # Only saved results are replayed for a repeated op_id. A rejection changed nothing,
    # so a retry runs again; replaying it as "duplicate" told the phone it was saved.
    return (result or {}).get("status") != "rejected"


def _result_from_stored(result: dict, op_id: str) -> dict:
    out = dict(result or {})
    out["op_id"] = op_id
    out["status"] = "duplicate"
    return out


async def push(session: AsyncSession, user: User, device: SyncDevice, raw_ops: list[dict]) -> list[dict]:
    """Apply a batch of ops; each op runs in its own savepoint."""
    results: list[dict] = []
    for raw in raw_ops:
        try:
            op = _normalize_op(raw)
        except SyncReject as exc:
            results.append(
                {
                    "op_id": str(raw.get("op_id")),
                    "status": "rejected",
                    "rev": None,
                    "record": None,
                    "error": {"code": exc.code, "detail": exc.detail},
                }
            )
            continue
        except (sync_map.MappingError, ValueError) as exc:
            results.append(
                {
                    "op_id": str(raw.get("op_id")),
                    "status": "rejected",
                    "rev": None,
                    "record": None,
                    "error": {"code": "invalid_op", "detail": str(exc)},
                }
            )
            continue
        try:
            existing = await session.get(SyncOp, op["op_id_uuid"])
        except Exception:  # noqa: BLE001
            existing = None
        if existing is not None:
            if _is_replayable(existing.result):
                results.append(_result_from_stored(existing.result, op["op_id"]))
                continue
            # Older rows may hold a transient rejection; let the retry run again.
            await session.delete(existing)
            await session.flush()
        try:
            async with session.begin_nested():
                result = await _process_op(session, user, device.id, op)
                session.add(
                    SyncOp(
                        op_id=op["op_id_uuid"],
                        device_id=device.id,
                        status=result["status"],
                        result=result,
                    )
                )
                await session.flush()
            results.append(result)
        except HTTPException as exc:
            code = "forbidden" if exc.status_code in (401, 403) else "invalid_data"
            result = {
                "op_id": op["op_id"],
                "status": "rejected",
                "rev": None,
                "record": None,
                "error": {"code": code, "detail": str(exc.detail)},
            }
            async with session.begin_nested():
                session.add(
                    SyncOp(
                        op_id=op["op_id_uuid"],
                        device_id=device.id,
                        status="rejected",
                        result=result,
                    )
                )
                await session.flush()
            results.append(result)
        except SyncReject as exc:
            result = {
                "op_id": op["op_id"],
                "status": "rejected",
                "rev": exc.rev,
                "record": exc.record,
                "error": {"code": exc.code, "detail": exc.detail},
            }
            if _is_final_result(result):
                try:
                    async with session.begin_nested():
                        session.add(
                            SyncOp(
                                op_id=op["op_id_uuid"],
                                device_id=device.id,
                                status="rejected",
                                result=result,
                            )
                        )
                        await session.flush()
                except IntegrityError:
                    existing = await session.get(SyncOp, op["op_id_uuid"])
                    if existing is not None and _is_replayable(existing.result):
                        results.append(_result_from_stored(existing.result, op["op_id"]))
                        continue
            results.append(result)
        except (sync_map.MappingError, ValueError) as exc:
            result = {
                "op_id": op["op_id"],
                "status": "rejected",
                "rev": None,
                "record": None,
                "error": {"code": "invalid_data", "detail": str(exc)},
            }
            async with session.begin_nested():
                session.add(
                    SyncOp(
                        op_id=op["op_id_uuid"],
                        device_id=device.id,
                        status="rejected",
                        result=result,
                    )
                )
                await session.flush()
            results.append(result)
        except IntegrityError as exc:
            existing = await session.get(SyncOp, op["op_id_uuid"])
            if existing is not None and _is_replayable(existing.result):
                results.append(_result_from_stored(existing.result, op["op_id"]))
                continue
            result = {
                "op_id": op["op_id"],
                "status": "rejected",
                "rev": None,
                "record": None,
                "error": {"code": "conflict", "detail": "constraint error"},
            }
            async with session.begin_nested():
                session.add(
                    SyncOp(
                        op_id=op["op_id_uuid"],
                        device_id=device.id,
                        status="rejected",
                        result=result,
                    )
                )
                await session.flush()
            results.append(result)
            _ = exc
        except Exception:  # noqa: BLE001
            log.exception("sync op failed: op_id=%s entity=%s action=%s", op["op_id"], op["entity"], op["action"])
            result = {
                "op_id": op["op_id"],
                "status": "rejected",
                "rev": None,
                "record": None,
                "error": {"code": "error", "detail": "could not apply operation"},
            }
            results.append(result)
    return results


# ── Pull ───────────────────────────────────────────────────────────────────


async def _pull_allowed_async(user: User, entity: str, row: Any) -> bool:
    for filter_fn in hooks.pull_filter:
        result = filter_fn(user, entity, row)
        if inspect.isawaitable(result):
            result = await result
        if result is False:
            return False
    return True


async def _apply_pull_filters(entity: str, stmt: Any, user: User) -> Any:
    """Core helper visibility plus extension pull filters transform the SELECT in place."""
    if getattr(user, "role", None) == "worker":
        if entity == "user":
            stmt = stmt.where(User.id == user.id)
        elif entity == "cash_entry":
            stmt = stmt.where(false())
        elif entity == "photo":
            # Receipt photos attached to cash entries stay off helper phones.
            stmt = stmt.where(Photo.id.notin_(select(CashEntry.photo_id).where(CashEntry.photo_id.is_not(None))))
        elif entity in ("task", "log"):
            stmt = stmt.where(or_(Log.assignee_id == user.id, Log.assignee_id.is_(None)))
        # treatment_hold and weigh_sample are readable by every signed-in role
        # on the Hub (both list routes are ANY_USER), so workers pull all rows.
    for filter_fn in hooks.pull_filter:
        result = filter_fn(entity, stmt, user)
        if inspect.isawaitable(result):
            result = await result
        if result is not None:
            stmt = result
    return stmt


async def pull(session: AsyncSession, user: User, device: SyncDevice, since: int, limit: int) -> dict:
    """Union over synced entities WHERE rev > since ORDER BY rev LIMIT limit.

    Logs are queried as two entities (``task`` for rows with due_date, ``log``
    otherwise) so extension pull filters can constrain each shape by entity.
    """
    current_rev = await session.scalar(select(SyncState.rev).where(SyncState.id == 1))
    if current_rev is not None and int(since) > int(current_rev):
        # A cursor above the Hub counter means the Hub was restored from an older
        # backup (or another database replaced it). Tell the phone to reset.
        raise HTTPException(409, "cursor_ahead")
    sources = [
        ("area", select(Area), Area),
        ("user", select(User), User),
        ("asset", select(Asset), Asset),
        ("log", select(Log).where(Log.due_date.is_(None)), Log),
        ("task", select(Log).where(Log.due_date.is_not(None)), Log),
        ("photo", select(Photo), Photo),
        ("cash_entry", select(CashEntry), CashEntry),
        ("treatment_hold", select(TreatmentHold), TreatmentHold),
        ("weigh_sample", select(WeighSample), WeighSample),
    ]
    for extra in hooks.pull_entities:
        sources.append((extra.entity, select(extra.model), extra.model))
    fetched: list[tuple[str, Any]] = []
    for entity, stmt, model in sources:
        stmt = stmt.where(model.rev > since).order_by(model.rev).limit(limit + 1)
        stmt = await _apply_pull_filters(entity, stmt, user)
        if model is Log:
            stmt = stmt.options(selectinload(Log.assets), selectinload(Log.photos))
        elif model is Asset:
            stmt = stmt.options(selectinload(Asset.area))
        rows = list((await session.execute(stmt)).scalars())
        fetched.extend((entity, row) for row in rows)
    fetched.sort(key=lambda item: item[1].rev)

    page = fetched[:limit]
    has_more = len(fetched) > limit

    log_ids = [row.id for _entity, row in page if isinstance(row, Log) and row.deleted_at is None]
    usage_by_log: dict[uuid.UUID, list[dict]] = {}
    if log_ids:
        usage_rows = list(
            (await session.execute(select(LogInventoryUsage).where(LogInventoryUsage.log_id.in_(log_ids)))).scalars()
        )
        for r in usage_rows:
            usage_by_log.setdefault(r.log_id, []).append(
                {"id": str(r.id), "asset_id": str(r.asset_id), "quantity": r.quantity, "unit": r.unit}
            )

    changes = []
    for entity, row in page:
        deleted = getattr(row, "deleted_at", None) is not None
        if deleted:
            data = None
        elif isinstance(row, Area):
            data = sync_map.hub_area_to_go(
                {
                    "id": row.id,
                    "name": row.name,
                    "name_th": row.name_th,
                    "kind": row.kind,
                    "active": row.active,
                }
            )
        elif isinstance(row, User):
            data = sync_map.hub_user_to_go(
                {"id": row.id, "display_name": row.display_name, "nickname": row.nickname, "role": row.role}
            )
        elif isinstance(row, Asset):
            data = asset_to_go(row)
        elif isinstance(row, Log):
            if row.due_date is not None:
                data = task_hub_go(row)
                _extend_pull("task", row, data)
            else:
                data = activity_to_go(row, usage_by_log.get(row.id, []))
                _extend_pull("log", row, data)
        elif isinstance(row, CashEntry):
            data = sync_core.cash_entry_to_go(row)
        elif isinstance(row, TreatmentHold):
            data = sync_holds_weigh.hold_to_go(row)
        elif isinstance(row, WeighSample):
            data = sync_holds_weigh.weigh_to_go(row)
        elif isinstance(row, Photo):
            data = sync_map.hub_photo_to_go(
                {
                    "id": row.id,
                    "sha256": row.sha256,
                    "width": row.width,
                    "height": row.height,
                    "lat": row.lat,
                    "lon": row.lon,
                    "taken_at": row.taken_at,
                    "content_type": row.content_type,
                }
            )
        else:
            data = None
            for extra in hooks.pull_entities:
                if extra.entity == entity:
                    data = extra.serialize(row)
                    break
        if isinstance(data, dict) and privacy.is_restricted(user):
            data = privacy.redact_value(data)
        changes.append(
            {
                "entity": entity,
                "id": str(row.id),
                "rev": int(row.rev),
                "deleted": deleted,
                "data": data,
            }
        )
    next_since = changes[-1]["rev"] if changes else int(since)
    # End the REPEATABLE READ snapshot before writing the cursor, then update
    # last_pull_rev in a fresh read-committed transaction (no serialization risk).
    await session.commit()
    await session.execute(
        update(SyncDevice)
        .where(SyncDevice.id == device.id)
        .values(last_pull_rev=func.greatest(func.coalesce(SyncDevice.last_pull_rev, 0), next_since))
    )
    await session.commit()
    return {
        "changes": changes,
        "next_since": next_since,
        "has_more": has_more,
        "server_time": datetime.now(UTC).isoformat(),
        "sync_epoch": get_sync_epoch(),
    }


# ── Conflicts ──────────────────────────────────────────────────────────────


async def list_conflicts(session: AsyncSession, open_filter: bool | None) -> list[dict]:
    stmt = select(SyncConflict).order_by(SyncConflict.created_at.desc())
    if open_filter is True:
        stmt = stmt.where(SyncConflict.resolved_at.is_(None))
    elif open_filter is False:
        stmt = stmt.where(SyncConflict.resolved_at.is_not(None))
    rows = list((await session.execute(stmt)).scalars())
    return [_conflict_row(c) for c in rows]


async def _apply_conflict_fields(
    session: AsyncSession, conflict: SyncConflict, source: dict, user: User | None = None
) -> int | None:
    fields = list(conflict.fields or [])
    source = source or {}
    if not fields:
        return None
    if conflict.entity == "asset":
        asset = (
            await session.execute(
                select(Asset)
                .where(Asset.id == conflict.record_id)
                .options(selectinload(Asset.area))
                .with_for_update(of=Asset)
            )
        ).scalar_one_or_none()
        if asset is None:
            raise SyncReject("unknown_ref", "record no longer exists")
        code_state = {"reassigned": False}
        before_details = copy.deepcopy(asset.details or {})
        await _apply_asset_changes(session, asset, source, fields, code_state)
        for hook in hooks.asset_changed:
            await hook(session, asset, before_details, user)
        await session.flush()
        await touch(session, Asset, asset.id)
        await session.flush()
        await session.refresh(asset)
        return asset.rev
    if conflict.entity == "task":
        task = await _load_task(session, conflict.record_id)
        if task is None:
            raise SyncReject("unknown_ref", "record no longer exists")
        await _apply_task_changes(session, task, source, fields, allow_status=True)
        await session.flush()
        await touch(session, Log, task.id)
        await session.flush()
        await session.refresh(task, attribute_names=["rev"])
        return task.rev
    if conflict.entity == "log":
        entry = await session.get(Log, conflict.record_id, with_for_update=True)
        if entry is None:
            raise SyncReject("unknown_ref", "record no longer exists")
        patch = {}
        if "notes" in source:
            patch["notes"] = source["notes"]
        for k, v in patch.items():
            setattr(entry, k, v)
        await session.flush()
        await touch(session, Log, entry.id)
        await session.flush()
        await session.refresh(entry, attribute_names=["rev"])
        return entry.rev
    raise SyncReject("unknown_entity", "unsupported conflict entity")


async def resolve_conflict(
    session: AsyncSession, user: User, conflict_id: uuid.UUID, resolution: str
) -> dict:
    if resolution not in ("keep_server", "use_client"):
        raise SyncReject("invalid_data", "resolution must be keep_server or use_client")
    conflict = (
        await session.execute(select(SyncConflict).where(SyncConflict.id == conflict_id).with_for_update())
    ).scalar_one_or_none()
    if conflict is None:
        raise SyncReject("not_found", "no such conflict")
    if conflict.resolved_at is not None:
        raise SyncReject("already_resolved", "conflict is already resolved")
    source = conflict.client_data if resolution == "use_client" else conflict.server_data
    rev = await _apply_conflict_fields(session, conflict, source or {}, user)
    conflict.resolved_by = user.id
    conflict.resolved_at = datetime.now(UTC)
    conflict.resolution = resolution
    await session.flush()
    out = _conflict_row(conflict)
    record = None
    if conflict.record_id:
        if conflict.entity == "asset":
            asset = await session.get(Asset, conflict.record_id)
            if asset is not None:
                record = asset_to_go(asset)
        elif conflict.entity == "task":
            task = await _load_task(session, conflict.record_id)
            if task is not None:
                record = task_hub_go(task)
        elif conflict.entity == "log":
            entry = await session.get(Log, conflict.record_id)
            if entry is not None:
                record = activity_to_go(entry)
    out["record"] = record
    out["rev"] = rev
    return out
