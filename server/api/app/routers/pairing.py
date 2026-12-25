"""Phone pairing: one-time codes, completion and paired devices."""

import ipaddress
import uuid
from datetime import UTC, datetime
from functools import lru_cache

from fastapi import APIRouter, HTTPException, Request, status
from sqlalchemy import select

from ..auth import CurrentUser, Manager, SessionManager, SessionUser, create_device_token, pin_allowed, verify_secret
from ..config import get_settings
from ..db import SessionLocal
from ..extensions import hooks, pairing_allowed
from ..models import PairCode, SyncDevice, User
from ..schemas import BoardTokenOut, PairCodeIn, PairCodeOut, PairCompleteIn, PairCompleteOut, SyncDeviceOut
from ..services import login_throttle, pairing
from ..services.person_names import short_person_name
from ..services.hub_identity import ensure_hub_id
from .auth import user_out

router = APIRouter(prefix="/api", tags=["pairing"])


@lru_cache(maxsize=8)
def _parse_trusted_proxies(raw: str) -> tuple[ipaddress.IPv4Network | ipaddress.IPv6Network, ...]:
    networks: list[ipaddress.IPv4Network | ipaddress.IPv6Network] = []
    for item in raw.split(","):
        item = item.strip()
        if not item:
            continue
        try:
            networks.append(ipaddress.ip_network(item, strict=False))
        except ValueError:
            # Fail closed: a malformed entry trusts nothing.
            continue
    return tuple(networks)


def _is_trusted_proxy(host: str, networks: tuple[ipaddress.IPv4Network | ipaddress.IPv6Network, ...]) -> bool:
    try:
        address = ipaddress.ip_address(host)
    except ValueError:
        return False
    if isinstance(address, ipaddress.IPv6Address) and address.ipv4_mapped is not None:
        address = address.ipv4_mapped
    return any(address in network for network in networks)


def _client_ip(request: Request) -> str:
    """Real client address, trusting X-Forwarded-For only from TRUSTED_PROXIES.

    A direct client's X-Forwarded-For header is ignored. Behind a configured
    proxy, walk the forwarded chain from the right and take the first hop that
    is not another trusted proxy, so a client cannot prepend a fake address.
    """
    peer = request.client.host if request.client else "unknown"
    networks = _parse_trusted_proxies(get_settings().trusted_proxies)
    if not networks or not _is_trusted_proxy(peer, networks):
        return peer
    hops = [hop.strip() for hop in request.headers.get("x-forwarded-for", "").split(",") if hop.strip()]
    if not hops:
        return peer
    for hop in reversed(hops):
        if not _is_trusted_proxy(hop, networks):
            return hop
    return hops[0]


def _ip_key(request: Request) -> str:
    return f"pair-ip:{_client_ip(request)}"


@router.post("/pair/codes", response_model=PairCodeOut, status_code=201)
async def create_pair_code(request: Request, actor: SessionUser, body: PairCodeIn | None = None) -> PairCodeOut:
    """Make a one-time pairing code/QR.

    By default the QR is personal for the signed-in user: the phone scans it and
    is connected (no username or password typing). A manager/owner can pass
    `for_user_id` to make a personal QR for a helper; that helper scans it once
    and the phone is paired as them. Old apps that still show a sign-in screen
    continue to work because /pair/complete still accepts username + password.
    """
    if not pairing_allowed(actor, "code"):
        raise HTTPException(status.HTTP_403_FORBIDDEN, "not allowed")
    target_id = (body.for_user_id if body else None) or actor.id
    if target_id != actor.id and not hooks.can_manage(actor.role):
        raise HTTPException(status.HTTP_403_FORBIDDEN, "only the owner or a manager can pair a phone for someone else")
    async with SessionLocal() as session:
        target = await session.get(User, target_id)
        if target is None or not target.active:
            raise HTTPException(status.HTTP_404_NOT_FOUND, "no such person")
        if not pairing_allowed(target, "pair"):
            raise HTTPException(status.HTTP_403_FORBIDDEN, "this person cannot pair a phone")
        if not pairing.can_issue_code_for(actor, target):
            raise HTTPException(status.HTTP_403_FORBIDDEN, "not allowed to pair this person")
        hub_id = await ensure_hub_id(session)
        code = pairing.generate_code()
        expires_at = datetime.now(UTC) + pairing.CODE_TTL
        session.add(
            PairCode(
                code_hash=pairing.code_hash(code),
                created_by=actor.id,
                target_user_id=target.id,
                expires_at=expires_at,
            )
        )
        label = short_person_name(target.display_name, target.nickname)
        await session.commit()
    qr = pairing.qr_payload(pairing.hub_url(request), hub_id, pairing.ca_sha256(), code, target_name=label)
    return PairCodeOut(
        code=code,
        expires_at=expires_at,
        qr=qr,
        qr_svg=pairing.qr_svg_data_uri(qr),
        for_user_id=target.id,
        for_user_name=label,
    )


