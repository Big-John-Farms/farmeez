import re
import uuid
from datetime import UTC, datetime, timedelta
from typing import Annotated

import jwt
from argon2 import PasswordHasher
from argon2.exceptions import InvalidHashError, VerifyMismatchError
from fastapi import Depends, HTTPException, Query, Request, status
from sqlalchemy.ext.asyncio import AsyncSession

from .config import get_settings
from .db import get_session
from .extensions import hooks
from .models import SyncDevice, User

_hasher = PasswordHasher()


def hash_secret(secret: str) -> str:
    return _hasher.hash(secret)


def pin_allowed(role: str) -> bool:
    """Only helpers (role worker) sign in with a PIN; owners and managers need a password."""
    return role == "worker"


def verify_secret(hashed: str | None, secret: str) -> bool:
    if not hashed:
        return False
    try:
        return _hasher.verify(hashed, secret)
    except (VerifyMismatchError, InvalidHashError):
        return False


def create_token(user: User) -> str:
    s = get_settings()
    now = datetime.now(UTC)
    payload = {"sub": str(user.id), "role": user.role, "tv": int(getattr(user, "token_version", 0) or 0), "iat": now, "exp": now + timedelta(days=s.token_days)}
    return jwt.encode(payload, s.secret_key, algorithm="HS256")


def create_device_token(user: User, device_id: uuid.UUID, *, read_only: bool = False, board_only: bool = False) -> str:
    s = get_settings()
    now = datetime.now(UTC)
    payload = {
        "sub": str(user.id),
        "did": str(device_id),
        "typ": "device",
        "tv": int(getattr(user, "token_version", 0) or 0),
        "iat": now,
        "exp": now + timedelta(days=s.device_token_days),
    }
    if board_only:
        payload["scope"] = "board"
    elif read_only:
        payload["scope"] = "read_only"
    return jwt.encode(payload, s.secret_key, algorithm="HS256")


def _decode(token: str) -> dict:
    try:
        # A Hub clock set back by a day made every token issued before it look
        # "not yet valid". Expiry still applies; issued-at is not a security check.
        payload = jwt.decode(
            token,
            get_settings().secret_key,
            algorithms=["HS256"],
            options={"verify_iat": False},
        )
    except jwt.PyJWTError as exc:
        raise HTTPException(status.HTTP_401_UNAUTHORIZED, "invalid token") from exc
    typ = payload.get("typ")
    did = payload.get("did")
    if typ == "device":
        if not did:
            raise HTTPException(status.HTTP_401_UNAUTHORIZED, "invalid token")
    elif typ in (None, "session"):
        if did:
            raise HTTPException(status.HTTP_401_UNAUTHORIZED, "invalid token")
    else:
        raise HTTPException(status.HTTP_401_UNAUTHORIZED, "invalid token")
    if not payload.get("sub"):
        raise HTTPException(status.HTTP_401_UNAUTHORIZED, "invalid token")
    return payload


