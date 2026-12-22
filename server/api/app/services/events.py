"""In-process broadcast to connected browsers (server-sent events)."""

import asyncio
import json
from datetime import date, datetime
from decimal import Decimal
from uuid import UUID

from . import privacy

_clients: set[asyncio.Queue] = set()


def _default(o):
    if isinstance(o, (datetime, date)):
        return o.isoformat()
    if isinstance(o, (UUID, Decimal)):
        return str(o)
    raise TypeError(type(o).__name__)


def dumps(data) -> str:
    return json.dumps(data, default=_default)


def subscribe() -> asyncio.Queue:
    q: asyncio.Queue = asyncio.Queue(maxsize=100)
    _clients.add(q)
    return q


def unsubscribe(q: asyncio.Queue) -> None:
    _clients.discard(q)


def broadcast(event: str, data: dict) -> None:
    # F5/A12: never send money, buyer or contact fields over live events.
    msg = f"event: {event}\ndata: {dumps(privacy.redact_value(data))}\n\n"
    for q in list(_clients):
        try:
            q.put_nowait(msg)
        except asyncio.QueueFull:
            # A stalled client: drop it rather than block everyone else.
            _clients.discard(q)
