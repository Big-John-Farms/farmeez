"""Persistent sign-in/pairing throttle stored in PostgreSQL (T3).

Locks survive Hub restarts and are shared by API workers. After FREE_TRIES
wrong answers each further try waits 1, 2, 4 ... up to MAX_LOCK_S minutes.
A correct sign-in clears the key.
"""

from __future__ import annotations

from datetime import UTC, datetime, timedelta

from fastapi import HTTPException, status
from sqlalchemy import delete, func, or_, update
from sqlalchemy.dialects.postgresql import insert as pg_insert

from ..db import SessionLocal
from ..models import LoginThrottle

FREE_TRIES = 5
MAX_LOCK_S = 3600
# Throttle rows with no activity for this long (and no active lock) are junk
# from random usernames; they are pruned on the next recorded failure (H47 P3-7).
PRUNE_AFTER_DAYS = 1


def normalize(key: str) -> str:
    return str(key).strip().lower()[:64]


def _lock_seconds(failures: int) -> int:
    return min(60 * 2 ** max(failures - FREE_TRIES, 0), MAX_LOCK_S)


def _too_many(wait: float) -> HTTPException:
    return HTTPException(
        status.HTTP_429_TOO_MANY_REQUESTS,
        f"too many wrong tries; try again in {int(wait // 60) + 1} min",
        headers={"Retry-After": str(int(wait) + 1)},
    )


async def check(key: str) -> None:
    async with SessionLocal() as session:
        row = await session.get(LoginThrottle, normalize(key))
        if row is None or row.locked_until is None:
            return
        now = datetime.now(UTC)
        if row.locked_until > now:
            wait = (row.locked_until - now).total_seconds()
            raise _too_many(wait)


async def begin_attempt(*keys: str) -> None:
    """Atomically check the lock and count one attempt for every key.

    Taking the row lock before counting closes the race where many parallel
    requests all pass ``check()`` before any of them records a failure. Only
    FREE_TRIES attempts pass before a lock is set; once a lock has expired one
    more attempt is allowed and the next, longer lock is set at the same time
    (a correct sign-in clears the row). Keys are locked in sorted order so
    sign-in and pairing cannot deadlock each other.
    """
    norms = sorted({normalize(k) for k in keys if k})
    if not norms:
        return
    reject: float | None = None
    async with SessionLocal() as session:
        async with session.begin():
            now = datetime.now(UTC)
            rows: dict[str, LoginThrottle] = {}
            for norm in norms:
                await session.execute(
                    pg_insert(LoginThrottle)
                    .values(key=norm, failures=0, locked_until=None)
                    .on_conflict_do_nothing(index_elements=[LoginThrottle.key])
                )
                row = await session.get(LoginThrottle, norm, with_for_update=True)
                if row is not None:
                    rows[norm] = row
            for norm in norms:
                row = rows.get(norm)
                if row is None:
                    continue
                if row.locked_until is not None and row.locked_until > now:
                    wait = (row.locked_until - now).total_seconds()
                    raise _too_many(wait)
            for norm in norms:
                row = rows.get(norm)
                if row is None:
                    continue
                failures = int(row.failures or 0)
                expired_lock = row.locked_until is not None
                new_failures = failures + 1
                row.failures = new_failures
                if expired_lock:
                    # The wait is over: one attempt is allowed, and the next
                    # lock is already in place if the answer is wrong again.
                    lock = _lock_seconds(new_failures)
                    row.locked_until = now + timedelta(seconds=lock)
                elif new_failures >= FREE_TRIES:
                    lock = _lock_seconds(new_failures)
                    row.locked_until = now + timedelta(seconds=lock)
                    if failures >= FREE_TRIES:
                        # Defensive: a legacy/corrupt row with no lock time.
                        reject = float(lock)
    if reject is not None:
        raise _too_many(reject)


async def record_failure(key: str) -> None:
    """Count one wrong try atomically: concurrent failures never lose a count
    or crash on a duplicate key. Rows that have been idle for
    PRUNE_AFTER_DAYS with no active lock are deleted on the way."""
    norm = normalize(key)
    now = datetime.now(UTC)
    async with SessionLocal() as session:
        await session.execute(
            delete(LoginThrottle).where(
                LoginThrottle.updated_at < now - timedelta(days=PRUNE_AFTER_DAYS),
                or_(LoginThrottle.locked_until.is_(None), LoginThrottle.locked_until < now),
            )
        )
        stmt = (
            pg_insert(LoginThrottle)
            .values(key=norm, failures=1, locked_until=None)
            .on_conflict_do_update(
                index_elements=[LoginThrottle.key],
                set_={"failures": LoginThrottle.failures + 1, "updated_at": func.now()},
            )
            .returning(LoginThrottle.failures)
        )
        failures = int((await session.execute(stmt)).scalar_one())
        if failures >= FREE_TRIES:
            lock = min(60 * 2 ** (failures - FREE_TRIES), MAX_LOCK_S)
            await session.execute(
                update(LoginThrottle)
                .where(LoginThrottle.key == norm)
                .values(locked_until=now + timedelta(seconds=lock))
            )
        await session.commit()


async def clear(key: str) -> None:
    async with SessionLocal() as session:
        await session.execute(delete(LoginThrottle).where(LoginThrottle.key == normalize(key)))
        await session.commit()


async def reset_all() -> None:
    async with SessionLocal() as session:
        await session.execute(delete(LoginThrottle))
        await session.commit()


async def expire_lock(key: str, failures: int = FREE_TRIES) -> None:
    """Test helper: set a row with an already-expired lock."""
    norm = normalize(key)
    async with SessionLocal() as session:
        row = await session.get(LoginThrottle, norm)
        if row is None:
            row = LoginThrottle(key=norm, failures=0)
            session.add(row)
        row.failures = failures
        row.locked_until = datetime.now(UTC) - timedelta(seconds=1)
        await session.commit()


async def state(key: str) -> tuple[int, datetime | None] | None:
    async with SessionLocal() as session:
        row = await session.get(LoginThrottle, normalize(key))
        if row is None:
            return None
        return int(row.failures), row.locked_until
