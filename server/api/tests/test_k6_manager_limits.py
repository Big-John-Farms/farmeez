"""manager limits on account creation, edits, pairing and own credentials."""

import uuid

import pytest

from app.extensions import Role, hooks


@pytest.fixture
def manager_role():
    """Core tests have no extension loaded; register the manager role for this test."""
    role = Role("manager", manage=True)
    policy = lambda user, action: getattr(user, "role", None) in {"owner", "manager"}
    hooks.user_roles.append(role)
    hooks.pairing_policy.append(policy)
    try:
        yield
    finally:
        hooks.user_roles.remove(role)
        hooks.pairing_policy.remove(policy)


def _name(prefix: str) -> str:
    return f"{prefix}{uuid.uuid4().hex[:8]}"


async def _create(client, owner, *, role="worker", password="userpass", pin=None, prefix="k6"):
    username = _name(prefix)
    body = {"username": username, "display_name": username, "role": role, "password": password}
    if pin is not None:
        body["pin"] = pin
    r = await client.post("/api/users", headers=owner, json=body)
    assert r.status_code == 201, r.text
    return r.json(), username, password


async def _login(client, username: str, password: str) -> dict:
    r = await client.post("/api/auth/login", json={"username": username, "password": password})
    assert r.status_code == 200, r.text
    return {"Authorization": f"Bearer {r.json()['token']}"}


async def test_manager_cannot_create_or_change_another_manager_or_owner(client, owner, manager_role):
    manager, manager_name, manager_password = await _create(
        client, owner, role="manager", password="managerpass", prefix="mgr"
    )
    other_manager, other_name, other_password = await _create(
        client, owner, role="manager", password="otherpass", prefix="mgr"
    )
    helper, helper_name, helper_password = await _create(
        client, owner, role="worker", password="helperpass", prefix="hlp"
    )
    headers = await _login(client, manager_name, manager_password)
    owner_me = (await client.get("/api/auth/me", headers=owner)).json()

    # A manager cannot create another manager or an owner.
    for role in ("manager", "owner"):
        r = await client.post(
            "/api/users",
            headers=headers,
            json={"username": _name("bad"), "display_name": "Bad", "role": role, "password": "badpass"},
        )
        assert r.status_code == 403, (role, r.text)

    # A manager can create a helper; the owner can create a manager.
    r = await client.post(
        "/api/users",
        headers=headers,
        json={"username": _name("newhlp"), "display_name": "New Helper", "role": "worker", "pin": "123412"},
    )
    assert r.status_code == 201, r.text
    owner_created, _, _ = await _create(client, owner, role="manager", password="ownerpass", prefix="mgr")
    assert owner_created["role"] == "manager"

    # A manager cannot change another manager's password, PIN, role or active state.
    for body in (
        {"password": "changedpass"},
        {"pin": "123456"},
        {"role": "worker"},
        {"active": False},
        {"display_name": "Renamed"},
    ):
        r = await client.patch(f"/api/users/{other_manager['id']}", headers=headers, json=body)
        assert r.status_code == 403, (body, r.text)

    # Nor anything on the owner.
    for body in ({"password": "changedpass"}, {"active": False}, {"role": "manager"}):
        r = await client.patch(f"/api/users/{owner_me['id']}", headers=headers, json=body)
        assert r.status_code == 403, (body, r.text)

    # A manager cannot promote a helper to manager.
    r = await client.patch(
        f"/api/users/{helper['id']}", headers=headers, json={"role": "manager", "password": "promoted"}
    )
    assert r.status_code == 403, r.text

    # A manager may reset a helper's PIN, edit and deactivate the helper.
    r = await client.patch(f"/api/users/{helper['id']}", headers=headers, json={"pin": "654321"})
    assert r.status_code == 200, r.text
    r = await client.patch(
        f"/api/users/{helper['id']}", headers=headers, json={"display_name": "Helper Edited", "active": False}
    )
    assert r.status_code == 200, r.text
    assert r.json()["display_name"] == "Helper Edited" and r.json()["active"] is False

    # The owner may change another manager's password and active state.
    r = await client.patch(
        f"/api/users/{other_manager['id']}", headers=owner, json={"password": "ownerreset"}
    )
    assert r.status_code == 200, r.text
    r = await client.patch(f"/api/users/{other_manager['id']}", headers=owner, json={"active": False})
    assert r.status_code == 200, r.text
    assert (await client.post("/api/auth/login", json={"username": other_name, "password": "ownerreset"})).status_code == 401


