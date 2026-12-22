"""Treatment holds (M4.1/B1): documented withholding, explicit safe review.

A hold blocks sale, slaughter and harvest records for its affected animal or
batch until a manager explicitly releases it with a review note. The hold
never invents a withdrawal interval: release_date comes from the documented
source; if unknown, the hold stays blocking/needs_review until safe review.
Multiple holds on one animal stay separate (overlapping restrictions tracked
individually).
"""

from __future__ import annotations

import uuid
from datetime import UTC, datetime

from fastapi import HTTPException, status
from sqlalchemy import select, text
from sqlalchemy.ext.asyncio import AsyncSession

from ..models import Alert, Asset, log_assets
from .scheduler import local_today

from ..models import TreatmentHold
from . import idempotency as idem

BLOCKING_LOG_TYPES = {"sale", "slaughter", "harvest"}


def hold_state(hold: TreatmentHold, today=None) -> dict:
    today = today or local_today()
    if hold.released_at is not None:
        return {"status": "released", "blocking": False, "needs_review": False, "days_left": None}
    if hold.release_date is None:
        return {"status": "unknown", "blocking": True, "needs_review": True, "days_left": None}
    days = (hold.release_date - today).days
    if days > 0:
        return {"status": "active", "blocking": True, "needs_review": False, "days_left": days}
    return {"status": "due_review", "blocking": True, "needs_review": True, "days_left": 0}


def hold_out(hold: TreatmentHold, asset: Asset | None = None, today=None) -> dict:
    state = hold_state(hold, today)
    return {
        "id": hold.id,
        "asset_id": hold.asset_id,
        "asset_name": asset.name if asset else "",
        "asset_code": asset.code if asset else "",
        "product_name": hold.product_name,
        "reason": hold.reason,
        "treated_on": hold.treated_on,
        "output_type": hold.output_type,
        "release_date": hold.release_date,
        "release_source": hold.release_source,
        "note": hold.note,
        "released_at": hold.released_at,
        "released_by": hold.released_by,
        "release_review_note": hold.release_review_note,
        "created_at": hold.created_at,
        **state,
    }


async def lock_assets(session: AsyncSession, asset_ids) -> None:
    """Lock source animals in one order (by id) so a sale and a new hold cannot cross."""
    ids = sorted({uuid.UUID(str(x)) for x in asset_ids if x})
    if ids:
        await session.execute(
            select(Asset.id).where(Asset.id.in_(ids)).order_by(Asset.id).with_for_update()
        )


async def _asset(session: AsyncSession, asset_id) -> Asset:
    asset = await session.get(Asset, asset_id)
    if not asset or asset.deleted_at is not None:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "no such item")
    return asset


def _validate_dates(treated_on, release_date) -> None:
    if release_date is not None and release_date < treated_on:
        raise HTTPException(
            status.HTTP_422_UNPROCESSABLE_CONTENT, "release_date is before treated_on"
        )


async def create_hold(session: AsyncSession, body, actor) -> tuple[TreatmentHold, Asset]:
    await lock_assets(session, [body.asset_id])
    asset = await _asset(session, body.asset_id)
    _validate_dates(body.treated_on, body.release_date)
    clean = {
        "product_name": body.product_name.strip(),
        "reason": body.reason.strip(),
        "output_type": body.output_type.strip(),
        "release_source": body.release_source.strip(),
        "note": (body.note or "").strip() or None,
    }
    await idem.lock_id(session, "treatment_hold", body.id)
    if body.id is not None:
        existing = await session.get(TreatmentHold, body.id)
        if existing is not None:
            if (
                existing.deleted_at is not None
                or existing.asset_id != body.asset_id
                or existing.product_name != clean["product_name"]
                or existing.reason != clean["reason"]
                or existing.treated_on != body.treated_on
                or existing.output_type != clean["output_type"]
                or existing.release_date != body.release_date
                or existing.release_source != clean["release_source"]
                or (existing.note or None) != clean["note"]
            ):
                raise idem.conflict("treatment hold")
            return existing, asset
    hold = TreatmentHold(
        id=body.id or uuid.uuid4(),
        asset_id=body.asset_id,
        product_name=body.product_name.strip(),
        reason=body.reason.strip(),
        treated_on=body.treated_on,
        output_type=body.output_type.strip(),
        release_date=body.release_date,
        release_source=body.release_source.strip(),
        note=(body.note or "").strip() or None,
        created_by=getattr(actor, "id", None),
    )
    if not hold.product_name or not hold.reason or not hold.output_type or not hold.release_source:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "required treatment hold field is empty")
    session.add(hold)
    await session.flush()
    return hold, asset


