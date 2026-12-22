"""Logs (what happened) and tasks (what must happen)."""

import uuid
from datetime import UTC, date, datetime, time, timedelta
from zoneinfo import ZoneInfo

from fastapi import APIRouter, HTTPException, Query, Response, status
from sqlalchemy import func, select
from sqlalchemy.ext.asyncio import AsyncSession

from ..auth import CurrentUser, Manager
from ..config import get_settings
from ..db import SessionLocal
from ..extensions import hooks
from ..models import Area, Asset, Log, Photo, User, log_assets
from ..schemas import LogIn, LogOut, TaskComplete, TaskIn, TaskUpdate
from ..services import events
from ..services.csv_export import csv_bytes
from ..services import privacy
from ..services.scheduler import local_today
from ..services.sync import touch
from ..services.task_actions import complete_task as complete_task_record
from ..services.tasks import notify_new_task, resolve_assignee

router = APIRouter(prefix="/api", tags=["logs"])


def log_out(entry: Log, user=None) -> LogOut:
    out = LogOut.model_validate(entry)
    out.photo_ids = [p.id for p in entry.photos]
    if privacy.is_restricted(user):
        out.details = privacy.redact_value(out.details or {})
        out.quantities = privacy.redact_value(out.quantities or [])
    return out


async def _assets(session: AsyncSession, ids: list[uuid.UUID]) -> list[Asset]:
    if not ids:
        return []
    found = list((await session.execute(select(Asset).where(Asset.id.in_(ids)))).scalars())
    if len(found) != len(set(ids)):
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "unknown item id")
    # Keep the order the person chose: the first item is the main one.
    by_id = {a.id: a for a in found}
    return [by_id[i] for i in dict.fromkeys(ids)]


async def _photos(session: AsyncSession, ids: list[uuid.UUID]) -> list[Photo]:
    if not ids:
        return []
    found = list((await session.execute(select(Photo).where(Photo.id.in_(ids)))).scalars())
    if len(found) != len(set(ids)):
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "unknown photo id")
    return found


async def _task_hook(name: str, *args) -> None:
    for task_hook in hooks.task_hooks:
        fn = getattr(task_hook, name, None)
        if fn:
            await fn(*args)


# ── Logs ───────────────────────────────────────────────────────────────────


@router.get("/logs", response_model=list[LogOut])
async def list_logs(
    user: CurrentUser,
    type: str | None = None,
    asset_id: uuid.UUID | None = None,
    created_by: uuid.UUID | None = None,
    since: datetime | None = None,
    until: datetime | None = None,
    limit: int = Query(100, le=500),
    offset: int = 0,
) -> list[LogOut]:
    stmt = select(Log).where(Log.status == "done", Log.deleted_at.is_(None))
    if type:
        stmt = stmt.where(Log.type == type)
    if asset_id:
        stmt = stmt.where(Log.id.in_(select(log_assets.c.log_id).where(log_assets.c.asset_id == asset_id)))
    if created_by:
        stmt = stmt.where(Log.created_by == created_by)
    if since:
        stmt = stmt.where(Log.timestamp >= since)
    if until:
        stmt = stmt.where(Log.timestamp <= until)
    stmt = stmt.order_by(Log.timestamp.desc()).limit(limit).offset(offset)
    async with SessionLocal() as session:
        return [log_out(e, user) for e in (await session.execute(stmt)).scalars()]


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
            details=body.details or {},
            created_by=user.id,
            completed_by=user.id,
            completed_at=datetime.now(UTC),
        )
        entry.assets = await _assets(session, body.asset_ids)
        if body.asset_ids:
            entry.primary_asset_id = body.asset_ids[0]
        entry.photos = await _photos(session, body.photo_ids)
        session.add(entry)
        await session.flush()
        await touch(session, Log, entry.id)
        for hook in hooks.log_created:
            await hook(session, entry, user)
        await session.commit()
        await session.refresh(entry)
        out = log_out(entry, user)
    events.broadcast("log", {"id": out.id})
    return out


@router.get("/logs/{log_id}", response_model=LogOut)
async def get_log(log_id: uuid.UUID, user: CurrentUser) -> LogOut:
    async with SessionLocal() as session:
        entry = await session.get(Log, log_id)
        if not entry or entry.deleted_at is not None:
            raise HTTPException(status.HTTP_404_NOT_FOUND, "no such log")
        return log_out(entry, user)


# ── Tasks ──────────────────────────────────────────────────────────────────


