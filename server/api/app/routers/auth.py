import re
import uuid
from datetime import UTC, datetime

from fastapi import APIRouter, HTTPException, status
from sqlalchemy import func, select, update

from ..auth import CurrentUser, Manager, SessionUser, can_manage_user, create_token, hash_secret, pin_allowed, verify_secret
from ..config import get_settings
from ..db import SessionLocal
from ..extensions import hooks
from ..models import PairCode, User
from ..schemas import (
    LogoutAllIn,
    LoginIn,
    LoginUserOut,
    SetupIn,
    TokenOut,
    UserAdminUpdate,
    UserCreate,
    UserOut,
    UserUpdate,
)
from ..services import settings_store
from ..services.person_names import short_person_name

router = APIRouter(prefix="/api", tags=["auth"])

from ..services import login_throttle

# Compatibility re-exports for callers/tests; implementation is DB-backed.
FREE_TRIES = login_throttle.FREE_TRIES
MAX_LOCK_S = login_throttle.MAX_LOCK_S


PIN_RE = re.compile(r"^\d{6}$")


def _login_flags(u: User) -> dict:
    has_pin = bool(u.pin_hash)
    flags: dict = {"has_pin": has_pin, "uses_pin": has_pin and pin_allowed(u.role)}
    for method in hooks.login_methods:
        describe = getattr(method, "describe", None)
        if describe:
            flags.update(describe(u))
    return flags


def user_out(u: User) -> UserOut:
    out = UserOut.model_validate(u)
    out.nickname = getattr(u, "nickname", None)
    out.short_name = short_person_name(u.display_name, out.nickname)
    out.login_flags = _login_flags(u)
    out.has_password = bool(u.password_hash)
    return out


@router.get("/setup")
async def setup_status() -> dict:
    async with SessionLocal() as session:
        count = (await session.execute(select(func.count(User.id)))).scalar_one()
        farm_name = await settings_store.get(session, "farm_name")
        default_theme = await settings_store.get(session, "default_theme")
        default_ui_mode = await settings_store.get(session, "default_ui_mode")
    return {
        "needs_setup": count == 0,
        "farm_name": farm_name,
        "default_theme": default_theme,
        "default_ui_mode": default_ui_mode,
        "test_no_login": get_settings().test_no_login,
    }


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


@router.post("/auth/test-login", response_model=TokenOut)
async def test_login() -> TokenOut:
    """test mode only: hand the browser an owner session with no sign-in.

    Enabled with FARMEEZ_TEST_NO_LOGIN=1 on the test Hubs. Worker PINs and phone
    device tokens are untouched; the board stays read-only."""
    if not get_settings().test_no_login:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "not found")
    async with SessionLocal() as session:
        owner = (
            await session.execute(
                select(User)
                .where(User.role == "owner", User.active.is_(True))
                .order_by(User.created_at)
            )
        ).scalars().first()
    if owner is None:
        raise HTTPException(status.HTTP_409_CONFLICT, "no owner yet")
    return TokenOut(token=create_token(owner), user=user_out(owner))


@router.get("/auth/users", response_model=list[LoginUserOut])
async def login_users() -> list[LoginUserOut]:
    """Names for the sign-in screen, so a helper taps a name and enters a PIN.

    Public on purpose, by the owner's choice: typing a username is harder for helpers,
    and wrong PIN tries are slowed down.
    """
    roles = hooks.allowed_roles()
    async with SessionLocal() as session:
        users = (
            await session.execute(
                select(User).where(User.active.is_(True), User.role.in_(roles)).order_by(User.display_name)
            )
        ).scalars()
        return [
            LoginUserOut(
                username=u.username,
                display_name=u.display_name,
                nickname=u.nickname,
                short_name=short_person_name(u.display_name, u.nickname),
                login_flags=_login_flags(u),
            )
            for u in users
        ]


