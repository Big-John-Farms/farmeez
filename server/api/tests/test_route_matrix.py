"""M1C F5 build check: every core API route declares a role."""

from app.main import app
from app.route_roles import CORE_ROUTE_ROLES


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
