"""One search box for the whole Hub: items, work and people."""

from typing import Annotated

from fastapi import APIRouter, Query
from sqlalchemy import or_, select

from ..auth import CurrentUser
from ..db import SessionLocal
from ..extensions import hooks
from ..models import Asset, Log, User

router = APIRouter(prefix="/api", tags=["search"])


def _like(text: str) -> str:
    """Match the typed text anywhere; % and _ are ordinary characters."""
    escaped = text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
    return f"%{escaped}%"


@router.get("/search")
async def search(
    user: CurrentUser,
    q: Annotated[str, Query(max_length=100)] = "",
    limit: Annotated[int, Query(ge=1, le=20)] = 6,
) -> dict[str, list[dict]]:
    """Results follow the same rules as the lists: deleted and archived records
    stay out, extensions limit which tasks a person sees, and only managers
    can look up people."""
    text = q.strip()
    out: dict[str, list[dict]] = {"items": [], "tasks": [], "history": [], "people": []}
    if not text:
        return out
    like = _like(text)
    items = (
        select(Asset)
        .where(
            Asset.deleted_at.is_(None),
            Asset.status == "active",
            or_(
                Asset.name.ilike(like, escape="\\"),
                Asset.name_th.ilike(like, escape="\\"),
                Asset.code.ilike(like, escape="\\"),
            ),
        )
        .order_by(Asset.name)
        .limit(limit)
    )
    work = Log.title.ilike(like, escape="\\")
    tasks = select(Log).where(
        Log.deleted_at.is_(None), Log.status == "pending", Log.due_date.is_not(None), work
    )
    for task_hook in hooks.task_hooks:
        fn = getattr(task_hook, "filter_list", None)
        if fn:
            tasks = fn(tasks, user, False)
    tasks = tasks.order_by(Log.due_date.asc()).limit(limit)
    history = (
        select(Log)
        .where(Log.deleted_at.is_(None), Log.status == "done", Log.superseded.is_(False), work)
        .order_by(Log.timestamp.desc())
        .limit(limit)
    )
    async with SessionLocal() as session:
        for a in (await session.execute(items)).scalars():
            out["items"].append(
                {"id": str(a.id), "type": a.type, "name": a.name, "name_th": a.name_th, "code": a.code}
            )
        for t in (await session.execute(tasks)).scalars():
            out["tasks"].append({"id": str(t.id), "type": t.type, "title": t.title, "day": t.due_date.isoformat()})
        for e in (await session.execute(history)).scalars():
            out["history"].append(
                {"id": str(e.id), "type": e.type, "title": e.title, "day": e.timestamp.isoformat()}
            )
        if hooks.can_manage(user.role):
            people = (
                select(User)
                .where(
                    User.deleted_at.is_(None),
                    User.active.is_(True),
                    or_(User.display_name.ilike(like, escape="\\"), User.username.ilike(like, escape="\\")),
                )
                .order_by(User.display_name)
                .limit(limit)
            )
            for p in (await session.execute(people)).scalars():
                out["people"].append(
                    {"id": str(p.id), "name": p.display_name, "nickname": p.nickname, "role": p.role}
                )
    return out
