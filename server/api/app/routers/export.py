"""CSV export per entity and one ZIP of everything (Settings → Data)."""

import io
import zipfile
from datetime import UTC, datetime

from fastapi import APIRouter, HTTPException, Query, Response, status
from sqlalchemy import select

from ..auth import Manager
from ..db import SessionLocal
from ..models import Area, Asset, Log, User
from ..services.csv_export import csv_bytes

router = APIRouter(prefix="/api", tags=["export"])


def _csv(headers: list[str], rows: list[list]) -> bytes:
    # One shared writer: UTF-8 BOM + spreadsheet-formula guard on every cell.
    return csv_bytes(headers, rows)


def _dt(value) -> str:
    return value.isoformat() if value else ""


async def _entity_csv(session, entity: str) -> bytes:
    if entity == "assets":
        rows = (await session.execute(select(Asset).order_by(Asset.created_at))).scalars().all()
        return _csv(
            ["id", "code", "type", "name", "name_th", "area_id", "parent_id", "status", "condition",
             "lat", "lon", "notes", "created_at", "updated_at"],
            [[str(a.id), a.code, a.type, a.name, a.name_th or "", str(a.area_id or ""), str(a.parent_id or ""),
              a.status, a.condition or "", a.lat or "", a.lon or "", a.notes or "", _dt(a.created_at), _dt(a.updated_at)]
             for a in rows],
        )
    if entity == "logs":
        rows = (
            await session.execute(select(Log).where(Log.deleted_at.is_(None)).order_by(Log.timestamp))
        ).scalars().all()
        return _csv(
            ["id", "type", "status", "title", "notes", "timestamp", "due_date", "completed_at",
             "assignee_id", "area_id", "created_by"],
            [[str(x.id), x.type, x.status, x.title, x.notes or "", _dt(x.timestamp), str(x.due_date or ""),
              _dt(x.completed_at), str(x.assignee_id or ""), str(x.area_id or ""), str(x.created_by or "")]
             for x in rows],
        )
    if entity == "tasks":
        rows = (
            await session.execute(
                select(Log)
                .where(Log.due_date.is_not(None), Log.deleted_at.is_(None))
                .order_by(Log.due_date)
            )
        ).scalars().all()
        return _csv(
            ["id", "title", "type", "status", "due_date", "due_time", "assignee_id", "area_id",
             "started_at", "completed_at", "completed_by", "notes"],
            [[str(x.id), x.title, x.type, x.status, str(x.due_date), str(x.due_time or ""),
              str(x.assignee_id or ""), str(x.area_id or ""), _dt(x.started_at), _dt(x.completed_at),
              str(x.completed_by or ""), x.notes or ""]
             for x in rows],
        )
    if entity == "areas":
        rows = (await session.execute(select(Area).order_by(Area.name))).scalars().all()
        return _csv(
            ["id", "name", "name_th", "kind", "notes", "active"],
            [[str(a.id), a.name, a.name_th or "", a.kind or "", a.notes or "", a.active] for a in rows],
        )
    if entity == "users":
        rows = (await session.execute(select(User).order_by(User.display_name))).scalars().all()
        # Never export hashes: only what the farm needs to read the other tables.
        return _csv(
            ["id", "username", "display_name", "role", "lang", "active", "created_at"],
            [[str(u.id), u.username, u.display_name, u.role, u.lang, u.active, _dt(u.created_at)] for u in rows],
        )
    raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, f"unknown entity: {entity}")


ENTITIES = ("assets", "logs", "tasks", "areas", "users")


@router.get("/export.csv")
async def export_csv(_: Manager, entity: str = Query(...)) -> Response:
    async with SessionLocal() as session:
        data = await _entity_csv(session, entity)
    return Response(
        data,
        media_type="text/csv; charset=utf-8",
        headers={"Content-Disposition": f'attachment; filename="farmeez-{entity}.csv"'},
    )


@router.get("/export.zip")
async def export_zip(_: Manager) -> Response:
    """One ZIP with every entity CSV, for a backup the owner can open anywhere."""
    stamp = datetime.now(UTC).strftime("%Y%m%d")
    buf = io.BytesIO()
    async with SessionLocal() as session:
        with zipfile.ZipFile(buf, "w", zipfile.ZIP_DEFLATED) as zf:
            for entity in ENTITIES:
                zf.writestr(f"farmeez-{stamp}/{entity}.csv", await _entity_csv(session, entity))
            zf.writestr(
                f"farmeez-{stamp}/README.txt",
                "Farmeez Hub data export (CSV, UTF-8 with BOM). Photos and documents are not included.\n",
            )
    return Response(
        buf.getvalue(),
        media_type="application/zip",
        headers={"Content-Disposition": f'attachment; filename="farmeez-export-{stamp}.zip"'},
    )
