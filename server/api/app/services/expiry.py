"""Expiry warnings for stock items, once per farm day (free, no ringing).

The date already lives on the item: asset.details.inventory.expiry_date as
YYYY-MM-DD (older web items may have it flat in details.expiry_date).
"""

from __future__ import annotations

import logging
import uuid
from datetime import date, datetime

from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from ..models import Alert, Asset
from . import settings_store, stock as stock_svc
from .farm_day import farm_day

log = logging.getLogger("farmeez.expiry")

WARN_DAYS = 7
_STATE_KEY = "_expiry_day"


def expiry_date(asset: Asset) -> date | None:
    """The item's expiry date, or None when there is none or it cannot be read."""
    details = asset.details or {}
    inventory = details.get("inventory")
    raw = (inventory.get("expiry_date") if isinstance(inventory, dict) else None) or details.get("expiry_date")
    if not raw:
        return None
    try:
        return date.fromisoformat(str(raw)[:10])
    except (TypeError, ValueError):
        log.warning("expiry: cannot read date %r on item %s; skipping it", raw, asset.id)
        return None


def _message(asset: Asset, days: int) -> str:
    if days < 0:
        return f"{asset.name} is {-days} days out of date"
    if days == 0:
        return f"{asset.name} runs out of date today"
    return f"{asset.name} runs out of date in {days} days"


async def _run(session: AsyncSession, today: date, now: datetime) -> None:
    assets = list(
        (
            await session.execute(select(Asset).where(Asset.type == "inventory", Asset.deleted_at.is_(None)))
        ).scalars()
    )
    open_alerts = list(
        (
            await session.execute(
                select(Alert).where(Alert.point == "stock_expiry", Alert.resolved_at.is_(None))
            )
        ).scalars()
    )
    existing: dict[uuid.UUID, Alert] = {}
    for alert in open_alerts:
        try:
            item_id = uuid.UUID(alert.device_serial.split(":", 1)[1])
        except (ValueError, IndexError):
            alert.resolved_at = now
            continue
        if item_id in existing:
            alert.resolved_at = now  # never two open rows for one item
        else:
            existing[item_id] = alert

    for asset in assets:
        alert = existing.pop(asset.id, None)
        expires = expiry_date(asset)
        if expires is None:
            if alert is not None:
                alert.resolved_at = now
            continue
        level = await stock_svc.current_level(session, asset.id)
        try:
            quantity = level["quantity"] if level else None
            amount = float(quantity) if quantity is not None else None
        except (KeyError, TypeError, ValueError):
            # One unreadable amount must not abort the whole job: warn, do not resolve.
            amount = None
        days = (expires - today).days
        # Unknown amount still warns; a real zero means nothing can go bad.
        if (amount is not None and amount == 0) or days > WARN_DAYS:
            if alert is not None:
                alert.resolved_at = now
            continue
        message = _message(asset, days)
        if alert is None:
            session.add(
                Alert(
                    device_serial=f"stock:{asset.id}",
                    point="stock_expiry",
                    value=float(days),
                    severity="warning",  # never critical: it must not ring
                    message=message,
                    triggered_at=now,
                )
            )
        else:
            alert.value = float(days)
            alert.message = message
    for alert in existing.values():  # item deleted or no longer an inventory item
        alert.resolved_at = now
    await session.flush()


async def run_expiry_job(session: AsyncSession, now: datetime) -> None:
    """Once per farm day, and again after midnight when the date changes."""
    today = farm_day(now)
    if today is None:
        return
    if await settings_store.get(session, _STATE_KEY) == today.isoformat():
        return
    await _run(session, today, now)
    await settings_store.put(session, _STATE_KEY, today.isoformat())
    await session.commit()
