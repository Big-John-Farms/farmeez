"""H14/B2.9-f: one harvest record feeds stock only up to its harvested amount.

A harvest record (a harvest log) may feed sellable harvest stock more than
once only while the total for the same product and unit stays within the
amount recorded on that harvest record. Over that is refused with
"Already added to stock: X of Y". Unlabeled or phone measure-labeled rows are
one shared bucket across products for the unit; product-labeled rows cap
their product; all credits for the unit stay within its total recorded rows,
so product-name variants do not reset the cap. A recorded zero or negative
amount is a known zero cap. When the harvest record has no recorded amount
for the unit, only one entry is allowed and is flagged amount_known false.
The harvest record row and an advisory lock keyed by log_id serialize the cap
check, so parallel requests cannot both slip in; credit rows are not locked to
avoid crossing create_sale's credit-then-asset lock order. A client-made
sender id is required for a new harvest credit, so a retry with the same id
returns the first credit and distinct entries are never collapsed. Old rows
stay readable, even when legacy data already exceeds the recorded amount.
"""

import asyncio
import uuid
from decimal import Decimal

import pytest
from sqlalchemy import delete, select

from app.db import SessionLocal
from app.models import Asset, CashEntry, HarvestCredit, Log, Sale
from app.services.scheduler import local_today

MARK = "H14"


@pytest.fixture(autouse=True)
async def _clean():
    yield
    async with SessionLocal() as session:
        logs = list((await session.execute(select(Log).where(Log.title.like(f"{MARK}%")))).scalars())
        log_ids = [x.id for x in logs]
        assets = list((await session.execute(select(Asset).where(Asset.name.like(f"{MARK}%")))).scalars())
        asset_ids = [x.id for x in assets]
        harvest_ids: set = set()
        if log_ids:
            harvest_ids.update(
                (await session.execute(select(HarvestCredit.id).where(HarvestCredit.log_id.in_(log_ids)))).scalars()
            )
        if asset_ids:
            harvest_ids.update(
                (await session.execute(select(HarvestCredit.id).where(HarvestCredit.asset_id.in_(asset_ids)))).scalars()
            )
        if harvest_ids:
            sales = list(
                (await session.execute(select(Sale).where(Sale.harvest_id.in_(harvest_ids)))).scalars()
            )
            cash_ids = [s.cash_entry_id for s in sales if s.cash_entry_id is not None]
            if sales:
                await session.execute(delete(Sale).where(Sale.id.in_([s.id for s in sales])))
            if cash_ids:
                await session.execute(delete(CashEntry).where(CashEntry.id.in_(cash_ids)))
            await session.execute(delete(HarvestCredit).where(HarvestCredit.id.in_(harvest_ids)))
        if log_ids:
            await session.execute(delete(Log).where(Log.id.in_(log_ids)))
        if asset_ids:
            await session.execute(delete(Asset).where(Asset.id.in_(asset_ids)))
        await session.commit()


async def _harvest_log(client, owner, quantities=None, asset_ids=None) -> dict:
    r = await client.post(
        "/api/logs", headers=owner,
        json={
            "type": "harvest",
            "title": f"{MARK} harvest {uuid.uuid4().hex[:6]}",
            "quantities": quantities or [],
            "asset_ids": asset_ids or [],
        },
    )
    assert r.status_code == 201, r.text
    return r.json()


async def _asset(client, owner, name="cow") -> dict:
    r = await client.post(
        "/api/assets", headers=owner,
        json={"type": "animal", "name": f"{MARK} {name} {uuid.uuid4().hex[:5]}"},
    )
    assert r.status_code == 201, r.text
    return r.json()


async def _post(client, owner, **body):
    payload = {
        "id": str(uuid.uuid4()),
        "product_name": "Milk",
        "unit": "kg",
        "quantity": "1",
        "day": str(local_today()),
        **body,
    }
    return await client.post("/api/harvests", headers=owner, json=payload)


async def _add(client, owner, log_id, *, product="Milk", unit="kg", quantity="1", **extra):
    return await _post(
        client, owner, log_id=log_id, product_name=product, unit=unit, quantity=quantity, **extra
    )


