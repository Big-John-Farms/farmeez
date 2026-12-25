"""Background jobs, once a minute: flag offline devices and run the nightly backup.

Extensions may contribute more jobs through the scheduler_jobs hook."""

import asyncio
import logging
from datetime import UTC, date, datetime, timedelta
from zoneinfo import ZoneInfo

from sqlalchemy.ext.asyncio import AsyncSession

from ..config import get_settings
from ..db import SessionLocal
from ..extensions import hooks
from . import backups, sensors, settings_store
from .farm_day import farm_today

log = logging.getLogger("farmeez.scheduler")


def local_today() -> date:
    return farm_today()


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


async def _ha_diagnostics(session: AsyncSession, now: datetime) -> None:
    await sensors.publish_diagnostics(session, now)


async def tick() -> None:
    """Each job gets its own session and its own error handling, so one failing
    job (a bad setting, a push timeout) cannot stop the others, above all the backup."""
    now = datetime.now(UTC)
    from . import expiry as expiry_service
    from . import money as money_service
    from . import tasks as tasks_service

    jobs = [
        ("offline", _offline_check),
        ("backup", maybe_backup),
        ("ha_diagnostics", _ha_diagnostics),
        ("expiry", expiry_service.run_expiry_job),
        ("tasks", tasks_service.run_tasks_job),
        ("reminders", tasks_service.run_reminders_job),
        ("morning_summary", tasks_service.run_morning_job),
        ("cash_reconcile", money_service.run_cash_job),
        *hooks.scheduler_jobs,
    ]
    for name, job in jobs:
        try:
            async with SessionLocal() as session:
                await job(session, now)
        except Exception:  # noqa: BLE001 - log and carry on with the next job
            log.exception("scheduler job %s failed", name)


async def run() -> None:
    while True:
        await tick()
        await asyncio.sleep(60)
