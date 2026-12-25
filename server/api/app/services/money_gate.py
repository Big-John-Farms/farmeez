"""One rule for "may this record add money" and "is this animal already sold".

Every route that turns a record into money asks here: phone sync, the web log
form, cash-from-log, the reconcile job, old-sale conversion and the sale form.
The record itself is always kept. When its money has to wait, the reason and
the state are written to ``details.money_review`` and the owner or a manager
approves or rejects it. Phones can never send that field.
"""

import uuid
from datetime import UTC, datetime
from decimal import Decimal, InvalidOperation

from fastapi import HTTPException, status
from sqlalchemy import or_, select
from sqlalchemy.ext.asyncio import AsyncSession

from ..extensions import hooks
from ..models import Asset, CashEntry, Log, Sale, User, log_assets
from . import treatment_holds as holds

KEY = "money_review"
WAITING, APPROVED, REJECTED = "waiting", "approved", "rejected"
HELD = "held"
HELPER = "helper"
ALREADY_SOLD = "already_sold"
SECOND_CORRECTION = "second_correction"
OWNER_EDITED = "owner_edited"
# These wait because another record already counts, so they never block that one.
_LATER = {ALREADY_SOLD, SECOND_CORRECTION, OWNER_EDITED}


def review_of(log: Log) -> dict:
    value = (log.details or {}).get(KEY)
    return value if isinstance(value, dict) else {}


def amount_of(log: Log) -> Decimal:
    try:
        value = Decimal(str((log.details or {}).get("amount_thb") or 0))
    except (InvalidOperation, ValueError):
        return Decimal("0")
    return value if value.is_finite() and value > 0 else Decimal("0")


def _set(log: Log, **values) -> None:
    log.details = {**(log.details or {}), KEY: {**review_of(log), **values}}


async def _tree(session: AsyncSession, log: Log) -> list[Log]:
    """Every other record joined to this one by corrections, in any direction."""
    seen: dict[uuid.UUID, Log] = {log.id: log}
    todo = [log]
    while todo:
        current = todo.pop()
        links = [Log.supersedes_id == current.id]
        if current.supersedes_id is not None:
            links.append(Log.id == current.supersedes_id)
        for other in (await session.execute(select(Log).where(or_(*links)))).scalars():
            if other.id not in seen:
                seen[other.id] = other
                todo.append(other)
    del seen[log.id]
    return list(seen.values())


async def _entries(session: AsyncSession, log_ids) -> list[CashEntry]:
    ids = list(log_ids)
    if not ids:
        return []
    return list((await session.execute(select(CashEntry).where(CashEntry.log_id.in_(ids)))).scalars())


async def _single_animal(session: AsyncSession, asset_id) -> Asset | None:
    asset = await session.get(Asset, asset_id) if asset_id is not None else None
    if asset is None or asset.type != "animal":
        return None
    block = (asset.details or {}).get("animal") or {}
    return None if block.get("is_group", block.get("isGroup", False)) else asset


async def form_sale(session: AsyncSession, asset_id) -> Sale | None:
    """A sale on the Hub that still holds this animal (not removed or returned)."""
    from .sales import _returned_units  # the sale form imports this module

    rows = (
        await session.execute(select(Sale).where(Sale.asset_id == asset_id, Sale.deleted_at.is_(None)))
    ).scalars()
    for sale in rows:
        if Decimal(str(sale.quantity)) > await _returned_units(session, sale.id):
            return sale
    return None


async def sale_records(session: AsyncSession, asset_id, *, exclude=()) -> list[Log]:
    """Sale records of this animal whose money counts, or is on its way."""
    linked = select(log_assets.c.log_id).where(log_assets.c.asset_id == asset_id)
    booked = select(CashEntry.log_id).where(CashEntry.log_id.is_not(None), CashEntry.deleted_at.is_(None))
    logs = (
        await session.execute(
            select(Log)
            .where(
                Log.type == "sale",
                Log.status == "done",
                Log.deleted_at.is_(None),
                # A corrected record still counts while its own money is on the books.
                or_(Log.superseded.is_(False), Log.id.in_(booked)),
                or_(Log.primary_asset_id == asset_id, Log.id.in_(linked)),
                # A record that became a Sale is judged by that Sale.
                Log.id.not_in(select(Sale.log_id).where(Sale.log_id.is_not(None))),
            )
            .order_by(Log.created_at, Log.id)
        )
    ).scalars()
    out = []
    for log in logs:
        review = review_of(log)
        if log.id in exclude or amount_of(log) <= 0 or review.get("state") == REJECTED:
            continue
        # A held sale has not happened yet as far as the farm knows, and a later one
        # already gives way to the record that counts.
        if review.get("state") == WAITING and review.get("reason") in {HELD, *_LATER}:
            continue
        entries = await _entries(session, [log.id])
        if entries and all(e.deleted_at is not None for e in entries):
            continue  # the owner removed this money: the sale no longer counts
        out.append(log)
    return out


