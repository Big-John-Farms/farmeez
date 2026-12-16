"""Background jobs, once a minute: turn schedules into tasks, send reminders,
flag offline devices, run the nightly backup."""

import asyncio
import calendar
import logging
import uuid
from datetime import UTC, date, datetime, timedelta
from zoneinfo import ZoneInfo

from sqlalchemy import insert, select
from sqlalchemy.dialects.postgresql import insert as pg_insert
from sqlalchemy.ext.asyncio import AsyncSession

from ..config import get_settings
from ..db import SessionLocal
from ..models import Log, Schedule, User, log_assets
from . import backups, events, push, sensors, settings_store, texts

log = logging.getLogger("farmeez.scheduler")


def local_today() -> date:
    return datetime.now(ZoneInfo(get_settings().timezone)).date()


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


async def send_reminders(session: AsyncSession, now: datetime) -> int:
    minutes = int(await settings_store.get(session, "reminder_minutes_before"))
    tz = ZoneInfo(get_settings().timezone)
    local_now = now.astimezone(tz)
    tasks = (
        await session.execute(
            select(Log).where(
                Log.status == "pending",
                Log.reminded_at.is_(None),
                Log.due_date <= local_now.date(),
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
            lambda lang, t=t: texts.t("due_at", lang, when=f"{t.due_time:%H:%M}" if t.due_time else texts.t("today", lang))
        )
        await push.notify_users(session, targets, t.title, body, "/")
        t.reminded_at = now
        sent += 1
    await session.commit()
    return sent


NIGHTLY_RETRY = timedelta(minutes=15)


async def maybe_backup(session: AsyncSession, now: datetime) -> bool:
    """Run the nightly backup once per local day, in the chosen local hour.

    Tracked in its own key (_nightly), by local date, so a manual "Backup now"
    never stands in for the nightly one. A failed run is retried every
    15 minutes while the backup hour lasts. Returns True if a backup ran."""
    cfg = await settings_store.get_all(session)
    if not cfg["backup_enabled"]:
        return False
    local = now.astimezone(ZoneInfo(get_settings().timezone))
    if local.hour != int(cfg["backup_hour"]):
        return False
    today = local.date().isoformat()
    state = cfg.get("_nightly") or {}
    if state.get("date") == today:
        if state.get("ok") or now - datetime.fromisoformat(state["at"]) < NIGHTLY_RETRY:
            return False
    result = await backups.run_backup(session)
    await settings_store.put(session, "_nightly", {"date": today, "ok": result["ok"], "at": now.isoformat()})
    await session.commit()
    return True


async def _offline_check(session: AsyncSession, now: datetime) -> None:
    minutes = int(await settings_store.get(session, "device_offline_minutes"))
    await sensors.mark_offline(session, minutes)


async def tick() -> None:
    """Each job gets its own session and its own error handling, so one failing
    job (a bad setting, a push timeout) cannot stop the others, above all the backup."""
    now = datetime.now(UTC)
    jobs = (
        ("tasks", lambda s: generate_tasks(s, local_today())),
        ("reminders", lambda s: send_reminders(s, now)),
        ("offline", lambda s: _offline_check(s, now)),
        ("backup", lambda s: maybe_backup(s, now)),
    )
    for name, job in jobs:
        try:
            async with SessionLocal() as session:
                await job(session)
        except Exception:  # noqa: BLE001 - log and carry on with the next job
            log.exception("scheduler job %s failed", name)


async def run() -> None:
    while True:
        await tick()
        await asyncio.sleep(60)
