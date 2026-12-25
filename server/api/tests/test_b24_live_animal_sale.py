"""B2.4: sell a live animal (or a stock item) without inventing a harvest."""

import uuid
from decimal import Decimal

import pytest
from sqlalchemy import delete, select

from app.db import SessionLocal
from app.models import Asset, CashEntry, HarvestCredit, Sale, TreatmentHold
from app.services.scheduler import local_today

MARK = "B24"


@pytest.fixture(autouse=True)
async def _clean():
    yield
    async with SessionLocal() as session:
        assets = list(
            (await session.execute(select(Asset).where(Asset.name.like(f"{MARK}%")))).scalars()
        )
        ids = [a.id for a in assets]
        if ids:
            await session.execute(delete(Sale).where(Sale.asset_id.in_(ids)))
            await session.execute(delete(CashEntry).where(CashEntry.asset_id.in_(ids)))
            await session.execute(delete(HarvestCredit).where(HarvestCredit.asset_id.in_(ids)))
            await session.execute(delete(TreatmentHold).where(TreatmentHold.asset_id.in_(ids)))
            await session.execute(delete(Asset).where(Asset.id.in_(ids)))
        await session.commit()


async def _asset(client, owner, kind="animal", details=None, name=None):
    r = await client.post(
        "/api/assets", headers=owner,
        json={"type": kind, "name": f"{MARK} {name or kind} {uuid.uuid4().hex[:5]}", "details": details or {}},
    )
    assert r.status_code == 201, r.text
    return r.json()


async def _sell(client, owner, **body):
    return await client.post(
        "/api/sales", headers=owner,
        json={"customer": "Buyer", "day": str(local_today()), "quantity": "1", "unit_price": "100", **body},
    )


async def test_live_animal_group_sale_reduces_the_head_count(client, owner):
    goat = await _asset(
        client, owner, details={"animal": {"species": "goat", "is_group": True, "group_count": 5}}
    )
    r = await _sell(client, owner, asset_id=goat["id"], quantity="2", unit_price="500")
    assert r.status_code == 201, r.text
    sale = r.json()
    assert sale["harvest_id"] is None and sale["product_name"].startswith(MARK)
    assert Decimal(str(sale["total"])) == Decimal("1000")
    fresh = (await client.get(f"/api/assets/{goat['id']}", headers=owner)).json()
    assert fresh["details"]["animal"]["group_count"] == 3
    # The same sale again with the same id returns the first and does not shrink twice.
    again = await _sell(client, owner, id=sale["id"], asset_id=goat["id"], quantity="2", unit_price="500")
    assert again.status_code == 201 and again.json()["id"] == sale["id"]
    fresh = (await client.get(f"/api/assets/{goat['id']}", headers=owner)).json()
    assert fresh["details"]["animal"]["group_count"] == 3


async def test_sale_quantity_must_be_a_positive_whole_number(client, owner):
    goat = await _asset(client, owner, details={"animal": {"species": "goat", "is_group": True, "group_count": 2}})
    for bad in ("0", "-1", "0.5"):
        r = await _sell(client, owner, asset_id=goat["id"], quantity=bad)
        assert r.status_code == 422, (bad, r.text)
    r = await _sell(client, owner, asset_id=goat["id"], quantity="3")
    assert r.status_code == 422 and "only 2" in r.json()["detail"]
    fresh = (await client.get(f"/api/assets/{goat['id']}", headers=owner)).json()
    assert fresh["details"]["animal"]["group_count"] == 2


async def test_single_animal_sale_marks_it_sold_once(client, owner):
    cow = await _asset(client, owner, details={"animal": {"species": "cow"}})
    assert (await _sell(client, owner, asset_id=cow["id"], quantity="2")).status_code == 422
    r = await _sell(client, owner, asset_id=cow["id"], quantity="1")
    assert r.status_code == 201, r.text
    fresh = (await client.get(f"/api/assets/{cow['id']}", headers=owner)).json()
    assert fresh["status"] == "sold"