async def _reason(session: AsyncSession, log: Log) -> str | None:
    amount = amount_of(log)
    if (amount > 0 or log.type == "sale") and await holds.log_block_reason(session, log):
        return HELD
    if amount <= 0:
        return None
    creator = await session.get(User, log.created_by) if log.created_by is not None else None
    if creator is not None and not hooks.can_manage(creator.role):
        return HELPER
    tree = await _tree(session, log)
    if any(e.edited and e.deleted_at is None for e in await _entries(session, [o.id for o in tree])):
        return OWNER_EDITED
    if log.supersedes_id is not None:
        for other in tree:
            review = review_of(other)
            if (
                other.supersedes_id is not None
                and not other.superseded
                and other.deleted_at is None
                and review.get("state") != REJECTED
                and not (review.get("state") == WAITING and review.get("reason") in _LATER)
                and (other.created_at, other.id) != (log.created_at, log.id)
                and other.created_at <= log.created_at
            ):
                return SECOND_CORRECTION
    if log.type == "sale" and await _single_animal(session, log.primary_asset_id) is not None:
        skip = {log.id, *(o.id for o in tree)}
        sale = await form_sale(session, log.primary_asset_id)
        if sale is not None and sale.log_id not in skip:
            return ALREADY_SOLD
        earlier = await sale_records(session, log.primary_asset_id, exclude=skip)
        if any(o.created_at <= log.created_at for o in earlier):
            return ALREADY_SOLD
    return None


async def waits(session: AsyncSession, log: Log, *, record: bool = True) -> str | None:
    """Why this record may not add money now, or None. Remembers a new reason."""
    review = review_of(log)
    if review.get("state") == APPROVED:
        return None
    if review.get("state") in (WAITING, REJECTED):
        return str(review.get("reason") or HELD)
    if any(e.deleted_at is None for e in await _entries(session, [log.id])):
        # Money booked before this rule stays as it is; only a hold stops it.
        return HELD if await holds.log_block_reason(session, log) else None
    reason = await _reason(session, log)
    if reason is not None and record:
        _set(log, reason=reason, state=WAITING)
        await session.flush()
    return reason


async def on_log_created(session: AsyncSession, log: Log, _user) -> None:
    """Runs for every new record, on every route, before its money is booked."""
    if KEY in (log.details or {}):
        log.details = {k: v for k, v in log.details.items() if k != KEY}
    if log.type == "sale" and log.primary_asset_id is not None:
        await holds.lock_assets(session, [log.primary_asset_id])
    await waits(session, log)


async def assert_can_sell(session: AsyncSession, asset: Asset) -> None:
    """The sale form's check. Call it with the item locked."""
    if asset.status == "sold" or (asset.status == "archived" and asset.end_reason == "SOLD"):
        raise HTTPException(status.HTTP_409_CONFLICT, "this item is already sold")
    if asset.status == "archived":
        raise HTTPException(status.HTTP_409_CONFLICT, "this item is archived; make it active before selling it")
    if await _single_animal(session, asset.id) is None:
        return
    if await form_sale(session, asset.id) is not None:
        raise HTTPException(status.HTTP_409_CONFLICT, "this animal already has a sale; return or remove that sale first")
    for log in await sale_records(session, asset.id):
        if review_of(log).get("state") == WAITING:
            raise HTTPException(
                status.HTTP_409_CONFLICT, "a sale of this animal is waiting in Please check; decide on it first"
            )
        raise HTTPException(status.HTTP_409_CONFLICT, "this animal is already sold in a phone record")


async def sale_stands(session: AsyncSession, asset: Asset) -> bool:
    """True while a counted sale ended this item, so a phone status may not undo it."""
    if asset.status == "sold":
        return True
    if asset.status != "archived" or asset.end_reason != "SOLD":
        return False
    return await form_sale(session, asset.id) is not None or bool(await sale_records(session, asset.id))


