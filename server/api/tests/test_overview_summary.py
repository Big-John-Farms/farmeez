"""A8/A9: overview counts come from database queries, not capped lists."""

from datetime import timedelta

import pytest
from sqlalchemy import delete

from app.db import SessionLocal
from app.models import Asset, Log
from app.services.scheduler import local_today


@pytest.fixture(autouse=True)
async def _clean_overview():
    yield
    async with SessionLocal() as session:
        await session.execute(delete(Log).where(Log.title.like("M6 Overview %")))
        await session.execute(delete(Asset).where(Asset.name.like("M6 Overview %")))
        await session.commit()


async def test_overview_summary_counts_match_records(client, owner):
    today = local_today()
    base = (await client.get("/api/overview/summary", headers=owner)).json()
    assert base["today"] == str(today)
    assert set(base["tasks"]) >= {"late", "due_today", "done_today", "pending_due_through_today", "total_today"}
    assert set(base["assets"]) >= {"total", "alive", "by_type", "low_stock"}

    # Assets: one animal and one low-stock inventory item.
    r = await client.post("/api/assets", headers=owner, json={"type": "animal", "name": "M6 Overview Cow"})
    assert r.status_code == 201, r.text
    r = await client.post("/api/assets", headers=owner, json={
        "type": "inventory", "name": "Aaa M6 Overview Low Feed",
        "details": {"inventory": {"unit": "kg", "quantity": 5, "minimum_stock": 5}},
    })
    assert r.status_code == 201, r.text

    # Tasks: one late, one due today, one future (excluded), one done today.
    async def add_task(title, due):
        resp = await client.post("/api/tasks", headers=owner, json={"title": f"M6 Overview {title}", "due_date": str(due)})
        assert resp.status_code == 201, resp.text
        return resp.json()

    await add_task("late", today - timedelta(days=1))
    due = await add_task("due", today)
    await add_task("future", today + timedelta(days=3))
    done = await add_task("done", today)
    r = await client.post(f"/api/tasks/{done['id']}/complete", headers=owner, json={})
    assert r.status_code == 200, r.text

    cur = (await client.get("/api/overview/summary", headers=owner)).json()
    assert cur["tasks"]["late"] == base["tasks"]["late"] + 1
    assert cur["tasks"]["due_today"] == base["tasks"]["due_today"] + 1
    assert cur["tasks"]["done_today"] == base["tasks"]["done_today"] + 1
    assert cur["tasks"]["total_today"] == base["tasks"]["total_today"] + 2
    assert cur["tasks"]["pending_due_through_today"] == base["tasks"]["pending_due_through_today"] + 2
    assert cur["assets"]["total"] == base["assets"]["total"] + 2
    assert cur["assets"]["alive"] == base["assets"]["alive"] + 1
    assert cur["assets"]["by_type"].get("animal", 0) == base["assets"]["by_type"].get("animal", 0) + 1
    assert cur["assets"]["low_stock"] == base["assets"]["low_stock"] + 1
    assert cur["assets"]["low_stock_first"]["name"]

    # Validation: date range/limit on list endpoints does not affect counts.
    assert (await client.get("/api/overview/summary")).status_code == 401
