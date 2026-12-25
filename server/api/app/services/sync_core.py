"""Core sync mappers.

Task assignment/reminders and the simple cash book were extension sync
mappers before; core registers them additively for every build.
"""

import uuid
from datetime import date
from decimal import Decimal, InvalidOperation

from sqlalchemy import select

from app.models import Asset, CashEntry, Category, Log, Photo, User
from . import money_gate, sync_holds_weigh
from .sync_holds_weigh import TreatmentHoldSyncMapper, WeighSampleSyncMapper
from .sync_map import datetime_to_ms, ms_to_datetime

ASSIGNEE_KEYS = {"assignee_id", "assigneeUserId"}
REMIND_KEYS = {"remind_at", "reminderDate"}


class TaskAssignmentMapper:
    """Push/pull mapping for a task's helper and reminder fields."""

    entities = ["task"]

    async def apply_push(self, session, user, op, record) -> None:
        data = op.get("data") or {}
        changed = op.get("changed") or list(data.keys())
        keys = set(changed)
        if ASSIGNEE_KEYS & keys:
            value = None
            for alias in ("assigneeUserId", "assignee_id"):
                if data.get(alias) not in (None, ""):
                    value = data.get(alias)
                    break
            if value in (None, ""):
                record.assignee_id = None
            else:
                try:
                    assignee = uuid.UUID(str(value))
                except ValueError as exc:
                    raise ValueError("invalid assigneeUserId") from exc
                if await session.get(User, assignee) is None:
                    raise ValueError("unknown assignee")
                record.assignee_id = assignee
        if REMIND_KEYS & keys:
            value = data.get("remind_at", data.get("reminderDate"))
            record.remind_at = ms_to_datetime(value) if value not in (None, "") else None

    def extend_pull(self, record, out: dict) -> None:
        out["assigneeUserId"] = str(record.assignee_id) if record.assignee_id else None
        out["reminderDate"] = datetime_to_ms(record.remind_at)


def cash_entry_to_go(row) -> dict:
    return {
        "id": str(row.id),
        "day": str(row.day),
        "direction": row.direction,
        "amount": str(row.amount),
        "category": row.category,
        "note": row.note,
        "photoId": str(row.photo_id) if row.photo_id else None,
        "logId": str(row.log_id) if row.log_id else None,
        "enterprise": row.enterprise,
        "assetId": str(row.asset_id) if row.asset_id else None,
        "createdBy": str(row.created_by) if row.created_by else None,
    }


def _uuid_or_none(value):
    if value in (None, ""):
        return None
    try:
        return uuid.UUID(str(value))
    except ValueError as exc:
        raise ValueError(f"invalid uuid: {value}") from exc


def _day(value) -> date:
    try:
        return date.fromisoformat(str(value)[:10])
    except (TypeError, ValueError) as exc:
        raise ValueError(f"invalid day: {value}") from exc


def _result(op, row, serialize) -> dict:
    return {
        "op_id": str(op["op_id_uuid"]),
        "status": "applied",
        "rev": row.rev,
        "record": serialize(row),
        "error": None,
    }