async def sale_waits(session: AsyncSession, asset: Asset) -> bool:
    """True while this animal's only sale waits for a decision: a phone may not mark it sold yet."""
    if await _single_animal(session, asset.id) is None:
        return False
    waiting = await session.scalar(
        select(Log.id)
        .where(
            Log.type == "sale",
            Log.primary_asset_id == asset.id,
            Log.deleted_at.is_(None),
            Log.superseded.is_(False),
            Log.details[KEY]["state"].astext == WAITING,
        )
        .limit(1)
    )
    if waiting is None or await form_sale(session, asset.id) is not None:
        return False
    return all(review_of(o).get("state") == WAITING for o in await sale_records(session, asset.id))


async def assert_can_restore(session: AsyncSession, entry: CashEntry) -> None:
    """Removed money may only come back while nothing else counts in its place."""
    log = await session.get(Log, entry.log_id) if entry.log_id is not None else None
    own = (await session.execute(select(Sale).where(Sale.cash_entry_id == entry.id))).scalars().first()
    animal_id = own.asset_id if own is not None else None
    if animal_id is None and log is not None and log.type == "sale":
        animal_id = log.primary_asset_id
    if animal_id is not None:
        await holds.lock_assets(session, [animal_id])
    skip = set()
    if log is not None:
        if review_of(log).get("state") == REJECTED:
            raise HTTPException(status.HTTP_409_CONFLICT, "this record was rejected; its money cannot be restored")
        skip = {log.id, *(o.id for o in await _tree(session, log))}
        if any(e.deleted_at is None for e in await _entries(session, skip)):
            raise HTTPException(status.HTTP_409_CONFLICT, "a corrected record already counts instead of this one")
    if await _single_animal(session, animal_id) is None:
        return
    sale = await form_sale(session, animal_id)
    other = sale is not None and (own is None or sale.id != own.id) and (sale.log_id is None or sale.log_id not in skip)
    if other or await sale_records(session, animal_id, exclude=skip):
        raise HTTPException(status.HTTP_409_CONFLICT, "this animal has another sale that counts; remove that one first")


# ── The owner's decision ───────────────────────────────────────────────────


async def waiting_logs(session: AsyncSession) -> list[Log]:
    return list(
        (
            await session.execute(
                select(Log)
                .where(
                    Log.details[KEY]["state"].astext == WAITING,
                    Log.deleted_at.is_(None),
                    Log.superseded.is_(False),
                )
                .order_by(Log.timestamp.desc(), Log.id)
            )
        ).scalars()
    )


async def _locked(session: AsyncSession, log_id: uuid.UUID, wanted: str) -> tuple[Log, bool]:
    """Lock the record. The second value is True when this decision was made before."""
    log = await session.get(Log, log_id)
    if log is None or log.deleted_at is not None or not review_of(log):
        raise HTTPException(status.HTTP_404_NOT_FOUND, "no such record to check")
    if log.primary_asset_id is not None:
        # Same order as the sale form: the item first, then the record.
        await holds.lock_assets(session, [log.primary_asset_id])
    log = (
        await session.execute(
            select(Log).where(Log.id == log_id).with_for_update().execution_options(populate_existing=True)
        )
    ).scalar_one()
    state = review_of(log).get("state")
    if state == wanted:
        return log, True
    if state != WAITING:
        raise HTTPException(status.HTTP_409_CONFLICT, f"this record was already {state}")
    if log.superseded:
        raise HTTPException(status.HTTP_409_CONFLICT, "this record was corrected; check the newer one")
    return log, False


def _sold_quantity(log: Log) -> Decimal | None:
    for row in log.quantities or []:
        if str(row.get("label") or "").upper() == "QUANTITY":
            return Decimal(str(row.get("value")))
    return None


async def _apply_sale(session: AsyncSession, log: Log, actor) -> None:
    """The phone left the item alone while the sale waited; finish it now, once."""
    from .sales import _sale_source_effect

    if log.type != "sale" or log.primary_asset_id is None:
        return
    asset = await session.get(Asset, log.primary_asset_id, populate_existing=True)
    if asset is None or asset.deleted_at is not None or asset.status != "active":
        return
    if await _single_animal(session, asset.id) is not None:
        await _sale_source_effect(session, asset, Decimal("1"), actor)
    elif asset.type in ("animal", "group", "inventory"):
        quantity = _sold_quantity(log)
        if quantity is not None and quantity > 0:
            await _sale_source_effect(session, asset, quantity, actor)