async def test_total_from_one_harvest_stays_within_the_harvested_amount(client, owner):
    log = await _harvest_log(client, owner, quantities=[{"value": 10, "unit": "kg", "label": "Milk"}])
    first = await _add(client, owner, log["id"], product="Milk", quantity="6")
    assert first.status_code == 201, first.text
    second = await _add(client, owner, log["id"], product="Milk", quantity="4")
    assert second.status_code == 201, second.text
    over = await _add(client, owner, log["id"], product="Milk", quantity="0.001")
    assert over.status_code == 409, over.text
    assert over.json()["detail"] == "Already added to stock: 10.000 of 10.000"

    rows = [h for h in (await client.get("/api/harvests", headers=owner)).json() if h["log_id"] == log["id"]]
    assert len(rows) == 2
    assert sum(Decimal(str(h["quantity"])) for h in rows) == Decimal("10")

    # Even the first entry cannot exceed the recorded harvest amount.
    small = await _harvest_log(client, owner, quantities=[{"value": 5, "unit": "kg"}])
    too_big = await _add(client, owner, small["id"], product="Milk", quantity="6")
    assert too_big.status_code == 409, too_big.text
    assert too_big.json()["detail"] == "Already added to stock: 0.000 of 5.000"


async def test_a_second_product_from_the_same_harvest_still_works(client, owner):
    # Product-labeled rows give each product its own recorded amount.
    labeled = await _harvest_log(
        client, owner,
        quantities=[
            {"value": 4, "unit": "kg", "label": "Milk"},
            {"value": 6, "unit": "kg", "label": "Straw"},
        ],
    )
    assert (await _add(client, owner, labeled["id"], product="Milk", quantity="4")).status_code == 201
    assert (await _add(client, owner, labeled["id"], product="Straw", quantity="6")).status_code == 201
    # An unlabeled row is a shared bucket: a second product still works while
    # the combined total stays within the recorded amount.
    shared = await _harvest_log(client, owner, quantities=[{"value": 10, "unit": "kg"}])
    assert (await _add(client, owner, shared["id"], product="Milk", quantity="6")).status_code == 201
    assert (await _add(client, owner, shared["id"], product="Straw", quantity="4")).status_code == 201
    over = await _add(client, owner, shared["id"], product="Straw", quantity="1")
    assert over.status_code == 409, over.text
    assert over.json()["detail"] == "Already added to stock: 10.000 of 10.000"


async def test_unlabeled_and_measure_amounts_are_shared_across_all_products(client, owner):
    log = await _harvest_log(client, owner, quantities=[{"value": 8, "unit": "kg", "label": "WEIGHT"}])
    assert (await _add(client, owner, log["id"], product="Fish", quantity="5")).status_code == 201
    over = await _add(client, owner, log["id"], product="Eggs", quantity="4")
    assert over.status_code == 409, over.text
    assert over.json()["detail"] == "Already added to stock: 5.000 of 8.000"
    assert (await _add(client, owner, log["id"], product="Fish", quantity="3")).status_code == 201
    full = await _add(client, owner, log["id"], product="Milk", quantity="1")
    assert full.status_code == 409, full.text
    assert full.json()["detail"] == "Already added to stock: 8.000 of 8.000"


async def test_labeled_quantities_cap_the_matching_product_and_unit(client, owner):
    log = await _harvest_log(
        client, owner,
        quantities=[
            {"value": 4, "unit": "kg", "label": "Milk"},
            {"value": 6, "unit": "kg", "label": "Straw"},
            {"value": 3, "unit": "tray", "label": "Eggs"},
        ],
    )
    assert (await _add(client, owner, log["id"], product="Milk", unit="kg", quantity="4")).status_code == 201
    over = await _add(client, owner, log["id"], product="Milk", unit="kg", quantity="1")
    assert over.status_code == 409, over.text
    assert over.json()["detail"] == "Already added to stock: 4.000 of 4.000"
    assert (await _add(client, owner, log["id"], product="Straw", unit="kg", quantity="6")).status_code == 201
    assert (await _add(client, owner, log["id"], product="Eggs", unit="tray", quantity="3")).status_code == 201
    # Phone records use a measure word as the label; it is shared across products.
    phone = await _harvest_log(client, owner, quantities=[{"value": 8, "unit": "kg", "label": "WEIGHT"}])
    assert (await _add(client, owner, phone["id"], product="Fish", unit="kg", quantity="8")).status_code == 201
    over_phone = await _add(client, owner, phone["id"], product="Fish", unit="kg", quantity="1")
    assert over_phone.status_code == 409, over_phone.text
    assert over_phone.json()["detail"] == "Already added to stock: 8.000 of 8.000"
    other_phone = await _add(client, owner, phone["id"], product="Duck eggs", unit="kg", quantity="1")
    assert other_phone.status_code == 409, other_phone.text