async def update_hold(session: AsyncSession, hold: TreatmentHold, changes: dict) -> tuple[TreatmentHold, Asset]:
    await lock_assets(session, [hold.asset_id])
    await session.refresh(hold)
    if hold.deleted_at is not None:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "no such treatment hold")
    if hold.released_at is not None:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "released treatment holds cannot be edited")
    asset = await _asset(session, hold.asset_id)
    treated_on = changes.get("treated_on", hold.treated_on)
    release_date = changes.get("release_date", hold.release_date)
    _validate_dates(treated_on, release_date)
    for key, value in changes.items():
        if value is None and key in ("product_name", "reason", "treated_on", "output_type", "release_source"):
            raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, f"{key} cannot be empty")
        if isinstance(value, str):
            value = value.strip()
            if key in ("product_name", "reason", "output_type", "release_source") and not value:
                raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, f"{key} cannot be empty")
            if key == "note" and not value:
                value = None
        setattr(hold, key, value)
    return hold, asset


async def release_hold(session: AsyncSession, hold: TreatmentHold, body, actor) -> tuple[TreatmentHold, Asset]:
    await lock_assets(session, [hold.asset_id])
    await session.refresh(hold)
    if hold.deleted_at is not None:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "no such treatment hold")
    note = (body.review_note or "").strip()
    if len(note) < 3:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "review_note must describe the safe review")
    if hold.released_at is not None:
        if hold.release_review_note == note:
            # The same release sent twice (retry) returns the released hold.
            asset = await _asset(session, hold.asset_id)
            return hold, asset
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "treatment hold is already released")
    today = local_today()
    if hold.release_date is not None and today < hold.release_date and not body.override_early:
        raise HTTPException(
            status.HTTP_422_UNPROCESSABLE_CONTENT,
            f"release date {hold.release_date.isoformat()} has not been reached; "
            "use override_early with a review note to release early",
        )
    hold.released_at = datetime.now(UTC)
    hold.released_by = getattr(actor, "id", None)
    hold.release_review_note = note
    asset = await _asset(session, hold.asset_id)
    await resolve_hold_alerts(session, hold.asset_id)
    return hold, asset


async def list_holds(
    session: AsyncSession, *, asset_id=None, active_only: bool = True
) -> list[dict]:
    stmt = (
        select(TreatmentHold, Asset)
        .join(Asset, Asset.id == TreatmentHold.asset_id)
        .where(TreatmentHold.deleted_at.is_(None))
        .order_by(TreatmentHold.treated_on.desc(), TreatmentHold.created_at.desc())
    )
    if asset_id is not None:
        stmt = stmt.where(TreatmentHold.asset_id == asset_id)
    rows = (await session.execute(stmt)).all()
    today = local_today()
    out = []
    for hold, asset in rows:
        state = hold_state(hold, today)
        if active_only and not state["blocking"]:
            continue
        out.append(hold_out(hold, asset, today))
    return out


def _blocking_message(rows, context: str) -> str:
    parts = []
    for hold, asset in rows:
        if hold.release_date is None:
            release = "release date unknown (safe review required)"
        else:
            release = f"release date {hold.release_date.isoformat()}"
        parts.append(
            f"{asset.name}: {hold.product_name} for {hold.output_type} ({release}, source: {hold.release_source[:80]})"
        )
    return f"treatment hold blocks {context} — " + "; ".join(parts[:5])


async def assert_no_holds(session: AsyncSession, asset_ids, context: str = "this record") -> None:
    ids = [aid for aid in asset_ids if aid is not None]
    if not ids:
        return
    rows = (
        await session.execute(
            select(TreatmentHold, Asset)
            .join(Asset, Asset.id == TreatmentHold.asset_id)
            .where(
                TreatmentHold.asset_id.in_(ids),
                TreatmentHold.deleted_at.is_(None),
                TreatmentHold.released_at.is_(None),
            )
            .order_by(TreatmentHold.treated_on.desc())
        )
    ).all()
    if rows:
        raise HTTPException(status.HTTP_409_CONFLICT, _blocking_message(rows, context))