@router.get("/tasks", response_model=list[LogOut])
async def list_tasks(
    user: CurrentUser,
    mine: bool = False,
    status_: str = Query("pending", alias="status"),
    due_from: date | None = None,
    due_to: date | None = None,
    done_from: date | None = None,
    done_to: date | None = None,
    limit: int = Query(200, le=1000),
) -> list[LogOut]:
    """Pending tasks by default. due_to defaults to today, so overdue tasks always show.
    For finished work, done_from/done_to filter the day it was finished (farm time), not its due date."""
    stmt = select(Log).where(Log.due_date.is_not(None), Log.status != "cancelled", Log.deleted_at.is_(None))
    if status_ in ("pending", "done"):
        stmt = stmt.where(Log.status == status_)
    if mine or getattr(user, "role", None) == "worker":
        # Helpers only list their own and unassigned tasks.
        from sqlalchemy import or_
        stmt = stmt.where(or_(Log.assignee_id == user.id, Log.assignee_id.is_(None)))
    for task_hook in hooks.task_hooks:
        fn = getattr(task_hook, "filter_list", None)
        if fn:
            stmt = fn(stmt, user, mine)
    if due_from:
        stmt = stmt.where(Log.due_date >= due_from)
    if status_ == "pending":
        stmt = stmt.where(Log.due_date <= (due_to or local_today()))
    elif due_to:
        stmt = stmt.where(Log.due_date <= due_to)
    if status_ == "done" and (done_from or done_to):
        tz = ZoneInfo(get_settings().timezone)
        done_at = func.coalesce(Log.completed_at, Log.timestamp)
        if done_from:
            stmt = stmt.where(done_at >= datetime.combine(done_from, time.min, tzinfo=tz).astimezone(UTC))
        if done_to:
            stmt = stmt.where(done_at < datetime.combine(done_to + timedelta(days=1), time.min, tzinfo=tz).astimezone(UTC))
    order = Log.due_date.asc() if status_ == "pending" else func.coalesce(Log.completed_at, Log.timestamp).desc()
    stmt = stmt.order_by(order, Log.due_time.asc().nulls_last()).limit(limit)
    async with SessionLocal() as session:
        return [log_out(e, user) for e in (await session.execute(stmt)).scalars()]


@router.post("/tasks", response_model=LogOut, status_code=201)
async def create_task(body: TaskIn, user: Manager) -> LogOut:
    extra = dict(body.model_extra or {})
    async with SessionLocal() as session:
        task = Log(
            type=body.type,
            status="pending",
            title=body.title,
            notes=body.notes,
            quantities=[],
            due_date=body.due_date,
            due_time=body.due_time,
            area_id=body.area_id,
            created_by=user.id,
        )
        task.assets = await _assets(session, body.asset_ids)
        task.assignee_id = await resolve_assignee(session, body.assignee_id)
        await _task_hook("before_create", session, task, user, extra)
        session.add(task)
        await session.flush()
        await touch(session, Log, task.id)
        await session.commit()
        await session.refresh(task)
        out = log_out(task)
        await notify_new_task(session, task, user)
        await _task_hook("after_create", session, task, user)
    events.broadcast("tasks", {"id": out.id})
    return out


@router.patch("/tasks/{task_id}", response_model=LogOut)
async def update_task(task_id: uuid.UUID, body: TaskUpdate, user: Manager) -> LogOut:
    """Edit a pending task: title, type, date, time, place, items, notes and helper.
    Done work stays as recorded."""
    extra = dict(body.model_extra or {})
    changed = set(body.model_fields_set) | set(extra)
    sent = body.model_dump(exclude_unset=True)
    for required in ("title", "type", "due_date"):
        if required in sent and sent[required] is None:
            raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, f"{required} cannot be empty")
    async with SessionLocal() as session:
        task = await session.get(Log, task_id)
        if not task or task.due_date is None or task.deleted_at is not None:
            raise HTTPException(status.HTTP_404_NOT_FOUND, "no such task")
        if task.status != "pending":
            raise HTTPException(status.HTTP_409_CONFLICT, "only a task that is not done yet can be edited")
        if task.schedule_id is not None and sent.get("due_date") not in (None, task.due_date):
            taken = (
                await session.execute(
                    select(Log.id).where(
                        Log.schedule_id == task.schedule_id, Log.due_date == sent["due_date"], Log.id != task.id)
                )
            ).first()
            if taken is not None:
                raise HTTPException(status.HTTP_409_CONFLICT, "this repeating job is already planned on that day")
        asset_ids = sent.pop("asset_ids", None)
        assignee_sent = "assignee_id" in sent
        assignee_id = sent.pop("assignee_id", None)
        for k, v in sent.items():
            if k in TaskUpdate.model_fields:
                setattr(task, k, v)
        if assignee_sent:
            task.assignee_id = await resolve_assignee(session, assignee_id)
        if "due_date" in changed or "due_time" in changed:
            task.reminded_at = None
        if asset_ids is not None:
            task.assets = await _assets(session, list(dict.fromkeys(asset_ids)))
            task.primary_asset_id = task.assets[0].id if task.assets else None
        await _task_hook("before_update", session, task, user, extra, changed)
        await touch(session, Log, task.id)
        await session.commit()
        await session.refresh(task)
        out = log_out(task)
    events.broadcast("tasks", {"id": out.id})
    return out


