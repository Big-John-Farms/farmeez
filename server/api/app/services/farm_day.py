"""Farm-day helper (M1C F4/A10): one place that turns timestamps into the farm's date."""

from datetime import UTC, date, datetime
from zoneinfo import ZoneInfo

from ..config import get_settings


def _farm_tz() -> ZoneInfo:
    return ZoneInfo(get_settings().timezone)


def farm_day(value: datetime | date | None) -> date | None:
    """Return the farm-local calendar day for a timestamp (or pass a date through)."""
    if value is None:
        return None
    if isinstance(value, datetime):
        if value.tzinfo is None:
            value = value.replace(tzinfo=UTC)
        return value.astimezone(_farm_tz()).date()
    return value


def farm_today() -> date:
    return datetime.now(_farm_tz()).date()
