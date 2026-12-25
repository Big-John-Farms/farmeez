"""Cash book API: entries, overview, profit groups, cash count, CSV export.

Owner/manager only (the Manager dependency excludes workers).
"""

import uuid
from datetime import UTC, date, datetime
from decimal import Decimal

from fastapi import APIRouter, HTTPException, Query, status
from fastapi.responses import Response
from sqlalchemy import case, func, select

from app.auth import Manager
from app.db import SessionLocal
from app.extensions import hooks
from app.models import Asset, CashEntry, Category, Log, Photo
from app.money_schemas import MoneyDashboardOut
from app.schemas import (
    CashCountIn,
    CashEntryIn,
    CashEntryOut,
    CashEntryUpdate,
    CategoryOut,
    MoneyOverviewOut,
    ProfitRow,
)
from app.services import idempotency
from app.services import money as money_svc
from app.services import money_gate
from app.services import treatment_holds as holds_svc
from app.services.csv_export import csv_bytes
from app.services.scheduler import local_today

router = APIRouter(prefix="/api", tags=["money"])


async def _record_change(session, actor, entity, record_id, action, before=None, after=None) -> None:
    for hook in hooks.record_changes:
        await hook(session, actor, entity, record_id, action, before, after)


async def _check_refs(session, body, partial: bool = False) -> None:
    data = body.model_dump(exclude_unset=partial)
    if "category" in data and data["category"] is not None:
        if not await session.get(Category, data["category"]):
            raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "unknown category")
    for field, model in (("photo_id", Photo), ("asset_id", Asset), ("log_id", Log)):
        if data.get(field) is None:
            continue
        ref = await session.get(model, data[field])
        if not ref or (model is Log and ref.deleted_at is not None):
            raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, f"unknown {field}")


@router.get("/cash-categories", response_model=list[CategoryOut])
async def list_categories(_: Manager) -> list[Category]:
    async with SessionLocal() as session:
        return list((await session.execute(select(Category).order_by(Category.code))).scalars())


def _entry_filters(
    start: date | None = None,
    end: date | None = None,
    direction: str | None = None,
    category: str | None = None,
    enterprise: str | None = None,
    q: str | None = None,
) -> list:
    """The same filters for the list, the totals and the CSV, so they agree."""
    out = [CashEntry.deleted_at.is_(None)]
    if start:
        out.append(CashEntry.day >= start)
    if end:
        out.append(CashEntry.day <= end)
    if direction:
        out.append(CashEntry.direction == direction)
    if category:
        out.append(CashEntry.category == category)
    if enterprise:
        out.append(CashEntry.enterprise == enterprise)
    if q and q.strip():
        out.append(CashEntry.note.icontains(q.strip(), autoescape=True))
    return out


# Sorted the way it is shown: money out counts below zero, and a category goes by its name.
SIGNED_AMOUNT = case((CashEntry.direction == "in", CashEntry.amount), else_=-CashEntry.amount)
SORT_COLUMNS = {
    "day": CashEntry.day,
    "amount": SIGNED_AMOUNT,
    "direction": CashEntry.direction,
    "enterprise": CashEntry.enterprise,
    "note": CashEntry.note,
}


@router.get("/cash-entries", response_model=list[CashEntryOut])
async def list_entries(
    user: Manager,
    start: date | None = None,
    end: date | None = None,
    direction: str | None = Query(default=None, pattern="^(in|out)$"),
    category: str | None = None,
    enterprise: str | None = None,
    q: str | None = None,
    sort: str | None = Query(default=None, pattern="^(day|amount|category|direction|enterprise|note)$"),
    order: str = Query(default="desc", pattern="^(asc|desc)$"),
    limit: int | None = Query(default=None, ge=1, le=500),
    offset: int = Query(default=0, ge=0),
) -> list[CashEntry]:
    """The cash book. Old clients get the whole list in today's format; the new
    page passes filters, a sort and a page and gets only that page."""
    async with SessionLocal() as session:
        stmt = select(CashEntry).where(*_entry_filters(start, end, direction, category, enterprise, q))
        if sort:
            if sort == "category":
                label = Category.name_th if user.lang == "th" else Category.name_en
                column = select(func.lower(label)).where(Category.code == CashEntry.category).scalar_subquery()
            else:
                column = SORT_COLUMNS[sort]
            stmt = stmt.order_by(
                (column.asc() if order == "asc" else column.desc()).nulls_last(), CashEntry.day.desc(), CashEntry.id
            )
        else:
            stmt = stmt.order_by(CashEntry.day.desc(), CashEntry.id)
        if limit is not None:
            stmt = stmt.limit(limit).offset(offset)
        return list((await session.execute(stmt)).scalars())


