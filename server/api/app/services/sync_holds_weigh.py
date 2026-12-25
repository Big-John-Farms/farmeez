"""Core sync push/pull for treatment holds and weighing samples (H15).

Holds and weighing are free safety features, so their sync mappers live in
core and work on a Hub with no extension package installed. The rules match
the Hub API: a phone may create a hold and make it longer, never shorten,
release or delete one; the Hub validates fields and works out the average of
a weighing sample.
"""

from __future__ import annotations

import uuid
from datetime import date
from decimal import ROUND_HALF_UP, Decimal, InvalidOperation

from sqlalchemy import select
from sqlalchemy.exc import IntegrityError

from ..models import Asset, TreatmentHold, WeighSample
from ..schemas import TreatmentHoldIn

QTY = Decimal("0.001")
MAX_WEIGHT = Decimal("99999999999.999")
MAX_SAMPLE_COUNT = 2147483647


async def _locked_row(session, model, record_id):
    """Reload a row while locking it, bypassing any stale identity-map values."""
    return (
        await session.execute(
            select(model)
            .where(model.id == record_id)
            .with_for_update()
            .execution_options(populate_existing=True)
        )
    ).scalar_one_or_none()


def _uuid_or_none(value):
    if value in (None, ""):
        return None
    try:
        return uuid.UUID(str(value))
    except (TypeError, ValueError) as exc:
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


def _rejected(op, code: str, detail: str, row=None, serialize=None) -> dict:
    return {
        "op_id": str(op["op_id_uuid"]),
        "status": "rejected",
        "rev": getattr(row, "rev", None) if row is not None else None,
        "record": serialize(row) if row is not None and serialize else None,
        "error": {"code": code, "detail": detail},
    }


def _changed_keys(op, data: dict) -> set:
    changed = set(op.get("changed") or [])
    return changed if changed else set(data.keys())


def _pick(data: dict, camel: str, snake: str | None = None, default=None):
    if camel in data:
        return data[camel]
    if snake and snake in data:
        return data[snake]
    return default


def _wire_field(data: dict, changed: set, camel: str, snake: str | None = None):
    for key in (camel, snake):
        if key and key in changed:
            return True, data.get(key)
    return False, None


def hold_to_go(row) -> dict:
    return {
        "id": str(row.id),
        "assetId": str(row.asset_id),
        "productName": row.product_name,
        "reason": row.reason,
        "treatedOn": str(row.treated_on),
        "outputType": row.output_type,
        "releaseDate": str(row.release_date) if row.release_date else None,
        "releaseSource": row.release_source,
        "note": row.note,
        "releasedAt": row.released_at.isoformat() if row.released_at else None,
        "rev": row.rev,
    }


def weigh_to_go(row) -> dict:
    return {
        "id": str(row.id),
        "assetId": str(row.asset_id),
        "day": str(row.day),
        "sampleCount": row.sample_count,
        "totalWeight": str(row.total_weight),
        "avgWeight": str(row.avg_weight),
        "unit": row.unit,
        "note": row.note,
        "rev": row.rev,
    }


def _hold_audit(row) -> dict:
    return {
        "asset_id": str(row.asset_id),
        "product_name": row.product_name,
        "reason": row.reason,
        "treated_on": str(row.treated_on),
        "output_type": row.output_type,
        "release_date": str(row.release_date) if row.release_date else None,
        "release_source": row.release_source,
        "note": row.note,
    }


HOLD_FIELD_MAP = {
    "productName": ("product_name", "product_name"),
    "reason": ("reason", "reason"),
    "treatedOn": ("treated_on", "treated_on"),
    "outputType": ("output_type", "output_type"),
    "releaseSource": ("release_source", "release_source"),
    "note": ("note", "note"),
}
HOLD_META_KEYS = {
    "id", "assetId", "asset_id", "rev", "updatedAt", "updated_at",
    "createdAt", "created_at", "releasedAt", "released_at",
}
HOLD_READONLY_KEYS = {
    "rev", "updatedAt", "updated_at", "releasedAt", "released_at",
    "createdAt", "created_at",
}
HOLD_LIMITS = {"product_name": 128, "reason": 1000, "output_type": 64, "release_source": 1000}
HOLD_MIN_LENGTH = {"release_source": 2}


