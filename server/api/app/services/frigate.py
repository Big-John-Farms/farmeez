"""Frigate events over the shared MQTT broker (+ optional snapshot over HTTP).

Frigate publishes JSON to ``<frigate_topic_prefix>/events`` on the same broker
as devices and Home Assistant. Only new person/animal events are stored, as
Hub ``observation`` logs; updates, ends and other labels (cars, packages)
are ignored. A snapshot is fetched from the Frigate HTTP API (documented
endpoint) only when a URL is set in farm Settings and the feature is enabled.
No Frigate code is used here; this is our own parser for its public messages.
"""

import asyncio
import logging
import urllib.request
from dataclasses import dataclass
from datetime import UTC, datetime

from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from ..models import Log, Photo
from . import events, settings_store
from .photos import PhotoError, save_photo

log = logging.getLogger("farmeez.frigate")

PERSON_LABELS = {"person"}
ANIMAL_LABELS = {
    "animal",
    "bear",
    "bird",
    "cat",
    "chicken",
    "cow",
    "deer",
    "dog",
    "duck",
    "elephant",
    "fox",
    "giraffe",
    "goat",
    "horse",
    "monkey",
    "pig",
    "rabbit",
    "sheep",
    "wildlife",
    "zebra",
}
KEEP_LABELS = PERSON_LABELS | ANIMAL_LABELS


@dataclass(frozen=True)
class FrigateEvent:
    label: str
    kind: str  # "person" | "animal"
    camera: str
    event_id: str | None
    when: datetime | None
    score: float | None


def _when(value) -> datetime | None:
    if isinstance(value, (int, float)) and not isinstance(value, bool):
        try:
            return datetime.fromtimestamp(float(value), UTC)
        except (OverflowError, OSError, ValueError):
            return None
    if isinstance(value, str) and value:
        try:
            parsed = datetime.fromisoformat(value.replace("Z", "+00:00"))
        except ValueError:
            return None
        return parsed if parsed.tzinfo else parsed.replace(tzinfo=UTC)
    return None


def parse_event(payload) -> FrigateEvent | None:
    """Parse one Frigate MQTT payload. Returns None for anything we do not keep."""
    if not isinstance(payload, dict):
        return None
    # Frigate sends type new/update/end (and false_positive); payloads without
    # a type (hand-made/simple publishers) are treated as new.
    msg_type = payload.get("type")
    if msg_type is not None and msg_type != "new":
        return None
    after = payload.get("after") if isinstance(payload.get("after"), dict) else payload
    label = str(after.get("label") or payload.get("label") or "").strip().lower()
    if label not in KEEP_LABELS:
        return None
    raw_score = after.get("score", payload.get("score"))
    try:
        score = float(raw_score) if raw_score is not None else None
    except (TypeError, ValueError):
        score = None
    event_id = after.get("id") or after.get("event_id") or payload.get("event_id")
    camera = str(after.get("camera") or payload.get("camera") or "unknown")[:64]
    when = _when(after.get("start_time") or after.get("start") or payload.get("start_time"))
    return FrigateEvent(
        label=label,
        kind="person" if label in PERSON_LABELS else "animal",
        camera=camera,
        event_id=str(event_id)[:128] if event_id else None,
        when=when,
        score=score,
    )


def snapshot_url(base_url: str, event: FrigateEvent) -> str:
    base = base_url.rstrip("/")
    if event.event_id:
        safe_id = "".join(ch for ch in event.event_id if ch.isalnum() or ch in "-_")
        return f"{base}/api/events/{safe_id}/snapshot.jpg"
    safe_camera = "".join(ch for ch in event.camera if ch.isalnum() or ch in "-_")
    return f"{base}/api/{safe_camera}/latest.jpg"


def _fetch_bytes(url: str) -> bytes | None:
    request = urllib.request.Request(url, headers={"User-Agent": "Farmeez Hub"})
    with urllib.request.urlopen(request, timeout=5) as response:  # noqa: S310 - farm LAN URL from Settings
        if response.status != 200:
            return None
        return response.read(26 * 1024 * 1024)


async def fetch_snapshot(event: FrigateEvent, base_url: str) -> bytes | None:
    try:
        return await asyncio.to_thread(_fetch_bytes, snapshot_url(base_url, event))
    except Exception as exc:  # noqa: BLE001 - a missing snapshot must not lose the event
        log.warning("frigate snapshot fetch failed for event %s: %s", event.event_id, type(exc).__name__)
        return None


async def handle_event(
    session: AsyncSession,
    payload,
    *,
    snapshot_fetcher=None,
    now: datetime | None = None,
) -> Log | None:
    """Store one event as an observation log. Returns the log, or None when the
    event is ignored (wrong label/type) or already stored (same event id).

    The caller (MQTT bridge) checks ``frigate_enabled`` in Settings before
    calling; a snapshot is fetched only when a fetcher is injected, or when
    the feature is enabled and a Frigate URL is set in Settings."""
    event = parse_event(payload)
    if event is None:
        return None
    if event.event_id:
        existing = (
            await session.execute(
                select(Log)
                .where(Log.details["frigate_event_id"].astext == event.event_id, Log.deleted_at.is_(None))
                .limit(1)
            )
        ).scalar_one_or_none()
        if existing is not None:
            return None

    raw: bytes | None = None
    if snapshot_fetcher is not None:
        raw = await snapshot_fetcher(event)
    else:
        cfg = await settings_store.get_all(session)
        if cfg.get("frigate_enabled") and str(cfg.get("frigate_url") or "").strip():
            raw = await fetch_snapshot(event, str(cfg["frigate_url"]))

    entry = Log(
        type="observation",
        status="done",
        title=f"{event.label.title()} seen on {event.camera.replace('_', ' ')}",
        notes=f"Frigate {event.kind} on {event.camera}" + (f" (event {event.event_id})" if event.event_id else ""),
        quantities=[],
        timestamp=event.when or now or datetime.now(UTC),
        details={
            "source": "frigate",
            "frigate_event_id": event.event_id,
            "frigate_kind": event.kind,
            "frigate_label": event.label,
            "frigate_camera": event.camera,
            "frigate_score": event.score,
        },
    )
    if raw:
        try:
            saved = save_photo(raw)
        except PhotoError:
            log.warning("frigate snapshot for event %s is not a usable image", event.event_id)
        else:
            photo = Photo(
                id=saved["id"],
                path=saved["path"],
                thumb_path=saved["thumb_path"],
                content_type="image/jpeg",
                width=saved["width"],
                height=saved["height"],
            )
            entry.photos = [photo]
    session.add(entry)
    await session.commit()
    await session.refresh(entry)
    events.broadcast("log", {"id": str(entry.id), "source": "frigate"})
    return entry
