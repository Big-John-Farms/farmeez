"""own-password changes need current password; credential changes revoke tokens."""
import uuid


async def test_password_change_requires_current_and_revokes_tokens(client, owner):
    username = f"auth{ uuid.uuid4().hex[:6]}"
    r = await client.post(
        "/api/users", headers=owner,
        json={"username": username, "display_name": "Auth Helper", "role": "worker", "password": "old-password"},
    )
    assert r.status_code == 201, r.text
    uid = r.json()["id"]
    login = await client.post("/api/auth/login", json={"username": username, "password": "old-password"})
    assert login.status_code == 200, login.text
    token = login.json()["token"]
    headers = {"Authorization": f"Bearer {token}"}
    assert (await client.get("/api/auth/me", headers=headers)).status_code == 200
    # Missing/wrong current password is rejected.
    r = await client.patch("/api/auth/me", headers=headers, json={"password": "new-password"})
    assert r.status_code in (401, 403, 422), r.text
    r = await client.patch("/api/auth/me", headers=headers, json={"password": "new-password", "current_password": "wrong"})
    assert r.status_code in (401, 403, 422), r.text
    r = await client.patch("/api/auth/me", headers=headers, json={"password": "new-password", "current_password": "old-password"})
    assert r.status_code == 200, r.text
    # Old token is revoked; old password no longer works; new login works.
    assert (await client.get("/api/auth/me", headers=headers)).status_code == 401
    assert (await client.post("/api/auth/login", json={"username": username, "password": "old-password"})).status_code == 401
    login2 = await client.post("/api/auth/login", json={"username": username, "password": "new-password"})
    assert login2.status_code == 200
    headers2 = {"Authorization": f"Bearer {login2.json()['token']}"}
    # A paired device token for the same account is revoked too.
    code = (await client.post("/api/pair/codes", headers=owner, json={"for_user_id": uid})).json()
    paired = await client.post(
        "/api/pair/complete",
        json={"code": code["code"], "device_name": "temp phone"},
    )
    assert paired.status_code == 200, paired.text
    device_headers = {"Authorization": f"Bearer {paired.json()['token']}"}
    assert (await client.get("/api/auth/me", headers=device_headers)).status_code == 200
    # logout-all invalidates the session and device tokens for this account.
    assert (await client.post("/api/auth/logout-all", headers=headers2, json={})).status_code == 422
    r = await client.post("/api/auth/logout-all", headers=headers2, json={"confirm": True})
    assert r.status_code == 200 and r.json()["ok"] is True
    assert (await client.get("/api/auth/me", headers=headers2)).status_code == 401
    assert (await client.get("/api/auth/me", headers=device_headers)).status_code == 401
    # Admin password reset also revokes old tokens.
    login3 = await client.post("/api/auth/login", json={"username": username, "password": "new-password"})
    headers3 = {"Authorization": f"Bearer {login3.json()['token']}"}
    r = await client.patch(f"/api/users/{uid}", headers=owner, json={"password": "reset-password"})
    assert r.status_code == 200, r.text
    assert (await client.get("/api/auth/me", headers=headers3)).status_code == 401
    assert (await client.post("/api/auth/login", json={"username": username, "password": "reset-password"})).status_code == 200


async def test_role_or_active_change_expires_outstanding_pair_code(client, owner):
    from sqlalchemy import select
    from app.db import SessionLocal
    from app.models import PairCode
    from app.routers.pairing import pairing

    username = f"pairx{uuid.uuid4().hex[:6]}"
    r = await client.post(
        "/api/users", headers=owner,
        json={"username": username, "display_name": "Pair Expire", "role": "worker", "pin": "246802"},
    )
    assert r.status_code == 201, r.text
    uid = r.json()["id"]
    code = (await client.post("/api/pair/codes", headers=owner, json={"for_user_id": uid})).json()
    async with SessionLocal() as session:
        pc = (await session.execute(select(PairCode).where(PairCode.code_hash == pairing.code_hash(code["code"])))).scalar_one()
        assert pc.expires_at > __import__("datetime").datetime.now(__import__("datetime").UTC)
    # Changing role expires the old code; a new code works.
    r = await client.patch(f"/api/users/{uid}", headers=owner, json={"role": "owner", "password": "pw-owner-1"})
    assert r.status_code == 200, r.text
    async with SessionLocal() as session:
        pc = (await session.execute(select(PairCode).where(PairCode.code_hash == pairing.code_hash(code["code"])))).scalar_one()
        assert pc.expires_at <= __import__("datetime").datetime.now(__import__("datetime").UTC)
    done = await client.post("/api/pair/complete", json={"code": code["code"], "device_name": "old phone"})
    assert done.status_code == 401


async def test_clear_own_pin_removes_pin_login(client, owner):
    """PATCH /auth/me {"pin": null} clears the worker PIN."""
    from app.services import login_throttle

    username = f"pinx{uuid.uuid4().hex[:6]}"
    r = await client.post(
        "/api/users", headers=owner,
        json={"username": username, "display_name": "PIN Clearer", "role": "worker", "pin": "135790"},
    )
    assert r.status_code == 201, r.text
    try:
        r = await client.post("/api/auth/login", json={"username": username, "pin": "135790"})
        assert r.status_code == 200, r.text
        headers = {"Authorization": f"Bearer {r.json()['token']}"}
        r = await client.patch("/api/auth/me", headers=headers, json={"pin": None, "current_pin": "135790"})
        assert r.status_code == 200, r.text
        flags = r.json()["login_flags"]
        assert flags.get("has_pin") is False and flags.get("uses_pin") is False
        r = await client.post("/api/auth/login", json={"username": username, "pin": "135790"})
        assert r.status_code == 401
    finally:
        await login_throttle.reset_all()


async def test_persistent_throttle_stores_db_state(client, owner):
    """throttle failures/locks live in the login_throttle table."""
    import pytest
    from fastapi import HTTPException
    from sqlalchemy import select
    from app.db import SessionLocal
    from app.models import LoginThrottle
    from app.services import login_throttle

    await login_throttle.reset_all()
    try:
        for _ in range(5):
            await login_throttle.record_failure("persist-check")
        state = await login_throttle.state("persist-check")
        assert state is not None and state[0] == 5 and state[1] is not None
        async with SessionLocal() as session:
            row = (
                await session.execute(select(LoginThrottle).where(LoginThrottle.key == "persist-check"))
            ).scalar_one()
            assert row.failures == 5 and row.locked_until is not None
        with pytest.raises(HTTPException) as exc:
            await login_throttle.check("persist-check")
        assert exc.value.status_code == 429
        # Simultaneous wrong tries are counted atomically: no lost count, no 500.
        import asyncio

        await login_throttle.clear("persist-race")
        await asyncio.gather(*[login_throttle.record_failure("persist-race") for _ in range(10)])
        raced = await login_throttle.state("persist-race")
        assert raced is not None and raced[0] == 10 and raced[1] is not None
        await login_throttle.clear("persist-race")
        await login_throttle.clear("persist-check")
        assert await login_throttle.state("persist-check") is None
        async with SessionLocal() as session:
            assert (
                await session.execute(select(LoginThrottle).where(LoginThrottle.key == "persist-check"))
            ).scalar_one_or_none() is None
    finally:
        await login_throttle.reset_all()