def _hold_update_value(attr: str, raw):
    if attr == "treated_on":
        if raw in (None, ""):
            raise ValueError("treatedOn is required")
        return _day(raw)
    if attr == "note":
        if raw is None:
            return None
        if not isinstance(raw, str):
            raise ValueError("note must be text")
        value = raw.strip()
        if len(value) > 1000:
            raise ValueError("note is too long (max 1000)")
        return value or None
    if raw is None or not isinstance(raw, str):
        raise ValueError(f"{attr} must be text and cannot be empty")
    value = raw.strip()
    if not value:
        raise ValueError(f"{attr} cannot be empty")
    limit = HOLD_LIMITS[attr]
    if len(value) > limit:
        raise ValueError(f"{attr} is too long (max {limit})")
    minimum = HOLD_MIN_LENGTH.get(attr)
    if minimum and len(value) < minimum:
        raise ValueError(f"{attr} is too short (min {minimum})")
    return value


class TreatmentHoldSyncMapper:
    """A phone may create a hold and make it longer, never shorter, released or deleted (H15)."""

    entities = ["treatment_hold"]

    async def apply_custom(self, session, user, op) -> dict:
        from . import audit as audit_svc
        from . import treatment_holds as holds_svc

        if op["action"] != "upsert":
            raise ValueError("treatment_hold sync supports upsert only")
        data = op.get("data") or {}
        changed = _changed_keys(op, data)
        sent_readonly = sorted(changed & HOLD_READONLY_KEYS)
        if sent_readonly:
            raise ValueError(f"treatment_hold field {sent_readonly[0]} is managed by the Hub and cannot be pushed")
        raw_asset = _pick(data, "assetId", "asset_id")
        asset_id = _uuid_or_none(raw_asset) if raw_asset not in (None, "") else None
        if asset_id is not None:
            asset = await session.get(Asset, asset_id)
            if asset is None or asset.deleted_at is not None:
                raise ValueError("unknown asset")
            await holds_svc.lock_assets(session, [asset_id])
            row = await _locked_row(session, TreatmentHold, op["id_uuid"])
        else:
            row = await session.get(TreatmentHold, op["id_uuid"])
            if row is None:
                raise ValueError("treatment_hold op needs assetId")
            await holds_svc.lock_assets(session, [row.asset_id])
            row = await _locked_row(session, TreatmentHold, op["id_uuid"])
            if row is None:
                raise ValueError("treatment_hold row disappeared")

        if row is None:
            if asset_id is None:
                raise ValueError("treatment_hold op needs assetId")
            values = {
                "id": op["id_uuid"],
                "asset_id": asset_id,
                "product_name": _pick(data, "productName", "product_name"),
                "reason": _pick(data, "reason"),
                "treated_on": _pick(data, "treatedOn", "treated_on"),
                "output_type": _pick(data, "outputType", "output_type"),
                "release_date": _pick(data, "releaseDate", "release_date") or None,
                "release_source": _pick(data, "releaseSource", "release_source"),
                "note": _pick(data, "note"),
            }
            try:
                body = TreatmentHoldIn(**values)
            except ValueError as exc:
                raise ValueError(f"invalid treatment_hold: {exc}") from exc
            clean = holds_svc.clean_hold_body(body)
            new_row = TreatmentHold(
                id=op["id_uuid"],
                asset_id=asset_id,
                product_name=clean["product_name"],
                reason=clean["reason"],
                treated_on=body.treated_on,
                output_type=clean["output_type"],
                release_date=body.release_date,
                release_source=clean["release_source"],
                note=clean["note"],
                created_by=getattr(user, "id", None),
            )
            try:
                async with session.begin_nested():
                    session.add(new_row)
                    await session.flush()
            except IntegrityError:
                if new_row in session:
                    session.expunge(new_row)
                row = await _locked_row(session, TreatmentHold, op["id_uuid"])
                if row is None:
                    raise ValueError("treatment_hold could not be saved (id conflict)") from None
                if row.asset_id != asset_id:
                    return _rejected(op, "asset_mismatch", "hold belongs to another item", row, hold_to_go)
                if row.deleted_at is not None:
                    return _rejected(op, "deleted", "the hold was deleted on the Hub", row, hold_to_go)
                await session.refresh(row)
                return _result(op, row, hold_to_go)
            else:
                row = new_row
                await session.refresh(row)
                await audit_svc.write(
                    session, user, "treatment_hold", str(row.id), "upsert",
                    after=_hold_audit(row),
                )
                await session.flush()
                return _result(op, row, hold_to_go)

        if asset_id is not None and row.asset_id != asset_id:
            return _rejected(op, "asset_mismatch", "hold belongs to another item", row, hold_to_go)
        if row.deleted_at is not None:
            return _rejected(op, "deleted", "the hold was deleted on the Hub", row, hold_to_go)
        if row.released_at is not None:
            return _rejected(op, "hold_released", "the hold was released on the Hub", row, hold_to_go)

        writable = set(HOLD_FIELD_MAP) | {snake for _camel, (snake, _snake) in HOLD_FIELD_MAP.items()}
        allowed = writable | {"releaseDate", "release_date"} | HOLD_META_KEYS
        unknown = changed - allowed
        if unknown:
            raise ValueError(f"unsupported treatment_hold field: {sorted(unknown)[0]}")

        changes: dict = {}
        for wire, (attr, snake) in HOLD_FIELD_MAP.items():
            included, raw = _wire_field(data, changed, wire, snake)
            if not included:
                continue
            changes[attr] = _hold_update_value(attr, raw)

        release_included, raw_release = _wire_field(data, changed, "releaseDate", "release_date")
        if release_included:
            if raw_release in (None, ""):
                if row.release_date is not None:
                    return _rejected(
                        op, "hold_shorter", "a phone cannot remove the release date",
                        row, hold_to_go,
                    )
            else:
                new_release = _day(raw_release)
                if row.release_date is None:
                    return _rejected(
                        op, "hold_shorter",
                        "the hold has no release date on the Hub; a phone cannot set one",
                        row, hold_to_go,
                    )
                if new_release < row.release_date:
                    return _rejected(op, "hold_shorter", "a phone cannot shorten a hold", row, hold_to_go)
                if new_release > row.release_date:
                    changes["release_date"] = new_release

        changes = {attr: value for attr, value in changes.items() if getattr(row, attr) != value}
        new_treated = changes.get("treated_on", row.treated_on)
        new_release = changes.get("release_date", row.release_date)
        if new_release is not None and new_treated > new_release:
            return _rejected(op, "invalid_data", "treatedOn is after the release date", row, hold_to_go)
        if new_treated > row.treated_on:
            return _rejected(op, "hold_shorter", "a phone cannot move treatedOn later", row, hold_to_go)

        if changes:
            before = _hold_audit(row)
            row, _asset = await holds_svc.update_hold(session, row, changes)
            await session.flush()
            await session.refresh(row)
            await audit_svc.write(
                session, user, "treatment_hold", str(row.id), "upsert",
                before=before, after=_hold_audit(row),
            )
            await session.flush()
        return _result(op, row, hold_to_go)


