"""M1C F5 build check: every core API route declares a role.

W12 (SRP B2.5): the matrix is not only declared, it is walked. Every route is
called as signed out, a worker, a manager, a TV board code, a paired phone
token and the same phone token after it was revoked. A route whose real answer
differs from its declared roles fails here, so a new route cannot open a door
that no list knows about.
"""

import asyncio
import re
import uuid

from sqlalchemy import delete

from app.db import SessionLocal
from app.main import app
from app.models import SyncDevice
from app.route_roles import CORE_ROUTE_ROLES

# Routes that require a browser session on purpose: a phone device token is a
# signed-in user, but not a browser session.
SESSION_ONLY = {
    ("POST", "/api/auth/logout-all"),
    ("POST", "/api/pair/codes"),
    ("POST", "/api/board/token"),
    ("GET", "/api/sync/conflicts"),
    ("POST", "/api/sync/conflicts/{conflict_id}/resolve"),
}

IDENTITIES = ("signed_out", "worker", "manager", "tv", "phone", "revoked_phone")


def _actual():
    # FastAPI 0.13x keeps included routers nested, so read the generated schema.
    schema = app.openapi()
    return {
        (method.upper(), path)
        for path, ops in schema["paths"].items()
        for method in ops
        if method in ("get", "post", "put", "patch", "delete") and path.startswith("/api")
    }


def test_every_core_route_declares_a_role():
    declared = {(m, p) for m, p, _roles, _note in CORE_ROUTE_ROLES}
    actual = _actual()
    missing = actual - declared
    stale = declared - actual
    assert missing == set(), f"New routes without a declared role in app/route_roles.py: {sorted(missing)}"
    assert stale == set(), f"Declared core routes that no longer exist: {sorted(stale)}"


def test_role_values_are_known():
    known = {"owner", "manager", "worker", "device", "tv", "ingest", "public"}
    seen = set()
    for method, path, roles, _note in CORE_ROUTE_ROLES:
        assert (method, path) not in seen
        seen.add((method, path))
        assert roles and set(roles) <= known, (method, path, roles)


def test_a_planted_open_route_is_caught():
    """Proof for the walk: a route nobody declared fails the matrix at once."""

    @app.get("/api/planted-open-door")
    async def _planted():  # pragma: no cover - never called
        return {}

    try:
        app.openapi_schema = None
        try:
            test_every_core_route_declares_a_role()
        except AssertionError as exc:
            assert "planted-open-door" in str(exc)
        else:  # pragma: no cover
            raise AssertionError("a planted open route was not caught")
    finally:
        app.router.routes.pop()
        app.openapi_schema = None


def _fill_path(path: str) -> str:
    """Concrete values so the request reaches the handler, never a real row."""
    def repl(match):
        name = match.group(1)
        if name == "alert_id":
            return "999999"  # the TV "I am going" check wants digits
        if name in ("serial", "code", "conflict_id"):
            return "NOSUCH"
        return str(uuid.UUID(int=0))

    return re.sub(r"\{([^}]+)\}", repl, path)


async def _call(client, method: str, path: str, headers: dict) -> int:
    if method == "GET" and path == "/api/events":
        async def read_stream() -> int:
            async with client.stream(method, path, headers=headers) as r:
                if r.status_code >= 400:
                    await r.aread()
                    return r.status_code
                async for _line in r.aiter_lines():
                    return r.status_code
                return r.status_code

        try:
            return await asyncio.wait_for(read_stream(), timeout=8)
        except TimeoutError:  # pragma: no cover - the stream sends hello at once
            return 598

    kwargs = {"json": {}} if method in ("POST", "PUT", "PATCH") else {}
    r = await client.request(method, path, headers=headers, **kwargs)
    return r.status_code


def _expected(identity: str, method: str, path: str, roles: tuple[str, ...]) -> bool:
    """May this identity use the route? From the declared roles, plus the two
    rules the role names cannot say: a phone token is its user but not a
    browser session, and the sensor ingest key is not a user at all."""
    declared = set(roles)
    if identity == "signed_out":
        return "public" in declared
    if identity == "worker":
        return bool(declared & {"worker", "public"})
    if identity == "manager":
        # A Hub without extensions has no separate manager role:
        # the owner is the managing session, so owner-only routes are expected too.
        return bool(declared & {"manager", "owner", "public"})
    if identity == "tv":
        return bool(declared & {"tv", "public"})
    if identity == "revoked_phone":
        return "public" in declared
    if identity == "phone":
        if declared & {"public", "device"}:
            return True
        if declared == {"ingest"}:
            return False
        return (method, path) not in SESSION_ONLY
    raise AssertionError(identity)


async def _identities(client, owner, worker):
    """The walkers besides signed out, and the rows the caller removes after."""
    made = {"device_ids": []}
    r = await client.post("/api/board/token", headers=owner)
    assert r.status_code == 201, r.text
    made["device_ids"].append(r.json()["device_id"])
    tv = {"Authorization": f"Bearer {r.json()['token']}"}

    async def pair() -> tuple[dict, str]:
        r = await client.post("/api/pair/codes", headers=owner)
        assert r.status_code == 201, r.text
        r = await client.post("/api/pair/complete", json={
            "code": r.json()["code"], "device_name": "matrix phone", "platform": "android",
            "app_version": "test", "app_capabilities": ["sync"],
        })
        assert r.status_code == 200, r.text
        made["device_ids"].append(r.json()["device_id"])
        return {"Authorization": f"Bearer {r.json()['token']}"}, r.json()["device_id"]

    phone, _phone_device = await pair()
    revoked, revoked_device = await pair()
    # The revoked token is refused on its very next call, though it worked before.
    assert (await client.get("/api/sync/pull?since=0&limit=1", headers=revoked)).status_code == 200
    r = await client.post(f"/api/pair/devices/{revoked_device}/revoke", headers=owner)
    assert r.status_code == 200, r.text
    r = await client.get("/api/sync/pull?since=0&limit=1", headers=revoked)
    assert r.status_code == 401 and "device_revoked" in r.text, r.text

    return {
        "signed_out": {},
        "worker": worker["headers"],
        "manager": owner,
        "tv": tv,
        "phone": phone,
        "revoked_phone": revoked,
    }, made


async def _cleanup(made: dict) -> None:
    async with SessionLocal() as session:
        if made["device_ids"]:
            await session.execute(
                delete(SyncDevice).where(SyncDevice.id.in_([uuid.UUID(x) for x in made["device_ids"]]))
            )
        await session.commit()


async def test_every_core_route_walks_as_each_identity(client, owner, worker):
    identities, made = await _identities(client, owner, worker)
    mismatches = []
    try:
        for method, path, roles, _note in CORE_ROUTE_ROLES:
            target = _fill_path(path)
            for identity in IDENTITIES:
                status = await _call(client, method, target, identities[identity])
                allowed = status not in (401, 403)
                want = _expected(identity, method, path, roles)
                if allowed != want:
                    mismatches.append(
                        f"{identity} {'reached' if allowed else 'was refused by'} "
                        f"{method} {path} (status {status}); declared roles: {', '.join(roles)}"
                    )
        assert mismatches == [], "\n".join(mismatches)
    finally:
        await _cleanup(made)
