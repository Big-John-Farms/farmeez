"""Web push notifications to installed PWAs (Android and iPhone home-screen apps).

The VAPID key pair is generated on first use and kept in the settings table, so a
new install needs no accounts or keys. Sending only needs outbound internet."""

import asyncio
import base64
import json
import logging
import uuid

from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric import ec
from py_vapid import Vapid
from pywebpush import WebPushException, webpush
from sqlalchemy import delete, select
from sqlalchemy.ext.asyncio import AsyncSession

from ..models import PushSubscription, User
from . import settings_store

log = logging.getLogger("farmeez.push")


def _b64url(b: bytes) -> str:
    return base64.urlsafe_b64encode(b).rstrip(b"=").decode()


async def vapid_keys(session: AsyncSession) -> dict:
    keys = await settings_store.get(session, "_vapid")
    if keys:
        return keys
    private = ec.generate_private_key(ec.SECP256R1())
    pem = private.private_bytes(
        serialization.Encoding.PEM, serialization.PrivateFormat.PKCS8, serialization.NoEncryption()
    ).decode()
    public = private.public_key().public_bytes(
        serialization.Encoding.X962, serialization.PublicFormat.UncompressedPoint
    )
    keys = {"private_pem": pem, "public_key": _b64url(public)}
    await settings_store.put(session, "_vapid", keys)
    await session.commit()
    return keys


def _send(sub: dict, payload: str, pem: str) -> int | None:
    """Returns an HTTP status when the subscription is gone (404/410), else None."""
    try:
        webpush(
            subscription_info=sub,
            data=payload,
            vapid_private_key=Vapid.from_pem(pem.encode()),
            vapid_claims={"sub": "https://farmeez.local/admin"},
            ttl=3600,
            timeout=10,
        )
    except WebPushException as exc:
        status = getattr(exc.response, "status_code", None)
        if status in (404, 410):
            return status
        log.warning("push failed: %s", exc)
    except Exception as exc:  # noqa: BLE001 - network errors must not break callers
        log.warning("push failed: %s", exc)
    return None


Text = str | dict[str, str]


def _pick(text: Text, lang: str) -> str:
    return text if isinstance(text, str) else text.get(lang) or text.get("en") or next(iter(text.values()))


async def notify_users(
    session: AsyncSession, user_ids: list[uuid.UUID] | None, title: Text, body: Text, url: str = "/"
) -> int:
    """Send to the given users (None = everyone). title/body may be {'en':..,'th':..}; each
    user gets their own language. Returns the number of devices tried."""
    q = select(PushSubscription, User.lang).join(User, User.id == PushSubscription.user_id)
    if user_ids is not None:
        if not user_ids:
            return 0
        q = q.where(PushSubscription.user_id.in_(user_ids))
    rows = (await session.execute(q)).all()
    if not rows:
        return 0
    subs = [r[0] for r in rows]
    keys = await vapid_keys(session)

    def payload(lang: str) -> str:
        return json.dumps({"title": _pick(title, lang), "body": _pick(body, lang), "url": url}, ensure_ascii=False)

    results = await asyncio.gather(
        *(
            asyncio.to_thread(_send, {"endpoint": s.endpoint, "keys": s.keys}, payload(lang or "th"), keys["private_pem"])
            for s, lang in rows
        )
    )
    gone = [s.endpoint for s, r in zip(subs, results, strict=True) if r]
    if gone:
        await session.execute(delete(PushSubscription).where(PushSubscription.endpoint.in_(gone)))
        await session.commit()
    return len(subs)
