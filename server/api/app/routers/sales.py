"""Harvest credits and sales API (M5.1/I16)."""

import uuid
from datetime import date

from fastapi import APIRouter, HTTPException, Query, Response, status
from sqlalchemy import select

from ..auth import Manager
from ..db import SessionLocal
from ..extensions import hooks

from ..models import HarvestCredit, Log, Sale
from ..schemas import (
    HarvestDispositionIn,
    HarvestHoldAckIn,
    HarvestIn,
    HarvestOut,
    SaleIn,
    SaleOut,
)
from ..services import audit as audit_svc
from ..services import sale_receipt_pdf as receipt_pdf
from ..services import sales as svc
from ..services import treatment_holds as holds_svc

router = APIRouter(prefix="/api", tags=["sales"])


@router.get("/harvests", response_model=list[HarvestOut])
async def list_harvests(_: Manager) -> list[dict]:
    async with SessionLocal() as session:
        rows = (
            await session.execute(
                select(HarvestCredit)
                .where(HarvestCredit.deleted_at.is_(None))
                .order_by(HarvestCredit.day.desc(), HarvestCredit.created_at.desc())
            )
        ).scalars().all()
        # Load the source harvest logs once so harvest_out reads them from the
        # session identity map instead of one query per row.
        log_ids = {h.log_id for h in rows if h.log_id is not None}
        if log_ids:
            await session.execute(select(Log).where(Log.id.in_(log_ids)))
        return [await svc.harvest_out(session, h) for h in rows]


@router.post("/harvests", response_model=HarvestOut, status_code=201)
async def create_harvest(body: HarvestIn, actor: Manager) -> dict:
    async with SessionLocal() as session:
        harvest = await svc.create_harvest(session, body, actor)
        out = await svc.harvest_out(session, harvest)
        await audit_svc.write(
            session, actor, "harvest_credit", str(harvest.id), "create",
            after={
                "asset_id": str(harvest.asset_id) if harvest.asset_id else None,
                "log_id": str(harvest.log_id) if harvest.log_id else None,
                "product_name": harvest.product_name,
                "unit": harvest.unit,
                "quantity": str(harvest.quantity),
            },
        )
        await session.commit()
        return out


@router.post("/harvests/{harvest_id}/hold-ack", response_model=HarvestOut)
async def acknowledge_hold_collection(harvest_id: uuid.UUID, body: HarvestHoldAckIn, actor: Manager) -> dict:
    async with SessionLocal() as session:
        harvest = await session.get(HarvestCredit, harvest_id)
        if harvest is None or harvest.deleted_at is not None:
            raise HTTPException(status.HTTP_404_NOT_FOUND, "no such harvest credit")
        harvest = await svc.acknowledge_hold_collection(session, harvest, body.note, actor)
        await audit_svc.write(
            session, actor, "harvest_credit", str(harvest.id), "hold_ack",
            after={"note": harvest.hold_ack_note, "at": harvest.hold_ack_at.isoformat()},
        )
        await session.commit()
        if harvest.asset_id is not None:
            await holds_svc.resolve_hold_alerts(session, harvest.asset_id)
            await session.commit()
        out = await svc.harvest_out(session, harvest)
    return out


@router.post("/harvests/{harvest_id}/disposition", response_model=HarvestOut)
async def set_harvest_disposition(harvest_id: uuid.UUID, body: HarvestDispositionIn, actor: Manager) -> dict:
    async with SessionLocal() as session:
        harvest = await session.get(HarvestCredit, harvest_id)
        if harvest is None or harvest.deleted_at is not None:
            raise HTTPException(status.HTTP_404_NOT_FOUND, "no such harvest credit")
        harvest = await svc.set_harvest_disposition(session, harvest, body.disposition, body.note, actor)
        await audit_svc.write(
            session, actor, "harvest_credit", str(harvest.id), "disposition",
            after={"disposition": harvest.disposition, "note": harvest.disposition_note},
        )
        await session.commit()
        if harvest.asset_id is not None:
            await holds_svc.resolve_hold_alerts(session, harvest.asset_id)
            await session.commit()
        out = await svc.harvest_out(session, harvest)
    return out


@router.get("/sales", response_model=list[SaleOut])
async def list_sales(_: Manager) -> list[dict]:
    async with SessionLocal() as session:
        rows = (
            await session.execute(select(Sale).where(Sale.deleted_at.is_(None)).order_by(Sale.day.desc(), Sale.created_at.desc()))
        ).scalars().all()
        return [await svc.sale_out(session, s) for s in rows]


@router.post("/sales", response_model=SaleOut, status_code=201)
async def create_sale(body: SaleIn, actor: Manager) -> dict:
    async with SessionLocal() as session:
        sale, harvest = await svc.create_sale(session, body, actor)
        sale.created_by = actor.id
        await session.flush()
        out = await svc.sale_out(session, sale, harvest)
        for hook in hooks.sale_created:
            await hook(session, sale, actor)
        await audit_svc.write(
            session, actor, "sale", str(sale.id), "create",
            after={
                "harvest_id": str(sale.harvest_id),
                "customer": sale.customer,
                "quantity": str(sale.quantity),
                "unit_price": str(sale.unit_price),
                "receipt": sale.receipt,
                "receipt_photo_id": str(sale.receipt_photo_id) if sale.receipt_photo_id else None,
            },
        )
        await session.commit()
        return out


@router.post("/sales/convert-old")
async def convert_old_sales(actor: Manager, dry_run: bool = True) -> dict:
    """Link old sale records to one Sale each, using the existing cash entry.

    Dry run by default: it reports what it would do and writes nothing.
    """
    async with SessionLocal() as session:
        result = await svc.convert_old_sales(session, dry_run=dry_run)
        if not dry_run and result["linked"]:
            await audit_svc.write(
                session, actor, "sale", "convert-old", "convert",
                after={"linked": result["linked"]},
            )
            await session.commit()
    return result


@router.get("/sales/{sale_id}", response_model=SaleOut)
async def get_sale(sale_id: uuid.UUID, _: Manager) -> dict:
    async with SessionLocal() as session:
        sale = await session.get(Sale, sale_id)
        if sale is None or sale.deleted_at is not None:
            raise HTTPException(status.HTTP_404_NOT_FOUND, "no such sale")
        return await svc.sale_out(session, sale)


@router.get("/sales/{sale_id}/receipt.pdf")
async def get_sale_receipt(sale_id: uuid.UUID, _: Manager, lang: str = Query("en")) -> Response:
    async with SessionLocal() as session:
        sale = await session.get(Sale, sale_id)
        if sale is None or sale.deleted_at is not None:
            raise HTTPException(status.HTTP_404_NOT_FOUND, "no such sale")
        pdf = await receipt_pdf.sale_receipt_pdf(session, sale, lang="th" if lang == "th" else "en")
        name = f"receipt-{str(sale.id)[:8]}.pdf"
    return Response(
        content=pdf,
        media_type="application/pdf",
        headers={"Content-Disposition": f'inline; filename="{name}"'},
    )