async def test_recorded_zero_and_negative_amounts_refuse_any_entry(client, owner):
    zero = await _harvest_log(client, owner, quantities=[{"value": 0, "unit": "kg", "label": "Milk"}])
    refused = await _add(client, owner, zero["id"], product="Milk", quantity="100")
    assert refused.status_code == 409, refused.text
    assert refused.json()["detail"] == "Already added to stock: 0.000 of 0.000"
    other = await _add(client, owner, zero["id"], product="Straw", quantity="1")
    assert other.status_code == 409, other.text
    assert other.json()["detail"] == "Already added to stock: 0.000 of 0.000"

    negative = await _harvest_log(client, owner, quantities=[{"value": -5, "unit": "kg"}])
    refused_negative = await _add(client, owner, negative["id"], product="Milk", quantity="1")
    assert refused_negative.status_code == 409, refused_negative.text
    assert refused_negative.json()["detail"] == "Already added to stock: 0.000 of 0.000"


async def test_product_name_variants_share_the_recorded_amount(client, owner):
    log = await _harvest_log(client, owner, quantities=[{"value": 10, "unit": "kg", "label": "Milk"}])
    assert (await _add(client, owner, log["id"], product="Milk", quantity="4")).status_code == 201
    over = await _add(client, owner, log["id"], product="Whole Milk", quantity="7")
    assert over.status_code == 409, over.text
    assert over.json()["detail"] == "Already added to stock: 4.000 of 10.000"
    assert (await _add(client, owner, log["id"], product="Whole Milk", quantity="6")).status_code == 201
    full = await _add(client, owner, log["id"], product="Milk", quantity="1")
    assert full.status_code == 409, full.text
    assert full.json()["detail"] == "Already added to stock: 10.000 of 10.000"


async def test_unknown_harvested_amount_allows_one_entry_and_is_flagged_unknown(client, owner):
    log = await _harvest_log(client, owner)
    first = await _add(client, owner, log["id"], product="Milk", quantity="5")
    assert first.status_code == 201, first.text
    assert first.json()["amount_known"] is False
    listed = next(h for h in (await client.get("/api/harvests", headers=owner)).json() if h["id"] == first.json()["id"])
    assert listed["amount_known"] is False
    again = await _add(client, owner, log["id"], product="Straw", quantity="2")
    assert again.status_code == 409, again.text
    assert again.json()["detail"].startswith("Already added to stock: 5.000")

    # A recorded amount in another unit is still unknown for this unit.
    liters = await _harvest_log(client, owner, quantities=[{"value": 9, "unit": "L"}])
    unknown_kg = await _add(client, owner, liters["id"], product="Milk", unit="kg", quantity="1")
    assert unknown_kg.status_code == 201, unknown_kg.text
    assert unknown_kg.json()["amount_known"] is False
    mismatch = await _add(client, owner, liters["id"], product="Milk", unit="kg", quantity="2")
    assert mismatch.status_code == 409, mismatch.text
    assert mismatch.json()["detail"].startswith("Already added to stock: 1.000")

    known = await _harvest_log(client, owner, quantities=[{"value": 5, "unit": "kg"}])
    verified = await _add(client, owner, known["id"], product="Milk", unit="kg", quantity="1")
    assert verified.status_code == 201, verified.text
    assert verified.json()["amount_known"] is True


async def test_harvested_amount_is_not_rounded_up(client, owner):
    log = await _harvest_log(client, owner, quantities=[{"value": 10.0005, "unit": "kg", "label": "Milk"}])
    over = await _add(client, owner, log["id"], product="Milk", quantity="10.001")
    assert over.status_code == 409, over.text
    assert over.json()["detail"] == "Already added to stock: 0.000 of 10.000"
    assert (await _add(client, owner, log["id"], product="Milk", quantity="10.000")).status_code == 201
    over_again = await _add(client, owner, log["id"], product="Milk", quantity="0.001")
    assert over_again.status_code == 409, over_again.text
    assert over_again.json()["detail"] == "Already added to stock: 10.000 of 10.000"


async def test_twenty_parallel_requests_make_one_entry(client, owner):
    # No asset on the harvest record: only the harvest record row lock serializes them.
    log = await _harvest_log(client, owner, quantities=[{"value": 10, "unit": "kg"}])

    async def one():
        return await _add(client, owner, log["id"], product="Milk", quantity="10", id=str(uuid.uuid4()))

    results = await asyncio.wait_for(
        asyncio.gather(*(one() for _ in range(20))), timeout=30
    )
    codes = sorted(r.status_code for r in results)
    assert codes == [201] + [409] * 19, [(r.status_code, r.text) for r in results]
    for r in results:
        if r.status_code == 409:
            assert r.json()["detail"] == "Already added to stock: 10.000 of 10.000"

    async with SessionLocal() as session:
        rows = list(
            (await session.execute(select(HarvestCredit).where(HarvestCredit.log_id == uuid.UUID(log["id"])))).scalars()
        )
    assert len(rows) == 1
    assert Decimal(str(rows[0].quantity)) == Decimal("10.000")


