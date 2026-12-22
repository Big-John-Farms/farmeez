"""Audit hook.

Core calls ``write`` and records who/when on the record itself. An extension
may register a writer through the hook; with none registered nothing more is stored.
"""

from sqlalchemy.ext.asyncio import AsyncSession

from ..extensions import hooks


async def write(
    session: AsyncSession,
    actor,
    entity: str,
    record_id: str | None,
    action: str,
    before: dict | None = None,
    after: dict | None = None,
) -> None:
    for writer in hooks.audit_writers:
        await writer(session, actor, entity, record_id, action, before, after)
