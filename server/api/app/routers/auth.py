import time
import uuid

from fastapi import APIRouter, HTTPException, status
from sqlalchemy import func, select

from ..auth import CurrentUser, Manager, create_token, hash_secret, verify_secret
from ..db import SessionLocal
from ..models import User
from ..schemas import LoginIn, LoginUserOut, SetupIn, TokenOut, UserCreate, UserOut, UserUpdate
from ..services import settings_store

router = APIRouter(prefix="/api", tags=["auth"])

# Sign-in throttle, per username, in memory (one API process). After FREE_TRIES
# wrong answers in a row each further try waits 1, 2, 4 ... up to 60 minutes, so a
# 6-digit PIN cannot be guessed in any useful time. A correct sign-in resets it.
FREE_TRIES = 5
MAX_LOCK_S = 3600
_failures: dict[str, tuple[int, float]] = {}  # username -> (wrong tries, locked until)


def _check_lock(username: str) -> None:
    _, until = _failures.get(username, (0, 0.0))
    wait = until - time.monotonic()
    if wait > 0:
        raise HTTPException(
            status.HTTP_429_TOO_MANY_REQUESTS,
            f"too many wrong tries; try again in {int(wait // 60) + 1} min",
            headers={"Retry-After": str(int(wait) + 1)},
        )


def _record_failure(username: str) -> None:
    count = _failures.get(username, (0, 0.0))[0] + 1
    lock = 0.0 if count < FREE_TRIES else min(60 * 2 ** (count - FREE_TRIES), MAX_LOCK_S)
    _failures[username] = (count, time.monotonic() + lock)


def _pin_allowed(role: str) -> bool:
    """Only workers sign in with a PIN; owners and managers need a password."""
    return role == "worker"


def user_out(u: User) -> UserOut:
    out = UserOut.model_validate(u)
    out.has_pin = bool(u.pin_hash)
    out.has_password = bool(u.password_hash)
    return out


@router.get("/setup")
async def setup_status() -> dict:
    async with SessionLocal() as session:
        count = (await session.execute(select(func.count(User.id)))).scalar_one()
        farm_name = await settings_store.get(session, "farm_name")
    return {"needs_setup": count == 0, "farm_name": farm_name}


@router.post("/setup", response_model=TokenOut)
async def setup(body: SetupIn) -> TokenOut:
    """First run only: create the owner account and name the farm."""
    async with SessionLocal() as session:
        async with session.begin():
            # Lock so two first-run requests cannot both create an owner.
            await session.execute(select(func.pg_advisory_xact_lock(4242)))
            count = (await session.execute(select(func.count(User.id)))).scalar_one()
            if count:
                raise HTTPException(status.HTTP_409_CONFLICT, "already set up")
            owner = User(
                username=body.username.lower(),
                display_name=body.display_name,
                role="owner",
                password_hash=hash_secret(body.password),
                lang=body.lang,
            )
            session.add(owner)
            await settings_store.put(session, "farm_name", body.farm_name)
            await settings_store.put(session, "default_lang", body.lang)
        return TokenOut(token=create_token(owner), user=user_out(owner))


@router.get("/auth/users", response_model=list[LoginUserOut])
async def login_users() -> list[LoginUserOut]:
    """Names for the login screen. Workers tap their name and enter a PIN."""
    async with SessionLocal() as session:
        users = (
            await session.execute(select(User).where(User.active.is_(True)).order_by(User.display_name))
        ).scalars()
        return [
            LoginUserOut(
                username=u.username,
                display_name=u.display_name,
                uses_pin=bool(u.pin_hash) and _pin_allowed(u.role),
            )
            for u in users
        ]


