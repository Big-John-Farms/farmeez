"""Farm settings stored in the database, editable from the admin screen."""

from typing import Any

from sqlalchemy.dialects.postgresql import insert
from sqlalchemy.ext.asyncio import AsyncSession

from ..extensions import hooks
from ..models import Setting

DEFAULTS: dict[str, Any] = {
    "farm_name": "My Farm",
    "species_kept": [],  # species keys chosen in the first-run wizard, editable in Settings
    "farm_lat": None,  # farm house/entrance pin; the map and Go share this location
    "farm_lng": None,
    "default_lang": "th",
    "default_theme": "farmeez",
    "default_ui_mode": "dark",
    "units": "metric",
    "backup_enabled": True,
    "backup_subdir": "farmeez",  # folder inside the backup mount
    "backup_hour": 2,  # local hour of the nightly backup
    "backup_keep": 14,  # number of backups to keep
    "device_offline_minutes": 10,
    "frigate_enabled": False,
    "frigate_topic_prefix": "frigate",
    "frigate_url": "",
    "care_card_enabled": True,
    "tree_finder_enabled": True,
    "work_by_person": True,  # the single switch for the By person work view
    # TV board (M3.3).
    "board_screens": ["farm", "power", "animals", "cameras", "work", "crops"],
    "board_seconds": 20,
    "board_hide_names": False,
    "board_night_dim": True,
    "board_sound": False,
    # M2.5 reminders and simple cash book.
    "reminder_minutes_before": 30,
    "cash_opening_balance": 0,
}

# The owner may change these keys (validated by schemas.SettingsUpdate).
# Keys starting with _ are internal.


def _defaults() -> dict[str, Any]:
    values = dict(DEFAULTS)
    for model in hooks.settings_sections:
        values.update(model().model_dump())
    return values


async def get_all(session: AsyncSession) -> dict[str, Any]:
    rows = (await session.execute(Setting.__table__.select())).all()
    values = _defaults()
    values.update({r.key: r.value for r in rows})
    return values


async def get(session: AsyncSession, key: str) -> Any:
    row = await session.get(Setting, key)
    return row.value if row else _defaults().get(key)


async def put(session: AsyncSession, key: str, value: Any) -> None:
    stmt = insert(Setting).values(key=key, value=value)
    stmt = stmt.on_conflict_do_update(index_elements=["key"], set_={"value": value})
    await session.execute(stmt)