async def test_one_cow_cannot_be_sold_twice_with_distinct_sender_ids(client, owner):
    cow = await _asset(client, owner, details={"animal": {"species": "cow"}})
    first = await _sell(
        client, owner, id=str(uuid.uuid4()), asset_id=cow["id"], quantity="1", unit_price="100",
    )
    assert first.status_code == 201, first.text
    second = await _sell(
        client, owner, id=str(uuid.uuid4()), asset_id=cow["id"], quantity="1", unit_price="100",
    )
    assert second.status_code == 409, second.text
    assert second.json()["detail"] == "this item is already sold"
    entries = [e for e in (await client.get("/api/cash-entries", headers=owner)).json() if e["asset_id"] == cow["id"]]
    assert len(entries) == 1 and Decimal(str(entries[0]["amount"])) == Decimal("100")


async def test_stock_item_sale_reduces_stock_once(client, owner):
    item = await _asset(
        client, owner, kind="inventory", details={"inventory": {"unit": "kg", "quantity": 10, "minimum_stock": 0}}
    )
    r = await _sell(client, owner, asset_id=item["id"], quantity="3")
    assert r.status_code == 201, r.text
    levels = (await client.get("/api/stock/levels", headers=owner)).json()
    level = next(x for x in levels if x["item_asset_id"] == item["id"])
    assert Decimal(str(level["quantity"])) == Decimal("7")


async def test_held_animal_cannot_be_sold_and_a_source_is_required(client, owner):
    cow = await _asset(client, owner, details={"animal": {"species": "cow"}})
    hold = await client.post(
        "/api/treatment-holds", headers=owner,
        json={"asset_id": cow["id"], "product_name": "Test medicine", "reason": "Wound",
              "treated_on": str(local_today()), "output_type": "meat", "release_source": "Vet label"},
    )
    assert hold.status_code == 201, hold.text
    r = await _sell(client, owner, asset_id=cow["id"])
    assert r.status_code == 409 and "treatment hold" in r.json()["detail"]
    assert (await _sell(client, owner)).status_code == 422
    harvest = (await client.post(
        "/api/harvests", headers=owner,
        json={
            "id": str(uuid.uuid4()), "asset_id": cow["id"], "product_name": "Milk", "unit": "L",
            "quantity": "1", "day": str(local_today()),
        },
    )).json()
    r = await _sell(client, owner, asset_id=cow["id"], harvest_id=harvest["id"])
    assert r.status_code == 422 and "only one source" in r.json()["detail"]


async def test_a_sale_makes_one_money_entry_even_when_sent_twice(client, owner):
    cow = await _asset(client, owner, details={"animal": {"species": "cow"}})
    harvest = (await client.post(
        "/api/harvests", headers=owner,
        json={
            "id": str(uuid.uuid4()), "asset_id": cow["id"], "product_name": "Milk", "unit": "L",
            "quantity": "10", "day": str(local_today()),
        },
    )).json()
    sale_id = str(uuid.uuid4())
    body = {"id": sale_id, "harvest_id": harvest["id"], "quantity": "4", "unit_price": "25"}
    first = await _sell(client, owner, **body)
    assert first.status_code == 201, first.text
    again = await _sell(client, owner, **body)
    assert again.status_code == 201 and again.json()["id"] == sale_id
    sale = first.json()
    assert Decimal(str(sale["total"])) == Decimal("100")
    # A simple sale has no payment bookkeeping of its own.
    assert set(sale) == {
        "id", "harvest_id", "asset_id", "log_id", "cash_entry_id", "product_name", "unit", "customer", "day",
        "quantity", "unit_price", "total", "cash_category", "note", "receipt", "receipt_photo_id", "created_at",
    }
    entries = [e for e in (await client.get("/api/cash-entries", headers=owner)).json() if e["asset_id"] == cow["id"]]
    assert [e["id"] for e in entries] == [sale["cash_entry_id"]]
    assert entries[0]["direction"] == "in" and Decimal(str(entries[0]["amount"])) == Decimal("100")
    left = next(h for h in (await client.get("/api/harvests", headers=owner)).json() if h["id"] == harvest["id"])
    assert Decimal(str(left["remaining_quantity"])) == Decimal("6")


async def test_a_gift_makes_no_money_entry(client, owner):
    cow = await _asset(client, owner, details={"animal": {"species": "cow"}})
    r = await _sell(client, owner, asset_id=cow["id"], unit_price="0")
    assert r.status_code == 201 and r.json()["cash_entry_id"] is None
