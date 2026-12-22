"""Harvest credits and simple sales (M5.1/I16).

Harvest credits keep the source log/asset provenance, and sales draw down the
remaining units. A sale is money received: it makes exactly one money-in entry,
linked from the sale, so a retry or a double tap never counts it twice.
"""

from __future__ import annotations

import copy
import uuid
from datetime import UTC, datetime
from zoneinfo import ZoneInfo
from decimal import ROUND_HALF_UP, Decimal

from fastapi import HTTPException, status
from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from ..config import get_settings
from ..extensions import hooks
from ..models import Asset, CashEntry, Category, HarvestCredit, Log, Photo, Sale, log_assets

from app.services import idempotency as idem
from . import stock as stock_svc
from . import sync as sync_svc
from . import treatment_holds as holds

QTY = Decimal("0.001")
CENT = Decimal("0.01")
ZERO = Decimal("0")


def dec(value) -> Decimal:
    return Decimal(str(value or 0))


def q3(value) -> Decimal:
    return dec(value).quantize(QTY, rounding=ROUND_HALF_UP)


def money(value) -> Decimal:
    return dec(value).quantize(CENT, rounding=ROUND_HALF_UP)


def _clean_text(value, field: str, min_len: int = 1) -> str:
    text = (value or "").strip()
    if len(text) < min_len:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, f"{field} is required")
    return text


async def sold_quantity(session: AsyncSession, harvest_id: uuid.UUID) -> Decimal:
    sales = (
        await session.execute(select(Sale).where(Sale.harvest_id == harvest_id, Sale.deleted_at.is_(None)))
    ).scalars().all()
    total = ZERO
    for sale in sales:
        units = dec(sale.quantity)
        for hook in hooks.sale_units:
            units = await hook(session, sale, units)
        total += units
    return q3(total)


def _farm_date(value) -> "datetime.date":
    """The farm's calendar day for an instant (same zone as local_today)."""
    return value.astimezone(ZoneInfo(get_settings().timezone)).date()


def _hold_covers(hold, day, collected_at=None) -> bool:
    """Did this hold cover the given day?

    One rule everywhere: a hold blocks from treated_on until a person releases
    it. A passed release date releases nothing, and a deleted hold that was
    never released keeps blocking until a person reviews it. On the release day
    the time the produce was collected decides; an unknown time is blocked.
    """
    if hold.treated_on > day:
        return False
    if hold.released_at is None:
        return True  # blocks until a person releases it
    end = _farm_date(hold.released_at)
    if day > end:
        return False
    if day < end:
        return True
    # Same farm day as the release: the collection time decides, never storage time.
    return collected_at is None or collected_at <= hold.released_at


def _cover_is_ambiguous(hold, day, collected_at) -> bool:
    """Release-day cover with no known collection time: a person may state it."""
    return (
        hold.released_at is not None
        and day == _farm_date(hold.released_at)
        and collected_at is None
    )


async def harvest_collected_at(session: AsyncSession, harvest: HarvestCredit):
    """When the work was collected (from the phone record), never when it was stored."""
    if harvest.log_id is None:
        return None
    log = await session.get(Log, harvest.log_id)
    return getattr(log, "timestamp", None) if log is not None else None


async def harvest_source_ids(harvest: HarvestCredit) -> list:
    ids = [str(x) for x in (harvest.source_asset_ids or [])]
    if harvest.asset_id is not None and str(harvest.asset_id) not in ids:
        ids.append(str(harvest.asset_id))
    return ids


async def harvest_covering_holds(session: AsyncSession, harvest: HarvestCredit) -> list:
    ids = await harvest_source_ids(harvest)
    if not ids:
        return []
    rows = (
        await session.execute(
            select(holds.TreatmentHold).where(
                holds.TreatmentHold.asset_id.in_([uuid.UUID(x) for x in ids]),
                holds.TreatmentHold.treated_on <= harvest.day,
            ).order_by(holds.TreatmentHold.treated_on)
        )
    ).scalars().all()
    collected_at = await harvest_collected_at(session, harvest)
    return [hold for hold in rows if _hold_covers(hold, harvest.day, collected_at)]


