"""Areas, items (assets), photos and QR labels."""

import inspect
import io
import json
import uuid
from typing import Annotated

from datetime import datetime

from fastapi import APIRouter, File, Form, HTTPException, Query, Request, Response, UploadFile, status
from fastapi.responses import FileResponse, Response
from sqlalchemy import func, or_, select
from sqlalchemy.exc import IntegrityError

from ..auth import CurrentUser, Manager
from ..db import SessionLocal
from ..models import Area, Asset, CashEntry, Log, Photo, log_assets
from ..schemas import AreaIn, AreaOut, AssetIn, AssetOut, AssetUpdate, LogOut
from ..extensions import hooks
import segno
from ..services import events, example_farm, labels, pairing, privacy, settings_store, species as species_service
from ..services.photos import PhotoError, photo_file, save_photo
from .logs import log_out

router = APIRouter(prefix="/api", tags=["records"])


def _asset_out(asset: Asset, user) -> AssetOut:
    out = AssetOut.model_validate(asset)
    if privacy.is_restricted(user):
        out.details = privacy.redact_value(out.details or {})
    return out


# basic read-only care list in core, so the item care card works without extensions.
@router.get("/care/species")
async def care_species(_: CurrentUser) -> list[dict]:
    return species_service.species_rows()


@router.get("/setup/species")
async def setup_species() -> list[dict]:
    """Core species list for the first-run wizard, readable before setup."""
    return species_service.species_rows()


# ── Areas ──────────────────────────────────────────────────────────────────


@router.get("/areas", response_model=list[AreaOut])
async def list_areas(_: CurrentUser) -> list[Area]:
    async with SessionLocal() as session:
        return list((await session.execute(select(Area).order_by(Area.name))).scalars())


@router.post("/example-farm", status_code=201)
async def create_example_farm(actor: Manager) -> dict:
    """Labeled sample data for a first run; a second press adds nothing."""
    async with SessionLocal() as session:
        return await example_farm.create_example_farm(session, actor)


@router.delete("/example-farm")
async def remove_example_farm(actor: Manager) -> dict:
    """Remove only the labeled example rows; real records are untouched."""
    async with SessionLocal() as session:
        return await example_farm.remove_example_farm(session, actor)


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
async def upload_photo(
    user: CurrentUser,
    response: Response,
    file: Annotated[UploadFile, File()],
    photo_id: Annotated[uuid.UUID | None, Form(alias="id")] = None,
    taken_at: Annotated[datetime | None, Form()] = None,
    lat: Annotated[float | None, Form()] = None,
    lon: Annotated[float | None, Form()] = None,
    sha256: Annotated[str | None, Form()] = None,
) -> dict:
    """Upload a photo. Optional id/sha256 make retries idempotent (sync uploads)."""
    if sha256 is not None:
        sha256 = sha256.strip().lower()
        if len(sha256) != 64 or any(c not in "0123456789abcdef" for c in sha256):
            raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "invalid sha256")
    async with SessionLocal() as session:
        existing = None
        if photo_id is not None:
            existing = await session.get(Photo, photo_id)
        if existing is None and sha256:
            existing = (
                await session.execute(select(Photo).where(Photo.sha256 == sha256).limit(1))
            ).scalar_one_or_none()
        if existing is not None:
            response.status_code = 200
            return {"id": existing.id, "width": existing.width, "height": existing.height}
    raw = await file.read()
    try:
        info = save_photo(raw, photo_id)
    except PhotoError as exc:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, str(exc)) from exc
    async with SessionLocal() as session:
        existing = await session.get(Photo, info["id"])
        if existing is not None:
            response.status_code = 200
            return {"id": existing.id, "width": existing.width, "height": existing.height}
        session.add(
            Photo(
                uploaded_by=user.id,
                lat=lat,
                lon=lon,
                taken_at=taken_at,
                sha256=sha256,
                **info,
            )
        )
        await session.commit()
    return {"id": info["id"], "width": info["width"], "height": info["height"]}


@router.get("/photos/{photo_id}")
async def get_photo(photo_id: uuid.UUID, user: CurrentUser, thumb: bool = False) -> FileResponse:
    async with SessionLocal() as session:
        if privacy.is_restricted(user):
            # Money receipt photos never reach helpers (money is core).
            receipt = (await session.execute(
                select(CashEntry.id).where(CashEntry.photo_id == photo_id).limit(1)
            )).first()
            if receipt is not None:
                raise HTTPException(status.HTTP_404_NOT_FOUND, "no such photo")
        for guard in hooks.photo_denied:
            denied = guard(session, photo_id, user)
            if inspect.isawaitable(denied):
                denied = await denied
            if denied:
                raise HTTPException(status.HTTP_404_NOT_FOUND, "no such photo")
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
    user: CurrentUser,
    type: str | None = None,
    area_id: uuid.UUID | None = None,
    q: str | None = None,
    include_archived: bool = False,
    limit: int = Query(200, le=1000),
    offset: int = 0,
) -> list[AssetOut]:
    stmt = select(Asset)
    if type:  # one type, or several separated by commas
        stmt = stmt.where(Asset.type.in_([t.strip() for t in type.split(",") if t.strip()]))
    if area_id:
        stmt = stmt.where(Asset.area_id == area_id)
    if not include_archived:
        stmt = stmt.where(Asset.status == "active")
    if q:
        like = f"%{q.strip()}%"
        stmt = stmt.where(or_(Asset.name.ilike(like), Asset.name_th.ilike(like), Asset.code.ilike(like)))
    stmt = stmt.order_by(Asset.name, Asset.id).limit(limit).offset(offset)
    async with SessionLocal() as session:
        return [_asset_out(a, user) for a in (await session.execute(stmt)).scalars()]


