import uuid
from decimal import Decimal

from sqlalchemy import func, select

from app.db import SessionLocal
from app.models import CashEntry, Log
from app.services.money import reconcile_cash


async def _make_log(session, *, amount="900", superseded=False, supersedes_id=None, details=None):
    log = Log(
        id=uuid.uuid4(),
        type="activity",
        status="done",
        title="Bought feed",
        subtype="purchase",
        details={"amount_thb": amount, "category": "feed", **(details or {})},
        superseded=superseded,
        supersedes_id=supersedes_id,
    )
    session.add(log)
    await session.commit()
    await session.refresh(log)
    return log


async def test_reconcile_cash_does_not_double_post_superseded_purchase(client, owner):
    # Purchase log A is reconciled into one cash entry.
    async with SessionLocal() as session:
        a = await _make_log(session, amount="900")
        a_id = a.id
    async with SessionLocal() as session:
        created = await reconcile_cash(session)
        assert created >= 1
    async with SessionLocal() as session:
        entries_a = (await session.execute(
            select(CashEntry).where(CashEntry.log_id == a_id, CashEntry.deleted_at.is_(None))
        )).scalars().all()
        assert len(entries_a) == 1

    # Edit the purchase: B supersedes A (same amount).
    async with SessionLocal() as session:
        a = await session.get(Log, a_id)
        b = await _make_log(session, amount="900", supersedes_id=a_id)
        b_id = b.id
        a.superseded = True
        await session.commit()

    async with SessionLocal() as session:
        await reconcile_cash(session)

    async with SessionLocal() as session:
        a = await session.get(Log, a_id)
        b = await session.get(Log, b_id)
        assert a.superseded is True
        assert b.superseded is False
        entries = (await session.execute(
            select(CashEntry).where(
                CashEntry.log_id.in_([a_id, b_id]),
                CashEntry.deleted_at.is_(None),
            )
        )).scalars().all()
        # Only the live (new) log must post cash. The superseded one must not.
        assert len(entries) == 1, [(str(e.log_id), str(e.amount)) for e in entries]
        assert entries[0].log_id == b_id
        assert Decimal(str(entries[0].amount)) == Decimal("900")