async def harvest_state(session: AsyncSession, harvest: HarvestCredit) -> dict:
    covering = await harvest_covering_holds(session, harvest)
    collected_at = await harvest_collected_at(session, harvest)
    ambiguous = [h for h in covering if _cover_is_ambiguous(h, harvest.day, collected_at)]
    definite = [h for h in covering if h not in ambiguous]
    ack = harvest.hold_ack_at
    # A statement only covers the holds that existed and were released when it
    # was made; a hold added later needs a new statement.
    acknowledged = ack is not None and all(
        h.created_at is not None and h.created_at <= ack and h.released_at is not None and h.released_at <= ack
        for h in ambiguous
    )
    open_now = [h for h in covering if h.released_at is None and h.deleted_at is None]
    return {
        "covering": covering,
        "ambiguous": ambiguous,
        "definite": definite,
        "acknowledged": acknowledged,
        "open_now": open_now,
        "collected_at": collected_at,
    }


def harvest_block_reason(harvest: HarvestCredit, state: dict) -> str | None:
    if harvest.asset_id is None:
        return "this harvest has no item; choose the item before selling it"
    if harvest.disposition is not None:
        word = "thrown away" if harvest.disposition == "discarded" else "kept apart"
        return f"this harvest was marked {word} after a treatment hold; it cannot be sold"
    if state["open_now"]:
        names = ", ".join(sorted({h.product_name for h in state["open_now"]})[:3])
        return f"this item is under a treatment hold now ({names}); release it before selling"
    if state["definite"]:
        names = ", ".join(sorted({h.product_name for h in state["definite"]})[:3])
        return (
            f"this harvest was collected during a treatment hold ({names}); "
            "review it and record a disposition before selling"
        )
    if state["ambiguous"] and not state["acknowledged"]:
        names = ", ".join(sorted({h.product_name for h in state["ambiguous"]})[:3])
        return (
            f"this harvest was collected on the release day of a hold ({names}) and the time is unknown; "
            "a person must state it was collected after the release"
        )
    return None


async def harvest_out(session: AsyncSession, harvest: HarvestCredit) -> dict:
    sold = await sold_quantity(session, harvest.id)
    total = q3(harvest.quantity)
    state = await harvest_state(session, harvest)
    held = [str(h.id) for h in state["covering"]]
    reason = harvest_block_reason(harvest, state)
    sellable = reason is None
    return {
        "held": bool(held),
        "hold_ids": held,
        "hold_ack_at": harvest.hold_ack_at,
        "hold_ack_by": harvest.hold_ack_by,
        "hold_ack_note": harvest.hold_ack_note,
        "sellable": sellable,
        "sellable_quantity": q3(total - sold) if sellable else ZERO,
        "disposition": harvest.disposition,
        "disposition_note": harvest.disposition_note,
        "disposition_at": harvest.disposition_at,
        "source_asset_ids": [uuid.UUID(x) for x in await harvest_source_ids(harvest)],
        "id": harvest.id,
        "asset_id": harvest.asset_id,
        "log_id": harvest.log_id,
        "product_name": harvest.product_name,
        "unit": harvest.unit,
        "quantity": total,
        "sold_quantity": sold,
        "remaining_quantity": q3(total - sold),
        "day": harvest.day,
        "note": harvest.note,
        "created_at": harvest.created_at,
    }