@router.post("/pair/complete", response_model=PairCompleteOut)
async def complete_pairing(body: PairCompleteIn, request: Request) -> PairCompleteOut:
    username = (body.username or "").strip().lower()
    ip_key = _ip_key(request)
    keys = [ip_key]
    if username:
        keys.append(username)
    await login_throttle.begin_attempt(*keys)
    extra = dict(body.model_extra or {})
    now = datetime.now(UTC)

    async with SessionLocal() as hub_session:
        hub_id = await ensure_hub_id(hub_session)

    async with SessionLocal() as session:
        pc = (
            await session.execute(
                select(PairCode).where(PairCode.code_hash == pairing.code_hash(body.code)).with_for_update()
            )
        ).scalar_one_or_none()
        if not pc or pc.used_at is not None or pc.expires_at <= now:
            raise HTTPException(status.HTTP_401_UNAUTHORIZED, "invalid or expired code")
        # Revalidate the issuer: a role change or disabled account after the
        # code was made must not keep the code alive.
        issuer = await session.get(User, pc.created_by)
        if issuer is None or not issuer.active or not pairing_allowed(issuer, "code"):
            raise HTTPException(status.HTTP_403_FORBIDDEN, "this pairing code is no longer allowed")

        if username:
            # Older flow: the app asks for a username and password/PIN.
            user = (await session.execute(select(User).where(User.username == username))).scalar_one_or_none()
            eligible = bool(user and user.active)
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
        else:
            # One-scan QR: the code itself names the person it was made for.
            target_id = pc.target_user_id or pc.created_by
            user = await session.get(User, target_id)
            if user is None or not user.active:
                raise HTTPException(status.HTTP_401_UNAUTHORIZED, "invalid or expired code")
        if not pairing_allowed(user, "pair"):
            raise HTTPException(status.HTTP_403_FORBIDDEN, "not allowed to pair")
        if not pairing.can_issue_code_for(issuer, user):
            raise HTTPException(status.HTTP_403_FORBIDDEN, "not allowed to pair this person")

        device_id = uuid.uuid4()
        pc.used_at = now
        pc.used_by_device = device_id
        session.add(
            SyncDevice(
                id=device_id,
                user_id=user.id,
                name=body.device_name,
                platform=body.platform,
                app_version=body.app_version,
                app_capabilities=body.app_capabilities,
                paired_at=now,
            )
        )
        out_user = user_out(user)
        await session.commit()
        is_tv = (body.platform or "").lower() == "tv"
        token = create_device_token(user, device_id, read_only=is_tv, board_only=is_tv)

    if username:
        await login_throttle.clear(username)
    await login_throttle.clear(ip_key)
    return PairCompleteOut(token=token, device_id=device_id, user=out_user, hub_id=hub_id)


@router.post("/board/token", response_model=BoardTokenOut, status_code=201)
async def create_board_token(actor: SessionManager) -> BoardTokenOut:
    """Create a read-only device token for the TV board (platform=tv, GET only)."""
    now = datetime.now(UTC)
    async with SessionLocal() as session:
        device = SyncDevice(
            id=uuid.uuid4(),
            user_id=actor.id,
            name="TV board",
            platform="tv",
            app_version=None,
            app_capabilities=["board"],
            paired_at=now,
        )
        session.add(device)
        await session.commit()
        token = create_device_token(actor, device.id, board_only=True)
        return BoardTokenOut(token=token, device_id=device.id)


@router.get("/pair/devices", response_model=list[SyncDeviceOut])
async def list_devices(_: Manager) -> list[SyncDevice]:
    async with SessionLocal() as session:
        return list(
            (await session.execute(select(SyncDevice).order_by(SyncDevice.paired_at.desc()))).scalars()
        )


@router.post("/pair/devices/{device_id}/revoke", response_model=SyncDeviceOut)
async def revoke_device(device_id: uuid.UUID, user: CurrentUser) -> SyncDevice:
    async with SessionLocal() as session:
        device = await session.get(SyncDevice, device_id)
        if not device:
            raise HTTPException(status.HTTP_404_NOT_FOUND, "no such device")
        if not hooks.can_manage(user.role) and device.user_id != user.id:
            raise HTTPException(status.HTTP_403_FORBIDDEN, "not allowed")
        if device.revoked_at is None:
            device.revoked_at = datetime.now(UTC)
            await session.commit()
            await session.refresh(device)
        return device
