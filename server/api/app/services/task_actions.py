"""Shared task transitions used by both the HTTP routes and the sync engine."""

from datetime import UTC, datetime

from sqlalchemy import func, update
from sqlalchemy.ext.asyncio import AsyncSession

from ..extensions import hooks
from ..models import Log, Photo, User


async def run_task_hook(name: str, *args) -> None:
    for task_hook in hooks.task_hooks:
        fn = getattr(task_hook, name, None)
        if fn:
            await fn(*args)


async def complete_task(
    session: AsyncSession,
    task: Log,
    user: User,
    *,
    notes: str | None = None,
    quantities: list[dict] | None = None,
    photo_rows: list[Photo] | None = None,
    completed_at: datetime | None = None,
) -> bool:
    """Complete a task once. Returns False when it was already done.

    Runs the ``before_complete`` extension hook, sets completion fields, appends
    notes/quantities/photos and bumps the sync rev through the trigger. The
    caller owns the transaction, commit and any UI event broadcast.
    """
    if task.status == "done":
        return False
    await run_task_hook("before_complete", session, task, user)
    now = datetime.now(UTC)
    stamp = completed_at or now
    task.status = "done"
    task.completed_by = user.id
    task.completed_at = stamp
    task.timestamp = stamp
    if notes:
        task.notes = f"{task.notes}\n{notes}" if task.notes else notes
    if quantities:
        task.quantities = quantities
    if photo_rows:
        task.photos = list(task.photos) + photo_rows
    await session.flush()
    await session.execute(update(Log).where(Log.id == task.id).values(updated_at=func.now()))
    # Finishing a job affects stock exactly like recording a log (same hook, once).
    for hook in hooks.log_created:
        await hook(session, task, user)
    return True