@router.get("/money/cash-totals")
async def cash_totals(
    _: Manager,
    start: date | None = None,
    end: date | None = None,
    direction: str | None = Query(default=None, pattern="^(in|out)$"),
    category: str | None = None,
    enterprise: str | None = None,
    q: str | None = None,
) -> dict:
    """In, out and net of everything matching the same filters as the table.

    Planned entries (days after today) are counted apart: they have not happened.
    """
    planned_day = (CashEntry.day > local_today()).label("planned")
    async with SessionLocal() as session:
        rows = await session.execute(
            select(CashEntry.direction, planned_day, func.sum(CashEntry.amount), func.count())
            .where(*_entry_filters(start, end, direction, category, enterprise, q))
            .group_by(CashEntry.direction, planned_day)
        )
        sums = {(way, planned): (money_svc.dec(amount), count) for way, planned, amount, count in rows}
    pick = lambda way, planned: sums.get((way, planned), (money_svc.dec(0), 0))[0]  # noqa: E731
    return {
        "in": str(pick("in", False)), "out": str(pick("out", False)),
        "net": str(pick("in", False) - pick("out", False)),
        "planned_in": str(pick("in", True)), "planned_out": str(pick("out", True)),
        "count": sum(count for _amount, count in sums.values()),
    }


@router.post("/cash-entries", response_model=CashEntryOut, status_code=201)
async def create_entry(body: CashEntryIn, actor: Manager) -> CashEntry:
    async with SessionLocal() as session:
        await idempotency.lock_id(session, "cash entry", body.id)
        first = await session.get(CashEntry, body.id) if body.id else None
        if first is not None:
            if first.created_by != actor.id or first.edited or first.deleted_at is not None or not all(
                idempotency.same(getattr(first, k), v)
                for k, v in body.model_dump(exclude={"id", "amount"}).items()
            ) or first.amount != body.amount.quantize(Decimal("0.01")):
                raise idempotency.conflict("cash entry")
            return first
        await _check_refs(session, body)
        entry = CashEntry(created_by=actor.id, **body.model_dump(exclude={"id"} if body.id is None else None))
        session.add(entry)
        await session.flush()
        await _record_change(
            session, actor, "cash_entry", str(entry.id), "create",
            after={"direction": entry.direction, "amount": str(entry.amount), "category": entry.category},
        )
        await session.commit()
        await session.refresh(entry)
        return entry


@router.patch("/cash-entries/{entry_id}", response_model=CashEntryOut)
async def update_entry(entry_id: uuid.UUID, body: CashEntryUpdate, actor: Manager) -> CashEntry:
    async with SessionLocal() as session:
        entry = await session.get(CashEntry, entry_id)
        if not entry or entry.deleted_at is not None:
            raise HTTPException(status.HTTP_404_NOT_FOUND, "no such cash entry")
        await _check_refs(session, body, partial=True)
        snapshot = lambda e: {  # noqa: E731
            "day": str(e.day), "direction": e.direction, "amount": str(e.amount),
            "category": e.category, "note": e.note, "enterprise": e.enterprise,
            "asset_id": str(e.asset_id) if e.asset_id else None,
            "photo_id": str(e.photo_id) if e.photo_id else None,
        }
        before = snapshot(entry)
        changes = body.model_dump(exclude_unset=True)
        changed = False
        for field, value in changes.items():
            if getattr(entry, field) != value:
                changed = True
            setattr(entry, field, value)
        if changed:
            entry.edited = True  # owner's edit wins over later log reconciles
        await session.flush()
        await _record_change(session, actor, "cash_entry", str(entry.id), "update", before=before, after=snapshot(entry))
        await session.commit()
        await session.refresh(entry)
        return entry


