"""When does an alarm ring? One place for the page, the TV and the Go app.

- warning: listed, and comes back 60 minutes after somebody dealt with it.
- critical: takes over the screen until somebody says "I'm going". If it is
  still not good 10 minutes later, it rings again.
"""

from datetime import UTC, datetime, timedelta

# Fish can die within the hour: always critical, whatever the limit says.
LIFE_POINTS = {"do_mg_l", "do_falling", "do_lost"}
# Nothing is measured any more: the box is silent, or only its oxygen probe is.
NO_SIGNAL = {"offline", "do_lost"}
# Used until the farm sets its own limit. Turning the limit off is respected.
SAFE_MIN = {"do_mg_l": 3.0}

# Oxygen falling fast: a drop this big against 30-60 minutes ago, while already below the ceiling.
FALL_MG_L = 2.0
FALL_BELOW = 5.0


def severity_for(point: str, chosen: str) -> str:
    # A sensor with no signal means nobody is watching: never a quiet warning.
    return "critical" if point in LIFE_POINTS or point == "offline" else chosen


def limits_for(point: str, threshold) -> tuple[float | None, float | None, str] | None:
    """(low, high, severity) in force for a point; None when there is no limit or it is turned off."""
    safe = SAFE_MIN.get(point)
    if threshold is None:
        return (safe, None, severity_for(point, "warning")) if safe is not None else None
    if not threshold.enabled:
        return None
    low = threshold.min_value if threshold.min_value is not None else safe
    if low is None and threshold.max_value is None:
        return None
    return low, threshold.max_value, severity_for(point, threshold.severity)


def recheck_minutes(severity: str) -> int:
    return 10 if severity == "critical" else 60


def _fresh(at: datetime | None, severity: str, now: datetime) -> bool:
    return at is not None and now - at < timedelta(minutes=recheck_minutes(severity))


def is_waiting(alert, now: datetime | None = None) -> bool:
    """Somebody dealt with it a short while ago; we wait for a good reading."""
    return alert.resolved_at is None and _fresh(alert.handled_at, alert.severity, now or datetime.now(UTC))


def rings(alert, now: datetime | None = None) -> bool:
    """Critical, still not good, and nobody said "I'm going" or dealt with it lately."""
    now = now or datetime.now(UTC)
    return (
        alert.severity == "critical"
        and alert.resolved_at is None
        and not is_waiting(alert, now)
        and not _fresh(alert.acknowledged_at, alert.severity, now)
    )


def answer(alert, user_id, now: datetime | None = None) -> bool:
    """"I'm going." The first person stays on record until the alarm rings again."""
    now = now or datetime.now(UTC)
    if alert.resolved_at is not None or _fresh(alert.acknowledged_at, alert.severity, now):
        return False
    if alert.acknowledged_at is not None and alert.severity != "critical":
        return False
    alert.acknowledged_at = now
    alert.acknowledged_by = user_id
    return True