async def create_harvest(session: AsyncSession, body, actor=None) -> HarvestCredit:
    if body.asset_id is None and body.log_id is None:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "asset_id or log_id is required")
    source_ids: set = set()
    primary = None
    if body.log_id is not None:
        log = await session.get(Log, body.log_id)
        if log is None or log.deleted_at is not None or log.type != "harvest":
            raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "log_id must be a harvest record")
        if log.primary_asset_id is not None:
            primary = log.primary_asset_id
            source_ids.add(log.primary_asset_id)
        linked = (
            await session.execute(select(log_assets.c.asset_id).where(log_assets.c.log_id == log.id))
        ).scalars().all()
        source_ids.update(linked)
        if body.asset_id is not None and body.asset_id not in source_ids:
            raise HTTPException(
                status.HTTP_422_UNPROCESSABLE_CONTENT, "asset_id is not linked to this harvest record"
            )
    if body.asset_id is not None:
        source_ids.add(body.asset_id)
        primary = body.asset_id
    # One animal is shown on the credit, but every linked item stays on record so
    # a hold on any of them is checked; an ambiguous record with no item is kept
    # but never shown as sellable.
    asset_id = primary or (min(source_ids, key=str) if source_ids else None)
    if asset_id is not None:
        asset = await session.get(Asset, asset_id)
        if asset is None or asset.deleted_at is not None:
            raise HTTPException(status.HTTP_404_NOT_FOUND, "no such item")
    quantity = q3(body.quantity)
    if quantity <= 0:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "quantity must be more than zero")
    product_name = _clean_text(body.product_name, "product_name")
    unit = _clean_text(body.unit, "unit")
    note = (body.note or "").strip() or None
    source_list = sorted({str(x) for x in source_ids})
    await holds.lock_assets(session, source_list)
    await idem.lock_id(session, "harvest", body.id)
    if body.id is not None:
        existing = await session.get(HarvestCredit, body.id)
        if existing is not None:
            if (
                existing.deleted_at is not None
                or existing.asset_id != asset_id
                or existing.log_id != body.log_id
                or existing.product_name != product_name
                or existing.unit != unit
                or q3(existing.quantity) != quantity
                or existing.day != body.day
                or (existing.note or None) != note
                or sorted(existing.source_asset_ids or []) != source_list
            ):
                raise idem.conflict("harvest")
            return existing
    harvest = HarvestCredit(
        id=body.id or uuid.uuid4(),
        asset_id=asset_id,
        log_id=body.log_id,
        product_name=product_name,
        unit=unit,
        quantity=quantity,
        day=body.day,
        note=note,
        source_asset_ids=source_list,
        created_by=getattr(actor, "id", None),
    )
    session.add(harvest)
    await session.flush()
    return harvest


async def acknowledge_hold_collection(
    session: AsyncSession, harvest: HarvestCredit, note: str, actor
) -> HarvestCredit:
    """A person states this was collected after the release (kept with who and when)."""
    if harvest.hold_ack_at is not None:
        raise HTTPException(status.HTTP_409_CONFLICT, "this harvest already has a hold statement")
    state = await harvest_state(session, harvest)
    if not state["ambiguous"]:
        raise HTTPException(
            status.HTTP_422_UNPROCESSABLE_CONTENT,
            "no release-day hold with an unknown collection time on this harvest",
        )
    clean = (note or "").strip()
    if len(clean) < 3:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "say how you know it was collected after the release")
    harvest.hold_ack_at = datetime.now(UTC)
    harvest.hold_ack_by = getattr(actor, "id", None)
    harvest.hold_ack_note = clean
    await session.flush()
    return harvest


async def set_harvest_disposition(
    session: AsyncSession, harvest: HarvestCredit, disposition: str, note: str | None, actor
) -> HarvestCredit:
    if disposition not in ("discarded", "kept_apart"):
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "disposition must be discarded or kept_apart")
    covering = await harvest_covering_holds(session, harvest)
    if not covering:
        raise HTTPException(
            status.HTTP_422_UNPROCESSABLE_CONTENT, "no treatment hold covers this harvest"
        )
    if harvest.disposition is not None:
        raise HTTPException(status.HTTP_409_CONFLICT, "this harvest already has a disposition")
    harvest.disposition = disposition
    harvest.disposition_note = (note or "").strip() or None
    harvest.disposition_by = getattr(actor, "id", None)
    harvest.disposition_at = datetime.now(UTC)
    await session.flush()
    return harvest


