"""Treatment holds API: documented withholding + safe release."""

import uuid
from datetime import UTC, datetime

from fastapi import APIRouter, HTTPException, Query, status

from ..auth import CurrentUser, Manager
from ..db import SessionLocal
from ..models import TreatmentHold

from ..schemas import (
    TreatmentHoldIn,
    TreatmentHoldOut,
    TreatmentHoldReleaseIn,
    TreatmentHoldUpdate,
)
from ..services import audit as audit_svc
from ..services import treatment_holds as svc
from ..services.farm_day import farm_day

router = APIRouter(prefix="/api", tags=["treatment_holds"])


@router.get("/treatment-holds", response_model=list[TreatmentHoldOut])
async def list_treatment_holds(
    _: CurrentUser,
    asset_id: uuid.UUID | None = Query(default=None),
    active_only: bool = Query(default=True),
) -> list[dict]:
    async with SessionLocal() as session:
        return await svc.list_holds(session, asset_id=asset_id, active_only=active_only)


@router.get("/treatment-holds/{hold_id}", response_model=TreatmentHoldOut)
async def get_treatment_hold(hold_id: uuid.UUID, _: CurrentUser) -> dict:
    async with SessionLocal() as session:
        hold = await session.get(TreatmentHold, hold_id)
        if not hold or hold.deleted_at is not None:
            raise HTTPException(status.HTTP_404_NOT_FOUND, "no such treatment hold")
        asset = await svc._asset(session, hold.asset_id)
        return svc.hold_out(hold, asset)


@router.post("/treatment-holds", response_model=TreatmentHoldOut, status_code=201)
async def create_treatment_hold(body: TreatmentHoldIn, actor: Manager) -> dict:
    async with SessionLocal() as session:
        hold, asset = await svc.create_hold(session, body, actor)
        await audit_svc.write(
            session, actor, "treatment_hold", str(hold.id), "create",
            after={
                "asset_id": str(hold.asset_id),
                "product_name": hold.product_name,
                "treated_on": str(hold.treated_on),
                "output_type": hold.output_type,
                "release_date": str(hold.release_date) if hold.release_date else None,
                "release_source": hold.release_source,
            },
        )
        await session.commit()
        await session.refresh(hold)
        out = svc.hold_out(hold, asset)
    return out


@router.patch("/treatment-holds/{hold_id}", response_model=TreatmentHoldOut)
async def update_treatment_hold(hold_id: uuid.UUID, body: TreatmentHoldUpdate, actor: Manager) -> dict:
    async with SessionLocal() as session:
        hold = await session.get(TreatmentHold, hold_id)
        if not hold:
            raise HTTPException(status.HTTP_404_NOT_FOUND, "no such treatment hold")
        changes = body.model_dump(exclude_unset=True)
        change_reason = changes.pop("release_change_reason", None)
        old_release = hold.release_date
        new_release = changes.get("release_date", old_release)
        shorten_reason = svc.require_release_change_reason(old_release, new_release, change_reason)
        before = {
            "product_name": hold.product_name,
            "reason": hold.reason,
            "treated_on": str(hold.treated_on),
            "output_type": hold.output_type,
            "release_date": str(hold.release_date) if hold.release_date else None,
            "release_source": hold.release_source,
        }
        hold, asset = await svc.update_hold(session, hold, changes, change_reason=change_reason)
        after = {
            "product_name": hold.product_name,
            "reason": hold.reason,
            "treated_on": str(hold.treated_on),
            "output_type": hold.output_type,
            "release_date": str(hold.release_date) if hold.release_date else None,
            "release_source": hold.release_source,
        }
        if shorten_reason:
            after["release_change"] = svc.release_change_audit(old_release, hold.release_date, shorten_reason)
        await audit_svc.write(
            session, actor, "treatment_hold", str(hold.id), "update",
            before=before,
            after=after,
        )
        await session.commit()
        await session.refresh(hold)
        out = svc.hold_out(hold, asset)
    return out


@router.post("/treatment-holds/{hold_id}/release", response_model=TreatmentHoldOut)
async def release_treatment_hold(
    hold_id: uuid.UUID, body: TreatmentHoldReleaseIn, actor: Manager
) -> dict:
    async with SessionLocal() as session:
        hold = await session.get(TreatmentHold, hold_id)
        if not hold:
            raise HTTPException(status.HTTP_404_NOT_FOUND, "no such treatment hold")
        old_release = hold.release_date
        hold, asset = await svc.release_hold(session, hold, body, actor)
        was_early = bool(
            old_release is not None
            and hold.released_at is not None
            and farm_day(hold.released_at) < old_release
        )
        after = {
            "release_review_note": hold.release_review_note,
            "released_at": hold.released_at.isoformat() if hold.released_at else None,
            "release_date": hold.release_date.isoformat() if hold.release_date else None,
            "was_early": was_early,
        }
        if was_early:
            reason = (getattr(body, "reason", None) or "").strip()
            after["release_change"] = {
                "old_release_date": old_release.isoformat(),
                "new_release_date": None,
                "reason": svc.RELEASE_REASONS.get(reason, reason),
                "said_by": (getattr(body, "said_by", None) or "").strip() or None,
            }
        await audit_svc.write(
            session, actor, "treatment_hold", str(hold.id), "release",
            before={"release_date": old_release.isoformat() if old_release else None},
            after=after,
        )
        await session.commit()
        await session.refresh(hold)
        out = svc.hold_out(hold, asset)
    return out


@router.delete("/treatment-holds/{hold_id}", status_code=204)
async def delete_treatment_hold(hold_id: uuid.UUID, actor: Manager) -> None:
    async with SessionLocal() as session:
        hold = await session.get(TreatmentHold, hold_id)
        if not hold or hold.deleted_at is not None:
            raise HTTPException(status.HTTP_404_NOT_FOUND, "no such treatment hold")
        if hold.released_at is None:
            # Deleting an active hold would silently unblock sale/slaughter/harvest.
            raise HTTPException(
                status.HTTP_422_UNPROCESSABLE_CONTENT,
                "release the treatment hold with a review note before deleting it",
            )
        hold.deleted_at = datetime.now(UTC)
        await svc.resolve_hold_alerts(session, hold.asset_id)
        await audit_svc.write(
            session, actor, "treatment_hold", str(hold.id), "delete",
            before={"product_name": hold.product_name, "asset_id": str(hold.asset_id)},
        )
        await session.commit()