async def approve(session: AsyncSession, log_id: uuid.UUID, actor) -> tuple[Log, bool]:
    """This record is the right one: book its money once and drop what it replaces."""
    log, done = await _locked(session, log_id, APPROVED)
    if done:
        return log, False
    reason = review_of(log).get("reason")
    tree = await _tree(session, log)
    replaced = [o for o in tree if o.deleted_at is None]
    if log.type == "sale" and await _single_animal(session, log.primary_asset_id) is not None:
        skip = {log.id, *(o.id for o in tree)}
        sale = await form_sale(session, log.primary_asset_id)
        if sale is not None and sale.log_id not in skip:
            raise HTTPException(
                status.HTTP_409_CONFLICT,
                "this animal has a sale on the Hub; reject this record, or return that sale first",
            )
        others = await sale_records(session, log.primary_asset_id, exclude=skip)
        if others and reason != ALREADY_SOLD:
            # The owner has not been told yet: show it as a double sale first.
            _set(log, reason=ALREADY_SOLD)
            await session.commit()
            raise HTTPException(
                status.HTTP_409_CONFLICT,
                "this animal has another sale record; approve again to keep this one instead",
            )
        replaced += others
    single = await _single_animal(session, log.primary_asset_id) is not None
    # A counted animal is gone. A group or stock only shrinks when no earlier version already did it.
    first = reason in (HELD, HELPER) and all(review_of(o).get("state") in (WAITING, REJECTED) for o in tree)
    now = datetime.now(UTC)
    for entry in await _entries(session, [o.id for o in replaced]):
        if entry.deleted_at is None:
            entry.deleted_at = now
    for other in replaced:
        if not other.superseded:
            _set(other, reason=review_of(other).get("reason") or reason, state=REJECTED)
    if single or first:
        await _apply_sale(session, log, actor)
    _set(log, state=APPROVED, by=str(actor.id), at=now.isoformat())
    await session.flush()
    return log, True


async def reject(session: AsyncSession, log_id: uuid.UUID, actor) -> tuple[Log, bool, Log | None]:
    """Keep the record without money. The third value is the record that counts again."""
    log, done = await _locked(session, log_id, REJECTED)
    if done:
        return log, False, None
    _set(log, state=REJECTED, by=str(actor.id), at=datetime.now(UTC).isoformat())
    await session.flush()
    earlier = await _earlier_that_counts(session, log)
    if earlier is None and log.type == "sale" and log.primary_asset_id is not None:
        asset = await session.get(Asset, log.primary_asset_id, populate_existing=True)
        if (
            asset is not None
            and asset.status == "archived"
            and asset.end_reason == "SOLD"
            and await _single_animal(session, asset.id) is not None
            and not await sale_stands(session, asset)
        ):
            asset.status, asset.condition = "active", "HEALTHY"
            asset.end_reason = asset.archived_at = None
            await session.flush()
    return log, True, earlier


async def _earlier_that_counts(session: AsyncSession, log: Log) -> Log | None:
    """A refused correction must not leave the farm with no amount at all."""
    tree = await _tree(session, log)
    if log.supersedes_id is None or await _entries(session, [o.id for o in tree]):
        return None
    if any(not o.superseded and review_of(o).get("state") != REJECTED for o in tree):
        return None
    earlier = await session.get(Log, log.supersedes_id)
    while earlier is not None and (amount_of(earlier) <= 0 or review_of(earlier).get("state") == REJECTED):
        earlier = await session.get(Log, earlier.supersedes_id) if earlier.supersedes_id else None
    if earlier is not None and review_of(earlier).get("state") == WAITING:
        return None  # it was never approved either
    return earlier


async def other_amount(session: AsyncSession, log: Log) -> Decimal | None:
    """The amount that counts now instead of this record, for the owner to compare."""
    tree = await _tree(session, log)
    live = [e for e in await _entries(session, [o.id for o in tree]) if e.deleted_at is None]
    if live:
        return Decimal(str(live[0].amount))
    if log.type != "sale" or await _single_animal(session, log.primary_asset_id) is None:
        return None
    skip = {log.id, *(o.id for o in tree)}
    sale = await form_sale(session, log.primary_asset_id)
    if sale is not None and sale.log_id not in skip:
        return (Decimal(str(sale.quantity)) * Decimal(str(sale.unit_price))).quantize(Decimal("0.01"))
    others = await sale_records(session, log.primary_asset_id, exclude=skip)
    return amount_of(others[0]) if others else None