@router.post("/auth/login", response_model=TokenOut)
async def login(body: LoginIn) -> TokenOut:
    username = body.username.lower()
    await login_throttle.begin_attempt(username)
    extra = dict(body.model_extra or {})
    async with SessionLocal() as session:
        user = (await session.execute(select(User).where(User.username == username))).scalar_one_or_none()
        eligible = bool(user and user.active and user.role in hooks.allowed_roles())
        ok = eligible and body.password is not None and verify_secret(user.password_hash, body.password)
        if eligible and not ok and pin_allowed(user.role):
            pin = extra.get("pin")
            if isinstance(pin, str) and verify_secret(user.pin_hash, pin):
                ok = True
        if eligible and not ok:
            for method in hooks.login_methods:
                authenticate = getattr(method, "authenticate", None)
                if authenticate and await authenticate(session, user, extra):
                    ok = True
                    break
    if not ok:
        raise HTTPException(status.HTTP_401_UNAUTHORIZED, "wrong username or password")
    await login_throttle.clear(username)
    return TokenOut(token=create_token(user), user=user_out(user))


@router.get("/auth/me", response_model=UserOut)
async def me(user: CurrentUser) -> UserOut:
    return user_out(user)


@router.patch("/auth/me", response_model=UserOut)
async def update_me(body: UserUpdate, user: CurrentUser) -> UserOut:
    """Users may change their own language, name and password only."""
    extra = dict(body.model_extra or {})
    async with SessionLocal() as session:
        u = await session.get(User, user.id)
        if body.lang:
            u.lang = body.lang
        if body.theme:
            u.theme = body.theme
        if body.ui_mode:
            u.ui_mode = body.ui_mode
        if body.display_name:
            u.display_name = body.display_name
        if "nickname" in body.model_fields_set:
            u.nickname = (body.nickname or "").strip() or None
        old_token_version = int(u.token_version or 0)
        if body.password:
            # changing your own password requires the current one (unless this
            # account has no password yet, e.g. a helper created with a PIN) and
            # revokes existing session + device tokens (token_version changes).
            if u.password_hash and (
                not body.current_password or not verify_secret(u.password_hash, body.current_password)
            ):
                raise HTTPException(status.HTTP_403_FORBIDDEN, "current password is required")
            u.password_hash = hash_secret(body.password)
            u.token_version = old_token_version + 1
        handled: set[str] = set()
        if "pin" in extra:
            pin = extra["pin"]
            if pin is not None:
                if not isinstance(pin, str) or not PIN_RE.fullmatch(pin):
                    raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "PIN must be 6 digits")
            if not pin_allowed(u.role):
                raise HTTPException(
                    status.HTTP_422_UNPROCESSABLE_CONTENT, "owners and managers use a password, not a PIN"
                )
            # Changing or clearing your own PIN requires the current PIN, like a password.
            if u.pin_hash:
                if not body.current_pin:
                    raise HTTPException(status.HTTP_403_FORBIDDEN, "current PIN is required")
                # Wrong tries are slowed down like sign-in, on a key of their own so
                # guessing here cannot lock the person out of signing in.
                await login_throttle.begin_attempt(f"pin:{u.id}")
                if not verify_secret(u.pin_hash, body.current_pin):
                    raise HTTPException(status.HTTP_403_FORBIDDEN, "current PIN is required")
                await login_throttle.clear(f"pin:{u.id}")
            u.pin_hash = hash_secret(pin) if pin is not None else None
            # A PIN is a credential too: changing it ends old sessions and pair codes.
            u.token_version = int(u.token_version or 0) + 1
            handled.add("pin")
        for method in hooks.login_methods:
            updater = getattr(method, "update_self", None)
            if updater:
                handled |= await updater(session, u, extra)
        unknown = set(extra) - handled
        if unknown:
            raise HTTPException(
                status.HTTP_422_UNPROCESSABLE_CONTENT, f"unsupported field: {sorted(unknown)[0]}"
            )
        if int(u.token_version or 0) != old_token_version:
            await session.execute(
                update(PairCode)
                .where(
                    PairCode.target_user_id == u.id,
                    PairCode.used_at.is_(None),
                    PairCode.expires_at > datetime.now(UTC),
                )
                .values(expires_at=datetime.now(UTC))
            )
        await session.commit()
        return user_out(u)


