"""B2.3: old sale records convert to one Sale linked to the cash entry that exists."""

import uuid
from decimal import Decimal

import pytest
from sqlalchemy import delete, select

from app.db import SessionLocal
from app.models import CashEntry, Log, Sale
from app.services.scheduler import local_today

MARK = "B23 old sale"


@pytest.fixture(autouse=True)
async def _clean():
    yield
    async with SessionLocal() as session:
        logs = list((await session.execute(select(Log).where(Log.title.like(f"{MARK}%")))).scalars())
        ids = [x.id for x in logs]
        if ids:
            sales = list((await session.execute(select(Sale).where(Sale.log_id.in_(ids)))).scalars())
            sale_ids = [x.id for x in sales]
            if sale_ids:
                await session.execute(delete(Sale).where(Sale.id.in_(sale_ids)))
            await session.execute(delete(CashEntry).where(CashEntry.log_id.in_(ids)))
            await session.execute(delete(Log).where(Log.id.in_(ids)))
        await session.commit()


async def _old_sale(client, owner, amount="400", buyer="Old Buyer") -> dict:
    r = await client.post(
        "/api/logs", headers=owner,
        json={"type": "sale", "title": f"{MARK} {uuid.uuid4().hex[:5]}", "notes": "Old milk sale",
              "details": {"amount_thb": amount, "buyer": buyer, "cash_category": "crop_sales"}},
    )
    assert r.status_code == 201, r.text
    log = r.json()
    # The old Hub already made this cash entry from the sale record.
    r = await client.post(f"/api/cash/from-log/{log['id']}", headers=owner)
    assert r.status_code in (200, 201), r.text
    return {"log": log, "cash": r.json()}


async def test_conversion_dry_run_then_links_without_posting_money(client, owner):
    old = await _old_sale(client, owner)
    cash_before = len((await client.get("/api/cash-entries", headers=owner)).json())

    dry = (await client.post("/api/sales/convert-old", headers=owner)).json()
    assert dry["dry_run"] is True and dry["linked"] >= 1
    row = next(r for r in dry["rows"] if r["log_id"] == old["log"]["id"])
    assert row["action"] == "would link" and row["cash_entry_id"] == old["cash"]["id"]
    # Nothing was written by the dry run.
    assert len((await client.get("/api/cash-entries", headers=owner)).json()) == cash_before
    async with SessionLocal() as session:
        assert (await session.execute(select(Sale).where(Sale.log_id == uuid.UUID(old["log"]["id"])))).first() is None

    real = (await client.post("/api/sales/convert-old?dry_run=false", headers=owner)).json()
    assert real["dry_run"] is False and real["linked"] >= 1
    async with SessionLocal() as session:
        sale = (await session.execute(select(Sale).where(Sale.log_id == uuid.UUID(old["log"]["id"])))).scalar_one()
        assert Decimal(str(sale.unit_price)) == Decimal("400")
        assert sale.cash_entry_id == uuid.UUID(old["cash"]["id"])
    # No new cash entry: the money is the one that already existed.
    assert len((await client.get("/api/cash-entries", headers=owner)).json()) == cash_before
    # Repeatable: the second run links nothing new.
    again = (await client.post("/api/sales/convert-old?dry_run=false", headers=owner)).json()
    assert next(r for r in again["rows"] if r["log_id"] == old["log"]["id"])["action"] == "already"

    # The Sale owns the money now: the reconcile job and the log hook post nothing.
    from app.services import money as money_svc

    async with SessionLocal() as session:
        log = await session.get(Log, uuid.UUID(old["log"]["id"]))
        log.details = {**(log.details or {}), "amount_thb": 999}
        await session.flush()
        entry = await money_svc.sync_log_cash(session, log)
        assert entry is not None and Decimal(str(entry.amount)) == Decimal("400")
        await session.rollback()


async def test_conversion_keeps_an_owner_edited_cash_entry(client, owner):
    old = await _old_sale(client, owner, amount="250")
    r = await client.patch(
        f"/api/cash-entries/{old['cash']['id']}", headers=owner,
        json={"amount": "200", "note": "Owner corrected the amount"},
    )
    assert r.status_code == 200, r.text
    result = (await client.post("/api/sales/convert-old?dry_run=false", headers=owner)).json()
    row = next(r for r in result["rows"] if r["log_id"] == old["log"]["id"])
    assert row["action"] == "linked"
    async with SessionLocal() as session:
        cash = await session.get(CashEntry, uuid.UUID(old["cash"]["id"]))
        assert Decimal(str(cash.amount)) == Decimal("200") and cash.note == "Owner corrected the amount"
        sale = (await session.execute(select(Sale).where(Sale.log_id == uuid.UUID(old["log"]["id"])))).scalar_one()
        assert Decimal(str(sale.unit_price)) == Decimal("200")


async def test_conversion_leaves_a_removed_cash_entry_alone(client, owner):
    old = await _old_sale(client, owner)
    assert (await client.delete(f"/api/cash-entries/{old['cash']['id']}", headers=owner)).status_code == 204
    result = (await client.post("/api/sales/convert-old?dry_run=false", headers=owner)).json()
    row = next(r for r in result["rows"] if r["log_id"] == old["log"]["id"])
    assert row["action"].startswith("skipped: cash entry removed")
    async with SessionLocal() as session:
        assert (await session.execute(select(Sale).where(Sale.log_id == uuid.UUID(old["log"]["id"])))).first() is None
