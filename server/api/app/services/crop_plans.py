"""One simple crop plan (H21): the farmer types the days, the Hub dates the jobs.

A plan keeps a snapshot of its dated jobs, and every job becomes an ordinary
pending task in the same transaction, so phones receive them through normal
sync. A retry with the same request id returns the first plan; the same id with
other content is refused. One plan runs at a time by default; the limit is a
hook so a farm setup can change it.
"""

from __future__ import annotations

import json
import uuid
from datetime import UTC, date, datetime, timedelta
from typing import Literal

from fastapi import HTTPException, status
from pydantic import BaseModel, ConfigDict, Field, field_validator, model_validator
from sqlalchemy import func, select, text
from sqlalchemy.ext.asyncio import AsyncSession

from ..extensions import hooks
from ..models import LOG_TYPES, Area, Asset, CropPlan, Log
from . import events
from .scheduler import local_today
from .sync import touch

MAX_JOB_LINES = 20
MAX_DATED_JOBS = 200
MAX_DAY = 365
LIMIT_MESSAGE = "Finish or stop the current plan first."

CropWorkType = Literal[LOG_TYPES]  # type: ignore[valid-type]


class CropJobLine(BaseModel):
    """One line the farmer typed: a job, its work type and a day number.

    A line may repeat every N days until day M. No day, rate or product is
    suggested: every number here comes from the farmer.
    """

    model_config = ConfigDict(extra="forbid")

    title: str = Field(min_length=1, max_length=120)
    type: CropWorkType
    day: int = Field(ge=0, le=MAX_DAY)
    repeat_every: int | None = Field(default=None, ge=1, le=MAX_DAY)
    repeat_until: int | None = Field(default=None, ge=0, le=MAX_DAY)

    @field_validator("title")
    @classmethod
    def _clean_title(cls, value: str) -> str:
        clean = value.strip()
        if not clean:
            raise ValueError("title is required")
        return clean

    @model_validator(mode="after")
    def _repeat_pair(self) -> "CropJobLine":
        if self.repeat_every is None and self.repeat_until is not None:
            raise ValueError("repeat_until needs repeat_every")
        if self.repeat_every is not None:
            if self.repeat_until is None:
                raise ValueError("repeat_every needs repeat_until")
            if self.repeat_until < self.day:
                raise ValueError("repeat_until must be on or after day")
        return self


class CropPlanIn(BaseModel):
    """The plan a farmer confirms: where it is, when it starts and its job lines."""

    model_config = ConfigDict(extra="forbid")

    request_id: uuid.UUID | None = None
    crop_name: str = Field(min_length=1, max_length=120)
    asset_id: uuid.UUID | None = None
    area_id: uuid.UUID | None = None
    start_date: date
    end_date: date | None = None
    jobs: list[CropJobLine] = Field(min_length=1, max_length=MAX_JOB_LINES)

    @field_validator("crop_name")
    @classmethod
    def _clean_crop_name(cls, value: str) -> str:
        clean = value.strip()
        if not clean:
            raise ValueError("crop name is required")
        return clean

    @model_validator(mode="after")
    def _end_after_start(self) -> "CropPlanIn":
        if self.end_date is not None and self.end_date < self.start_date:
            raise ValueError("end_date must be on or after start_date")
        return self


def expand_jobs(body: CropPlanIn) -> list[dict]:
    """Turn the typed lines into the dated jobs, in date order.

    This is the only place a date is made, so preview and create always agree.
    """
    jobs: list[dict] = []
    for line in body.jobs:
        days = [line.day]
        if line.repeat_every is not None:
            days = list(range(line.day, int(line.repeat_until) + 1, line.repeat_every))
        for day in days:
            due = body.start_date + timedelta(days=day)
            jobs.append(
                {
                    "title": line.title,
                    "type": line.type,
                    "day": day,
                    "due_date": due.isoformat(),
                    "repeat_every": line.repeat_every,
                    "repeat_until": line.repeat_until,
                    "task_id": None,
                }
            )
    if len(jobs) > MAX_DATED_JOBS:
        raise HTTPException(
            status.HTTP_422_UNPROCESSABLE_CONTENT,
            f"too many dated jobs: {len(jobs)}; the most is {MAX_DATED_JOBS}",
        )
    jobs.sort(key=lambda job: (job["due_date"], job["day"], job["title"], job["type"]))
    return jobs


