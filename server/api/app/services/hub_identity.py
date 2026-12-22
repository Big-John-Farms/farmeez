"""Hub identity: one settings key `hub_id` (steering S-3)."""

import uuid

from sqlalchemy import func, select
from sqlalchemy.dialects.postgresql import insert
from sqlalchemy.ext.asyncio import AsyncSession

from ..models import Setting

HUB_ID_KEY = "hub_id"
LEGACY_HUB_ID_KEY = "_hub_id"
_LOCK_ID = 4243


async def _drop_legacy(session: AsyncSession) -> None:
    legacy = await session.get(Setting, LEGACY_HUB_ID_KEY)
    if legacy is not None:
        await session.delete(legacy)
        await session.commit()


async def ensure_hub_id(session: AsyncSession) -> str:
    row = await session.get(Setting, HUB_ID_KEY)
    if row and row.value:
        await _drop_legacy(session)
        return str(row.value)

    await session.execute(select(func.pg_advisory_xact_lock(_LOCK_ID)))
    row = await session.get(Setting, HUB_ID_KEY)
    if row and row.value:
        await _drop_legacy(session)
        return str(row.value)

    legacy = await session.get(Setting, LEGACY_HUB_ID_KEY)
    value = str(legacy.value) if legacy and legacy.value else uuid.uuid4().hex
    await session.execute(
        insert(Setting).values(key=HUB_ID_KEY, value=value).on_conflict_do_nothing(index_elements=["key"])
    )
    if legacy is not None:
        await session.delete(legacy)
    await session.commit()
    row = (await session.execute(select(Setting).where(Setting.key == HUB_ID_KEY))).scalar_one()
    return str(row.value)
