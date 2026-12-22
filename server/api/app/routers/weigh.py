"""Weighing samples (M4.3/I15): count + total -> average, units and trend history."""

import uuid
from datetime import date
from decimal import ROUND_HALF_UP, Decimal

from fastapi import APIRouter, HTTPException, Query, status
from sqlalchemy import select

from ..auth import CurrentUser, Manager
from ..db import SessionLocal
from ..models import Asset

from ..models import WeighSample
from ..schemas import WeighSampleIn, WeighSampleOut
from app.services import idempotency as idem
from ..services import audit as audit_svc

router = APIRouter(prefix="/api", tags=["weigh"])

# Old clients send no id: derive one from the content so a retry cannot save twice.
SENDER_NS = uuid.UUID("8f3f1a52-2c4d-4c8b-9e2a-6a1c0d5b7e11")
QTY = Decimal("0.001")


@router.post("/weigh-samples", response_model=WeighSampleOut, status_code=201)
async def create_weigh_sample(body: WeighSampleIn, actor: Manager) -> WeighSample:
    async with SessionLocal() as session:
        asset = await session.get(Asset, body.asset_id)
        if asset is None or asset.deleted_at is not None:
            raise HTTPException(status.HTTP_404_NOT_FOUND, "no such item")
        count = int(body.sample_count)
        if count <= 0:
            raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "sample count must be more than zero")
        total = Decimal(str(body.total_weight)).quantize(QTY, rounding=ROUND_HALF_UP)
        if total <= 0:
            raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "total weight must be more than zero")
        unit = body.unit.strip()
        if not unit:
            raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "unit is required")
        avg = (total / Decimal(count)).quantize(QTY, rounding=ROUND_HALF_UP)
        clean_note = (body.note or "").strip() or None
        record_id = body.id or uuid.uuid5(
            SENDER_NS, f"weigh:{body.asset_id}:{body.day}:{count}:{total}:{unit}:{clean_note}"
        )
        await idem.lock_id(session, "weigh_sample", record_id)
        if True:
            existing = await session.get(WeighSample, record_id)
            if existing is not None:
                if (
                    existing.asset_id != body.asset_id
                    or existing.day != body.day
                    or existing.sample_count != count
                    or Decimal(str(existing.total_weight)) != total
                    or existing.unit != unit
                    or (existing.note or None) != clean_note
                ):
                    raise idem.conflict("weighing sample")
                return existing
        row = WeighSample(
            id=record_id,
            asset_id=body.asset_id,
            day=body.day,
            sample_count=count,
            total_weight=total,
            avg_weight=avg,
            unit=unit,
            note=clean_note,
            created_by=actor.id,
        )
        session.add(row)
        await session.flush()
        await audit_svc.write(
            session, actor, "weigh_sample", str(row.id), "create",
            after={
                "asset_id": str(row.asset_id),
                "sample_count": row.sample_count,
                "total_weight": str(total),
                "avg_weight": str(avg),
                "unit": unit,
            },
        )
        await session.commit()
        await session.refresh(row)
        return row


@router.get("/weigh-samples", response_model=list[WeighSampleOut])
async def list_weigh_samples(
    _: CurrentUser,
    asset_id: str | None = None,
    start: date | None = None,
    end: date | None = None,
    limit: int = Query(default=200, le=1000),
) -> list[WeighSample]:
    async with SessionLocal() as session:
        stmt = select(WeighSample)
        if asset_id:
            try:
                import uuid as _uuid

                stmt = stmt.where(WeighSample.asset_id == _uuid.UUID(asset_id))
            except ValueError as exc:
                raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "invalid asset_id") from exc
        if start:
            stmt = stmt.where(WeighSample.day >= start)
        if end:
            stmt = stmt.where(WeighSample.day <= end)
        rows = list(
            (await session.execute(stmt.order_by(WeighSample.day.desc(), WeighSample.created_at.desc()).limit(max(1, limit))))
            .scalars().all()
        )
        return list(reversed(rows))
