"""Repeating schedules, task generation, reminders and morning summaries.

Extensions may add their own task hooks and entities.
"""

import calendar
import uuid
from datetime import UTC, date, datetime, timedelta
from zoneinfo import ZoneInfo

from fastapi import HTTPException, status
from sqlalchemy import insert, or_, select
from sqlalchemy.dialects.postgresql import insert as pg_insert
from sqlalchemy.ext.asyncio import AsyncSession

from app.config import get_settings
from app.models import Log, Schedule, User, log_assets
from app.services import events, push, settings_store, texts
from app.services.scheduler import local_today

MORNING_HOUR = 7


def occurs_on(s: Schedule, d: date) -> bool:
    if d < s.start_date or (s.end_date and d > s.end_date):
        return False
    days = (d - s.start_date).days
    if s.repeat == "daily":
        return days % s.interval == 0
    if s.repeat == "weekly":
        return days % (7 * s.interval) == 0
    if s.repeat == "monthly":
        months = (d.year - s.start_date.year) * 12 + d.month - s.start_date.month
        if months % s.interval:
            return False
        last = calendar.monthrange(d.year, d.month)[1]
        return d.day == min(s.start_date.day, last)
    return False


async def generate_tasks(session: AsyncSession, today: date, days_ahead: int = 1) -> int:
    """Create pending tasks for each active schedule up to today + days_ahead.
    Safe to run repeatedly: (schedule, due_date) is unique."""
    created = 0
    until = today + timedelta(days=days_ahead)
    schedules = (await session.execute(select(Schedule).where(Schedule.active.is_(True)))).scalars().all()
    for s in schedules:
        start = max(s.start_date, (s.generated_until + timedelta(days=1)) if s.generated_until else s.start_date)
        # Never back-fill more than a week of missed tasks after downtime.
        start = max(start, today - timedelta(days=7))
        d = start
        while d <= until:
            if occurs_on(s, d):
                stmt = (
                    pg_insert(Log)
                    .values(
                        type=s.log_type,
                        status="pending",
                        title=s.title,
                        notes=s.notes,
                        quantities=[],
                        due_date=d,
                        due_time=s.due_time,
                        assignee_id=s.assignee_id,
                        area_id=s.area_id,
                        schedule_id=s.id,
                    )
                    .on_conflict_do_nothing(constraint="uq_logs_schedule_due")
                    .returning(Log.id)
                )
                log_id = (await session.execute(stmt)).scalar_one_or_none()
                if log_id is not None:
                    created += 1
                    if s.asset_ids:
                        await session.execute(
                            insert(log_assets), [{"log_id": log_id, "asset_id": uuid.UUID(str(a))} for a in s.asset_ids]
                        )
            d += timedelta(days=1)
        s.generated_until = until
    await session.commit()
    if created:
        events.broadcast("tasks", {"created": created})
    return created


def reminder_minutes(saved) -> int:
    """A saved 0 means "at the due time"; only an unset value falls back to 30."""
    return 30 if saved is None else int(saved)


async def send_reminders(session: AsyncSession, now: datetime) -> int:
    minutes = reminder_minutes(await settings_store.get(session, "reminder_minutes_before"))
    tz = ZoneInfo(get_settings().timezone)
    local_now = now.astimezone(tz)
    tasks = (
        await session.execute(
            select(Log).where(
                Log.status == "pending",
                Log.reminded_at.is_(None),
                Log.due_date <= local_now.date(),
                Log.deleted_at.is_(None),
            )
        )
    ).scalars().all()
    sent = 0
    for t in tasks:
        due = datetime.combine(t.due_date, t.due_time or datetime.min.time(), tz)
        if t.due_time is None:
            due = due.replace(hour=7)  # untimed tasks: remind at 07:00 on the day
        if due - timedelta(minutes=minutes) > local_now:
            continue
        if t.assignee_id:
            targets = [t.assignee_id]
        else:
            targets = list(
                (await session.execute(select(User.id).where(User.active.is_(True)))).scalars().all()
            )
        body = texts.both(
            lambda lang, t=t: texts.t(
                "due_at", lang, when=f"{t.due_time:%H:%M}" if t.due_time else texts.t("today", lang)
            )
        )
        await push.notify_users(session, targets, t.title, body, "/")
        t.reminded_at = now
        sent += 1
    await session.commit()
    return sent


async def run_tasks_job(session: AsyncSession, now: datetime) -> None:
    await generate_tasks(session, local_today())


async def run_reminders_job(session: AsyncSession, now: datetime) -> int:
    return await send_reminders(session, now)


async def send_morning_summary(session: AsyncSession, now: datetime) -> int:
    """Once a day at 07:00 local: tell each active user how many tasks are due
    today (overdue included). Workers count their own + unassigned tasks;
    managers/owner count everything pending. Returns summaries sent."""
    from app.extensions import hooks

    tz = ZoneInfo(get_settings().timezone)
    local_now = now.astimezone(tz)
    today = local_now.date()
    if local_now.hour != MORNING_HOUR:
        return 0
    state = await settings_store.get(session, "_morning_summary") or {}
    if state.get("date") == today.isoformat():
        return 0
    users = (
        await session.execute(select(User).where(User.active.is_(True), User.role.in_(hooks.allowed_roles())))
    ).scalars().all()
    sent = 0
    for u in users:
        stmt = select(Log).where(
            Log.status == "pending",
            Log.due_date.is_not(None),
            Log.due_date <= today,
            Log.deleted_at.is_(None),
        )
        if u.role == "worker":
            stmt = stmt.where(or_(Log.assignee_id == u.id, Log.assignee_id.is_(None)))
        u_tasks = (await session.execute(stmt)).scalars().all()
        if not u_tasks:
            continue
        body = texts.both(lambda lang, n=len(u_tasks): texts.t("morning_body", lang, count=n))
        await push.notify_users(session, [u.id], texts.both(lambda lang: texts.t("morning_title", lang)), body, "/")
        sent += 1
    await settings_store.put(session, "_morning_summary", {"date": today.isoformat()})
    await session.commit()
    return sent


async def run_morning_job(session: AsyncSession, now: datetime) -> int:
    return await send_morning_summary(session, now)


async def resolve_assignee(session: AsyncSession, value) -> uuid.UUID | None:
    if value is None or value == "":
        return None
    try:
        uid = value if isinstance(value, uuid.UUID) else uuid.UUID(str(value))
    except (ValueError, TypeError, AttributeError) as exc:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "invalid user id") from exc
    user = await session.get(User, uid)
    if not user:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "unknown user id")
    return uid


async def notify_new_task(session: AsyncSession, task: Log, creator) -> None:
    if task.assignee_id and task.assignee_id != creator.id:
        await push.notify_users(
            session,
            [task.assignee_id],
            texts.both(lambda lang: texts.t("new_task", lang)),
            task.title,
            "/",
        )
