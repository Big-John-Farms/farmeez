"""Buy once (job 7): one priced purchase on the stock page is also the money paid, exactly once."""

import uuid

from app.services.purchase_cash import purchase_cash_id


async def _item(client, owner, name="Fish feed"):
    r = await client.post("/api/assets", headers=owner, json={"type": "inventory", "name": name, "details": {"unit": "kg"}})
    assert r.status_code == 201
    return r.json()["id"]


async def _money_out(client, owner, item_id):
    rows = (await client.get("/api/cash-entries", headers=owner)).json()
    rows = rows.get("items", rows) if isinstance(rows, dict) else rows
    return [e for e in rows if e.get("asset_id") == item_id and e["direction"] == "out"]


async def _clean(client, owner, item_id):
    """The test database is shared: leave no stock or money behind for later tests."""
    for m in (await client.get(f"/api/stock/moves?item_asset_id={item_id}", headers=owner)).json():
        await client.delete(f"/api/stock/moves/{m['id']}", headers=owner)
    for e in await _money_out(client, owner, item_id):
        assert (await client.delete(f"/api/cash-entries/{e['id']}", headers=owner)).status_code in (200, 204)
    assert await _money_out(client, owner, item_id) == []


async def test_priced_purchase_is_money_paid_once(client, owner):
    item = await _item(client, owner)
    move_id = str(uuid.uuid4())
    body = {"id": move_id, "item_asset_id": item, "delta": "50", "unit": "kg", "reason": "purchase", "total_cost": "900", "cash_category": "feed"}
    first = await client.post("/api/stock/moves", headers=owner, json=body)
    again = await client.post("/api/stock/moves", headers=owner, json=body)
    assert first.status_code == 201 and again.status_code in (200, 201)
    out = await _money_out(client, owner, item)
    assert len(out) == 1
    assert out[0]["id"] == str(purchase_cash_id(uuid.UUID(move_id)))
    assert out[0]["amount"] in ("900.00", "900") and out[0]["category"] == "feed"
    item_row = (await client.get(f"/api/assets/{item}", headers=owner)).json()
    assert item_row["details"].get("cash_category") == "feed"  # remembered for the next purchase
    await _clean(client, owner, item)


async def test_unpriced_or_used_stock_makes_no_money(client, owner):
    item = await _item(client, owner, "Lime")
    await client.post("/api/stock/moves", headers=owner, json={"item_asset_id": item, "delta": "10", "unit": "kg", "reason": "adjustment"})
    await client.post("/api/stock/moves", headers=owner, json={"item_asset_id": item, "delta": "-2", "unit": "kg", "reason": "used", "total_cost": "40"})
    assert await _money_out(client, owner, item) == []
    await _clean(client, owner, item)


async def test_choosing_not_to_record_money(client, owner):
    item = await _item(client, owner, "Seed")
    r = await client.post("/api/stock/moves", headers=owner, json={"item_asset_id": item, "delta": "5", "unit": "kg", "reason": "purchase", "total_cost": "250", "record_money": False})
    assert r.status_code == 201
    assert await _money_out(client, owner, item) == []
    await _clean(client, owner, item)


async def test_remove_and_undo_follow_the_purchase_unless_edited(client, owner):
    item = await _item(client, owner, "Fertilizer")
    move = (await client.post("/api/stock/moves", headers=owner, json={"item_asset_id": item, "delta": "20", "unit": "kg", "reason": "purchase", "total_cost": "600", "cash_category": "nope"})).json()
    out = await _money_out(client, owner, item)
    assert len(out) == 1 and out[0]["category"] == "other"  # an unknown group falls back to Other
    assert (await client.delete(f"/api/stock/moves/{move['id']}", headers=owner)).status_code == 204
    assert await _money_out(client, owner, item) == []
    assert (await client.post(f"/api/stock/moves/{move['id']}/restore", headers=owner)).status_code == 200
    out = await _money_out(client, owner, item)
    assert len(out) == 1
    # The owner fixes the amount by hand: removing the move leaves that entry alone.
    r = await client.patch(f"/api/cash-entries/{out[0]['id']}", headers=owner, json={"amount": "650"})
    assert r.status_code == 200
    await client.delete(f"/api/stock/moves/{move['id']}", headers=owner)
    out = await _money_out(client, owner, item)
    assert len(out) == 1 and out[0]["amount"] in ("650.00", "650")
    await _clean(client, owner, item)


async def test_edited_purchase_money_survives_removing_the_move(client, owner):
    """A money entry the owner edited is kept when the move goes, and must still count as cost."""
    from app.db import SessionLocal
    from app.services.purchase_cash import purchase_entry_ids

    item = await _item(client, owner, "Edited feed")
    move_id = str(uuid.uuid4())
    r = await client.post("/api/stock/moves", headers=owner, json={
        "id": move_id, "item_asset_id": item, "delta": "10", "unit": "kg",
        "reason": "purchase", "total_cost": "900",
    })
    assert r.status_code == 201, r.text
    out = await _money_out(client, owner, item)
    assert len(out) == 1
    entry_id = out[0]["id"]
    assert (await client.patch(f"/api/cash-entries/{entry_id}", headers=owner, json={"amount": "950"})).status_code == 200
    assert (await client.delete(f"/api/stock/moves/{move_id}", headers=owner)).status_code in (200, 204)
    out = await _money_out(client, owner, item)
    assert len(out) == 1 and out[0]["amount"] in ("950", "950.00")
    async with SessionLocal() as session:
        # The removed move no longer hides the edited money from purchase entries.
        assert uuid.UUID(entry_id) not in await purchase_entry_ids(session)
    await client.delete(f"/api/cash-entries/{entry_id}", headers=owner)