async def sale_out(session: AsyncSession, sale: Sale, harvest: HarvestCredit | None = None) -> dict:
    if harvest is None and sale.harvest_id is not None:
        harvest = await session.get(HarvestCredit, sale.harvest_id)
    source_asset = await session.get(Asset, sale.asset_id) if sale.asset_id is not None else None
    quantity = q3(sale.quantity)
    unit_price = money(sale.unit_price)
    out = {
        "id": sale.id,
        "harvest_id": sale.harvest_id,
        "cash_entry_id": sale.cash_entry_id,
        "product_name": harvest.product_name if harvest else (source_asset.name if source_asset else ""),
        "unit": harvest.unit if harvest else (
            stock_svc.stock_unit(source_asset) if source_asset is not None and source_asset.type == "inventory" else ""
        ),
        "customer": sale.customer,
        "day": sale.day,
        "quantity": quantity,
        "unit_price": unit_price,
        "total": money(quantity * unit_price),
        "cash_category": sale.cash_category,
        "note": sale.note,
        "receipt": sale.receipt,
        "receipt_photo_id": sale.receipt_photo_id,
        "created_at": sale.created_at,
    }
    for hook in hooks.sale_fields:
        out.update(await hook(session, sale, out))
    return out


async def _book_sale_money(session: AsyncSession, sale: Sale, name: str, asset_id, actor) -> None:
    """The one money-in entry of a new sale (call after the sale is flushed)."""
    for hook in hooks.sale_money:
        if await hook(session, sale, actor):
            return
    total = money(q3(sale.quantity) * money(sale.unit_price))
    if total <= 0:
        return
    entry = CashEntry(
        id=uuid.uuid5(SALE_CASH_NS, f"sale:{sale.id}"),
        day=sale.day,
        direction="in",
        amount=total,
        category=sale.cash_category,
        note=" — ".join(x for x in (name, sale.customer) if x),
        photo_id=sale.receipt_photo_id,
        asset_id=asset_id,
        created_by=getattr(actor, "id", None),
    )
    session.add(entry)
    await session.flush()
    sale.cash_entry_id = entry.id
    await session.flush()


async def _sale_source_effect(session: AsyncSession, asset: Asset, quantity: Decimal, actor) -> None:
    """One source effect for a sale of a live animal or a stock item, once."""
    if asset.type in ("animal", "group"):
        details = copy.deepcopy(asset.details or {})
        block = dict(details.get("animal") or {})
        is_group = bool(block.get("is_group", block.get("isGroup", False)))
        if is_group:
            heads = int(quantity)
            if quantity != quantity.to_integral_value() or heads <= 0:
                raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "enter a whole number of animals")
            have = int(block.get("group_count", block.get("groupCount", 0)) or 0)
            if heads > have:
                raise HTTPException(
                    status.HTTP_422_UNPROCESSABLE_CONTENT, f"only {have} animals in this group"
                )
            block["group_count"] = have - heads
            details["animal"] = block
            asset.details = details
        else:
            if quantity != 1:
                raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "one animal at a time")
            asset.status = "sold"
        await sync_svc.touch(session, Asset, asset.id)
        return
    if asset.type == "inventory":
        try:
            _move, alert = await stock_svc.create_move(
                session, asset=asset, delta=-quantity, unit=stock_svc.stock_unit(asset),
                reason="sale", actor=actor,
            )
        except stock_svc.StockError as exc:
            raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, str(exc)) from exc
        if alert is not None:
            await stock_svc.notify_stock_alert(session, alert)
        return
    # Plants, equipment and places: the sale is the record; the item is marked sold.
    asset.status = "sold"
    await sync_svc.touch(session, Asset, asset.id)


