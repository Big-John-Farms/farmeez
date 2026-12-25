"""H21: one simple crop plan, its dated jobs and its one-at-a-time rule.

The farmer types the days; the Hub only turns day numbers into dates. Every
dated job is an ordinary pending task, so phones get it through normal sync.
"""

import asyncio
import uuid
from datetime import date, timedelta

import pytest
from sqlalchemy import func, select, update

from app.db import SessionLocal
from app.models import CropPlan, Log


def _payload(**overrides):
    body = {
        "request_id": str(uuid.uuid4()),
        "crop_name": "Rice, field 2",
        "start_date": str(date.today()),
        "jobs": [
            {"title": "Prepare the bed", "type": "activity", "day": 0},
            {"title": "Check the water", "type": "observation", "day": 3},
        ],
    }
    body.update(overrides)
    return body


async def _create(client, owner, body=None):
    r = await client.post("/api/crop-plans", json=body or _payload(), headers=owner)
    assert r.status_code == 201, r.text
    return r.json()


async def _tasks(plan_id):
    async with SessionLocal() as session:
        return list(
            (
                await session.execute(
                    select(Log)
                    .where(Log.details["crop_plan_id"].astext == str(plan_id))
                    .order_by(Log.due_date, Log.title)
                )
            )
            .scalars()
            .all()
        )


@pytest.fixture(autouse=True)
async def one_plan_at_a_time():
    """Close anything left active so each test starts with the one-plan slot free."""
    async with SessionLocal() as session:
        await session.execute(
            update(CropPlan).where(CropPlan.status == "active").values(status="finished")
        )
        await session.commit()
    yield


async def test_preview_equals_created_jobs_date_by_date(client, owner):
    body = _payload(
        start_date=str(date.today() - timedelta(days=2)),
        jobs=[
            {"title": "Water", "type": "activity", "day": 0},
            {"title": "Feed", "type": "feeding", "day": 2, "repeat_every": 3, "repeat_until": 8},
        ],
    )
    preview = await client.post("/api/crop-plans/preview", json=body, headers=owner)
    assert preview.status_code == 200, preview.text
    shown = preview.json()["jobs"]
    # day 0, then 2, 5, 8 for the repeat: four dated jobs
    assert [job["day"] for job in shown] == [0, 2, 5, 8]

    made = await _create(client, owner, body)
    assert [(j["title"], j["type"], j["day"], j["due_date"]) for j in made["jobs"]] == [
        (j["title"], j["type"], j["day"], j["due_date"]) for j in shown
    ]
    tasks = await _tasks(made["id"])
    assert [(t.title, t.due_date.isoformat()) for t in tasks] == [
        (j["title"], j["due_date"]) for j in shown
    ]
    assert made["task_ids"] == [j["task_id"] for j in made["jobs"]]


async def test_preview_writes_nothing(client, owner):
    async with SessionLocal() as session:
        plans_before = (await session.execute(select(func.count()).select_from(CropPlan))).scalar_one()
        logs_before = (await session.execute(select(func.count()).select_from(Log))).scalar_one()
    r = await client.post("/api/crop-plans/preview", json=_payload(), headers=owner)
    assert r.status_code == 200, r.text
    async with SessionLocal() as session:
        assert (await session.execute(select(func.count()).select_from(CropPlan))).scalar_one() == plans_before
        assert (await session.execute(select(func.count()).select_from(Log))).scalar_one() == logs_before


async def test_same_request_id_twice_is_one_plan(client, owner):
    body = _payload()
    first = await _create(client, owner, body)
    second = await _create(client, owner, body)
    assert second["id"] == first["id"]
    async with SessionLocal() as session:
        rows = (
            await session.execute(
                select(CropPlan).where(CropPlan.request_id == uuid.UUID(body["request_id"]))
            )
        ).scalars().all()
        assert len(rows) == 1
        tasks = (
            await session.execute(
                select(func.count()).select_from(Log).where(
                    Log.details["crop_plan_id"].astext == first["id"]
                )
            )
        ).scalar_one()
        assert tasks == len(first["task_ids"])


