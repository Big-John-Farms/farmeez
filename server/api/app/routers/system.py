"""Settings, backups, push subscriptions, live events and health."""

import asyncio
from datetime import UTC, datetime
from pathlib import Path
from typing import Annotated
from fastapi import APIRouter, File, HTTPException, Query, Request, UploadFile, status
from fastapi.responses import Response, StreamingResponse
from pydantic import ValidationError
from sqlalchemy import text
from sqlalchemy.dialects.postgresql import insert

from .. import extensions
from ..auth import CurrentUser, Manager, Owner, authenticate
from ..config import get_settings
from ..db import SessionLocal
from ..extensions import hooks
from ..models import PushSubscription
from ..schemas import (
    BackupRunIn,
    PushSubIn,
    RestoreCheckIn,
    RestoreConfirmIn,
    RestoreJobConfirmIn,
    RestorePrepareIn,
    SettingsUpdate,
)
from ..services import backups, events, privacy, push, restore, settings_store, texts

router = APIRouter(prefix="/api", tags=["system"])


@router.get("/health")
async def health() -> dict:
    s = get_settings()
    db_ok = True
    last_good = None
    try:
        async with SessionLocal() as session:
            await session.execute(text("select 1"))
            last_good = await settings_store.get(session, "_last_good_backup")
    except Exception:  # noqa: BLE001 - health must answer even when the DB is down
        db_ok = False
    backup_age_h = None
    if last_good:
        backup_age_h = max(
            0.0,
            round((datetime.now(UTC) - datetime.fromisoformat(last_good["at"])).total_seconds() / 3600, 1),
        )
    return {
        "status": "ok" if db_ok else "degraded",
        "version": s.version,
        "db": db_ok,
        "backup_age_hours": backup_age_h,
        "extension_upgrade_failed": extensions.extension_upgrade_failed,
    }


@router.get("/settings")
async def get_settings_(user: CurrentUser) -> dict:
    async with SessionLocal() as session:
        values = await settings_store.get_all(session)
    public = {k: v for k, v in values.items() if not k.startswith("_")}
    public["farm_logo"] = bool(values.get("_farm_logo"))
    if privacy.is_restricted(user):
        public = privacy.redact_value(public)
    if hooks.can_manage(user.role):
        public["last_backup"] = values.get("_last_backup")
        public["last_good_backup"] = values.get("_last_good_backup")
        public["extension_upgrade_failed"] = extensions.extension_upgrade_failed
    return public


@router.post("/settings/logo")
async def upload_farm_logo(file: UploadFile = File(...), _: Owner = None) -> dict:
    """Optional farm logo for report headers (PNG/JPEG, stored in DATA_DIR/branding)."""
    import io
    from PIL import Image
    raw = await file.read(2 * 1024 * 1024 + 1)
    if len(raw) > 2 * 1024 * 1024:
        raise HTTPException(status.HTTP_413_REQUEST_ENTITY_TOO_LARGE, "logo is larger than 2 MB")
    try:
        img = Image.open(io.BytesIO(raw))
        img.verify()
        img = Image.open(io.BytesIO(raw))
        if img.width > 6000 or img.height > 6000 or img.width * img.height > 8_000_000:
            raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "image is too large (max 6000 px per side, 8 megapixels)")
        img = img.convert("RGBA")
    except HTTPException:
        raise
    except Exception as exc:  # noqa: BLE001
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "not a readable image") from exc
    img.thumbnail((600, 300))
    base = Path(get_settings().data_dir) / "branding"
    base.mkdir(parents=True, exist_ok=True)
    img.save(base / "farm-logo.png", "PNG")
    async with SessionLocal() as session:
        await settings_store.put(session, "_farm_logo", {"path": "branding/farm-logo.png"})
        await session.commit()
    return {"farm_logo": True}