@router.post("/auth/login", response_model=TokenOut)
async def login(body: LoginIn) -> TokenOut:
    username = body.username.lower()
    _check_lock(username)
    async with SessionLocal() as session:
        user = (await session.execute(select(User).where(User.username == username))).scalar_one_or_none()
    ok = bool(user and user.active) and (
        (body.password is not None and verify_secret(user.password_hash, body.password))
        or (body.pin is not None and _pin_allowed(user.role) and verify_secret(user.pin_hash, body.pin))
    )
    if not ok:
        _record_failure(username)
        raise HTTPException(status.HTTP_401_UNAUTHORIZED, "wrong name, password or PIN")
    _failures.pop(username, None)
    return TokenOut(token=create_token(user), user=user_out(user))


@router.get("/auth/me", response_model=UserOut)
async def me(user: CurrentUser) -> UserOut:
    return user_out(user)


@router.patch("/auth/me", response_model=UserOut)
async def update_me(body: UserUpdate, user: CurrentUser) -> UserOut:
    """Users may change their own language, name, password and PIN only."""
    async with SessionLocal() as session:
        u = await session.get(User, user.id)
        if body.lang:
            u.lang = body.lang
        if body.display_name:
            u.display_name = body.display_name
        if body.password:
            u.password_hash = hash_secret(body.password)
        if body.pin:
            if not _pin_allowed(u.role):
                raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "owners and managers use a password, not a PIN")
            u.pin_hash = hash_secret(body.pin)
        await session.commit()
        return user_out(u)


# ── User management (owner and managers) ───────────────────────────────────


@router.get("/users", response_model=list[UserOut])
async def list_users(_: CurrentUser) -> list[UserOut]:
    async with SessionLocal() as session:
        users = (await session.execute(select(User).order_by(User.display_name))).scalars()
        return [user_out(u) for u in users]


@router.post("/users", response_model=UserOut, status_code=201)
async def create_user(body: UserCreate, actor: Manager) -> UserOut:
    if body.role == "owner" and actor.role != "owner":
        raise HTTPException(status.HTTP_403_FORBIDDEN, "only the owner can add owners")
    if _pin_allowed(body.role):
        if not body.password and not body.pin:
            raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "set a password or a PIN")
    elif body.pin or not body.password:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "owners and managers need a password, not a PIN")
    async with SessionLocal() as session:
        exists = (await session.execute(select(User.id).where(User.username == body.username.lower()))).first()
        if exists:
            raise HTTPException(status.HTTP_409_CONFLICT, "username taken")
        u = User(
            username=body.username.lower(),
            display_name=body.display_name,
            role=body.role,
            lang=body.lang,
            password_hash=hash_secret(body.password) if body.password else None,
            pin_hash=hash_secret(body.pin) if body.pin else None,
        )
        session.add(u)
        await session.commit()
        return user_out(u)


@router.patch("/users/{user_id}", response_model=UserOut)
async def update_user(user_id: uuid.UUID, body: UserUpdate, actor: Manager) -> UserOut:
    async with SessionLocal() as session:
        u = await session.get(User, user_id)
        if not u:
            raise HTTPException(status.HTTP_404_NOT_FOUND, "no such user")
        if (u.role == "owner" or body.role == "owner") and actor.role != "owner":
            raise HTTPException(status.HTTP_403_FORBIDDEN, "only the owner can change owners")
        if u.id == actor.id and (body.active is False or (body.role and body.role != actor.role)):
            raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "you cannot demote or disable yourself")
        new_role = body.role or u.role
        if not _pin_allowed(new_role):
            if body.pin:
                raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "owners and managers use a password, not a PIN")
            if new_role != u.role and not body.password and not u.password_hash:
                raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "set a password for this person first")
        for field in ("display_name", "role", "lang", "active"):
            value = getattr(body, field)
            if value is not None:
                setattr(u, field, value)
        if body.password:
            u.password_hash = hash_secret(body.password)
        if body.pin:
            u.pin_hash = hash_secret(body.pin)
        if not _pin_allowed(u.role):
            u.pin_hash = None  # a promoted worker's old PIN must not keep working
        await session.commit()
        return user_out(u)