async def _log_asset_ids(session: AsyncSession, log) -> set:
    asset_ids: set = set()
    if getattr(log, "primary_asset_id", None) is not None:
        asset_ids.add(log.primary_asset_id)
    for asset in getattr(log, "assets", None) or []:
        asset_ids.add(asset.id)
    # Always include the stored links: an in-memory list can be incomplete.
    linked = (
        await session.execute(select(log_assets.c.asset_id).where(log_assets.c.log_id == log.id))
    ).scalars().all()
    asset_ids.update(linked)
    return asset_ids


async def guard_log(session: AsyncSession, log, _user) -> None:
    """Keep a sale/slaughter/harvest record made during a hold, flag it, raise Needs you.

    C1/B2.1: a phone must never lose its record because of a hold. The record is
    stored with a ``hold_review`` flag, an open alert asks the owner to review,
    and the sale/harvest still cannot go through the normal sale form (that path
    calls ``assert_no_holds`` directly).
    """
    if getattr(log, "type", None) not in BLOCKING_LOG_TYPES:
        return
    asset_ids = await _log_asset_ids(session, log)
    if not asset_ids:
        return
    rows = (
        await session.execute(
            select(TreatmentHold, Asset)
            .join(Asset, Asset.id == TreatmentHold.asset_id)
            .where(
                TreatmentHold.asset_id.in_(asset_ids),
                TreatmentHold.deleted_at.is_(None),
                TreatmentHold.released_at.is_(None),
            )
            .order_by(TreatmentHold.treated_on.desc())
        )
    ).all()
    if not rows:
        return
    now = datetime.now(UTC)
    details = dict(getattr(log, "details", None) or {})
    previous = details.get("hold_review") if isinstance(details.get("hold_review"), dict) else {}
    details["hold_review"] = {
        "recorded_during_hold": True,
        "hold_ids": sorted({str(hold.id) for hold, _asset in rows}),
        "products": sorted({hold.product_name for hold, _asset in rows}),
        "output_types": sorted({hold.output_type for hold, _asset in rows}),
        "flagged_at": now.isoformat(),
        "disposition": previous.get("disposition") or None,
    }
    log.details = details
    for asset_id in asset_ids:
        asset_rows = [(hold, asset) for hold, asset in rows if hold.asset_id == asset_id]
        if not asset_rows:
            continue
        serial = f"hold:{asset_id}"
        message = _blocking_message(asset_rows, "records made during a hold")
        # Concurrent syncs can leave more than one open alert: keep the newest
        # and close the extras instead of failing every later record.
        open_rows = list(
            (
                await session.execute(
                    select(Alert)
                    .where(
                        Alert.device_serial == serial,
                        Alert.point == "treatment_hold",
                        Alert.resolved_at.is_(None),
                    )
                    .order_by(Alert.triggered_at.desc(), Alert.id.desc())
                )
            ).scalars()
        )
        open_alert = open_rows[0] if open_rows else None
        for extra_alert in open_rows[1:]:
            extra_alert.resolved_at = now
        if open_alert is None:
            session.add(
                Alert(
                    device_serial=serial,
                    point="treatment_hold",
                    severity="warning",
                    message=message,
                    triggered_at=now,
                )
            )
        else:
            open_alert.message = message
    await session.flush()


async def resolve_hold_alerts(session: AsyncSession, asset_id) -> None:
    """Close the Needs-you alerts for an item once no unreleased hold is left."""
    remaining = (
        await session.execute(
            select(TreatmentHold.id).where(
                TreatmentHold.asset_id == asset_id,
                TreatmentHold.deleted_at.is_(None),
                TreatmentHold.released_at.is_(None),
            )
        )
    ).first()
    if remaining is not None:
        return
    # Held harvests still waiting for a person's decision keep the alert open.
    waiting = await session.scalar(
        text(
            "SELECT count(*) FROM harvest_credits h WHERE h.disposition IS NULL "
            "AND (h.asset_id = :a OR h.source_asset_ids @> to_jsonb(ARRAY[:t]::text[])) "
            "AND EXISTS (SELECT 1 FROM treatment_holds th WHERE th.asset_id = :a "
            "AND th.treated_on <= h.day AND th.deleted_at IS NULL)"
        ),
        {"a": asset_id, "t": str(asset_id)},
    )
    if waiting:
        return
    now = datetime.now(UTC)
    alerts = (
        await session.execute(
            select(Alert).where(
                Alert.device_serial == f"hold:{asset_id}",
                Alert.point == "treatment_hold",
                Alert.resolved_at.is_(None),
            )
        )
    ).scalars().all()
    for alert in alerts:
        alert.resolved_at = now
    await session.flush()
