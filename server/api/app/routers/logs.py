"""Logs (what happened), tasks (what must happen) and schedules (what repeats)."""

import uuid
from datetime import UTC, date, datetime

from fastapi import APIRouter, HTTPException, Query, status
from sqlalchemy import or_, select
from sqlalchemy.ext.asyncio import AsyncSession

from ..auth import CurrentUser, Manager
from ..db import SessionLocal
from ..models import Asset, Log, Photo, Schedule
from ..schemas import LogIn, LogOut, ScheduleIn, ScheduleOut, TaskComplete, TaskIn, TaskUpdate
from ..services import events, push, texts
from ..services.scheduler import generate_tasks, local_today

router = APIRouter(prefix="/api", tags=["logs"])


def log_out(entry: Log) -> LogOut:
    out = LogOut.model_validate(entry)
    out.photo_ids = [p.id for p in entry.photos]
    return out


async def _assets(session: AsyncSession, ids: list[uuid.UUID]) -> list[Asset]:
    if not ids:
        return []
    found = list((await session.execute(select(Asset).where(Asset.id.in_(ids)))).scalars())
    if len(found) != len(set(ids)):
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "unknown item id")
    return found


async def _photos(session: AsyncSession, ids: list[uuid.UUID]) -> list[Photo]:
    if not ids:
        return []
    found = list((await session.execute(select(Photo).where(Photo.id.in_(ids)))).scalars())
    if len(found) != len(set(ids)):
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "unknown photo id")
    return found


# ── Logs ───────────────────────────────────────────────────────────────────


@router.get("/logs", response_model=list[LogOut])
async def list_logs(
    _: CurrentUser,
    type: str | None = None,
    since: datetime | None = None,
    limit: int = Query(100, le=500),
    offset: int = 0,
) -> list[LogOut]:
    stmt = select(Log).where(Log.status == "done")
    if type:
        stmt = stmt.where(Log.type == type)
    if since:
        stmt = stmt.where(Log.timestamp >= since)
    stmt = stmt.order_by(Log.timestamp.desc()).limit(limit).offset(offset)
    async with SessionLocal() as session:
        return [log_out(e) for e in (await session.execute(stmt)).scalars()]


@router.post("/logs", response_model=LogOut, status_code=201)
async def create_log(body: LogIn, user: CurrentUser) -> LogOut:
    async with SessionLocal() as session:
        entry = Log(
            type=body.type,
            status="done",
            title=body.title,
            notes=body.notes,
            quantities=[q.model_dump() for q in body.quantities],
            timestamp=body.timestamp or datetime.now(UTC),
            area_id=body.area_id,
            created_by=user.id,
            completed_by=user.id,
            completed_at=datetime.now(UTC),
        )
        entry.assets = await _assets(session, body.asset_ids)
        entry.photos = await _photos(session, body.photo_ids)
        session.add(entry)
        await session.commit()
        await session.refresh(entry)
        out = log_out(entry)
    events.broadcast("log", {"id": out.id})
    return out


@router.get("/logs/{log_id}", response_model=LogOut)
async def get_log(log_id: uuid.UUID, _: CurrentUser) -> LogOut:
    async with SessionLocal() as session:
        entry = await session.get(Log, log_id)
        if not entry:
            raise HTTPException(status.HTTP_404_NOT_FOUND, "no such log")
        return log_out(entry)


# ── Tasks ──────────────────────────────────────────────────────────────────


@router.get("/tasks", response_model=list[LogOut])
async def list_tasks(
    user: CurrentUser,
    mine: bool = False,
    status_: str = Query("pending", alias="status"),
    due_from: date | None = None,
    due_to: date | None = None,
    limit: int = Query(200, le=1000),
) -> list[LogOut]:
    """Pending tasks by default. mine=true: assigned to me or to nobody.
    due_to defaults to today, so overdue tasks always show."""
    stmt = select(Log).where(Log.due_date.is_not(None))
    if status_ in ("pending", "done"):
        stmt = stmt.where(Log.status == status_)
    if mine:
        stmt = stmt.where(or_(Log.assignee_id == user.id, Log.assignee_id.is_(None)))
    if due_from:
        stmt = stmt.where(Log.due_date >= due_from)
    if status_ == "pending":
        stmt = stmt.where(Log.due_date <= (due_to or local_today()))
    elif due_to:
        stmt = stmt.where(Log.due_date <= due_to)
    order = Log.due_date.asc() if status_ == "pending" else Log.completed_at.desc()
    stmt = stmt.order_by(order, Log.due_time.asc().nulls_last()).limit(limit)
    async with SessionLocal() as session:
        return [log_out(e) for e in (await session.execute(stmt)).scalars()]


