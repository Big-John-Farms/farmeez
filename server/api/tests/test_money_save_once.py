"""A double tap or a retry on weak Wi-Fi never books money twice."""

import asyncio
import uuid

from sqlalchemy import func, select

from app.db import SessionLocal
from app.models import CashEntry


async def _count(**where):
    async with SessionLocal() as s:
        return (await s.execute(select(func.count()).select_from(CashEntry).filter_by(**where))).scalar_one()


async def _on_hand(client, owner):
    return float((await client.get("/api/money/dashboard", headers=owner)).json()["summary"]["cash_on_hand"])


async def test_entry_sent_many_times_at_once_is_saved_once(client, owner):
    body = {"id": str(uuid.uuid4()), "day": "2024-02-10", "direction": "out", "amount": "500", "category": "other", "note": "once"}
    rs = await asyncio.gather(*(client.post("/api/cash-entries", headers=owner, json=body) for _ in range(6)))
    assert {r.status_code for r in rs} == {201} and {r.json()["id"] for r in rs} == {body["id"]}
    assert await _count(note="once") == 1


async def test_same_id_with_another_amount_is_refused(client, owner):
    body = {"id": str(uuid.uuid4()), "day": "2024-02-10", "direction": "out", "amount": "500.50", "category": "other"}
    assert (await client.post("/api/cash-entries", headers=owner, json=body)).status_code == 201
    assert (await client.post("/api/cash-entries", headers=owner, json=body)).status_code == 201
    r = await client.post("/api/cash-entries", headers=owner, json={**body, "amount": "700"})
    assert r.status_code == 409
    async with SessionLocal() as s:
        assert str((await s.get(CashEntry, uuid.UUID(body["id"]))).amount) == "500.50"


async def test_entries_without_an_id_still_work(client, owner):
    body = {"day": "2024-02-11", "direction": "in", "amount": "20", "category": "other", "note": "old app"}
    for _ in range(2):
        assert (await client.post("/api/cash-entries", headers=owner, json=body)).status_code == 201
    assert await _count(note="old app") == 2  # two real, equal sales are two entries


async def test_cash_count_sent_many_times_adjusts_once(client, owner):
    before = await _on_hand(client, owner)
    target = round(abs(before) + 1000, 2)
    note = f"count {uuid.uuid4()}"
    body = {"id": str(uuid.uuid4()), "counted_amount": str(target), "note": note}
    rs = await asyncio.gather(*(client.post("/api/money/cash-count", headers=owner, json=body) for _ in range(5)))
    assert {r.status_code for r in rs} == {201} and await _count(note=note) == 1
    assert await _on_hand(client, owner) == target


async def test_cash_counts_without_an_id_never_adjust_twice(client, owner):
    before = await _on_hand(client, owner)
    target = round(abs(before) + 777, 2)
    note = f"count {uuid.uuid4()}"
    rs = await asyncio.gather(*(
        client.post("/api/money/cash-count", headers=owner, json={"counted_amount": str(target), "note": note}) for _ in range(5)))
    assert sorted(r.status_code for r in rs) == [201, 422, 422, 422, 422] and await _count(note=note) == 1
    assert await _on_hand(client, owner) == target
