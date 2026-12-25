"""H51b: a superseded log's cash entry is only soft-deleted when the
replacement log actually has a cash entry (H51 review P2)."""

import uuid
from decimal import Decimal

from sqlalchemy import select

from app.db import SessionLocal
from app.models import CashEntry, Log
from app.services.money import reconcile_cash


async def _make_log(session, *, amount=None, superseded=False, supersedes_id=None, details=None):
    log = Log(
        id=uuid.uuid4(),
        type="activity",
        status="done",
        title="Bought feed",
        subtype="purchase",
        details={"category": "feed", **(details or {})},
        superseded=superseded,
        supersedes_id=supersedes_id,
    )
    if amount is not None:
        log.details["amount_thb"] = amount
    session.add(log)
    await session.commit()
    await session.refresh(log)
    return log


async def test_superseded_entry_is_kept_when_replacement_has_no_cash_entry(client):
    # Purchase A (900) posts one cash entry; the edit B supersedes A but B
    # has no amount, so B posts no cash entry: A's entry must stay.
    async with SessionLocal() as session:
        a = await _make_log(session, amount="900")
        a_id = a.id
    async with SessionLocal() as session:
        created = await reconcile_cash(session)
        assert created == 1
    async with SessionLocal() as session:
        a = await session.get(Log, a_id)
        b = await _make_log(session, supersedes_id=a_id)
        a.superseded = True
        await session.commit()

    async with SessionLocal() as session:
        created = await reconcile_cash(session)
        assert created == 0
        entries = (await session.execute(
            select(CashEntry).where(
                CashEntry.log_id.in_([a_id, b.id]),
                CashEntry.deleted_at.is_(None),
            )
        )).scalars().all()
        assert len(entries) == 1, [(str(e.log_id), str(e.amount)) for e in entries]
        assert entries[0].log_id == a_id
        assert Decimal(str(entries[0].amount)) == Decimal("900")


async def test_superseded_entry_is_removed_when_replacement_has_cash_entry(client):
    # B supersedes A and also has an amount: only B's live entry remains.
    async with SessionLocal() as session:
        a = await _make_log(session, amount="900")
        a_id = a.id
    async with SessionLocal() as session:
        created = await reconcile_cash(session)
        assert created == 1
    async with SessionLocal() as session:
        a = await session.get(Log, a_id)
        b = await _make_log(session, amount="900", supersedes_id=a_id)
        a.superseded = True
        await session.commit()

    async with SessionLocal() as session:
        created = await reconcile_cash(session)
        assert created == 1
        entries = (await session.execute(
            select(CashEntry).where(
                CashEntry.log_id.in_([a_id, b.id]),
                CashEntry.deleted_at.is_(None),
            )
        )).scalars().all()
        assert len(entries) == 1
        assert entries[0].log_id == b.id


async def test_supersede_chain_removes_oldest_entry_when_final_replacement_posts(client):
    # D3 (Max 25 Dec): A (900) -> B (950, no posting) -> C (970, supersedes B).
    # Reconciling after C must remove A's old entry and keep only C's.
    async with SessionLocal() as session:
        a = await _make_log(session, amount="900")
        a_id = a.id
    async with SessionLocal() as session:
        created = await reconcile_cash(session)
        assert created == 1
    async with SessionLocal() as session:
        a = await session.get(Log, a_id)
        b = await _make_log(session, supersedes_id=a_id)
        b_id = b.id
        a.superseded = True
        b.superseded = True
        c = await _make_log(session, amount="970", supersedes_id=b_id)
        c_id = c.id
        await session.commit()

    async with SessionLocal() as session:
        created = await reconcile_cash(session)
        assert created == 1
        entries = (await session.execute(
            select(CashEntry).where(
                CashEntry.log_id.in_([a_id, b_id, c_id]),
                CashEntry.deleted_at.is_(None),
            )
        )).scalars().all()
        assert len(entries) == 1, [(str(e.log_id), str(e.amount)) for e in entries]
        assert entries[0].log_id == c_id
        assert Decimal(str(entries[0].amount)) == Decimal("970")
