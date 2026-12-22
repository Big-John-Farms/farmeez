"""F4 A10: one farm-day helper, used everywhere; build check against bare UTC .date()."""

import re
from datetime import UTC, date, datetime
from pathlib import Path

from app.services.farm_day import farm_day, farm_today
from app.services.scheduler import local_today

APP_DIR = Path(__file__).resolve().parents[1] / "app"

_FORBIDDEN = [
    # Direct .date() on UTC database timestamps (the A10 bug class).
    re.compile(
        r"\.(?:timestamp|created_at|updated_at|recorded_at|completed_at|started_at|finished_at|"
        r"deleted_at|triggered_at|archived_at|client_created_at|last_seen|taken_at)\.date\(\)"
    ),
    # Taking the date of a UTC "now" instead of the farm day.
    re.compile(r"datetime\.now\((?:UTC|timezone\.utc|timezone\.UTC)\)\.date\(\)"),
    re.compile(r"datetime\.utcnow\(\)\.date\(\)"),
    # Server date.today() is UTC in containers; use local_today()/farm_today().
    re.compile(r"\bdate\.today\(\)"),
]


def test_farm_day_0630_and_2330_local():
    # 06:30 on 1 Dec in Thailand is 23:30 UTC on 30 Nov.
    assert farm_day(datetime(2026, 11, 30, 23, 30, tzinfo=UTC)) == date(2026, 12, 1)
    # 23:30 on 1 Dec local is 16:30 UTC, same day.
    assert farm_day(datetime(2026, 12, 1, 16, 30, tzinfo=UTC)) == date(2026, 12, 1)
    # Midnight local starts the new day (17:00 UTC).
    assert farm_day(datetime(2026, 12, 1, 17, 0, tzinfo=UTC)) == date(2026, 12, 2)
    assert farm_day(None) is None
    assert farm_day(date(2026, 12, 1)) == date(2026, 12, 1)
    assert farm_today() == local_today()


def test_build_check_no_bare_date_of_utc_time():
    offenders = []
    for path in sorted(APP_DIR.rglob("*.py")):
        rel = path.relative_to(APP_DIR).as_posix()
        if "/migrations/" in f"/{rel}" or "/tests/" in f"/{rel}":
            continue
        text = path.read_text(encoding="utf-8")
        for lineno, line in enumerate(text.splitlines(), 1):
            code = line.split("#", 1)[0]
            for pattern in _FORBIDDEN:
                if pattern.search(code):
                    offenders.append(f"{rel}:{lineno}: {line.strip()}")
    assert offenders == [], "Use farm_day()/local_today() instead of bare .date() on UTC times:\n" + "\n".join(offenders)