async def test_manager_can_change_own_password(client, owner, manager_role):
    manager, username, password = await _create(
        client, owner, role="manager", password="managerpass", prefix="mgr"
    )
    headers = await _login(client, username, password)
    r = await client.patch(
        "/api/auth/me", headers=headers, json={"password": "newmanagerpass", "current_password": password}
    )
    assert r.status_code == 200, r.text
    assert (await client.post("/api/auth/login", json={"username": username, "password": password})).status_code == 401
    new_headers = await _login(client, username, "newmanagerpass")
    r = await client.patch(f"/api/users/{manager['id']}", headers=new_headers, json={"password": "thirdpass"})
    assert r.status_code == 200, r.text
    await _login(client, username, "thirdpass")


async def test_manager_cannot_pair_another_manager_but_owner_and_helper_ok(client, owner, manager_role):
    manager, manager_name, manager_password = await _create(
        client, owner, role="manager", password="managerpass", prefix="mgr"
    )
    other_manager, other_name, other_password = await _create(
        client, owner, role="manager", password="otherpass", prefix="mgr"
    )
    helper, helper_name, helper_password = await _create(
        client, owner, role="worker", password="helperpass", pin="123412", prefix="hlp"
    )
    headers = await _login(client, manager_name, manager_password)
    owner_me = (await client.get("/api/auth/me", headers=owner)).json()

    assert (
        await client.post("/api/pair/codes", headers=headers, json={"for_user_id": other_manager["id"]})
    ).status_code == 403
    assert (
        await client.post("/api/pair/codes", headers=headers, json={"for_user_id": owner_me["id"]})
    ).status_code == 403
    assert (
        await client.post("/api/pair/codes", headers=owner, json={"for_user_id": manager["id"]})
    ).status_code == 201
    assert (
        await client.post("/api/pair/codes", headers=headers, json={"for_user_id": helper["id"]})
    ).status_code == 201
    assert (await client.post("/api/pair/codes", headers=headers)).status_code == 201


async def test_helper_own_pin_needs_correct_current_pin(client, owner, manager_role):
    helper, username, _password = await _create(
        client, owner, role="worker", password="helperpass", pin="123412", prefix="hlp"
    )
    login = await client.post("/api/auth/login", json={"username": username, "pin": "123412"})
    assert login.status_code == 200, login.text
    headers = {"Authorization": f"Bearer {login.json()['token']}"}

    # No current PIN and a wrong current PIN are refused.
    assert (await client.patch("/api/auth/me", headers=headers, json={"pin": "654321"})).status_code == 403
    assert (
        await client.patch(
            "/api/auth/me", headers=headers, json={"pin": "654321", "current_pin": "000000"}
        )
    ).status_code == 403
    # The old PIN still signs in after the refused tries.
    assert (await client.post("/api/auth/login", json={"username": username, "pin": "123412"})).status_code == 200
    # The right current PIN succeeds.
    r = await client.patch(
        "/api/auth/me", headers=headers, json={"pin": "654321", "current_pin": "123412"}
    )
    assert r.status_code == 200 and r.json()["login_flags"]["has_pin"] is True
    assert (await client.post("/api/auth/login", json={"username": username, "pin": "123412"})).status_code == 401
    assert (await client.post("/api/auth/login", json={"username": username, "pin": "654321"})).status_code == 200


async def test_guessing_the_old_pin_is_slowed_down(client, owner):
    name = f"guess{uuid.uuid4().hex[:8]}"
    r = await client.post("/api/users", headers=owner, json={"username": name, "display_name": name, "role": "worker", "pin": "123412"})
    assert r.status_code == 201, r.text
    login = {"username": name, "pin": "123412"}
    token = (await client.post("/api/auth/login", json=login)).json()["token"]
    headers = {"Authorization": f"Bearer {token}"}
    codes = []
    for _ in range(20):
        r = await client.patch("/api/auth/me", headers=headers, json={"pin": "654321", "current_pin": "000000"})
        codes.append(r.status_code)
    assert codes[0] == 403 and codes[-1] == 429
    assert (await client.post("/api/auth/login", json=login)).status_code == 200
