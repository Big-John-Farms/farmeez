"""Buy once: a stock purchase with a price is also the money paid (job 7).

The farmer enters "50 kg feed, 900 baht" once on the stock page. That move makes
exactly one money-out entry. Its id comes from the move's id, so a retry,
a double tap or a second sync can never make a second entry. Removing the move
removes the entry, Undo brings it back, and an entry the owner edited by hand
is never changed again.
"""

import uuid
from datetime import UTC, datetime
from decimal import Decimal

from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from app.models import Asset, CashEntry, Category, StockMove

_NS = uuid.UUID("0c6f6d2e-5b7a-4f3e-9a51-6e1f2b8c4d70")


def purchase_cash_id(move_id: uuid.UUID) -> uuid.UUID:
    return uuid.uuid5(_NS, f"stock-purchase:{move_id}")


def paid_amount(move: StockMove) -> Decimal | None:
    """What was paid for a move that added stock, or None (not a purchase)."""
    if move.delta is None or Decimal(str(move.delta)) <= 0:
        return None
    if move.total_cost is not None:
        cost = Decimal(str(move.total_cost))
    elif move.unit_cost is not None:
        cost = Decimal(str(move.delta)) * Decimal(str(move.unit_cost))
    else:
        return None
    cost = cost.quantize(Decimal("0.01"))
    return cost if cost > 0 else None


async def _category(session: AsyncSession, item: Asset | None, wanted: str | None) -> str:
    for code in (wanted, ((item.details or {}).get("cash_category") if item is not None else None), "other"):
        if code and await session.get(Category, str(code)) is not None:
            return str(code)
    return "other"


async def sync_purchase_cash(
    session: AsyncSession, move: StockMove, actor=None, category: str | None = None
) -> CashEntry | None:
    """Make the one money entry for a priced purchase (call after the move is flushed)."""
    amount = paid_amount(move)
    if amount is None or move.deleted_at is not None:
        return None
    entry_id = purchase_cash_id(move.id)
    entry = await session.get(CashEntry, entry_id)
    if entry is not None:
        return entry
    item = await session.get(Asset, move.item_asset_id)
    qty = Decimal(str(move.delta)).normalize()
    entry = CashEntry(
        id=entry_id,
        day=move.day,
        direction="out",
        amount=amount,
        category=await _category(session, item, category),
        note=f"{item.name if item is not None else ''} +{qty:f} {move.unit or ''}".strip(),
        photo_id=move.receipt_photo_id,
        asset_id=move.item_asset_id,
        created_by=getattr(actor, "id", None) or getattr(move, "actor_id", None),
    )
    session.add(entry)
    if item is not None and entry.category != "other" and (item.details or {}).get("cash_category") != entry.category:
        # The next purchase of this item starts with the same money group.
        item.details = {**(item.details or {}), "cash_category": entry.category}
    await session.flush()
    return entry


async def follow_move_removal(
    session: AsyncSession, move: StockMove, *, previous_deleted_at: datetime | None = None
) -> None:
    """Removing or restoring the purchase does the same to its untouched money entry.

    The entry is tied to the move by the exact deletion time: an entry the owner
    deleted by hand is never revived by restoring the move.
    """
    entry = await session.get(CashEntry, purchase_cash_id(move.id))
    if entry is None or entry.edited:
        return
    if move.deleted_at is not None and entry.deleted_at is None:
        entry.deleted_at = move.deleted_at
    elif move.deleted_at is None and entry.deleted_at is not None:
        if previous_deleted_at is not None and entry.deleted_at == previous_deleted_at:
            entry.deleted_at = None


async def purchase_entry_ids(session: AsyncSession) -> set[uuid.UUID]:
    """Money entries that only mirror a live stock purchase (their cost reaches batches as stock use)."""
    moves = (
        await session.execute(select(StockMove.id).where(StockMove.delta > 0, StockMove.deleted_at.is_(None)))
    ).scalars().all()
    return {purchase_cash_id(m) for m in moves}
