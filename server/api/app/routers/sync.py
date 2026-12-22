"""Sync API for paired phones: push ops, pull changes and conflict review."""

from typing import Annotated

from fastapi import APIRouter, HTTPException, Query, status
from sqlalchemy import text
from sqlalchemy.exc import IntegrityError

from ..auth import CurrentDevice, CurrentUser, SessionManager
from ..db import SessionLocal
from ..models import SyncDevice
from ..schemas import ConflictResolveIn, SyncPushIn
from ..services import privacy, sync as sync_service
from ..services.sync import SyncReject

router = APIRouter(prefix="/api/sync", tags=["sync"])


async def _device_in_session(session, device: SyncDevice) -> SyncDevice:
    stored = await session.get(SyncDevice, device.id)
    if stored is None or stored.revoked_at is not None:
        raise HTTPException(status.HTTP_401_UNAUTHORIZED, "device_revoked")
    return stored


@router.post("/push")
async def sync_push(body: SyncPushIn, user: CurrentUser, device: CurrentDevice) -> dict:
    if len(body.ops) > sync_service.MAX_PUSH_OPS:
        raise HTTPException(status.HTTP_413_CONTENT_TOO_LARGE, "too many ops in one push (max 100)")
    if body.device_id != device.id:
        raise HTTPException(status.HTTP_403_FORBIDDEN, "device_id does not match token")
    ops = [op.model_dump(mode="json") for op in body.ops]
    async with SessionLocal() as session:
        stored = await _device_in_session(session, device)
        results = await sync_service.push(session, user, stored, ops)
        await session.commit()
    if privacy.is_restricted(user):
        results = [privacy.redact_value(r) for r in results]
    return {"results": results}


@router.get("/pull")
async def sync_pull(
    user: CurrentUser,
    device: CurrentDevice,
    since: Annotated[int, Query(ge=0)] = 0,
    limit: Annotated[int, Query(ge=1, le=1000)] = 500,
) -> dict:
    async with SessionLocal() as session:
        # One REPEATABLE READ snapshot for all entity reads in this pull.
        await session.execute(text("SET TRANSACTION ISOLATION LEVEL REPEATABLE READ"))
        stored = await _device_in_session(session, device)
        result = await sync_service.pull(session, user, stored, since, limit)
    return result


@router.get("/conflicts")
async def list_conflicts(
    _: SessionManager, open: bool | None = None
) -> list[dict]:
    async with SessionLocal() as session:
        return await sync_service.list_conflicts(session, open)


@router.post("/conflicts/{conflict_id}/resolve")
async def resolve_conflict(
    conflict_id: str, body: ConflictResolveIn, user: SessionManager
) -> dict:
    import uuid

    try:
        cid = uuid.UUID(conflict_id)
    except ValueError as exc:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "no such conflict") from exc
    async with SessionLocal() as session:
        try:
            result = await sync_service.resolve_conflict(session, user, cid, body.resolution)
            await session.commit()
        except SyncReject as exc:
            await session.rollback()
            if exc.code == "not_found":
                raise HTTPException(status.HTTP_404_NOT_FOUND, exc.detail or "no such conflict") from exc
            if exc.code == "already_resolved":
                raise HTTPException(status.HTTP_409_CONFLICT, exc.detail or "already resolved") from exc
            if exc.code == "unknown_ref":
                raise HTTPException(status.HTTP_404_NOT_FOUND, exc.detail or "record not found") from exc
            raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, exc.detail or exc.code) from exc
    return result