async def create_sale_asset(session: AsyncSession, body, actor=None) -> tuple[Sale, None]:
    """A sale of a stock item or a live animal: no harvest is invented."""
    asset = await session.get(Asset, body.asset_id)
    if asset is None or asset.deleted_at is not None:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "no such item")
    await holds.lock_assets(session, [asset.id])
    await holds.assert_no_holds(session, [asset.id], "sale")
    quantity = q3(body.quantity)
    if quantity <= 0:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "quantity must be more than zero")
    unit_price = money(body.unit_price)
    if unit_price < 0:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "unit_price cannot be negative")
    if await session.get(Category, body.cash_category) is None:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "unknown cash_category")
    if body.receipt_photo_id is not None:
        photo = await session.get(Photo, body.receipt_photo_id)
        if photo is None or photo.deleted_at is not None:
            raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "unknown receipt photo")
    await idem.lock_id(session, "sale", body.id)
    if body.id is not None:
        existing = await session.get(Sale, body.id)
        if existing is not None:
            if (
                existing.deleted_at is not None or existing.asset_id != asset.id
                or existing.customer != (body.customer or "").strip()
                or existing.day != body.day or q3(existing.quantity) != quantity
                or money(existing.unit_price) != unit_price
                or existing.cash_category != body.cash_category
                or (existing.receipt or None) != ((body.receipt or "").strip() or None)
                or existing.receipt_photo_id != body.receipt_photo_id
            ):
                raise idem.conflict("sale")
            return existing, None
    await _sale_source_effect(session, asset, quantity, actor)
    sale = Sale(
        id=body.id or uuid.uuid4(),
        harvest_id=None,
        asset_id=asset.id,
        customer=(body.customer or "").strip(),
        day=body.day,
        quantity=quantity,
        unit_price=unit_price,
        cash_category=body.cash_category,
        note=(body.note or "").strip() or None,
        receipt=(body.receipt or "").strip() or None,
        receipt_photo_id=body.receipt_photo_id,
        created_by=getattr(actor, "id", None),
    )
    session.add(sale)
    await session.flush()
    await _book_sale_money(session, sale, asset.name, asset.id, actor)
    return sale, None


async def create_sale(session: AsyncSession, body, actor=None) -> tuple[Sale, HarvestCredit]:
    if body.harvest_id is None and body.asset_id is not None:
        return await create_sale_asset(session, body, actor)
    if body.harvest_id is None:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "choose a harvest, a stock item or an animal")
    if body.asset_id is not None:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "choose only one source for a sale")
    # Sender id first (same lock order for retries), then the harvest row.
    await idem.lock_id(session, "sale", body.id)
    if body.id is not None:
        existing = await session.get(Sale, body.id)
        if existing is not None:
            if (
                existing.deleted_at is not None
                or existing.harvest_id != body.harvest_id
                or existing.customer != (body.customer or "").strip()
                or existing.day != body.day
                or q3(existing.quantity) != q3(body.quantity)
                or money(existing.unit_price) != money(body.unit_price)
                or existing.cash_category != body.cash_category
                or (existing.note or None) != ((body.note or "").strip() or None)
                or (existing.receipt or None) != ((body.receipt or "").strip() or None)
                or existing.receipt_photo_id != body.receipt_photo_id
            ):
                raise idem.conflict("sale")
            harvest = await session.get(HarvestCredit, existing.harvest_id)
            return existing, harvest
    # Lock the harvest credit so two concurrent sales cannot oversell remaining units.
    harvest = (
        await session.execute(
            select(HarvestCredit).where(HarvestCredit.id == body.harvest_id).with_for_update()
        )
    ).scalar_one_or_none()
    if harvest is None or harvest.deleted_at is not None:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "no such harvest credit")
    if harvest.asset_id is not None:
        await holds.assert_no_holds(session, [harvest.asset_id], "sale")
    available = q3(q3(harvest.quantity) - await sold_quantity(session, harvest.id))
    quantity = q3(body.quantity)
    if quantity <= 0:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "quantity must be more than zero")
    if quantity > available:
        raise HTTPException(
            status.HTTP_422_UNPROCESSABLE_CONTENT,
            f"quantity exceeds remaining harvest ({available} {harvest.unit})",
        )
    unit_price = money(body.unit_price)
    if unit_price < 0:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "unit_price cannot be negative")
    category = await session.get(Category, body.cash_category)
    if category is None:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "unknown cash_category")
    if body.receipt_photo_id is not None:
        photo = await session.get(Photo, body.receipt_photo_id)
        if photo is None or photo.deleted_at is not None:
            raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "unknown receipt photo")
    await holds.lock_assets(session, await harvest_source_ids(harvest))
    reason = harvest_block_reason(harvest, await harvest_state(session, harvest))
    if reason is not None:
        raise HTTPException(status.HTTP_409_CONFLICT, reason)
    sale = Sale(
        id=body.id or uuid.uuid4(),
        harvest_id=harvest.id,
        customer=_clean_text(body.customer, "customer"),
        day=body.day,
        quantity=quantity,
        unit_price=unit_price,
        cash_category=body.cash_category,
        note=(body.note or "").strip() or None,
        receipt=(body.receipt or "").strip() or None,
        receipt_photo_id=body.receipt_photo_id,
    )
    session.add(sale)
    await session.flush()
    await _book_sale_money(session, sale, harvest.product_name, harvest.asset_id, actor)
    return sale, harvest