async def test_parallel_partial_requests_cannot_together_exceed_the_harvest(client, owner):
    log = await _harvest_log(client, owner, quantities=[{"value": 10, "unit": "kg", "label": "Milk"}])

    async def half():
        return await _add(client, owner, log["id"], product="Milk", quantity="6", id=str(uuid.uuid4()))

    results = await asyncio.wait_for(asyncio.gather(half(), half()), timeout=20)
    assert sorted(r.status_code for r in results) == [201, 409], [(r.status_code, r.text) for r in results]
    refused = next(r for r in results if r.status_code == 409)
    assert refused.json()["detail"] == "Already added to stock: 6.000 of 10.000"
    rows = [h for h in (await client.get("/api/harvests", headers=owner)).json() if h["log_id"] == log["id"]]
    assert len(rows) == 1 and Decimal(str(rows[0]["quantity"])) == Decimal("6")


async def test_harvest_creation_requires_a_sender_id_and_distinct_ids_keep_splits(client, owner):
    log = await _harvest_log(client, owner, quantities=[{"value": 10, "unit": "kg", "label": "Milk"}])
    raw = {"log_id": log["id"], "product_name": "Milk", "unit": "kg", "quantity": "5", "day": str(local_today())}
    missing = await client.post("/api/harvests", headers=owner, json=raw)
    assert missing.status_code == 422, missing.text
    assert "id is required" in missing.json()["detail"]
    null_id = await client.post("/api/harvests", headers=owner, json={**raw, "id": None})
    assert null_id.status_code == 422, null_id.text
    assert [h for h in (await client.get("/api/harvests", headers=owner)).json() if h["log_id"] == log["id"]] == []

    # Two identical legitimate 5 kg entries with distinct ids both record.
    first = await client.post("/api/harvests", headers=owner, json={**raw, "id": str(uuid.uuid4())})
    second = await client.post("/api/harvests", headers=owner, json={**raw, "id": str(uuid.uuid4())})
    assert first.status_code == 201 and second.status_code == 201, (first.text, second.text)
    assert first.json()["id"] != second.json()["id"]
    rows = [h for h in (await client.get("/api/harvests", headers=owner)).json() if h["log_id"] == log["id"]]
    assert len(rows) == 2 and sum(Decimal(str(h["quantity"])) for h in rows) == Decimal("10")

    # The same sender id twice returns the first credit and does not add a second.
    repeat_log = await _harvest_log(client, owner, quantities=[{"value": 10, "unit": "kg", "label": "Milk"}])
    rid = str(uuid.uuid4())
    body = {**raw, "log_id": repeat_log["id"], "quantity": "4", "id": rid}
    once = await client.post("/api/harvests", headers=owner, json=body)
    again = await client.post("/api/harvests", headers=owner, json=body)
    assert once.status_code == 201 and again.status_code == 201
    assert again.json()["id"] == rid == once.json()["id"]
    rows = [h for h in (await client.get("/api/harvests", headers=owner)).json() if h["log_id"] == repeat_log["id"]]
    assert len(rows) == 1 and Decimal(str(rows[0]["quantity"])) == Decimal("4")
    conflict = await client.post("/api/harvests", headers=owner, json={**body, "quantity": "5"})
    assert conflict.status_code == 409, conflict.text


async def test_identical_asset_only_milkings_with_distinct_ids_both_record(client, owner):
    asset = await _asset(client, owner)
    base = {
        "asset_id": asset["id"], "product_name": "Milk", "unit": "L",
        "quantity": "5", "day": str(local_today()),
    }
    missing = await client.post("/api/harvests", headers=owner, json=base)
    assert missing.status_code == 422, missing.text
    assert "id is required" in missing.json()["detail"]

    first = await client.post("/api/harvests", headers=owner, json={**base, "id": str(uuid.uuid4())})
    second = await client.post("/api/harvests", headers=owner, json={**base, "id": str(uuid.uuid4())})
    assert first.status_code == 201 and second.status_code == 201, (first.text, second.text)
    assert first.json()["amount_known"] is True
    assert first.json()["id"] != second.json()["id"]
    rows = [h for h in (await client.get("/api/harvests", headers=owner)).json() if h["asset_id"] == asset["id"]]
    assert sorted(Decimal(str(h["quantity"])) for h in rows) == [Decimal("5"), Decimal("5")]

    # Same id twice returns one credit.
    rid = str(uuid.uuid4())
    body = {**base, "quantity": "3", "id": rid}
    once = await client.post("/api/harvests", headers=owner, json=body)
    again = await client.post("/api/harvests", headers=owner, json=body)
    assert once.status_code == 201 and again.status_code == 201
    assert again.json()["id"] == rid == once.json()["id"]
    rows = [h for h in (await client.get("/api/harvests", headers=owner)).json() if h["asset_id"] == asset["id"]]
    assert sorted(Decimal(str(h["quantity"])) for h in rows) == [Decimal("3"), Decimal("5"), Decimal("5")]


