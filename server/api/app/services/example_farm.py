"""Create or remove a small example farm with sample data (W28b first run).

Assets and jobs carry ``details.example = EXAMPLE_TAG``; the four areas have no
details column, so they are labeled by their "Example ..." names and tagged in
their notes. Every sample record therefore shows "Example" in the UI and can be
removed again by one button without touching real records. Removal is a soft
delete (``deleted_at``), the same as every other Hub delete.
This is a free feature: it lives in core and its test is in ``api/tests``.
"""

from __future__ import annotations

import uuid
from datetime import UTC, datetime, time, timedelta

from sqlalchemy import func, select
from sqlalchemy.ext.asyncio import AsyncSession

from ..models import Area, Asset, Log
from .farm_day import farm_today
from .labels import new_code
from .sync import touch

EXAMPLE_TAG = "example-farm-w28"


async def _tagged(session: AsyncSession, model) -> list:
    stmt = select(model).where(model.details["example"].astext == EXAMPLE_TAG, model.deleted_at.is_(None))
    return list((await session.execute(stmt)).scalars())


def _counts(assets: list, logs: list) -> dict:
    return {
        "animals": sum(1 for a in assets if a.type == "animal"),
        "plants": sum(1 for a in assets if a.type == "plant"),
        "inventory": sum(1 for a in assets if a.type == "inventory"),
        "tasks": len(logs),
    }


async def create_example_farm(session: AsyncSession, actor) -> dict:
    """Create a small example farm with labeled data; a second press adds nothing."""
    # Serialize concurrent adds so a double tap cannot create two example farms.
    await session.execute(select(func.pg_advisory_xact_lock(func.hashtext("example_farm"))))
    existing_assets = await _tagged(session, Asset)
    existing_logs = await _tagged(session, Log)
    if existing_assets or existing_logs:
        await session.commit()
        return {"created": _counts(existing_assets, existing_logs), "tag": EXAMPLE_TAG, "already": True}

    today = farm_today()  # the farm's day, never the server's raw date

    # Places are areas; items point at them. Area has no details column, so the
    # visible "Example" prefix and the notes tag are how they are labeled.
    areas = []
    for name in ["Example Home", "Example Field 1", "Example Pond 1", "Example Barn"]:
        area = Area(id=uuid.uuid4(), name=name, notes=f"Example data - {EXAMPLE_TAG}")
        session.add(area)
        areas.append(area)
    await session.flush()
    home_id, field_id, _, barn_id = (a.id for a in areas)

    # Animals: sample species, breed, sex, weight and health; no yields or costs.
    animals = []
    animal_data = [
        ("Example Cow", "cattle", "female", "Bos taurus", 450),
        ("Example Goat", "goat", "female", "Capra hircus", 45),
        ("Example Chickens", "chicken", "group", "Gallus gallus", 10),
    ]
    for name, species, sex, breed, weight in animal_data:
        animal = Asset(
            id=uuid.uuid4(),
            code=new_code(),
            type="animal",
            name=name,
            area_id=barn_id,
            details={
                "example": EXAMPLE_TAG,
                "animal": {
                    "species": species,
                    "sex": sex,
                    "breed": breed,
                    "weight_kg": weight,
                    "health": "healthy",
                },
            },
            created_by=actor.id if actor else None,
        )
        session.add(animal)
        animals.append(animal)
    await session.flush()

    # Plants: fixed sample harvest offsets (90/180/30 days from the farm day), not a forecast; no yield guess.
    plants = []
    plant_data = [
        ("Example Rice", "Oryza sativa", "rice", field_id, 90),
        ("Example Mango", "Mangifera indica", "mango", field_id, 180),
        ("Example Basil", "Ocimum basilicum", "basil", home_id, 30),
    ]
    for name, species, crop_type, area_id, days in plant_data:
        plant = Asset(
            id=uuid.uuid4(),
            code=new_code(),
            type="plant",
            name=name,
            area_id=area_id,
            details={
                "example": EXAMPLE_TAG,
                "plant": {
                    "species": species,
                    "crop_type": crop_type,
                    "health": "healthy",
                    "expected_harvest_date": (today + timedelta(days=days)).isoformat(),
                },
            },
            created_by=actor.id if actor else None,
        )
        session.add(plant)
        plants.append(plant)
    await session.flush()

    # Stock items: a count and a unit, no invented price.
    inventory = []
    inv_data = [
        ("Example Feed", "feed", "kg", 100, 10),
        ("Example Fertilizer", "fertilizer", "kg", 50, 5),
    ]
    for name, category, unit, qty, min_stock in inv_data:
        item = Asset(
            id=uuid.uuid4(),
            code=new_code(),
            type="inventory",
            name=name,
            area_id=barn_id,
            details={
                "example": EXAMPLE_TAG,
                "inventory": {
                    "category": category,
                    "unit": unit,
                    "quantity": qty,
                    "minimum_stock": min_stock,
                },
            },
            created_by=actor.id if actor else None,
        )
        session.add(item)
        inventory.append(item)
    await session.flush()

    # Jobs: visible "Example:" prefix in every list, and a tagged note.
    tasks = []
    task_data = [
        ("Example: Feed animals", "feeding", 0, "07:00"),
        ("Example: Check water", "observation", 0, "08:00"),
        ("Example: Water plants", "input", 1, "07:00"),
        ("Example: Clean barn", "maintenance", 2, "09:00"),
        ("Example: Check fences", "maintenance", 3, "10:00"),
    ]
    for title, type_, in_days, due_time in task_data:
        task = Log(
            id=uuid.uuid4(),
            type=type_,
            status="pending",
            title=title,
            notes=f"Example task - {EXAMPLE_TAG}",
            quantities=[],
            due_date=today + timedelta(days=in_days),
            due_time=time.fromisoformat(due_time),
            created_by=actor.id if actor else None,
            details={"example": EXAMPLE_TAG},
        )
        session.add(task)
        tasks.append(task)
    await session.flush()

    # New rows need a rev bump so phones pull them.
    for asset in animals + plants + inventory:
        await touch(session, Asset, asset.id)
    for task in tasks:
        await touch(session, Log, task.id)

    await session.commit()
    return {"created": _counts(animals + plants + inventory, tasks), "tag": EXAMPLE_TAG, "already": False}


async def remove_example_farm(session: AsyncSession, actor) -> dict:
    """Soft-delete every row made by create_example_farm and nothing else."""
    await session.execute(select(func.pg_advisory_xact_lock(func.hashtext("example_farm"))))
    removed = {"assets": 0, "tasks": 0, "areas": 0}
    now = datetime.now(UTC)
    for model, key in ((Asset, "assets"), (Log, "tasks")):
        rows = await _tagged(session, model)
        for row in rows:
            row.deleted_at = now
            await touch(session, model, row.id)
        removed[key] = len(rows)
    area_rows = list(
        (
            await session.execute(
                select(Area).where(Area.notes == f"Example data - {EXAMPLE_TAG}", Area.deleted_at.is_(None))
            )
        ).scalars()
    )
    for row in area_rows:
        row.deleted_at = now
    removed["areas"] = len(area_rows)
    await session.commit()
    return {"removed": removed, "tag": EXAMPLE_TAG}
