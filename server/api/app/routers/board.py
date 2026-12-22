"""TV board payload (plan M3.3 / W2b). Read-only: any signed-in user, including a
read-only TV device token, can read it; nothing else is exposed, except the one
narrow "I am going" write below (F1/B4)."""

import uuid

from fastapi import APIRouter, HTTPException, Query, status
from fastapi.responses import FileResponse

from ..auth import CurrentUser
from ..db import SessionLocal
from ..models import Alert, Photo
from ..services import board as board_service
from ..services import alarms, events
from ..services.photos import photo_file

router = APIRouter(prefix="/api", tags=["board"])


@router.get("/board")
async def get_board(_: CurrentUser, lang: str = Query("en")) -> dict:
    async with SessionLocal() as session:
        return await board_service.build_board(session, lang)


@router.get("/board/photos/{photo_id}")
async def get_board_photo(photo_id: uuid.UUID, _: CurrentUser, thumb: bool = False) -> FileResponse:
    """F2/A6: a picture loads on the TV only through this board address, and only
    when it is one of the pictures in the board payload (cards or harvest)."""
    async with SessionLocal() as session:
        payload = await board_service.build_board(session, "en")
        on_board = {c.get("photo_id") for c in payload["cards"]} | {h.get("photo_id") for h in payload["harvest"]}
        if str(photo_id) not in on_board:
            raise HTTPException(status.HTTP_404_NOT_FOUND, "photo is not on the board")
        photo = await session.get(Photo, photo_id)
    if not photo:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "no such photo")
    path = photo_file(photo.thumb_path if thumb else photo.path)
    if not path.is_file():
        raise HTTPException(status.HTTP_404_NOT_FOUND, "photo file missing")
    return FileResponse(path, media_type="image/jpeg", headers={"Cache-Control": "private, max-age=31536000"})


@router.post("/board/alerts/{alert_id}/going")
async def board_alert_going(alert_id: int, user: CurrentUser) -> dict:
    """TV "I am going": saved with the time, visible to everyone. First press wins;
    pressing again keeps the first time. Works for a TV code and a signed-in user."""
    async with SessionLocal() as session:
        alert = await session.get(Alert, alert_id, with_for_update=True)
        if alert is None or alert.resolved_at is not None:
            raise HTTPException(status.HTTP_404_NOT_FOUND, "no such open alert")
        if alarms.answer(alert, user.id):
            await session.commit()
            await session.refresh(alert)
        acknowledged_at = alert.acknowledged_at
    events.broadcast("alert", {"id": alert_id, "acknowledged": True})
    return {"id": alert_id, "acknowledged_at": acknowledged_at.isoformat() if acknowledged_at else None}
