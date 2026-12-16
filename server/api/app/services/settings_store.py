"""Farm settings stored in the database, editable from the admin screen."""

from typing import Any

from sqlalchemy.dialects.postgresql import insert
from sqlalchemy.ext.asyncio import AsyncSession

from ..models import Setting

DEFAULTS: dict[str, Any] = {
    "farm_name": "My Farm",
    "default_lang": "th",
    "units": "metric",
    "backup_enabled": True,
    "backup_subdir": "farmeez",  # folder inside the backup mount
    "backup_hour": 2,  # local hour of the nightly backup
    "backup_keep": 14,  # number of backups to keep
    "device_offline_minutes": 10,
    "reminder_minutes_before": 30,
}

# The owner may change these keys (validated by schemas.SettingsUpdate).
# Keys starting with _ are internal.


async def get_all(session: AsyncSession) -> dict[str, Any]:
    rows = (await session.execute(Setting.__table__.select())).all()
    values = dict(DEFAULTS)
    values.update({r.key: r.value for r in rows})
    return values


async def get(session: AsyncSession, key: str) -> Any:
    row = await session.get(Setting, key)
    return row.value if row else DEFAULTS.get(key)


async def put(session: AsyncSession, key: str, value: Any) -> None:
    stmt = insert(Setting).values(key=key, value=value)
    stmt = stmt.on_conflict_do_update(index_elements=["key"], set_={"value": value})
    await session.execute(stmt)