async def test_harvest_add_and_sale_on_the_same_log_do_not_deadlock(client, owner, monkeypatch):
    import app.services.sales as sales_svc

    asset = await _asset(client, owner)
    log = await _harvest_log(
        client, owner,
        quantities=[{"value": 10, "unit": "kg", "label": "Milk"}],
        asset_ids=[asset["id"]],
    )
    first = await _add(client, owner, log["id"], product="Milk", quantity="5")
    assert first.status_code == 201, first.text
    harvest_id = first.json()["id"]

    started = asyncio.Event()
    release = asyncio.Event()
    real_sold = sales_svc.sold_quantity
    paused = {"done": False}

    async def paused_sold(session, harvest_id_):
        if not paused["done"]:
            paused["done"] = True
            started.set()
            await release.wait()
        return await real_sold(session, harvest_id_)

    monkeypatch.setattr(sales_svc, "sold_quantity", paused_sold)

    async def sell():
        return await client.post(
            "/api/sales", headers=owner,
            json={
                "id": str(uuid.uuid4()), "harvest_id": harvest_id, "customer": "Buyer",
                "day": str(local_today()), "quantity": "2", "unit_price": "10",
            },
        )

    sale_task = asyncio.create_task(sell())
    add_task = None
    try:
        await asyncio.wait_for(started.wait(), timeout=5)
        # The sale now holds the credit row; the harvest add locks the source
        # asset and harvest log, then checks the cap without locking credits.
        add_task = asyncio.create_task(
            _add(client, owner, log["id"], product="Milk", quantity="5", id=str(uuid.uuid4()))
        )
        await asyncio.sleep(0.4)
    finally:
        release.set()
    results = await asyncio.wait_for(asyncio.gather(sale_task, add_task, return_exceptions=True), timeout=20)
    for result in results:
        assert not isinstance(result, Exception), repr(result)
    sale, added = results
    assert sale.status_code == 201, sale.text
    assert added.status_code == 201, added.text
    rows = [h for h in (await client.get("/api/harvests", headers=owner)).json() if h["log_id"] == log["id"]]
    assert sorted(Decimal(str(h["quantity"])) for h in rows) == [Decimal("5"), Decimal("5")]
    sold = next(h for h in rows if h["id"] == harvest_id)
    assert Decimal(str(sold["sold_quantity"])) == Decimal("2")


async def test_old_rows_open_even_when_legacy_entries_exceed_the_harvested_amount(client, owner):
    log = await _harvest_log(client, owner, quantities=[{"value": 10, "unit": "kg"}])
    today = local_today()
    async with SessionLocal() as session:
        # Pre-existing rows written before this rule: duplicates from one log totaling 13 of 10.
        for qty in ("7", "6"):
            session.add(
                HarvestCredit(
                    log_id=uuid.UUID(log["id"]),
                    product_name="Legacy Milk",
                    unit="kg",
                    quantity=Decimal(qty),
                    day=today,
                    source_asset_ids=[],
                )
            )
        await session.commit()

    listed = await client.get("/api/harvests", headers=owner)
    assert listed.status_code == 200, listed.text
    rows = [h for h in listed.json() if h["log_id"] == log["id"]]
    assert sorted(Decimal(str(h["quantity"])) for h in rows) == [Decimal("6"), Decimal("7")]
    assert all(h["product_name"] == "Legacy Milk" for h in rows)
    assert all(h["amount_known"] is True for h in rows)
    assert (await client.get("/api/sales", headers=owner)).status_code == 200

    # The legacy total is counted when deciding whether a new entry may be added.
    extra = await _add(client, owner, log["id"], product="Legacy Milk", quantity="1")
    assert extra.status_code == 409, extra.text
    assert extra.json()["detail"] == "Already added to stock: 13.000 of 10.000"