async def test_same_request_id_with_other_content_is_refused(client, owner):
    body = _payload()
    await _create(client, owner, body)
    changed = dict(body, crop_name="Other crop")
    r = await client.post("/api/crop-plans", json=changed, headers=owner)
    assert r.status_code == 409 and "another plan" in r.text
    changed_job = dict(body, jobs=[{"title": "Other job", "type": "activity", "day": 1}])
    r = await client.post("/api/crop-plans", json=changed_job, headers=owner)
    assert r.status_code == 409


async def test_two_parallel_creates_make_one_plan(client, owner):
    body = _payload()
    a, b = await asyncio.gather(
        client.post("/api/crop-plans", json=body, headers=owner),
        client.post("/api/crop-plans", json=body, headers=owner),
    )
    assert (a.status_code, b.status_code) == (201, 201), (a.text, b.text)
    assert a.json()["id"] == b.json()["id"]
    async with SessionLocal() as session:
        count = (
            await session.execute(
                select(func.count()).select_from(CropPlan).where(
                    CropPlan.request_id == uuid.UUID(body["request_id"])
                )
            )
        ).scalar_one()
        assert count == 1


async def test_a_second_active_plan_is_refused_until_the_first_closes(client, owner):
    first = await _create(client, owner)
    r = await client.post("/api/crop-plans", json=_payload(), headers=owner)
    assert r.status_code == 409
    assert r.json()["detail"] == "Finish or stop the current plan first."

    done = await client.post(f"/api/crop-plans/{first['id']}/finish", headers=owner)
    assert done.status_code == 200, done.text
    assert done.json()["status"] == "finished"
    second = await _create(client, owner)
    assert second["id"] != first["id"]


async def test_two_parallel_creates_with_different_ids_make_one_plan(client, owner):
    a, b = await asyncio.gather(
        client.post("/api/crop-plans", json=_payload(), headers=owner),
        client.post("/api/crop-plans", json=_payload(), headers=owner),
    )
    assert sorted([a.status_code, b.status_code]) == [201, 409], (a.text, b.text)
    assert (a if a.status_code == 409 else b).json()["detail"] == "Finish or stop the current plan first."


async def test_finish_leaves_open_jobs_and_says_how_many(client, owner):
    plan = await _create(
        client, owner,
        _payload(jobs=[
            {"title": "One", "type": "activity", "day": 0},
            {"title": "Two", "type": "activity", "day": 1},
            {"title": "Three", "type": "activity", "day": 2},
        ]),
    )
    done_id = plan["task_ids"][0]
    assert (await client.post(f"/api/tasks/{done_id}/complete", json={}, headers=owner)).status_code == 200
    r = await client.post(f"/api/crop-plans/{plan['id']}/finish", headers=owner)
    assert r.status_code == 200, r.text
    assert r.json()["open_jobs"] == 2
    remaining = await _tasks(plan["id"])
    assert len(remaining) == 3 and all(t.deleted_at is None for t in remaining)
    assert (await client.post(f"/api/crop-plans/{plan['id']}/finish", headers=owner)).status_code == 409