@router.post("/assets", response_model=AssetOut, status_code=201)
async def create_asset(body: AssetIn, user: Manager) -> Asset:
    async with SessionLocal() as session:
        data = body.model_dump()
        if privacy.is_restricted(user):
            data["details"] = privacy.merge_for_restricted({}, data.get("details") or {})
        for _ in range(5):  # retry on the (very unlikely) code collision
            asset = Asset(code=labels.new_code(), created_by=user.id, **data)
            session.add(asset)
            try:
                await session.flush()
                for hook in hooks.asset_changed:
                    await hook(session, asset, None, user)
                for hook in hooks.record_changes:
                    await hook(session, user, "asset", str(asset.id), "create", None, {"name": asset.name, "type": asset.type})
                await session.commit()
                break
            except IntegrityError:
                await session.rollback()
        else:
            raise HTTPException(status.HTTP_500_INTERNAL_SERVER_ERROR, "could not allocate a label code")
        await session.refresh(asset)
    events.broadcast("asset", {"id": asset.id, "action": "created"})
    return _asset_out(asset, user)


@router.get("/assets/by-code/{code}", response_model=AssetOut)
async def asset_by_code(code: str, user: CurrentUser) -> AssetOut:
    async with SessionLocal() as session:
        asset = (
            await session.execute(select(Asset).where(Asset.code == code.strip().upper()))
        ).scalar_one_or_none()
    if not asset:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "no item with that code")
    return _asset_out(asset, user)


@router.get("/assets/{asset_id}", response_model=AssetOut)
async def get_asset(asset_id: uuid.UUID, user: CurrentUser) -> AssetOut:
    async with SessionLocal() as session:
        asset = await session.get(Asset, asset_id)
    if not asset:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "no such item")
    return _asset_out(asset, user)


@router.patch("/assets/{asset_id}", response_model=AssetOut)
async def update_asset(asset_id: uuid.UUID, body: AssetUpdate, user: CurrentUser) -> AssetOut:
    async with SessionLocal() as session:
        asset = await session.get(Asset, asset_id)
        if not asset:
            raise HTTPException(status.HTTP_404_NOT_FOUND, "no such item")
        before = {"name": asset.name, "name_th": asset.name_th, "notes": asset.notes, "status": asset.status, "details": dict(asset.details or {})}
        before_details = json.loads(json.dumps(asset.details or {}))
        updates = body.model_dump(exclude_unset=True)
        if privacy.is_restricted(user):
            # (owner, 21 Dec 2026): helpers on the web may only update
            # condition and notes, matching the phone sync allow-list. Creating
            # items and changing identity, place, details, photo or archive
            # state belongs to owners/managers.
            if not set(updates) <= {"condition", "notes"}:
                raise HTTPException(
                    status.HTTP_403_FORBIDDEN,
                    "helpers may only update condition and notes",
                )
        for k, v in updates.items():
            setattr(asset, k, v)
        if body.status == "archived" and asset.archived_at is None:
            asset.archived_at = func.now()
        elif body.status == "active":
            asset.archived_at = None
        await session.flush()
        for hook in hooks.asset_changed:
            await hook(session, asset, before_details, user)
        for hook in hooks.record_changes:
            await hook(session, user, "asset", str(asset.id), "update", before, {"name": asset.name, "name_th": asset.name_th, "notes": asset.notes, "status": asset.status, "details": dict(asset.details or {})})
        await session.commit()
        await session.refresh(asset)
    events.broadcast("asset", {"id": asset.id, "action": "updated"})
    return _asset_out(asset, user)


@router.get("/assets/{asset_id}/qr.svg")
async def asset_qr(asset_id: uuid.UUID, request: Request, _: CurrentUser) -> Response:
    """On-screen QR for one item, the same payload as its printed label."""
    async with SessionLocal() as session:
        asset = await session.get(Asset, asset_id)
        if not asset:
            raise HTTPException(status.HTTP_404_NOT_FOUND, "no such item")
    url = labels.label_url(pairing.hub_url(request), asset.code)
    buf = io.BytesIO()
    segno.make(url, error="m").save(buf, kind="svg", scale=4, border=1)
    return Response(content=buf.getvalue(), media_type="image/svg+xml")


@router.get("/assets/{asset_id}/logs", response_model=list[LogOut])
async def asset_logs(asset_id: uuid.UUID, user: CurrentUser, limit: int = Query(100, le=500)) -> list[LogOut]:
    stmt = (
        select(Log)
        .join(log_assets, log_assets.c.log_id == Log.id)
        .where(log_assets.c.asset_id == asset_id, Log.deleted_at.is_(None))
        .order_by(Log.timestamp.desc())
        .limit(limit)
    )
    async with SessionLocal() as session:
        return [log_out(entry, user) for entry in (await session.execute(stmt)).scalars()]


@router.get("/labels.pdf")
async def labels_sheet(
    request: Request, _: CurrentUser, ids: Annotated[list[uuid.UUID], Query()]
) -> Response:
    """sheet of QR labels for the given items, in the order given."""
    if not ids or len(ids) > 240:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "choose 1 to 240 items")
    async with SessionLocal() as session:
        rows = {a.id: a for a in (await session.execute(select(Asset).where(Asset.id.in_(ids)))).scalars()}
        farm = await settings_store.get(session, "farm_name")
    items = [{"code": rows[i].code, "name": rows[i].name} for i in ids if i in rows]
    if not items:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "no matching items")
    base = pairing.hub_url(request)
    pdf = labels.labels_pdf(items, base, farm)
    return Response(pdf, media_type="application/pdf", headers={"Content-Disposition": 'inline; filename="labels.pdf"'})