@router.post("/auth/logout-all")
async def logout_all(user: SessionUser, body: LogoutAllIn) -> dict:
    """Revoke every session and device token for the signed-in account."""
    if not body.confirm:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "confirm must be true")
    async with SessionLocal() as session:
        u = await session.get(User, user.id)
        if u is None:
            raise HTTPException(status.HTTP_404_NOT_FOUND, "no such user")
        u.token_version = int(u.token_version or 0) + 1
        await session.execute(
            update(PairCode)
            .where(
                PairCode.target_user_id == u.id,
                PairCode.used_at.is_(None),
                PairCode.expires_at > datetime.now(UTC),
            )
            .values(expires_at=datetime.now(UTC))
        )
        await session.commit()
    return {"ok": True}


@router.get("/users", response_model=list[UserOut])
async def list_users(_: CurrentUser) -> list[UserOut]:
    roles = hooks.allowed_roles()
    async with SessionLocal() as session:
        users = (
            await session.execute(select(User).where(User.role.in_(roles)).order_by(User.display_name))
        ).scalars()
        return [user_out(u) for u in users]


@router.post("/users", response_model=UserOut, status_code=201)
async def create_user(body: UserCreate, actor: Manager) -> UserOut:
    """Create a helper (or another allowed role). Helpers sign in with a PIN."""
    if body.role not in hooks.allowed_roles():
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "role not available")
    if not can_manage_user(actor, body.role):
        raise HTTPException(status.HTTP_403_FORBIDDEN, "only the owner can add managers and owners")
    if pin_allowed(body.role):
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
            nickname=(body.nickname or "").strip() or None,
            role=body.role,
            lang=body.lang,
            password_hash=hash_secret(body.password) if body.password else None,
            pin_hash=hash_secret(body.pin) if body.pin else None,
        )
        session.add(u)
        await session.commit()
        await session.refresh(u)
        return user_out(u)


@router.patch("/users/{user_id}", response_model=UserOut)
async def update_user(user_id: uuid.UUID, body: UserAdminUpdate, actor: Manager) -> UserOut:
    async with SessionLocal() as session:
        u = await session.get(User, user_id)
        if not u:
            raise HTTPException(status.HTTP_404_NOT_FOUND, "no such user")
        if body.role is not None and body.role not in hooks.allowed_roles():
            raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "role not available")
        if not can_manage_user(actor, u.role, u.id) or (
            body.role is not None and not can_manage_user(actor, body.role, u.id)
        ):
            raise HTTPException(status.HTTP_403_FORBIDDEN, "only the owner can manage managers and owners")
        if u.id == actor.id and (body.active is False or (body.role and body.role != actor.role)):
            raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "you cannot demote or disable yourself")
        old_role = u.role
        new_role = body.role or u.role
        if not pin_allowed(new_role):
            if body.pin:
                raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "owners and managers use a password, not a PIN")
            if new_role != u.role and not body.password and not u.password_hash:
                raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "set a password for this person first")
        for field in ("display_name", "role", "lang", "active"):
            value = getattr(body, field)
            if value is not None:
                setattr(u, field, value)
        if "nickname" in body.model_fields_set:
            u.nickname = (body.nickname or "").strip() or None
        bump = False
        if body.password:
            u.password_hash = hash_secret(body.password)
            bump = True
        if body.pin:
            u.pin_hash = hash_secret(body.pin)
            bump = True
        if body.role is not None and body.role != old_role:
            bump = True
        if not pin_allowed(u.role):
            u.pin_hash = None  # a promoted helper's old PIN must not keep working
        if bump:
            u.token_version = int(u.token_version or 0) + 1
        if bump or body.active is False:
            # Role/credential/active changes must invalidate any outstanding pair QR
            # already issued for this person.
            await session.execute(
                update(PairCode)
                .where(
                    PairCode.target_user_id == u.id,
                    PairCode.used_at.is_(None),
                    PairCode.expires_at > datetime.now(UTC),
                )
                .values(expires_at=datetime.now(UTC))
            )
        await session.commit()
        await session.refresh(u)
        return user_out(u)
