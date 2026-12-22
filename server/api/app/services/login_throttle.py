"""Persistent sign-in/pairing throttle stored in PostgreSQL (T3).

Locks survive Hub restarts and are shared by API workers. After FREE_TRIES
wrong answers each further try waits 1, 2, 4 ... up to MAX_LOCK_S minutes.
A correct sign-in clears the key.
"""

from __future__ import annotations

from datetime import UTC, datetime, timedelta

from fastapi import HTTPException, status
from sqlalchemy import delete, update
from sqlalchemy.dialects.postgresql import insert as pg_insert

from ..db import SessionLocal
from ..models import LoginThrottle

FREE_TRIES = 5
MAX_LOCK_S = 3600


def normalize(key: str) -> str:
    return str(key).strip().lower()[:64]


async def check(key: str) -> None:
    async with SessionLocal() as session:
        row = await session.get(LoginThrottle, normalize(key))
        if row is None or row.locked_until is None:
            return
        now = datetime.now(UTC)
        if row.locked_until > now:
            wait = (row.locked_until - now).total_seconds()
            raise HTTPException(
                status.HTTP_429_TOO_MANY_REQUESTS,
                f"too many wrong tries; try again in {int(wait // 60) + 1} min",
                headers={"Retry-After": str(int(wait) + 1)},
            )


async def record_failure(key: str) -> None:
    """Count one wrong try atomically: concurrent failures never lose a count
    or crash on a duplicate key."""
    norm = normalize(key)
    async with SessionLocal() as session:
        stmt = (
            pg_insert(LoginThrottle)
            .values(key=norm, failures=1, locked_until=None)
            .on_conflict_do_update(
                index_elements=[LoginThrottle.key],
                set_={"failures": LoginThrottle.failures + 1},
            )
            .returning(LoginThrottle.failures)
        )
        failures = int((await session.execute(stmt)).scalar_one())
        if failures >= FREE_TRIES:
            lock = min(60 * 2 ** (failures - FREE_TRIES), MAX_LOCK_S)
            await session.execute(
                update(LoginThrottle)
                .where(LoginThrottle.key == norm)
                .values(locked_until=datetime.now(UTC) + timedelta(seconds=lock))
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