def _content(body: CropPlanIn, jobs: list[dict]) -> dict:
    return {
        "crop_name": body.crop_name,
        "asset_id": str(body.asset_id) if body.asset_id else None,
        "area_id": str(body.area_id) if body.area_id else None,
        "start_date": body.start_date.isoformat(),
        "end_date": body.end_date.isoformat() if body.end_date else None,
        "jobs": [[job["title"], job["type"], job["day"], job["due_date"]] for job in jobs],
    }


def _stored_content(plan: CropPlan) -> dict:
    return {
        "crop_name": plan.crop_name,
        "asset_id": str(plan.asset_id) if plan.asset_id else None,
        "area_id": str(plan.area_id) if plan.area_id else None,
        "start_date": plan.start_date.isoformat(),
        "end_date": plan.end_date.isoformat() if plan.end_date else None,
        "jobs": [
            [job["title"], job["type"], job["day"], job["due_date"]]
            for job in (plan.jobs or [])
        ],
    }


def _same_content(plan: CropPlan, body: CropPlanIn, jobs: list[dict]) -> bool:
    return json.dumps(_stored_content(plan), sort_keys=True) == json.dumps(
        _content(body, jobs), sort_keys=True
    )


def plan_out(plan: CropPlan, open_jobs: int | None = None) -> dict:
    return {
        "id": str(plan.id),
        "request_id": str(plan.request_id),
        "crop_name": plan.crop_name,
        "asset_id": str(plan.asset_id) if plan.asset_id else None,
        "area_id": str(plan.area_id) if plan.area_id else None,
        "start_date": plan.start_date.isoformat(),
        "end_date": plan.end_date.isoformat() if plan.end_date else None,
        "status": plan.status,
        "jobs": list(plan.jobs or []),
        "task_ids": list(plan.task_ids or []),
        "created_at": plan.created_at.isoformat() if plan.created_at else None,
        "closed_at": plan.closed_at.isoformat() if plan.closed_at else None,
        "open_jobs": open_jobs,
    }


def preview(body: CropPlanIn) -> dict:
    jobs = expand_jobs(body)
    return {
        "crop_name": body.crop_name,
        "asset_id": str(body.asset_id) if body.asset_id else None,
        "area_id": str(body.area_id) if body.area_id else None,
        "start_date": body.start_date.isoformat(),
        "end_date": body.end_date.isoformat() if body.end_date else None,
        "job_count": len(jobs),
        "jobs": jobs,
    }


async def _check_links(session: AsyncSession, body: CropPlanIn) -> None:
    if body.asset_id is not None:
        asset = await session.get(Asset, body.asset_id)
        if asset is None or asset.deleted_at is not None:
            raise HTTPException(status.HTTP_404_NOT_FOUND, "no such item")
    if body.area_id is not None:
        area = await session.get(Area, body.area_id)
        if area is None or area.deleted_at is not None:
            raise HTTPException(status.HTTP_404_NOT_FOUND, "no such area")


async def _lock(session: AsyncSession, key: str) -> None:
    await session.execute(text("SELECT pg_advisory_xact_lock(hashtext(:key))"), {"key": key})


async def create_plan(session: AsyncSession, body: CropPlanIn, actor) -> tuple[CropPlan, bool]:
    """Create the plan and its pending jobs once.

    Returns the plan and whether it was made now. The request id is the
    idempotency key; the limit check is serialized too, so two people at once
    cannot make two active plans.
    """
    request_id = body.request_id or uuid.uuid4()
    jobs = expand_jobs(body)
    await _lock(session, f"crop_plan:request:{request_id}")
    existing = (
        await session.execute(select(CropPlan).where(CropPlan.request_id == request_id).with_for_update())
    ).scalar_one_or_none()
    if existing is not None:
        if existing.deleted_at is not None:
            raise HTTPException(
                status.HTTP_409_CONFLICT,
                "request id belongs to a removed plan; send a new id",
            )
        if not _same_content(existing, body, jobs):
            raise HTTPException(
                status.HTTP_409_CONFLICT, "request id already belongs to another plan"
            )
        return existing, False

    await _lock(session, "crop_plan:limit")
    limit = hooks.crop_plan_limit
    if limit is not None:
        active = (
            await session.execute(
                select(func.count())
                .select_from(CropPlan)
                .where(CropPlan.status == "active", CropPlan.deleted_at.is_(None))
            )
        ).scalar_one()
        if active >= limit:
            raise HTTPException(status.HTTP_409_CONFLICT, LIMIT_MESSAGE)

    await _check_links(session, body)
    plan_id = uuid.uuid4()
    task_ids: list[str] = []
    for job in jobs:
        log = Log(
            type=job["type"],
            status="pending",
            title=job["title"],
            notes=body.crop_name,
            quantities=[],
            due_date=date.fromisoformat(job["due_date"]),
            area_id=body.area_id,
            primary_asset_id=body.asset_id,
            created_by=getattr(actor, "id", None),
            details={
                "crop_plan_id": str(plan_id),
                "crop_day": job["day"],
                "crop_name": body.crop_name,
            },
        )
        session.add(log)
        await session.flush()
        await touch(session, Log, log.id)
        job["task_id"] = str(log.id)
        task_ids.append(str(log.id))

    plan = CropPlan(
        id=plan_id,
        request_id=request_id,
        crop_name=body.crop_name,
        asset_id=body.asset_id,
        area_id=body.area_id,
        start_date=body.start_date,
        end_date=body.end_date,
        status="active",
        jobs=jobs,
        task_ids=task_ids,
        created_by=getattr(actor, "id", None),
    )
    session.add(plan)
    await session.flush()
    await session.commit()
    await session.refresh(plan)
    return plan, True


