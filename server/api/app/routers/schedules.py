"""Repeating schedules (M2.5)."""

import uuid

from fastapi import APIRouter, HTTPException, status
from sqlalchemy import select

from app.auth import CurrentUser, Manager
from app.db import SessionLocal
from app.models import Schedule
from app.routers.logs import _assets
from app.schemas import ScheduleIn, ScheduleOut
from app.services.scheduler import local_today
from app.services.tasks import generate_tasks, resolve_assignee

router = APIRouter(prefix="/api", tags=["schedules"])


@router.get("/schedules", response_model=list[ScheduleOut])
async def list_schedules(_: CurrentUser) -> list[Schedule]:
    async with SessionLocal() as session:
        # H16/a schedule marked hidden is left out of the list, never removed.
        return list(
            (
                await session.execute(
                    select(Schedule).where(Schedule.deleted_at.is_(None)).order_by(Schedule.title)
                )
            ).scalars()
        )


@router.get("/schedules/{schedule_id}", response_model=ScheduleOut)
async def get_schedule(schedule_id: uuid.UUID, _: CurrentUser) -> Schedule:
    async with SessionLocal() as session:
        sched = await session.get(Schedule, schedule_id)
        if not sched or sched.deleted_at is not None:
            raise HTTPException(status.HTTP_404_NOT_FOUND, "no such schedule")
        return sched


@router.post("/schedules", response_model=ScheduleOut, status_code=201)
async def create_schedule(body: ScheduleIn, _: Manager) -> Schedule:
    async with SessionLocal() as session:
        await _assets(session, body.asset_ids)
        data = body.model_dump()
        data["asset_ids"] = [str(a) for a in body.asset_ids]
        data["assignee_id"] = await resolve_assignee(session, body.assignee_id)
        sched = Schedule(**data)
        session.add(sched)
        await session.commit()
        await generate_tasks(session, local_today())
        await session.refresh(sched)
        return sched


@router.put("/schedules/{schedule_id}", response_model=ScheduleOut)
async def update_schedule(schedule_id: uuid.UUID, body: ScheduleIn, _: Manager) -> Schedule:
    """Changes apply to tasks not yet generated; existing pending tasks stay."""
    async with SessionLocal() as session:
        sched = await session.get(Schedule, schedule_id)
        # A hidden schedule is gone for every normal screen: no edit, no new tasks (H16).
        if not sched or sched.deleted_at is not None:
            raise HTTPException(status.HTTP_404_NOT_FOUND, "no such schedule")
        await _assets(session, body.asset_ids)
        data = body.model_dump()
        data["asset_ids"] = [str(a) for a in body.asset_ids]
        data["assignee_id"] = await resolve_assignee(session, body.assignee_id)
        for k, v in data.items():
            setattr(sched, k, v)
        await session.commit()
        await generate_tasks(session, local_today())
        await session.refresh(sched)
        return sched