def _weigh_audit(row) -> dict:
    return {
        "asset_id": str(row.asset_id),
        "day": str(row.day),
        "sample_count": row.sample_count,
        "total_weight": str(row.total_weight),
        "avg_weight": str(row.avg_weight),
        "unit": row.unit,
        "note": row.note,
    }


def _parse_positive_int(value, name: str) -> int:
    if isinstance(value, bool) or value is None:
        raise ValueError(f"{name} is required and must be more than zero")
    if isinstance(value, int):
        parsed = value
    elif isinstance(value, float) and value.is_integer():
        parsed = int(value)
    else:
        text = str(value).strip()
        if not text:
            raise ValueError(f"{name} is required and must be more than zero")
        try:
            parsed = int(text)
        except (TypeError, ValueError) as exc:
            raise ValueError(f"invalid {name}: {value}") from exc
    if parsed <= 0:
        raise ValueError(f"{name} must be more than zero")
    if parsed > MAX_SAMPLE_COUNT:
        raise ValueError(f"{name} is too large (max {MAX_SAMPLE_COUNT})")
    return parsed


def _parse_positive_decimal(value, name: str, *, allow_zero: bool = False) -> Decimal:
    if isinstance(value, bool) or value is None:
        raise ValueError(f"{name} is required and must be more than zero")
    if isinstance(value, Decimal):
        raw = value
    else:
        text = str(value).strip()
        if not text:
            raise ValueError(f"{name} is required and must be more than zero")
        try:
            raw = Decimal(text)
        except (InvalidOperation, TypeError, ValueError) as exc:
            raise ValueError(f"invalid {name}: {value}") from exc
    if not raw.is_finite():
        raise ValueError(f"invalid {name}: {value}")
    try:
        parsed = raw.quantize(QTY, rounding=ROUND_HALF_UP)
    except InvalidOperation as exc:
        raise ValueError(f"invalid {name}: {value}") from exc
    if allow_zero:
        if parsed < 0:
            raise ValueError(f"{name} must not be negative")
    else:
        if parsed == 0 and raw > 0:
            raise ValueError(f"{name} is too small (minimum step 0.001)")
        if parsed <= 0:
            raise ValueError(f"{name} must be more than zero")
    if parsed > MAX_WEIGHT:
        raise ValueError(f"{name} is too large (max {MAX_WEIGHT})")
    return parsed