SALE_CASH_NS = uuid.UUID("7b1f0c3e-2d64-4f0a-8c55-91d3a6e7f204")
OLD_SALE_NS = uuid.UUID("5d0f6f10-8a43-4c55-9c2e-2a7f4b1e6d02")


async def convert_old_sales(session: AsyncSession, dry_run: bool = True) -> dict:
    """Link old sale logs to one Sale each, using the cash entry that already exists.

    Repeatable and idempotent: a log that already has a sale is skipped. It never
    posts money. An owner-edited or removed cash entry is left exactly as the
    owner made it. Returns a report; with dry_run nothing is written.
    """
    logs = list(
        (
            await session.execute(
                select(Log)
                .where(Log.type == "sale", Log.status == "done", Log.deleted_at.is_(None))
                .order_by(Log.timestamp, Log.id)
            )
        ).scalars()
    )
    report = []
    for log in logs:
        details = log.details or {}
        amount = dec(details.get("amount_thb"))
        row = {"log_id": str(log.id), "amount": str(amount), "action": "", "sale_id": None, "cash_entry_id": None}
        existing = (
            await session.execute(select(Sale).where(Sale.log_id == log.id))
        ).scalar_one_or_none()
        if existing is not None:
            row["action"] = "already"
            row["sale_id"] = str(existing.id)
            report.append(row)
            continue
        if amount <= 0:
            row["action"] = "skipped: no amount"
            report.append(row)
            continue
        cash = (
            await session.execute(
                select(CashEntry).where(CashEntry.log_id == log.id).order_by(CashEntry.rev.desc())
            )
        ).scalars().first()
        if cash is None:
            row["action"] = "skipped: no cash entry"
            report.append(row)
            continue
        if cash.deleted_at is not None:
            row["action"] = "skipped: cash entry removed by owner"
            report.append(row)
            continue
        if cash.direction != "in":
            row["action"] = "skipped: cash is not money in"
            report.append(row)
            continue
        sale_id = uuid.uuid5(OLD_SALE_NS, f"sale:{log.id}")
        linked = (
            await session.execute(select(Sale.id).where(Sale.cash_entry_id == cash.id))
        ).first()
        row.update(sale_id=str(sale_id), cash_entry_id=str(cash.id))
        if linked is not None:
            row["action"] = "skipped: cash already linked to a sale"
            report.append(row)
            continue
        row["action"] = "would link" if dry_run else "linked"
        report.append(row)
        if dry_run:
            continue
        sale = Sale(
            id=sale_id,
            harvest_id=None,
            asset_id=log.primary_asset_id,
            log_id=log.id,
            cash_entry_id=cash.id,
            customer=str(details.get("buyer") or "–")[:128],
            day=cash.day,
            quantity=Decimal("1"),
            unit_price=money(cash.amount),
            cash_category=cash.category,
            note=log.notes,
            created_by=log.created_by,
        )
        session.add(sale)
        await session.flush()
    if not dry_run:
        await session.commit()
    return {
        "dry_run": dry_run,
        "total": len(report),
        "linked": sum(1 for r in report if r["action"] in ("linked", "would link")),
        "rows": report,
    }
