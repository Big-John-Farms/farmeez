"""Settings, backups, push subscriptions, live events and health."""

import asyncio
from datetime import UTC, datetime
from fastapi import APIRouter, HTTPException, Request, status
from fastapi.responses import StreamingResponse
from sqlalchemy import text
from sqlalchemy.dialects.postgresql import insert

from ..auth import CurrentUser, Manager, Owner
from ..config import get_settings
from ..db import SessionLocal
from ..models import PushSubscription
from ..schemas import PushSubIn, SettingsUpdate
from ..services import backups, events, push, settings_store, texts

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
        backup_age_h = round((datetime.now(UTC) - datetime.fromisoformat(last_good["at"])).total_seconds() / 3600, 1)
    return {"status": "ok" if db_ok else "degraded", "version": s.version, "db": db_ok, "backup_age_hours": backup_age_h}


@router.get("/settings")
async def get_settings_(user: CurrentUser) -> dict:
    async with SessionLocal() as session:
        values = await settings_store.get_all(session)
    public = {k: v for k, v in values.items() if not k.startswith("_")}
    if user.role in ("owner", "manager"):
        public["last_backup"] = values.get("_last_backup")
        public["last_good_backup"] = values.get("_last_good_backup")
    return public


@router.put("/settings")
async def put_settings(body: SettingsUpdate, _: Owner) -> dict:
    changes = body.model_dump(exclude_none=True)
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
    return {
        "mount": get_settings().backup_dir,
        "folder": cfg["backup_subdir"],
        "files": backups.list_backups(cfg["backup_subdir"]),
        "last": cfg.get("_last_backup"),
    }


@router.post("/backups/run")
async def run_backup_now(_: Owner) -> dict:
    async with SessionLocal() as session:
        return await backups.run_backup(session)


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
        n = await push.notify_users(session, [user.id], "Farmeez", texts.both(lambda lang: texts.t("test", lang)), "/")
    return {"devices": n}


@router.get("/events")
async def live_events(request: Request, _: CurrentUser) -> StreamingResponse:
    """Server-sent events: readings, alerts and task changes, for live screens."""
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