@router.delete("/settings/logo")
async def delete_farm_logo(_: Owner = None) -> dict:
    async with SessionLocal() as session:
        await settings_store.put(session, "_farm_logo", None)
        await session.commit()
    (Path(get_settings().data_dir) / "branding" / "farm-logo.png").unlink(missing_ok=True)
    return {"farm_logo": False}


@router.put("/settings")
async def put_settings(body: dict, _: Owner) -> dict:
    core_fields = set(SettingsUpdate.model_fields)
    sections = hooks.settings_sections
    section_fields = {name for model in sections for name in model.model_fields}
    unknown = set(body) - core_fields - section_fields
    if unknown:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, f"unknown setting: {sorted(unknown)[0]}")
    changes: dict = {}
    try:
        core_body = {k: v for k, v in body.items() if k in core_fields}
        changes.update(SettingsUpdate.model_validate(core_body).model_dump(exclude_unset=True, exclude_none=True))
        for model in sections:
            sub = {k: v for k, v in body.items() if k in model.model_fields}
            if sub:
                values = model.model_validate(sub)
                changes.update(values.model_dump(exclude_unset=True, exclude_none=True))
    except ValidationError as exc:
        # Drop "ctx": it can hold exception objects that JSON cannot render.
        detail = [{k: v for k, v in e.items() if k != "ctx"} for e in exc.errors(include_url=False)]
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, detail) from exc
    if "backup_subdir" in changes:
        try:
            backups.backup_folder(changes["backup_subdir"])
        except ValueError as exc:
            raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, str(exc)) from exc
    async with SessionLocal() as session:
        for k, v in changes.items():
            await settings_store.put(session, k, v)
        await session.commit()
        values = await settings_store.get_all(session)
    return {k: v for k, v in values.items() if not k.startswith("_")}


@router.get("/backups")
async def list_backups_(_: Manager) -> dict:
    async with SessionLocal() as session:
        cfg = await settings_store.get_all(session)
    folder = backups.backup_folder(cfg["backup_subdir"])
    free_bytes = backups.disk_free(folder)
    last_good = cfg.get("_last_good_backup")
    age_hours = None
    if last_good and last_good.get("at"):
        age_hours = max(
            0.0,
            round((datetime.now(UTC) - datetime.fromisoformat(last_good["at"])).total_seconds() / 3600, 1),
        )
    stale = bool(cfg.get("backup_enabled", True)) and (age_hours is None or age_hours > 48)
    return {
        "mount": get_settings().backup_dir,
        "folder": cfg["backup_subdir"],
        "files": backups.list_backups(cfg["backup_subdir"]),
        "last": cfg.get("_last_backup"),
        "last_good": last_good,
        "age_hours": age_hours,
        "stale_after_48h": stale,
        "free_bytes": free_bytes,
        "free_gb": round(free_bytes / (1024**3), 2),
        "last_restore": cfg.get("_last_restore_check"),
        "lock_warning": {"en": backups.archive.LOCK_WARNING_EN, "th": backups.archive.LOCK_WARNING_TH},
    }


@router.post("/backups/run")
async def run_backup_now(_: Owner, body: BackupRunIn | None = None) -> dict:
    async with SessionLocal() as session:
        return await backups.run_backup(session, password=body.password if body else None)


@router.get("/backups/recovery-sheet")
async def backup_recovery_sheet(_: Owner, file: str | None = None, lang: str = "en") -> Response:
    if lang not in ("en", "th"):
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "unsupported language")
    if file is not None and not backups.is_backup_filename(file):
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "invalid backup file")
    async with SessionLocal() as session:
        try:
            sheet = await backups.recovery_sheet(session, file, lang)
        except FileNotFoundError as exc:
            raise HTTPException(status.HTTP_404_NOT_FOUND, str(exc)) from exc
    return Response(
        content=sheet,
        media_type="text/html; charset=utf-8",
        headers={"Content-Disposition": 'inline; filename="backup-recovery-sheet.html"'},
    )