@router.post("/tasks", response_model=LogOut, status_code=201)
async def create_task(body: TaskIn, user: Manager) -> LogOut:
    async with SessionLocal() as session:
        task = Log(
            type=body.type,
            status="pending",
            title=body.title,
            notes=body.notes,
            quantities=[],
            due_date=body.due_date,
            due_time=body.due_time,
            assignee_id=body.assignee_id,
            area_id=body.area_id,
            created_by=user.id,
        )
        task.assets = await _assets(session, body.asset_ids)
        session.add(task)
        await session.commit()
        await session.refresh(task)
        out = log_out(task)
        if task.assignee_id and task.assignee_id != user.id:
            await push.notify_users(session, [task.assignee_id], texts.both(lambda lang: texts.t("new_task", lang)), task.title, "/")
    events.broadcast("tasks", {"id": out.id})
    return out


@router.patch("/tasks/{task_id}", response_model=LogOut)
async def update_task(task_id: uuid.UUID, body: TaskUpdate, _: Manager) -> LogOut:
    async with SessionLocal() as session:
        task = await session.get(Log, task_id)
        if not task or task.due_date is None:
            raise HTTPException(status.HTTP_404_NOT_FOUND, "no such task")
        for k, v in body.model_dump(exclude_unset=True).items():
            setattr(task, k, v)
        if "due_date" in body.model_fields_set or "due_time" in body.model_fields_set:
            task.reminded_at = None
        await session.commit()
        await session.refresh(task)
        out = log_out(task)
    events.broadcast("tasks", {"id": out.id})
    return out


@router.post("/tasks/{task_id}/complete", response_model=LogOut)
async def complete_task(task_id: uuid.UUID, body: TaskComplete, user: CurrentUser) -> LogOut:
    """Mark a task done. Repeating the call (e.g. a retry after a dropped
    connection) returns the completed task unchanged."""
    async with SessionLocal() as session:
        task = (
            await session.execute(select(Log).where(Log.id == task_id).with_for_update())
        ).scalar_one_or_none()
        if not task or task.due_date is None:
            raise HTTPException(status.HTTP_404_NOT_FOUND, "no such task")
        if task.status == "done":
            return log_out(task)
        if user.role == "worker" and task.assignee_id not in (None, user.id):
            raise HTTPException(status.HTTP_403_FORBIDDEN, "this task belongs to someone else")
        now = datetime.now(UTC)
        task.status = "done"
        task.completed_by = user.id
        task.completed_at = now
        task.timestamp = now
        if body.notes:
            task.notes = f"{task.notes}\n{body.notes}" if task.notes else body.notes
        if body.quantities:
            task.quantities = [q.model_dump() for q in body.quantities]
        if body.photo_ids:
            task.photos = list(task.photos) + await _photos(session, body.photo_ids)
        await session.commit()
        await session.refresh(task)
        out = log_out(task)
    events.broadcast("tasks", {"id": out.id, "done": True})
    return out


@router.delete("/tasks/{task_id}", status_code=204)
async def delete_task(task_id: uuid.UUID, _: Manager) -> None:
    async with SessionLocal() as session:
        task = await session.get(Log, task_id)
        if not task or task.status != "pending":
            raise HTTPException(status.HTTP_404_NOT_FOUND, "no such pending task")
        await session.delete(task)
        await session.commit()
    events.broadcast("tasks", {"id": task_id, "deleted": True})


# ── Schedules ──────────────────────────────────────────────────────────────


@router.get("/schedules", response_model=list[ScheduleOut])
async def list_schedules(_: CurrentUser) -> list[Schedule]:
    async with SessionLocal() as session:
        return list((await session.execute(select(Schedule).order_by(Schedule.title))).scalars())


@router.post("/schedules", response_model=ScheduleOut, status_code=201)
async def create_schedule(body: ScheduleIn, _: Manager) -> Schedule:
    async with SessionLocal() as session:
        await _assets(session, body.asset_ids)
        data = body.model_dump()
        data["asset_ids"] = [str(a) for a in body.asset_ids]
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
        if not sched:
            raise HTTPException(status.HTTP_404_NOT_FOUND, "no such schedule")
        await _assets(session, body.asset_ids)
        data = body.model_dump()
        data["asset_ids"] = [str(a) for a in body.asset_ids]
        for k, v in data.items():
            setattr(sched, k, v)
        await session.commit()
        await generate_tasks(session, local_today())
        await session.refresh(sched)
        return sched
