"""Areas, items (assets), photos and QR labels."""

import uuid
from typing import Annotated

from fastapi import APIRouter, File, HTTPException, Query, Request, UploadFile, status
from fastapi.responses import FileResponse, Response
from sqlalchemy import func, or_, select
from sqlalchemy.exc import IntegrityError

from ..auth import CurrentUser, Manager
from ..db import SessionLocal
from ..models import Area, Asset, Log, Photo, log_assets
from ..schemas import AreaIn, AreaOut, AssetIn, AssetOut, AssetUpdate, LogOut
from ..services import events, labels, settings_store
from ..services.photos import PhotoError, photo_file, save_photo
from .logs import log_out

router = APIRouter(prefix="/api", tags=["records"])


# ── Areas ──────────────────────────────────────────────────────────────────


@router.get("/areas", response_model=list[AreaOut])
async def list_areas(_: CurrentUser) -> list[Area]:
    async with SessionLocal() as session:
        return list((await session.execute(select(Area).order_by(Area.name))).scalars())


@router.post("/areas", response_model=AreaOut, status_code=201)
async def create_area(body: AreaIn, _: Manager) -> Area:
    async with SessionLocal() as session:
        area = Area(**body.model_dump())
        session.add(area)
        await session.commit()
        return area


@router.put("/areas/{area_id}", response_model=AreaOut)
async def update_area(area_id: uuid.UUID, body: AreaIn, _: Manager) -> Area:
    async with SessionLocal() as session:
        area = await session.get(Area, area_id)
        if not area:
            raise HTTPException(status.HTTP_404_NOT_FOUND, "no such area")
        for k, v in body.model_dump().items():
            setattr(area, k, v)
        await session.commit()
        return area


# ── Photos ─────────────────────────────────────────────────────────────────


@router.post("/photos", status_code=201)
async def upload_photo(user: CurrentUser, file: Annotated[UploadFile, File()]) -> dict:
    raw = await file.read()
    try:
        info = save_photo(raw)
    except PhotoError as exc:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, str(exc)) from exc
    async with SessionLocal() as session:
        session.add(Photo(uploaded_by=user.id, **info))
        await session.commit()
    return {"id": info["id"], "width": info["width"], "height": info["height"]}


@router.get("/photos/{photo_id}")
async def get_photo(photo_id: uuid.UUID, _: CurrentUser, thumb: bool = False) -> FileResponse:
    async with SessionLocal() as session:
        photo = await session.get(Photo, photo_id)
    if not photo:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "no such photo")
    path = photo_file(photo.thumb_path if thumb else photo.path)
    if not path.is_file():
        raise HTTPException(status.HTTP_404_NOT_FOUND, "photo file missing")
    return FileResponse(path, media_type="image/jpeg", headers={"Cache-Control": "private, max-age=31536000"})


# ── Items (assets) ─────────────────────────────────────────────────────────


@router.get("/assets", response_model=list[AssetOut])
async def list_assets(
    _: CurrentUser,
    type: str | None = None,
    area_id: uuid.UUID | None = None,
    q: str | None = None,
    include_archived: bool = False,
    limit: int = Query(200, le=1000),
    offset: int = 0,
) -> list[Asset]:
    stmt = select(Asset)
    if type:
        stmt = stmt.where(Asset.type == type)
    if area_id:
        stmt = stmt.where(Asset.area_id == area_id)
    if not include_archived:
        stmt = stmt.where(Asset.status == "active")
    if q:
        like = f"%{q.strip()}%"
        stmt = stmt.where(or_(Asset.name.ilike(like), Asset.name_th.ilike(like), Asset.code.ilike(like)))
    stmt = stmt.order_by(Asset.name).limit(limit).offset(offset)
    async with SessionLocal() as session:
        return list((await session.execute(stmt)).scalars())


@router.post("/assets", response_model=AssetOut, status_code=201)
async def create_asset(body: AssetIn, user: CurrentUser) -> Asset:
    async with SessionLocal() as session:
        for _ in range(5):  # retry on the (very unlikely) code collision
            asset = Asset(code=labels.new_code(), created_by=user.id, **body.model_dump())
            session.add(asset)
            try:
                await session.commit()
                break
            except IntegrityError:
                await session.rollback()
        else:
            raise HTTPException(status.HTTP_500_INTERNAL_SERVER_ERROR, "could not allocate a label code")
        await session.refresh(asset)
    events.broadcast("asset", {"id": asset.id, "action": "created"})
    return asset


@router.get("/assets/by-code/{code}", response_model=AssetOut)
async def asset_by_code(code: str, _: CurrentUser) -> Asset:
    async with SessionLocal() as session:
        asset = (
            await session.execute(select(Asset).where(Asset.code == code.strip().upper()))
        ).scalar_one_or_none()
    if not asset:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "no item with that code")
    return asset


@router.get("/assets/{asset_id}", response_model=AssetOut)
async def get_asset(asset_id: uuid.UUID, _: CurrentUser) -> Asset:
    async with SessionLocal() as session:
        asset = await session.get(Asset, asset_id)
    if not asset:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "no such item")
    return asset


@router.patch("/assets/{asset_id}", response_model=AssetOut)
async def update_asset(asset_id: uuid.UUID, body: AssetUpdate, _: CurrentUser) -> Asset:
    async with SessionLocal() as session:
        asset = await session.get(Asset, asset_id)
        if not asset:
            raise HTTPException(status.HTTP_404_NOT_FOUND, "no such item")
        for k, v in body.model_dump(exclude_unset=True).items():
            setattr(asset, k, v)
        if body.status == "archived" and asset.archived_at is None:
            asset.archived_at = func.now()
        elif body.status == "active":
            asset.archived_at = None
        await session.commit()
        await session.refresh(asset)
    events.broadcast("asset", {"id": asset.id, "action": "updated"})
    return asset


@router.get("/assets/{asset_id}/logs", response_model=list[LogOut])
async def asset_logs(asset_id: uuid.UUID, _: CurrentUser, limit: int = Query(100, le=500)) -> list[LogOut]:
    stmt = (
        select(Log)
        .join(log_assets, log_assets.c.log_id == Log.id)
        .where(log_assets.c.asset_id == asset_id)
        .order_by(Log.timestamp.desc())
        .limit(limit)
    )
    async with SessionLocal() as session:
        return [log_out(entry) for entry in (await session.execute(stmt)).scalars()]


@router.get("/labels.pdf")
async def labels_sheet(
    request: Request, _: CurrentUser, ids: Annotated[list[uuid.UUID], Query()]
) -> Response:
    """A4 sheet of QR labels for the given items, in the order given."""
    if not ids or len(ids) > 240:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "choose 1 to 240 items")
    async with SessionLocal() as session:
        rows = {a.id: a for a in (await session.execute(select(Asset).where(Asset.id.in_(ids)))).scalars()}
        farm = await settings_store.get(session, "farm_name")
    items = [{"code": rows[i].code, "name": rows[i].name} for i in ids if i in rows]
    if not items:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "no matching items")
    base = f"{request.url.scheme}://{request.headers.get('host', request.url.netloc)}"
    pdf = labels.labels_pdf(items, base, farm)
    return Response(pdf, media_type="application/pdf", headers={"Content-Disposition": 'inline; filename="labels.pdf"'})
