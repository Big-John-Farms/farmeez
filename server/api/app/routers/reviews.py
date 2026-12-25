"""Please check: records that are kept while their money waits for a decision."""

import uuid
from decimal import Decimal

from fastapi import APIRouter
from sqlalchemy.ext.asyncio import AsyncSession

from ..auth import Manager
from ..db import SessionLocal
from ..models import Asset, Log, User
from ..schemas import ReviewOut
from ..services import audit, events, money_gate
from ..services import money as money_svc

router = APIRouter(prefix="/api/reviews", tags=["reviews"])


async def _out(session: AsyncSession, log: Log) -> ReviewOut:
    review = money_gate.review_of(log)
    asset = await session.get(Asset, log.primary_asset_id) if log.primary_asset_id else None
    person = await session.get(User, log.created_by) if log.created_by else None
    direction = (log.details or {}).get("cash_direction")
    return ReviewOut(
        log_id=log.id,
        reason=review.get("reason") or money_gate.HELD,
        state=review["state"],
        type=log.type,
        title=log.title,
        notes=log.notes,
        timestamp=log.timestamp,
        amount=money_gate.amount_of(log),
        direction=direction if direction in ("in", "out") else ("in" if log.type == "sale" else "out"),
        asset_id=asset.id if asset else None,
        asset_name=asset.name if asset else None,
        asset_name_th=asset.name_th if asset else None,
        recorded_by=person.display_name if person else None,
        other_amount=await money_gate.other_amount(session, log),
    )


@router.get("", response_model=list[ReviewOut])
async def list_reviews(_: Manager) -> list[ReviewOut]:
    async with SessionLocal() as session:
        return [await _out(session, log) for log in await money_gate.waiting_logs(session)]


async def _audit(session: AsyncSession, actor, log: Log, action: str) -> None:
    await audit.write(
        session, actor, "log", str(log.id), action,
        after={"reason": money_gate.review_of(log).get("reason"), "amount": str(money_gate.amount_of(log))},
    )


@router.post("/{log_id}/approve", response_model=ReviewOut)
async def approve(log_id: uuid.UUID, actor: Manager) -> ReviewOut:
    async with SessionLocal() as session:
        log, changed = await money_gate.approve(session, log_id, actor)
        if changed:
            await _audit(session, actor, log, "money_approved")
        # Books the money and commits it together with the decision.
        if money_gate.amount_of(log) > Decimal("0"):
            await money_svc.sync_log_cash(session, log)
        await session.commit()
        out = await _out(session, log)
    events.broadcast("log", {"id": log_id})
    return out


@router.post("/{log_id}/reject", response_model=ReviewOut)
async def reject(log_id: uuid.UUID, actor: Manager) -> ReviewOut:
    async with SessionLocal() as session:
        log, changed, earlier = await money_gate.reject(session, log_id, actor)
        if changed:
            await _audit(session, actor, log, "money_rejected")
        if earlier is not None:
            await money_svc.sync_log_cash(session, earlier)
        await session.commit()
        out = await _out(session, log)
    events.broadcast("log", {"id": log_id})
    return out