def _expected_avg(total: Decimal, count: int) -> Decimal:
    return (total / Decimal(count)).quantize(QTY, rounding=ROUND_HALF_UP)


def _clean_weigh_unit(raw) -> str:
    if raw is None or (isinstance(raw, str) and not raw.strip()):
        raise ValueError("unit is required")
    if not isinstance(raw, str):
        raise ValueError("unit must be text")
    unit = raw.strip()
    if len(unit) > 32:
        raise ValueError("unit is too long (max 32)")
    return unit


def _clean_weigh_note(raw):
    if raw is None:
        return None
    if not isinstance(raw, str):
        raise ValueError("note must be text")
    note = raw.strip()
    if len(note) > 1000:
        raise ValueError("note is too long (max 1000)")
    return note or None


WEIGH_META_KEYS = {
    "id", "assetId", "asset_id", "day", "rev", "updatedAt", "updated_at",
    "createdAt", "created_at",
}
WEIGH_READONLY_KEYS = {"rev", "updatedAt", "updated_at", "createdAt", "created_at"}
WEIGH_FIELD_MAP = {
    "sampleCount": ("sample_count", "sample_count"),
    "totalWeight": ("total_weight", "total_weight"),
    "avgWeight": ("avg_weight", "avg_weight"),
    "unit": ("unit", "unit"),
    "note": ("note", "note"),
}


