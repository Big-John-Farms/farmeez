"""Pages: sorting money as shown, stock left after each move, moving a repeating job."""

import uuid
from datetime import timedelta
from decimal import Decimal

import pytest
from sqlalchemy import delete, select

from app.db import SessionLocal
from app.models import Alert, Asset, CashEntry, Log, Reading, Schedule, StockMove
from app.services.scheduler import local_today

MARK = "PAGELIST"


@pytest.fixture(autouse=True)
async def _clean():
    yield
    async with SessionLocal() as session:
        await session.execute(delete(CashEntry).where(CashEntry.note.like(f"{MARK}%")))
        ids = list((await session.execute(select(Asset.id).where(Asset.name.like(f"{MARK}%")))).scalars())
        for asset_id in ids:
            await session.execute(delete(Alert).where(Alert.device_serial == f"stock:{asset_id}"))
            await session.execute(delete(Reading).where(Reading.device_serial == f"stock:{asset_id}"))
        await session.execute(delete(StockMove).where(StockMove.item_asset_id.in_(ids)))
        await session.execute(delete(Asset).where(Asset.id.in_(ids)))
        await session.commit()


async def test_amount_sorts_the_way_it_is_shown(client, owner):
    today = str(local_today())
    for direction, amount in (("out", "9500"), ("in", "7800"), ("out", "40"), ("in", "300")):
        r = await client.post("/api/cash-entries", headers=owner, json={
            "day": today, "direction": direction, "amount": amount, "category": "other", "note": f"{MARK} {uuid.uuid4().hex}"})
        assert r.status_code == 201, r.text
    for order in ("asc", "desc"):
        rows = (await client.get(f"/api/cash-entries?q={MARK}&sort=amount&order={order}", headers=owner)).json()
        signed = [Decimal(str(e["amount"])) * (1 if e["direction"] == "in" else -1) for e in rows]
        assert signed == sorted([Decimal(-9500), Decimal(-40), Decimal(300), Decimal(7800)], reverse=order == "desc")
    assert (await client.get("/api/cash-entries?sort=category&order=asc", headers=owner)).status_code == 200


async def test_each_stock_move_says_what_was_left(client, owner):
    today = local_today()
    item = (await client.post("/api/assets", headers=owner, json={
        "type": "inventory", "name": f"{MARK} feed", "details": {"inventory": {"unit": "kg", "quantity": 0}}})).json()
    # Entered out of order: the oldest day still comes first in the running amount.
    for back, delta, unit in ((1, "-30", "kg"), (5, "100", "kg"), (3, "2", "liter"), (0, "-80", "kg")):
        await client.post("/api/stock/moves", headers=owner, json={
            "id": str(uuid.uuid4()), "item_asset_id": item["id"], "delta": delta, "unit": unit,
            "reason": "adjustment", "day": str(today - timedelta(days=back))})
    rows = (await client.get(f"/api/stock/moves?item_asset_id={item['id']}", headers=owner)).json()
    left = {m["day"]: m["balance"] for m in rows if m["unit"] == "kg"}
    assert [Decimal(left[str(today - timedelta(days=b))]) for b in (5, 1, 0)] == [100, 70, -10]
    level = next(x for x in (await client.get("/api/stock/levels", headers=owner)).json() if x["item_asset_id"] == item["id"])
    last = max((m for m in rows if m["balance"] is not None), key=lambda m: m["seq"])
    assert Decimal(str(level["quantity"])) == Decimal(last["balance"])  # the list and the level never disagree
    assert all(m["balance"] is None for m in rows if m["unit"] == "liter")  # cannot be added up: unknown, not zero


async def test_repeating_job_cannot_land_on_a_day_that_has_it(client, owner):
    today = local_today()
    r = await client.post("/api/schedules", headers=owner, json={
        "title": f"{MARK} feed", "type": "feeding", "freq": "daily", "interval": 1, "start_date": str(today)})
    assert r.status_code in (200, 201), r.text
    sid = uuid.UUID(r.json()["id"])
    async with SessionLocal() as session:
        jobs = list((await session.execute(select(Log).where(Log.schedule_id == sid).order_by(Log.due_date))).scalars())
        if len(jobs) < 2:
            have = {j.due_date for j in jobs}
            for n in range(2):
                day = today + timedelta(days=n)
                if day not in have:
                    session.add(Log(type="feeding", title=f"{MARK} feed", status="pending", due_date=day, schedule_id=sid))
            await session.commit()
            jobs = list((await session.execute(select(Log).where(Log.schedule_id == sid).order_by(Log.due_date))).scalars())
    first, second, last = jobs[0], jobs[1], jobs[-1]
    clash = await client.patch(f"/api/tasks/{first.id}", headers=owner, json={"due_date": str(second.due_date)})
    assert clash.status_code == 409 and "already planned" in clash.text
    free = await client.patch(f"/api/tasks/{first.id}", headers=owner, json={"due_date": str(last.due_date + timedelta(days=9)), "due_time": "08:00"})
    assert free.status_code == 200 and free.json()["due_time"].startswith("08:00")
    async with SessionLocal() as session:
        await session.execute(delete(Log).where(Log.schedule_id == sid))
        await session.execute(delete(Schedule).where(Schedule.id == sid))
        await session.commit()