async def get_plan(session: AsyncSession, plan_id: uuid.UUID, *, lock: bool = False) -> CropPlan:
    stmt = select(CropPlan).where(CropPlan.id == plan_id, CropPlan.deleted_at.is_(None))
    if lock:
        stmt = stmt.with_for_update()
    plan = (await session.execute(stmt)).scalar_one_or_none()
    if plan is None:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "no such crop plan")
    return plan


async def list_plans(session: AsyncSession) -> list[CropPlan]:
    return list(
        (
            await session.execute(
                select(CropPlan)
                .where(CropPlan.deleted_at.is_(None))
                .order_by(CropPlan.created_at.desc(), CropPlan.id)
            )
        )
        .scalars()
        .all()
    )


async def _open_jobs(session: AsyncSession, plan: CropPlan) -> int:
    ids = [uuid.UUID(str(x)) for x in (plan.task_ids or [])]
    if not ids:
        return 0
    return (
        await session.execute(
            select(func.count())
            .select_from(Log)
            .where(Log.id.in_(ids), Log.deleted_at.is_(None), Log.status == "pending")
        )
    ).scalar_one()


async def finish_plan(session: AsyncSession, plan_id: uuid.UUID, actor) -> tuple[CropPlan, int]:
    """Close the plan and leave its open jobs alone, reporting how many are open."""
    plan = await get_plan(session, plan_id, lock=True)
    if plan.status != "active":
        raise HTTPException(status.HTTP_409_CONFLICT, "plan is already closed")
    open_jobs = await _open_jobs(session, plan)
    plan.status = "finished"
    plan.closed_at = datetime.now(UTC)
    plan.rev = int(plan.rev or 0) + 1
    await session.commit()
    await session.refresh(plan)
    return plan, open_jobs


async def stop_plan(session: AsyncSession, plan_id: uuid.UUID, actor) -> tuple[CropPlan, list[str]]:
    """Stop the plan and cancel only future pending jobs nobody started.

    A job that is done, started or in the past stays as the farm's record.
    """
    plan = await get_plan(session, plan_id, lock=True)
    if plan.status != "active":
        return plan, []
    now = datetime.now(UTC)
    today = local_today()
    removed: list[str] = []
    ids = [uuid.UUID(str(x)) for x in (plan.task_ids or [])]
    if ids:
        tasks = list(
            (
                await session.execute(
                    select(Log)
                    .where(
                        Log.id.in_(ids),
                        Log.deleted_at.is_(None),
                        Log.status == "pending",
                        Log.started_at.is_(None),
                        Log.due_date.is_not(None),
                        Log.due_date >= today,
                    )
                    .with_for_update()
                )
            )
            .scalars()
            .all()
        )
        for task in tasks:
            task.deleted_at = now
            await touch(session, Log, task.id)
            removed.append(str(task.id))
    plan.status = "stopped"
    plan.closed_at = now
    plan.rev = int(plan.rev or 0) + 1
    await session.commit()
    await session.refresh(plan)
    return plan, removed


def broadcast_created(count: int) -> None:
    if count:
        events.broadcast("tasks", {"created": count})


def broadcast_removed(ids: list[str]) -> None:
    for task_id in ids:
        events.broadcast("tasks", {"id": task_id, "deleted": True})
