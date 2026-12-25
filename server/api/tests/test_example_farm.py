"""W28b: the example farm is labeled, added once, and removed without touching real records."""

import asyncio

from sqlalchemy import select

from app.db import SessionLocal
from app.models import Area, Asset, Log

TAG = "example-farm-w28"


async def test_example_farm_adds_once_and_removes_only_its_own_rows(client, owner):
    r = await client.post("/api/example-farm", headers=owner)
    assert r.status_code == 201, r.text
    first = r.json()
    assert first["created"] == {"animals": 3, "plants": 3, "inventory": 2, "tasks": 5}
    assert first["tag"] == TAG

    # Every sample row is visibly labeled, including areas and jobs.
    async with SessionLocal() as session:
        area_names = [
            a.name
            for a in (
                await session.execute(
                    select(Area).where(Area.notes == f"Example data - {TAG}", Area.deleted_at.is_(None))
                )
            ).scalars()
        ]
        task_titles = [
            t.title
            for t in (
                await session.execute(
                    select(Log).where(Log.details["example"].astext == TAG, Log.deleted_at.is_(None))
                )
            ).scalars()
        ]
    assert len(area_names) == 4 and all(n.startswith("Example") for n in area_names), area_names
    assert len(task_titles) == 5 and all(t.startswith("Example") for t in task_titles), task_titles

    # A second press adds nothing.
    again = await client.post("/api/example-farm", headers=owner)
    assert again.status_code == 201
    assert again.json()["already"] is True

    # A real record made by the owner stays after the example is removed.
    real = await client.post("/api/assets", headers=owner, json={"type": "animal", "name": "Real Cow"})
    assert real.status_code == 201, real.text
    real_id = real.json()["id"]

    rm = await client.delete("/api/example-farm", headers=owner)
    assert rm.status_code == 200, rm.text
    assert rm.json()["removed"] == {"assets": 8, "tasks": 5, "areas": 4}

    assert (await client.get(f"/api/assets/{real_id}", headers=owner)).status_code == 200
    async with SessionLocal() as session:
        left = list((await session.execute(select(Asset).where(Asset.details["example"].astext == TAG, Asset.deleted_at.is_(None)))).scalars())
        tasks = list((await session.execute(select(Log).where(Log.details["example"].astext == TAG, Log.deleted_at.is_(None)))).scalars())
        areas = list((await session.execute(select(Area).where(Area.deleted_at.is_(None), Area.notes.like(f"%{TAG}%")))).scalars())
    assert left == [] and tasks == [] and areas == []

    # Removing again is harmless.
    assert (await client.delete("/api/example-farm", headers=owner)).json()["removed"] == {"assets": 0, "tasks": 0, "areas": 0}


async def test_a_worker_cannot_add_or_remove_the_example_farm(client, worker):
    assert (await client.post("/api/example-farm", headers=worker["headers"])).status_code == 403
    assert (await client.delete("/api/example-farm", headers=worker["headers"])).status_code == 403


async def test_two_simultaneous_adds_create_one_example_farm(client, owner):
    first, second = await asyncio.gather(
        client.post("/api/example-farm", headers=owner),
        client.post("/api/example-farm", headers=owner),
    )
    assert first.status_code == 201 and second.status_code == 201, (first.text, second.text)
    bodies = [first.json(), second.json()]
    assert sorted(b["already"] for b in bodies) == [False, True]
    assert bodies[0]["created"] == bodies[1]["created"]
    async with SessionLocal() as session:
        assets = list((await session.execute(select(Asset).where(Asset.details["example"].astext == TAG, Asset.deleted_at.is_(None)))).scalars())
        tasks = list((await session.execute(select(Log).where(Log.details["example"].astext == TAG, Log.deleted_at.is_(None)))).scalars())
        areas = list((await session.execute(select(Area).where(Area.notes == f"Example data - {TAG}", Area.deleted_at.is_(None)))).scalars())
    assert len(assets) == 8 and len(tasks) == 5 and len(areas) == 4
    rm = await client.delete("/api/example-farm", headers=owner)
    assert rm.status_code == 200
    assert rm.json()["removed"] == {"assets": 8, "tasks": 5, "areas": 4}