async def test_restoring_the_move_does_not_revive_a_hand_deleted_money_entry(client, owner):
    from app.db import SessionLocal
    from app.models import CashEntry

    item = await _item(client, owner, "Restore feed")
    move_id = str(uuid.uuid4())
    assert (await client.post("/api/stock/moves", headers=owner, json={
        "id": move_id, "item_asset_id": item, "delta": "10", "unit": "kg",
        "reason": "purchase", "total_cost": "900",
    })).status_code == 201
    entry_id = uuid.UUID((await _money_out(client, owner, item))[0]["id"])
    # The owner deletes the money entry by hand, then removes and restores the move.
    assert (await client.delete(f"/api/cash-entries/{entry_id}", headers=owner)).status_code == 204
    assert (await client.delete(f"/api/stock/moves/{move_id}", headers=owner)).status_code in (200, 204)
    assert (await client.post(f"/api/stock/moves/{move_id}/restore", headers=owner)).status_code == 200
    async with SessionLocal() as session:
        assert (await session.get(CashEntry, entry_id)).deleted_at is not None

    # A move that deletes its own entry still gets it back on restore.
    move2 = str(uuid.uuid4())
    assert (await client.post("/api/stock/moves", headers=owner, json={
        "id": move2, "item_asset_id": item, "delta": "5", "unit": "kg",
        "reason": "purchase", "total_cost": "100",
    })).status_code == 201
    entry2 = uuid.UUID((await _money_out(client, owner, item))[0]["id"])
    assert (await client.delete(f"/api/stock/moves/{move2}", headers=owner)).status_code in (200, 204)
    async with SessionLocal() as session:
        assert (await session.get(CashEntry, entry2)).deleted_at is not None
    assert (await client.post(f"/api/stock/moves/{move2}/restore", headers=owner)).status_code == 200
    async with SessionLocal() as session:
        assert (await session.get(CashEntry, entry2)).deleted_at is None
    await _clean(client, owner, item)


async def test_two_simultaneous_posts_with_the_same_id(client, owner):
    """Same sender id twice at once: one move, one money entry, no 500."""
    import asyncio

    item = await _item(client, owner, "Race feed")
    move_id = str(uuid.uuid4())
    body = {"id": move_id, "item_asset_id": item, "delta": "10", "unit": "kg", "reason": "purchase", "total_cost": "300"}
    first, second = await asyncio.gather(
        client.post("/api/stock/moves", headers=owner, json=body),
        client.post("/api/stock/moves", headers=owner, json=body),
    )
    assert first.status_code < 500 and second.status_code < 500
    assert first.status_code in (200, 201) and second.status_code in (200, 201)
    moves = (await client.get(f"/api/stock/moves?item_asset_id={item}", headers=owner)).json()
    assert len([m for m in moves if m["id"] == move_id]) == 1
    assert len(await _money_out(client, owner, item)) == 1
    await _clean(client, owner, item)


async def test_kg_purchase_of_a_bag_unit_item_buys_bags_once(client, owner):
    """H5b: a kg purchase of a bag-unit item converts to bags and pays money once."""
    from decimal import Decimal

    r = await client.post("/api/assets", headers=owner, json={
        "type": "inventory", "name": "Bag feed",
        "details": {"unit": "bag", "bag_size": "25"},
    })
    assert r.status_code == 201
    item = r.json()["id"]
    move = (await client.post("/api/stock/moves", headers=owner, json={
        "item_asset_id": item, "delta": "50", "unit": "kg",
        "reason": "purchase", "total_cost": "1000", "cash_category": "feed",
    })).json()
    assert move["unit"] == "bag"
    assert Decimal(move["delta"]) == Decimal("2.000")
    levels = [l for l in (await client.get("/api/stock/levels", headers=owner)).json()
              if l["item_asset_id"] == item]
    assert Decimal(levels[0]["quantity"]) == Decimal("2.000")
    assert levels[0]["unit"] == "bag"
    assert Decimal(levels[0]["avg_unit_cost"]) == Decimal("500")  # per bag, from the total paid
    out = await _money_out(client, owner, item)
    assert len(out) == 1
    assert out[0]["amount"] in ("1000.00", "1000")
    assert "2" in out[0]["note"] and "bag" in out[0]["note"]
    await _clean(client, owner, item)

    # Without a bag weight the refusal stays: there is no honest number of bags.
    r = await client.post("/api/assets", headers=owner, json={
        "type": "inventory", "name": "Bag feed no size", "details": {"unit": "bag"},
    })
    assert r.status_code == 201
    nosize = r.json()["id"]
    r = await client.post("/api/stock/moves", headers=owner, json={
        "item_asset_id": nosize, "delta": "50", "unit": "kg", "reason": "purchase",
    })
    assert r.status_code == 422
    assert "bag weight" in r.text
    assert await _money_out(client, owner, nosize) == []
