"""Overview counts independent of capped list endpoints (A8/A9).

The Overview page still fetches small lists for its rows, but totals come from
these database counts so large task/asset sets never show partial numbers.
"""

from __future__ import annotations

from datetime import UTC, datetime, time, timedelta
from zoneinfo import ZoneInfo

from fastapi import APIRouter
from sqlalchemy import func, or_, select

from app.auth import CurrentUser
from app.config import get_settings
from app.db import SessionLocal
from app.extensions import hooks
from app.models import Alert, Asset, Log
from app.services.scheduler import local_today

router = APIRouter(prefix="/api", tags=["overview"])


def _low_stock(asset: Asset) -> bool:
    details = asset.details or {}
    block = details.get("inventory") if isinstance(details.get("inventory"), dict) else details
    try:
        qty = float(block.get("quantity"))
        minimum = float(block.get("minimum_stock", block.get("minimumStock")))
    except (TypeError, ValueError):
        return False
    return minimum > 0 and qty <= minimum


def _task_scope(stmt, user):
    if getattr(user, "role", None) == "worker":
        stmt = stmt.where(or_(Log.assignee_id == user.id, Log.assignee_id.is_(None)))
    for task_hook in hooks.task_hooks:
        fn = getattr(task_hook, "filter_list", None)
        if fn:
            try:
                filtered = fn(stmt, user, False)
                if filtered is not None:
                    stmt = filtered
            except Exception:  # noqa: BLE001 - a bad hook must not break the core overview
                pass
    return stmt


@router.get("/overview/summary")
async def overview_summary(user: CurrentUser) -> dict:
    today = local_today()
    tz = ZoneInfo(get_settings().timezone)
    start_dt = datetime.combine(today, time.min, tzinfo=tz).astimezone(UTC)
    end_dt = datetime.combine(today + timedelta(days=1), time.min, tzinfo=tz).astimezone(UTC)
    async with SessionLocal() as session:
        pending = _task_scope(
            select(Log.id, Log.due_date).where(
                Log.due_date.is_not(None),
                Log.status == "pending",
                Log.deleted_at.is_(None),
            ),
            user,
        ).with_only_columns(Log.id, Log.due_date).subquery()
        late = int(
            (await session.execute(select(func.count()).select_from(pending).where(pending.c.due_date < today))).scalar_one()
            or 0
        )
        due_today = int(
            (await session.execute(select(func.count()).select_from(pending).where(pending.c.due_date == today))).scalar_one()
            or 0
        )
        pending_due = int(
            (await session.execute(select(func.count()).select_from(pending).where(pending.c.due_date <= today))).scalar_one()
            or 0
        )
        done_q = _task_scope(
            select(Log.id).where(
                Log.due_date.is_not(None),
                Log.status == "done",
                Log.deleted_at.is_(None),
                func.coalesce(Log.completed_at, Log.timestamp) >= start_dt,
                func.coalesce(Log.completed_at, Log.timestamp) < end_dt,
            ),
            user,
        ).with_only_columns(Log.id).subquery()
        done_today = int((await session.execute(select(func.count()).select_from(done_q))).scalar_one() or 0)

        assets = list(
            (
                await session.execute(
                    select(Asset).where(Asset.deleted_at.is_(None), Asset.status == "active")
                )
            ).scalars().all()
        )
        counts: dict[str, int] = {}
        low_assets: list[Asset] = []
        for asset in assets:
            counts[asset.type] = counts.get(asset.type, 0) + 1
            if asset.type == "inventory" and _low_stock(asset):
                low_assets.append(asset)
        low_assets.sort(key=lambda a: a.name)
        alive = counts.get("animal", 0) + counts.get("group", 0) + counts.get("plant", 0)

        open_alerts = int(
            (await session.execute(select(func.count(Alert.id)).where(Alert.resolved_at.is_(None)))).scalar_one() or 0
        )
        critical_alerts = int(
            (
                await session.execute(
                    select(func.count(Alert.id)).where(
                        Alert.resolved_at.is_(None), Alert.severity == "critical"
                    )
                )
            ).scalar_one()
            or 0
        )
        return {
            "today": today.isoformat(),
            "tasks": {
                "late": late,
                "due_today": due_today,
                "done_today": done_today,
                "pending_due_through_today": pending_due,
                "total_today": done_today + due_today,
            },
            "assets": {
                "total": len(assets),
                "alive": alive,
                "by_type": counts,
                "low_stock": len(low_assets),
                "low_stock_first": (
                    {"id": str(low_assets[0].id), "name": low_assets[0].name} if low_assets else None
                ),
            },
            "alerts": {"open": open_alerts, "critical": critical_alerts},
        }