@router.delete("/cash-entries/{entry_id}", status_code=204)
async def delete_entry(entry_id: uuid.UUID, actor: Manager) -> None:
    """Remove a money entry with Undo support (soft delete + audit line)."""
    async with SessionLocal() as session:
        entry = await session.get(CashEntry, entry_id)
        if not entry or entry.deleted_at is not None:
            raise HTTPException(status.HTTP_404_NOT_FOUND, "no such cash entry")
        before = {
            "day": str(entry.day), "direction": entry.direction, "amount": str(entry.amount),
            "category": entry.category, "note": entry.note, "enterprise": entry.enterprise,
        }
        entry.deleted_at = datetime.now(UTC)
        await session.flush()
        await _record_change(session, actor, "cash_entry", str(entry.id), "delete", before=before)
        await session.commit()


@router.post("/cash-entries/{entry_id}/restore", response_model=CashEntryOut)
async def restore_entry(entry_id: uuid.UUID, actor: Manager) -> CashEntry:
    async with SessionLocal() as session:
        entry = await session.get(CashEntry, entry_id)
        if not entry or entry.deleted_at is None:
            raise HTTPException(status.HTTP_404_NOT_FOUND, "no such removed cash entry")
        await money_gate.assert_can_restore(session, entry)
        before = {"deleted_at": entry.deleted_at.isoformat()}
        for hook in hooks.cash_entry_restore:
            await hook(session, entry, actor)
        entry.deleted_at = None
        await session.flush()
        await _record_change(
            session, actor, "cash_entry", str(entry.id), "restore", before=before,
            after={"day": str(entry.day), "direction": entry.direction, "amount": str(entry.amount), "category": entry.category, "note": entry.note},
        )
        await session.commit()
        await session.refresh(entry)
        return entry


@router.post("/cash/from-log/{log_id}", response_model=CashEntryOut)
async def cash_from_log(log_id: uuid.UUID, actor: Manager) -> CashEntry:
    async with SessionLocal() as session:
        log = await session.get(Log, log_id)
        if not log or log.deleted_at is not None:
            raise HTTPException(status.HTTP_404_NOT_FOUND, "no such log")
        waiting = await money_gate.waits(session, log)
        if waiting:
            await session.commit()
            blocked = await holds_svc.log_block_reason(session, log) if waiting == money_gate.HELD else None
            raise HTTPException(
                status.HTTP_409_CONFLICT, blocked or "this record waits in Please check; approve or reject it there"
            )
        existing = (
            await session.execute(
                select(CashEntry).where(CashEntry.log_id == log.id).order_by(CashEntry.rev.desc())
            )
        ).scalars().first()
        before = None
        if existing is not None and existing.deleted_at is None:
            before = {
                "day": str(existing.day), "direction": existing.direction, "amount": str(existing.amount),
                "category": existing.category, "note": existing.note, "enterprise": existing.enterprise,
                "asset_id": str(existing.asset_id) if existing.asset_id else None,
            }
        entry = await money_svc.sync_log_cash(session, log)
        if entry is None:
            raise HTTPException(
                status.HTTP_422_UNPROCESSABLE_CONTENT, "log has no details.amount_thb"
            )
        after = {
            "day": str(entry.day), "direction": entry.direction, "amount": str(entry.amount),
            "category": entry.category, "note": entry.note, "enterprise": entry.enterprise,
            "asset_id": str(entry.asset_id) if entry.asset_id else None,
        }
        if before is None:
            await _record_change(session, actor, "cash_entry", str(entry.id), "create_from_log", after=after)
            await session.commit()
        elif before != after:
            await _record_change(
                session, actor, "cash_entry", str(entry.id), "update", before=before, after=after
            )
            await session.commit()
        return entry


@router.get("/money/overview", response_model=MoneyOverviewOut)
async def overview(_: Manager) -> dict:
    async with SessionLocal() as session:
        return await money_svc.overview(session, local_today())