@router.post("/backups/restore-check")
async def restore_check(_: Owner, body: RestoreCheckIn | None = None) -> dict:
    filename = body.file if body else None
    if filename and not backups.is_backup_filename(filename):
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "invalid backup file")
    async with SessionLocal() as session:
        return await backups.restore_check(
            session,
            filename,
            username=body.username if body else None,
            secret=body.secret if body else None,
            backup_password=body.backup_password if body else None,
        )


@router.get("/backups/inventory")
async def backup_inventory(_: Owner) -> dict:
    return await restore.inventory()


@router.get("/backups/restore-jobs")
async def restore_jobs(_: Owner) -> list[dict]:
    return restore.list_jobs()


@router.post("/backups/restore-prepare")
async def restore_prepare(body: RestorePrepareIn, _: Owner) -> dict:
    try:
        return await restore.prepare(
            body.file, body.username, body.secret, backup_password=body.backup_password
        )
    except restore.RestoreRequestError as exc:
        raise HTTPException(exc.status_code, str(exc)) from exc


@router.post("/backups/restore-activate")
async def restore_activate(body: RestoreConfirmIn, _: Owner) -> dict:
    try:
        return await restore.activate(body.job_id, body.confirm, body.username, body.secret)
    except restore.RestoreRequestError as exc:
        raise HTTPException(exc.status_code, str(exc)) from exc


@router.post("/backups/restore-rollback")
async def restore_rollback(body: RestoreJobConfirmIn, _: Owner) -> dict:
    try:
        return await restore.rollback(body.job_id, body.confirm)
    except restore.RestoreRequestError as exc:
        raise HTTPException(exc.status_code, str(exc)) from exc


@router.post("/backups/restore-accept")
async def restore_accept(body: RestoreJobConfirmIn, _: Owner) -> dict:
    try:
        return await restore.accept(body.job_id, body.confirm)
    except restore.RestoreRequestError as exc:
        raise HTTPException(exc.status_code, str(exc)) from exc


@router.get("/push/key")
async def push_key(_: CurrentUser) -> dict:
    async with SessionLocal() as session:
        keys = await push.vapid_keys(session)
    return {"public_key": keys["public_key"]}


@router.post("/push/subscribe", status_code=201)
async def push_subscribe(body: PushSubIn, user: CurrentUser) -> dict:
    stmt = (
        insert(PushSubscription)
        .values(user_id=user.id, endpoint=body.endpoint, keys=body.keys)
        .on_conflict_do_update(index_elements=["endpoint"], set_={"user_id": user.id, "keys": body.keys})
    )
    async with SessionLocal() as session:
        await session.execute(stmt)
        await session.commit()
    return {"ok": True}


@router.post("/push/test")
async def push_test(user: CurrentUser) -> dict:
    async with SessionLocal() as session:
        n = await push.notify_users(
            session, [user.id], texts.both(lambda lang: texts.t("app_name", lang)), texts.both(lambda lang: texts.t("test", lang)), "/"
        )
    return {"devices": n}


@router.get("/events")
async def live_events(
    request: Request, t: Annotated[str | None, Query(include_in_schema=False)] = None
) -> StreamingResponse:
    """Server-sent events: readings, alerts and task changes, for live screens.

    Authentication uses a short-lived session that is closed before the stream
    starts, so every open console page or TV board does not pin a pooled
    database connection for as long as it stays open.
    """
    async with SessionLocal() as session:
        await authenticate(request, session, t)
    queue = events.subscribe()

    async def stream():
        try:
            yield "event: hello\ndata: {}\n\n"
            while True:
                if await request.is_disconnected():
                    break
                try:
                    yield await asyncio.wait_for(queue.get(), timeout=25)
                except TimeoutError:
                    yield ": ping\n\n"
        finally:
            events.unsubscribe(queue)

    return StreamingResponse(stream(), media_type="text/event-stream", headers={"Cache-Control": "no-cache", "X-Accel-Buffering": "no"})