class WeighSampleSyncMapper:
    entities = ["weigh_sample"]

    async def apply_custom(self, session, user, op) -> dict:
        from . import audit as audit_svc
        from . import treatment_holds as holds_svc

        if op["action"] != "upsert":
            raise ValueError("weigh_sample sync supports upsert only")
        data = op.get("data") or {}
        changed = _changed_keys(op, data)
        sent_readonly = sorted(changed & WEIGH_READONLY_KEYS)
        if sent_readonly:
            raise ValueError(f"weigh_sample field {sent_readonly[0]} is managed by the Hub and cannot be pushed")
        raw_asset = _pick(data, "assetId", "asset_id")
        asset_id = _uuid_or_none(raw_asset) if raw_asset not in (None, "") else None
        if asset_id is not None:
            asset = await session.get(Asset, asset_id)
            if asset is None or asset.deleted_at is not None:
                raise ValueError("unknown asset")
            await holds_svc.lock_assets(session, [asset_id])
            row = await _locked_row(session, WeighSample, op["id_uuid"])
        else:
            row = await session.get(WeighSample, op["id_uuid"])
            if row is None:
                raise ValueError("weigh_sample op needs assetId")
            await holds_svc.lock_assets(session, [row.asset_id])
            row = await _locked_row(session, WeighSample, op["id_uuid"])
            if row is None:
                raise ValueError("weigh_sample row disappeared")

        if row is None:
            if data.get("day") in (None, ""):
                raise ValueError("weigh_sample op needs day")
            day = _day(data.get("day"))
            count = _parse_positive_int(_pick(data, "sampleCount", "sample_count"), "sampleCount")
            total = _parse_positive_decimal(_pick(data, "totalWeight", "total_weight"), "totalWeight")
            avg_raw = _pick(data, "avgWeight", "avg_weight")
            expected = _expected_avg(total, count)
            if avg_raw in (None, ""):
                avg = expected
            else:
                avg = _parse_positive_decimal(avg_raw, "avgWeight", allow_zero=(expected == 0))
                if avg != expected:
                    raise ValueError(
                        f"avgWeight {avg} does not match totalWeight / sampleCount ({expected})"
                    )
            unit = _clean_weigh_unit(_pick(data, "unit"))
            note = _clean_weigh_note(_pick(data, "note"))
            new_row = WeighSample(
                id=op["id_uuid"], asset_id=asset_id, day=day,
                sample_count=count, total_weight=total, avg_weight=avg,
                unit=unit, note=note, created_by=getattr(user, "id", None),
            )
            try:
                async with session.begin_nested():
                    session.add(new_row)
                    await session.flush()
            except IntegrityError:
                if new_row in session:
                    session.expunge(new_row)
                row = await _locked_row(session, WeighSample, op["id_uuid"])
                if row is None:
                    raise ValueError("weigh_sample could not be saved (id conflict)") from None
            else:
                row = new_row
                await session.refresh(row)
                await audit_svc.write(
                    session, user, "weigh_sample", str(row.id), "upsert",
                    after=_weigh_audit(row),
                )
                await session.flush()
                return _result(op, row, weigh_to_go)

        if asset_id is not None and row.asset_id != asset_id:
            return _rejected(op, "asset_mismatch", "weigh sample belongs to another item", row, weigh_to_go)
        if row.deleted_at is not None:
            return _rejected(op, "deleted", "weigh sample was deleted on the Hub", row, weigh_to_go)
        if data.get("day") not in (None, ""):
            incoming_day = _day(data.get("day"))
            if incoming_day != row.day:
                return _rejected(op, "day_mismatch", "weigh sample belongs to another day", row, weigh_to_go)
        elif "day" in changed:
            raise ValueError("weigh_sample op needs day")

        writable = set(WEIGH_FIELD_MAP) | {snake for _camel, (snake, _snake) in WEIGH_FIELD_MAP.items()}
        allowed = writable | WEIGH_META_KEYS
        unknown = changed - allowed
        if unknown:
            raise ValueError(f"unsupported weigh_sample field: {sorted(unknown)[0]}")

        before = _weigh_audit(row)
        final_count = int(row.sample_count)
        final_total = Decimal(str(row.total_weight)).quantize(QTY, rounding=ROUND_HALF_UP)
        final_avg = Decimal(str(row.avg_weight)).quantize(QTY, rounding=ROUND_HALF_UP)
        final_unit = row.unit
        final_note = row.note

        count_included, raw_count = _wire_field(data, changed, "sampleCount", "sample_count")
        total_included, raw_total = _wire_field(data, changed, "totalWeight", "total_weight")
        avg_included, raw_avg = _wire_field(data, changed, "avgWeight", "avg_weight")
        unit_included, raw_unit = _wire_field(data, changed, "unit", "unit")
        note_included, raw_note = _wire_field(data, changed, "note", "note")

        if count_included:
            final_count = _parse_positive_int(raw_count, "sampleCount")
        if total_included:
            final_total = _parse_positive_decimal(raw_total, "totalWeight")
        expected = _expected_avg(final_total, final_count)
        if avg_included:
            if raw_avg in (None, ""):
                raise ValueError("avgWeight is required")
            supplied = _parse_positive_decimal(raw_avg, "avgWeight", allow_zero=(expected == 0))
            if supplied != expected:
                raise ValueError(
                    f"avgWeight {supplied} does not match totalWeight / sampleCount ({expected})"
                )
            final_avg = expected
        elif count_included or total_included:
            final_avg = expected
        if unit_included:
            final_unit = _clean_weigh_unit(raw_unit)
        if note_included:
            final_note = _clean_weigh_note(raw_note)

        dirty = False
        for attr, value in (
            ("sample_count", final_count),
            ("total_weight", final_total),
            ("avg_weight", final_avg),
            ("unit", final_unit),
            ("note", final_note),
        ):
            if getattr(row, attr) != value:
                setattr(row, attr, value)
                dirty = True
        if dirty:
            await session.flush()
            await session.refresh(row)
            await audit_svc.write(
                session, user, "weigh_sample", str(row.id), "upsert",
                before=before, after=_weigh_audit(row),
            )
            await session.flush()
        return _result(op, row, weigh_to_go)


async def worker_can_push_hold_or_weigh(session, op) -> bool:
    """Workers may create or update a hold/weigh sample for a visible item."""
    entity = op.get("entity")
    if entity not in ("treatment_hold", "weigh_sample") or op.get("action") != "upsert":
        return False
    data = op.get("data") or {}
    raw_asset = data.get("assetId", data.get("asset_id"))
    if raw_asset in (None, ""):
        try:
            record_id = uuid.UUID(str(op.get("id"))) if op.get("id") else None
        except (TypeError, ValueError):
            return False
        if record_id is None:
            return False
        model = TreatmentHold if entity == "treatment_hold" else WeighSample
        existing = await session.get(model, record_id)
        if existing is None or getattr(existing, "deleted_at", None) is not None:
            return False
        asset_id = existing.asset_id
    else:
        try:
            asset_id = uuid.UUID(str(raw_asset))
        except (TypeError, ValueError):
            return False
    asset = await session.get(Asset, asset_id)
    return asset is not None and getattr(asset, "deleted_at", None) is None
