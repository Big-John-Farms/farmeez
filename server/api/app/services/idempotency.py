"""Sender-made ids for retry-safe records (B2.2/C2).

A phone or web form makes the record id once, before sending. A retry (lost
acknowledgment, double click) carries the same id: the Hub returns the first
record instead of making a second one. The same id with different content is
refused, never silently applied to the old record.

The advisory lock serializes simultaneous requests carrying the same id, so
two racing inserts cannot both pass the "not found yet" check.
"""

import uuid

from fastapi import HTTPException, status
from sqlalchemy import text
from sqlalchemy.ext.asyncio import AsyncSession


async def lock_id(session: AsyncSession, entity: str, record_id: uuid.UUID | None) -> None:
    if record_id is None:
        return
    await session.execute(
        text("SELECT pg_advisory_xact_lock(hashtext(:key))"),
        {"key": f"idempotency:{entity}:{record_id}"},
    )


def conflict(entity: str) -> HTTPException:
    return HTTPException(
        status.HTTP_409_CONFLICT,
        f"id already used for another {entity}; send a new id for a new record",
    )


def same(value, other) -> bool:
    """Compare stored values with request values after both are normalized."""
    if value is None or other is None:
        return value is None and other is None
    return str(value) == str(other)