async def authenticate(request: Request, session: AsyncSession, t: str | None = None) -> User:
    """Resolve the signed-in user for a request using the given short-lived session.

    Callers that stream for a long time (for example SSE /api/events) use this
    directly with their own session and close it before the response starts,
    so an open page never pins a database connection.
    """
    header = request.headers.get("authorization", "")
    token = header[7:] if header.lower().startswith("bearer ") else t
    if not token:
        raise HTTPException(status.HTTP_401_UNAUTHORIZED, "not signed in")
    payload = _decode(token)
    scope = payload.get("scope")
    if scope == "read_only" and request.method not in ("GET", "HEAD", "OPTIONS"):
        raise HTTPException(status.HTTP_403_FORBIDDEN, "read_only_token")
    if scope == "board":
        path = request.url.path.rstrip("/") or "/"
        # the one narrow write a TV code may make is "I am going" (saved with time).
        going = request.method == "POST" and re.fullmatch(r"/api/board/alerts/\d+/going", path) is not None
        # a TV code may load pictures that are on the board, through the board address only.
        board_photo = request.method == "GET" and re.fullmatch(r"/api/board/photos/[^/]+", path) is not None
        if not (going or board_photo) and (request.method not in ("GET", "HEAD", "OPTIONS") or path not in ("/api/board", "/api/events")):
            raise HTTPException(status.HTTP_403_FORBIDDEN, "board_token_scope")
    try:
        user_id = uuid.UUID(str(payload["sub"]))
    except ValueError as exc:
        raise HTTPException(status.HTTP_401_UNAUTHORIZED, "invalid token") from exc

    device = None
    if payload.get("typ") == "device":
        try:
            device_id = uuid.UUID(str(payload["did"]))
        except ValueError as exc:
            raise HTTPException(status.HTTP_401_UNAUTHORIZED, "invalid token") from exc
        device = await session.get(SyncDevice, device_id)
        if not device or str(device.user_id) != str(user_id):
            raise HTTPException(status.HTTP_401_UNAUTHORIZED, "invalid token")
        if device.revoked_at is not None:
            raise HTTPException(status.HTTP_401_UNAUTHORIZED, "device_revoked")
        request.state.auth_type = "device"
        request.state.device = device
    else:
        request.state.auth_type = "session"
        request.state.device = None

    user = await session.get(User, user_id)
    if not user or not user.active or user.role not in hooks.allowed_roles():
        raise HTTPException(status.HTTP_401_UNAUTHORIZED, "user disabled")
    if int(payload.get("tv", 0)) != int(getattr(user, "token_version", 0) or 0):
        raise HTTPException(status.HTTP_401_UNAUTHORIZED, "token revoked")
    if device is not None:
        now = datetime.now(UTC)
        if device.last_seen_at is None or now - device.last_seen_at >= timedelta(minutes=1):
            device.last_seen_at = now
            await session.commit()
    return user


async def current_user(
    request: Request,
    session: Annotated[AsyncSession, Depends(get_session)],
    t: Annotated[str | None, Query(include_in_schema=False)] = None,
) -> User:
    """Bearer token from the Authorization header, or ?t= for EventSource/img."""
    user = await authenticate(request, session, t)
    # Give the connection back before the page's own query asks for one. Holding it
    # made requests wait on each other, and busy pages failed with error 500.
    await session.commit()
    return user


CurrentUser = Annotated[User, Depends(current_user)]


async def current_session_user(request: Request, user: CurrentUser) -> User:
    if getattr(request.state, "auth_type", None) != "session":
        raise HTTPException(status.HTTP_401_UNAUTHORIZED, "session token required")
    return user


SessionUser = Annotated[User, Depends(current_session_user)]


async def current_device(request: Request, user: CurrentUser) -> SyncDevice:
    device = getattr(request.state, "device", None)
    if getattr(request.state, "auth_type", None) != "device" or device is None:
        raise HTTPException(status.HTTP_401_UNAUTHORIZED, "device token required")
    return device


CurrentDevice = Annotated[SyncDevice, Depends(current_device)]


def can_manage_user(actor: User, target_role: str | None, target_id: uuid.UUID | None = None) -> bool:
    """Whether an actor may manage an account with this role (and id, for existing users).

    The owner manages every account. Any other managing role manages only helpers
    (roles that cannot manage) and their own account; acting on an owner or another
    manager, creating one, or promoting someone to manager needs the owner.
    """
    actor_role = getattr(actor, "role", None)
    if actor_role == "owner":
        return True
    if not hooks.can_manage(actor_role):
        return False
    if target_role is None:
        return False
    if target_role == "owner" or hooks.can_manage(target_role):
        # Creating a privileged account, or acting on another manager, needs the owner.
        if target_id is None or target_role != actor_role:
            return False
        return str(target_id) == str(getattr(actor, "id", None))
    return True


def require_role(*roles: str):
    async def checker(user: CurrentUser) -> User:
        if user.role not in roles:
            raise HTTPException(status.HTTP_403_FORBIDDEN, "not allowed")
        return user

    return checker


async def current_manager(user: CurrentUser) -> User:
    if not hooks.can_manage(user.role):
        raise HTTPException(status.HTTP_403_FORBIDDEN, "not allowed")
    return user


Manager = Annotated[User, Depends(current_manager)]
Owner = Annotated[User, Depends(require_role("owner"))]


async def current_session_manager(request: Request, user: Manager) -> User:
    if getattr(request.state, "auth_type", None) != "session":
        raise HTTPException(status.HTTP_401_UNAUTHORIZED, "session token required")
    return user


SessionManager = Annotated[User, Depends(current_session_manager)]
