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