async def test_stop_cancels_only_future_pending_jobs_nobody_started(client, owner):
    start = date.today() - timedelta(days=10)
    plan = await _create(
        client, owner,
        _payload(start_date=str(start), jobs=[
            {"title": "Past", "type": "activity", "day": 0},
            {"title": "Future plain", "type": "activity", "day": 15},
            {"title": "Future done", "type": "activity", "day": 16},
            {"title": "Future started", "type": "activity", "day": 17},
        ]),
    )
    by_title = {t.title: t for t in await _tasks(plan["id"])}
    assert (await client.post(f"/api/tasks/{by_title['Future done'].id}/complete", json={}, headers=owner)).status_code == 200
    assert (await client.post(f"/api/tasks/{by_title['Future started'].id}/start", json={}, headers=owner)).status_code == 200

    r = await client.post(f"/api/crop-plans/{plan['id']}/stop", headers=owner)
    assert r.status_code == 200, r.text
    assert r.json()["status"] == "stopped"
    after = {t.title: t for t in await _tasks(plan["id"])}
    assert after["Future plain"].deleted_at is not None
    assert after["Past"].deleted_at is None
    assert after["Future done"].deleted_at is None
    assert after["Future started"].deleted_at is None
    # stopping again changes nothing
    again = await client.post(f"/api/crop-plans/{plan['id']}/stop", headers=owner)
    assert again.status_code == 200 and again.json()["status"] == "stopped"


async def test_jobs_are_ordinary_tasks_for_phones(client, owner):
    plan = await _create(client, owner)
    listed = (await client.get("/api/tasks?due_to=2100-01-01", headers=owner)).json()
    ids = {task["id"] for task in listed}
    assert set(plan["task_ids"]) <= ids
    one = next(task for task in listed if task["id"] == plan["task_ids"][0])
    assert one["status"] == "pending" and one["due_date"] is not None


async def test_plan_links_the_place_and_the_item(client, owner):
    r = await client.post("/api/crop-plans", json=_payload(asset_id=str(uuid.uuid4())), headers=owner)
    assert r.status_code == 404
    area = (await client.post("/api/areas", json={"name": "North field"}, headers=owner)).json()
    asset = (await client.post("/api/assets", json={"type": "plant", "name": "Mango row"}, headers=owner)).json()
    plan = await _create(client, owner, _payload(area_id=area["id"], asset_id=asset["id"]))
    tasks = await _tasks(plan["id"])
    assert tasks and all(t.area_id == uuid.UUID(area["id"]) and t.primary_asset_id == uuid.UUID(asset["id"]) for t in tasks)


async def test_workers_only_meet_the_jobs(client, owner, worker):
    assert (await client.get("/api/crop-plans", headers=worker["headers"])).status_code == 403
    r = await client.post("/api/crop-plans/preview", json=_payload(), headers=worker["headers"])
    assert r.status_code == 403
    plan = await _create(client, owner)
    listed = (await client.get("/api/tasks?due_to=2100-01-01", headers=worker["headers"])).json()
    assert set(plan["task_ids"]) <= {task["id"] for task in listed}


@pytest.mark.parametrize(
    "overrides",
    [
        {"jobs": [{"title": "x", "type": "activity", "day": 0}] * 21},
        {"jobs": [{"title": "x", "type": "activity", "day": 0, "repeat_every": 1, "repeat_until": 365}]},
        {"jobs": [{"title": "x", "type": "activity", "day": 366}]},
        {"jobs": [{"title": "x", "type": "dance", "day": 0}]},
        {"jobs": [{"title": "x", "type": "activity", "day": 5, "repeat_every": 2, "repeat_until": 4}]},
        {"jobs": [{"title": "x", "type": "activity", "day": 0, "repeat_every": 2}]},
        {"jobs": []},
        {"crop_name": "x" * 121},
        {"crop_name": "   "},
        {"end_date": str(date.today() - timedelta(days=1))},
    ],
)
async def test_bad_plans_are_refused(client, owner, overrides):
    r = await client.post("/api/crop-plans/preview", json=_payload(**overrides), headers=owner)
    assert r.status_code == 422, r.text


async def test_two_hundred_dated_jobs_is_allowed(client, owner):
    body = _payload(jobs=[
        {"title": f"Job {i}", "type": "activity", "day": i, "repeat_every": 1, "repeat_until": i + 9}
        for i in range(0, 200, 10)
    ])
    r = await client.post("/api/crop-plans/preview", json=body, headers=owner)
    assert r.status_code == 200, r.text
    assert r.json()["job_count"] == 200