@router.post("/tasks/{task_id}/start", response_model=LogOut)
async def start_task(task_id: uuid.UUID, user: CurrentUser) -> LogOut:
    """Mark a pending task as started. Repeating the call returns the task
    unchanged (the first start time wins)."""
    async with SessionLocal() as session:
        task = (
            await session.execute(
                select(Log).where(Log.id == task_id, Log.deleted_at.is_(None)).with_for_update()
            )
        ).scalar_one_or_none()
        if not task or task.due_date is None:
            raise HTTPException(status.HTTP_404_NOT_FOUND, "no such task")
        if task.started_at is not None:
            return log_out(task, user)
        if task.status != "pending":
            raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "task is not pending")
        if getattr(user, "role", None) == "worker" and task.assignee_id not in (None, user.id):
            raise HTTPException(status.HTTP_403_FORBIDDEN, "this task belongs to someone else")
        await _task_hook("before_start", session, task, user)
        task.started_at = datetime.now(UTC)
        await session.flush()
        await touch(session, Log, task.id)
        await session.commit()
        await session.refresh(task)
        out = log_out(task, user)
    events.broadcast("tasks", {"id": out.id, "started": True})
    return out


@router.post("/tasks/{task_id}/complete", response_model=LogOut)
async def complete_task(task_id: uuid.UUID, body: TaskComplete, user: CurrentUser) -> LogOut:
    """Mark a task done. Repeating the call (e.g. a retry after a dropped
    connection) returns the completed task unchanged."""
    async with SessionLocal() as session:
        task = (
            await session.execute(
                select(Log).where(Log.id == task_id, Log.deleted_at.is_(None)).with_for_update()
            )
        ).scalar_one_or_none()
        if not task or task.due_date is None:
            raise HTTPException(status.HTTP_404_NOT_FOUND, "no such task")
        if task.status == "done":
            return log_out(task, user)
        if getattr(user, "role", None) == "worker" and task.assignee_id not in (None, user.id):
            raise HTTPException(status.HTTP_403_FORBIDDEN, "this task belongs to someone else")
        photo_rows = await _photos(session, body.photo_ids) if body.photo_ids else None
        await complete_task_record(
            session,
            task,
            user,
            notes=body.notes,
            quantities=[q.model_dump() for q in body.quantities] if body.quantities else None,
            photo_rows=photo_rows,
        )
        await session.commit()
        await session.refresh(task)
        out = log_out(task, user)
    events.broadcast("tasks", {"id": out.id, "done": True})
    return out


@router.delete("/tasks/{task_id}", status_code=204)
async def delete_task(task_id: uuid.UUID, _: Manager) -> None:
    """Soft-delete a pending task. A paired phone learns about it on its next
    pull (deleted flag); a hard delete left the phone's copy alive until the
    user touched it again, and the next push resurrected the task on the Hub."""
    async with SessionLocal() as session:
        task = await session.get(Log, task_id)
        if not task or task.deleted_at is not None or task.status != "pending":
            raise HTTPException(status.HTTP_404_NOT_FOUND, "no such pending task")
        task.deleted_at = datetime.now(UTC)
        await session.commit()
    events.broadcast("tasks", {"id": task_id, "deleted": True})


@router.post("/tasks/{task_id}/restore", response_model=LogOut)
async def restore_task(task_id: uuid.UUID, _: Manager) -> LogOut:
    """Undo a delete: brings back a task that was soft-deleted. Nothing else can
    be restored with this. Phones get it again on their next pull (rev moves)."""
    async with SessionLocal() as session:
        task = await session.get(Log, task_id)
        if not task or task.deleted_at is None or task.due_date is None or task.status != "pending":
            raise HTTPException(status.HTTP_404_NOT_FOUND, "no deleted task to restore")
        task.deleted_at = None
        await touch(session, Log, task.id)
        await session.commit()
        await session.refresh(task)
        out = log_out(task)
    events.broadcast("tasks", {"id": out.id, "restored": True})
    return out