class CashEntrySyncMapper:
    entities = ["cash_entry"]

    async def apply_custom(self, session, user, op) -> dict:
        from app.extensions import hooks

        if op["action"] != "upsert":
            raise ValueError("cash_entry sync supports upsert only")
        data = op.get("data") or {}
        changed = set(op.get("changed") or [])
        row = await session.get(CashEntry, op["id_uuid"])
        if row is not None and row.deleted_at is not None:
            return {
                "op_id": str(op["op_id_uuid"]),
                "status": "rejected",
                "rev": row.rev,
                "record": cash_entry_to_go(row),
                "error": {"code": "deleted", "detail": "cash entry was deleted on the hub"},
            }

        async def _prep(values: dict) -> dict:
            out = {}
            if "day" in values:
                out["day"] = _day(values["day"])
            if "direction" in values:
                if values["direction"] not in ("in", "out"):
                    raise ValueError("invalid direction")
                out["direction"] = values["direction"]
            if "amount" in values:
                try:
                    amount = Decimal(str(values["amount"]))
                except InvalidOperation as exc:
                    raise ValueError("invalid amount") from exc
                if amount <= 0:
                    raise ValueError("amount must be positive")
                out["amount"] = amount
            for key in ("category", "note", "enterprise"):
                if key in values:
                    out[key] = values[key]
            for key, model in (("photoId", Photo), ("logId", Log), ("assetId", Asset)):
                if key in values:
                    ref = _uuid_or_none(values[key])
                    if ref is not None and await session.get(model, ref) is None:
                        raise ValueError(f"unknown {key}")
                    out[key] = ref
            return out

        async def _refuse_waiting(log_id) -> None:
            # Money tied to a record that waits for the owner would go around that check.
            linked = await session.get(Log, log_id) if log_id is not None else None
            if linked is not None and await money_gate.waits(session, linked):
                raise ValueError("this record waits in Please check on the Hub")

        if row is None:
            values = await _prep(data)
            await _refuse_waiting(values.get("logId"))
            if "day" not in values or "direction" not in values or "amount" not in values:
                raise ValueError("cash_entry op needs day, direction and amount")
            row = CashEntry(
                id=op["id_uuid"],
                day=values["day"],
                direction=values["direction"],
                amount=values["amount"],
                category=values.get("category") or "other",
                note=values.get("note"),
                photo_id=values.get("photoId"),
                log_id=values.get("logId"),
                enterprise=values.get("enterprise"),
                asset_id=values.get("assetId"),
                created_by=user.id,
            )
            session.add(row)
        else:
            prepared = await _prep({k: data[k] for k in changed if k in data})
            await _refuse_waiting(prepared.get("logId"))
            attr = {"photoId": "photo_id", "logId": "log_id", "assetId": "asset_id"}
            for key, value in prepared.items():
                setattr(row, attr.get(key, key), value)
        if row.category and await session.get(Category, row.category) is None:
            raise ValueError("unknown category")
        await session.flush()
        await session.refresh(row)
        for hook in hooks.record_changes:
            await hook(
                session, user, "cash_entry", str(row.id), "upsert", None,
                {"direction": row.direction, "amount": str(row.amount), "category": row.category},
            )
        return _result(op, row, cash_entry_to_go)


CORE_MAPPERS = [
    TaskAssignmentMapper(),
    CashEntrySyncMapper(),
    TreatmentHoldSyncMapper(),
    WeighSampleSyncMapper(),
]


async def worker_core_authorized(session, user, op) -> bool:
    """Worker push rules for core entities (same policy as before)."""
    if getattr(user, "role", None) != "worker":
        return False
    entity = op.get("entity")
    action = op.get("action")
    data = op.get("data") or {}
    changed = set(op.get("changed") or data.keys())
    record_id = None
    try:
        record_id = uuid.UUID(str(op.get("id"))) if op.get("id") else None
    except (ValueError, TypeError):
        return False

    if entity in ("log", "log_supersede"):
        return action == "upsert"
    if entity in ("treatment_hold", "weigh_sample"):
        return await sync_holds_weigh.worker_can_push_hold_or_weigh(session, op)
    if entity == "photo_link":
        return action == "upsert"
    if entity == "asset":
        if action != "upsert" or record_id is None or not changed:
            return False
        asset = await session.get(Asset, record_id)
        if asset is None:
            return False  # helpers may not create assets
        if not changed <= {"condition", "notes", "status"}:
            return False
        if data.get("isArchived"):
            return False
        status = data.get("status")
        if isinstance(status, str) and status.upper() not in {"HEALTHY", "ATTENTION", "MAINTENANCE_DUE"}:
            return False
        return True
    if entity == "task":
        task = await session.get(Log, record_id) if record_id is not None else None
        if action in ("complete", "start"):
            return bool(task is not None and task.assignee_id in (None, user.id))
        if action == "upsert":
            requested = None
            for alias in ("assigneeUserId", "assignee_id"):
                if data.get(alias) not in (None, ""):
                    try:
                        requested = uuid.UUID(str(data.get(alias)))
                    except (ValueError, TypeError):
                        return False
                    break
            if task is None:
                return requested in (None, user.id)  # own task only
            return task.assignee_id in (None, user.id) and requested in (None, user.id)
        return False
    return False