@router.get("/money/series")
async def money_series(
    _: Manager, unit: str = Query(default="month", pattern="^(day|month|year)$")
) -> dict:
    """Chart buckets (day/month/year) with the same period last year (null = no records)."""
    async with SessionLocal() as session:
        return await money_svc.series(session, unit, local_today())


@router.get("/money/groups")
async def money_groups(
    _: Manager,
    unit: str = Query(default="month", pattern="^(day|week|month|year|custom|all)$"),
    start: date | None = None,
    end: date | None = None,
    group_by: str = Query(default="category", pattern="^(enterprise|asset|category)$"),
) -> dict:
    """Money per group for one period, with the period before and last year alongside."""
    if unit != "all" and (start is None or end is None or end < start):
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "choose a start date and a later end date")
    if start is not None and start.year < 1900:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "the start date is too early")
    today = local_today()
    async with SessionLocal() as session:
        return await money_svc.compare_groups(
            session, unit, start or date(1900, 1, 1), end or today, today, group_by
        )


@router.get("/money/enterprises")
async def money_enterprises(_: Manager) -> list[str]:
    """Enterprise names used in the cash book, for the filter."""
    async with SessionLocal() as session:
        rows = await session.execute(
            select(CashEntry.enterprise)
            .where(CashEntry.deleted_at.is_(None), CashEntry.enterprise.is_not(None), CashEntry.enterprise != "")
            .distinct()
            .order_by(CashEntry.enterprise)
        )
        return list(rows.scalars())


@router.get("/money/profit", response_model=list[ProfitRow])
async def profit(
    _: Manager, group_by: str = Query(default="category", pattern="^(enterprise|asset|category)$")
) -> list[dict]:
    async with SessionLocal() as session:
        return await money_svc.profit_rows(session, group_by)


@router.get("/money/dashboard", response_model=MoneyDashboardOut)
async def dashboard(
    _: Manager, group_by: str = Query(default="category", pattern="^(enterprise|asset|category)$")
) -> dict:
    async with SessionLocal() as session:
        return await money_svc.dashboard(session, local_today(), group_by)


@router.post("/money/cash-count", response_model=CashEntryOut, status_code=201)
async def cash_count(body: CashCountIn, actor: Manager) -> CashEntry:
    async with SessionLocal() as session:
        await idempotency.lock_id(session, "cash entry", body.id)
        first = await session.get(CashEntry, body.id) if body.id else None
        if first is not None:
            if first.category != "cash_count" or first.created_by != actor.id or first.deleted_at is not None:
                raise idempotency.conflict("cash entry")
            return first
        entry = await money_svc.cash_count(
            session, body.counted_amount, body.day or local_today(), body.note, actor.id, body.id
        )
        if entry is None:
            raise HTTPException(
                status.HTTP_422_UNPROCESSABLE_CONTENT, "counted amount already matches the cash book"
            )
        await _record_change(
            session, actor, "cash_entry", str(entry.id), "cash_count",
            after={"amount": str(entry.amount), "direction": entry.direction},
        )
        await session.commit()
        await session.refresh(entry)
        return entry


@router.get("/money/export.csv")
async def export_csv(
    _: Manager,
    start: date | None = None,
    end: date | None = None,
    direction: str | None = Query(default=None, pattern="^(in|out)$"),
    category: str | None = None,
    enterprise: str | None = None,
    q: str | None = None,
) -> Response:
    async with SessionLocal() as session:
        stmt = (
            select(CashEntry)
            .where(*_entry_filters(start, end, direction, category, enterprise, q))
            .order_by(CashEntry.day, CashEntry.id)
        )
        rows = list((await session.execute(stmt)).scalars())
    headers = ["day", "direction", "amount", "category", "enterprise", "note", "asset_id", "log_id"]
    out_rows = [
        [r.day, r.direction, f"{r.amount:.2f}", r.category, r.enterprise or "", r.note or "",
         str(r.asset_id or ""), str(r.log_id or "")]
        for r in rows
    ]
    return Response(
        csv_bytes(headers, out_rows),
        media_type="text/csv; charset=utf-8",
        headers={"Content-Disposition": 'attachment; filename="cash-entries.csv"'},
    )