_WORK_TYPE = {
    "en": {"activity": "Activity", "observation": "Observation", "feeding": "Feeding", "input": "Fertilizer / input",
           "treatment": "Treatment", "harvest": "Harvest", "birth": "Birth", "death": "Death", "slaughter": "Slaughter",
           "sale": "Sale", "maintenance": "Maintenance", "movement": "Movement"},
    "th": {"activity": "กิจกรรม", "observation": "สังเกตการณ์", "feeding": "ให้อาหาร", "input": "ปุ๋ย / วัสดุ",
           "treatment": "รักษา", "harvest": "เก็บเกี่ยว", "birth": "เกิด", "death": "ตาย", "slaughter": "เชือด",
           "sale": "ขาย", "maintenance": "ซ่อมบำรุง", "movement": "ย้าย"},
}


@router.get("/work-sheet.csv")
async def work_sheet_csv(user: CurrentUser, start: date | None = None, end: date | None = None,
                         person: str | None = None, lang: str = "en") -> Response:
    """Work record CSV for the printable work sheet."""
    from zoneinfo import ZoneInfo
    from ..config import get_settings
    from ..services.scheduler import local_today

    lang = "th" if lang == "th" else "en"
    end_d = end or start or local_today()
    start_d = start or end_d
    if start_d > end_d:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "start must be on or before end")
    tz = ZoneInfo(get_settings().timezone)
    lo = datetime.combine(start_d, time.min, tzinfo=tz).astimezone(UTC)
    hi = datetime.combine(end_d + timedelta(days=1), time.min, tzinfo=tz).astimezone(UTC)
    async with SessionLocal() as session:
        stmt = select(Log).where(Log.status == "done", Log.deleted_at.is_(None),
                                 Log.timestamp >= lo, Log.timestamp < hi).order_by(Log.timestamp)
        if person == "anyone":
            stmt = stmt.where(Log.completed_by.is_(None))
        elif person and person != "all":
            try:
                stmt = stmt.where(Log.completed_by == uuid.UUID(person))
            except ValueError as exc:
                raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "invalid person") from exc
        if getattr(user, "role", "") == "worker":
            stmt = stmt.where(Log.completed_by == user.id)
        logs = list((await session.execute(stmt)).scalars().all())
        users = {u.id: u.display_name for u in (await session.execute(select(User))).scalars().all()}
        areas = {a.id: (a.name_th if lang == "th" and a.name_th else a.name)
                 for a in (await session.execute(select(Area))).scalars().all()}
        ids = [l.id for l in logs]
        asset_rows = []
        if ids:
            asset_rows = (await session.execute(
                select(log_assets.c.log_id, Asset.name, Asset.name_th)
                .join(Asset, Asset.id == log_assets.c.asset_id)
                .where(log_assets.c.log_id.in_(ids))
            )).all()
        assets_by: dict[uuid.UUID, list[str]] = {}
        for log_id, name, name_th in asset_rows:
            assets_by.setdefault(log_id, []).append(name_th if lang == "th" and name_th else name)

    headers = (["Date", "Type", "Work", "Person", "Place", "Items", "Quantity", "Notes"] if lang == "en"
               else ["วันที่", "ประเภท", "งาน", "ผู้ทำ", "สถานที่", "รายการ", "ปริมาณ", "บันทึก"])
    rows = []
    for log in logs:
        qty = ""
        quantities = log.quantities or []
        if privacy.is_restricted(user):
            quantities = privacy.redact_value(quantities)
        if quantities:
            q = quantities[0]
            raw_value = q.get("value", "")
            try:
                value_text = f"{float(raw_value):g}"
            except (TypeError, ValueError):
                value_text = str(raw_value)
            qty = f"{value_text} {q.get('unit', '')}".strip()
        rows.append([
            log.timestamp.astimezone(tz).strftime("%Y-%m-%d %H:%M"),
            _WORK_TYPE[lang].get(log.type, log.type),
            log.title,
            users.get(log.completed_by, ""),
            areas.get(log.area_id, ""),
            ", ".join(assets_by.get(log.id, [])),
            qty,
            (log.notes or "").replace("\n", " "),
        ])
    return Response(csv_bytes(headers, rows), media_type="text/csv; charset=utf-8",
                    headers={"Content-Disposition": 'attachment; filename="work-sheet.csv"'})
