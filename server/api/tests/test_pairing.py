"""WP-: pairing codes, device tokens, CA fingerprint and revocation."""

import hashlib
import uuid
from datetime import UTC, datetime, timedelta
from pathlib import Path

import jwt
import pytest
from sqlalchemy import delete, select

from app.auth import create_token, hash_secret
from app.config import get_settings
from app.db import SessionLocal
from app.models import PairCode, Setting, SyncDevice, User
from app.routers import auth as auth_router
from app.services import login_throttle
from app.services import pairing

FIXTURES = Path(__file__).parent / "fixtures"


async def _new_code(client, headers) -> dict:
    r = await client.post("/api/pair/codes", headers=headers)
    assert r.status_code == 201, r.text
    return r.json()


async def _pair(client, code: str, username: str = "farmowner", password: str = "longpassword", **extra):
    body = {
        "code": code,
        "username": username,
        "password": password,
        "device_name": "Somchai's phone",
        "platform": "android",
        "app_version": "1.0.0",
        "app_capabilities": ["tasks"],
        **extra,
    }
    return await client.post("/api/pair/complete", json=body)


def test_ca_fingerprint_matches_der_fixture():
    pem = FIXTURES / "ca.pem"
    der = FIXTURES / "ca.der"
    expected = hashlib.sha256(der.read_bytes()).hexdigest()
    assert pairing.ca_sha256(pem) == expected
    assert pairing.ca_sha256(der) == expected
    assert pairing.ca_sha256("/definitely/missing/root.crt") is None


async def test_hub_info_ca_and_time(client, owner, monkeypatch):
    s = get_settings()
    monkeypatch.setattr(s, "caddy_root_ca", str(FIXTURES / "ca.pem"))
    r = await client.get("/api/hub/info")
    assert r.status_code == 200
    info = r.json()
    assert info["ca_sha256"] == hashlib.sha256((FIXTURES / "ca.der").read_bytes()).hexdigest()
    assert datetime.fromisoformat(info["time"]).tzinfo is not None
    monkeypatch.setattr(s, "caddy_root_ca", "/definitely/missing/root.crt")
    assert (await client.get("/api/hub/info")).json()["ca_sha256"] is None


async def test_hub_id_legacy_key_migrates_once(client):
    legacy = f"legacy-{uuid.uuid4().hex}"
    async with SessionLocal() as session:
        await session.execute(delete(Setting).where(Setting.key.in_(("hub_id", "_hub_id"))))
        session.add(Setting(key="_hub_id", value=legacy))
        await session.commit()
    first = (await client.get("/api/hub/info")).json()["hub_id"]
    second = (await client.get("/api/hub/info")).json()["hub_id"]
    assert first == second == legacy
    async with SessionLocal() as session:
        keys = set((await session.execute(select(Setting.key))).scalars())
    assert "hub_id" in keys and "_hub_id" not in keys


async def test_pair_code_payload_round_trip(client, owner, monkeypatch):
    s = get_settings()
    monkeypatch.setattr(s, "farmeez_hosts", "farm.test, 192.0.2.5")
    monkeypatch.setattr(s, "caddy_root_ca", str(FIXTURES / "ca.pem"))
    code = await _new_code(client, {**owner, "X-Forwarded-Host": "farm.test"})
    assert len(code["code"]) == 8
    assert set(code["code"]) <= set(pairing.CODE_ALPHABET)
    assert code["qr_svg"].startswith("data:image/svg+xml")
    payload = pairing.decode_qr_payload(code["qr"])
    assert payload["v"] == 1 and payload["pc"] == code["code"]
    assert payload["hub"] == "https://farm.test"
    assert payload["ca"] == hashlib.sha256((FIXTURES / "ca.der").read_bytes()).hexdigest()
    info = (await client.get("/api/hub/info")).json()
    assert payload["hid"] == info["hub_id"]
    # An untrusted forwarded host is ignored; the first configured host wins.
    evil = await _new_code(client, {**owner, "X-Forwarded-Host": "evil.example"})
    assert pairing.decode_qr_payload(evil["qr"])["hub"] == "https://farm.test"


async def test_pair_code_single_use_and_device_token(client, owner):
    code = await _new_code(client, owner)
    r = await _pair(client, code["code"])
    assert r.status_code == 200, r.text
    body = r.json()
    assert body["user"]["role"] == "owner" and body["hub_id"]
    device_id = body["device_id"]
    claims = jwt.decode(body["token"], get_settings().secret_key, algorithms=["HS256"])
    assert claims["typ"] == "device" and claims["did"] == device_id
    assert claims["sub"] == body["user"]["id"]
    assert claims["exp"] - claims["iat"] == pytest.approx(365 * 24 * 3600, abs=5)
    me = await client.get("/api/auth/me", headers={"Authorization": f"Bearer {body['token']}"})
    assert me.status_code == 200 and me.json()["id"] == body["user"]["id"]

    # The same code cannot pair a second phone.
    again = await _pair(client, code["code"], device_name="Other phone")
    assert again.status_code == 401
    async with SessionLocal() as session:
        device = await session.get(SyncDevice, uuid.UUID(device_id))
        assert device is not None and device.revoked_at is None
        assert device.app_capabilities == ["tasks"]


async def test_device_token_cannot_create_pair_code(client, owner):
    code = await _new_code(client, owner)
    token = (await _pair(client, code["code"])).json()["token"]
    r = await client.post("/api/pair/codes", headers={"Authorization": f"Bearer {token}"})
    assert r.status_code == 401


async def test_code_expiry(client, owner):
    code = await _new_code(client, owner)
    async with SessionLocal() as session:
        row = await session.get(PairCode, pairing.code_hash(code["code"]))
        row.expires_at = datetime.now(UTC) - timedelta(seconds=1)
        await session.commit()
    assert (await _pair(client, code["code"])).status_code == 401


async def test_wrong_code_lockout_shares_login_lockout(client, owner):
    await login_throttle.reset_all()
    ip = {"X-Forwarded-For": "203.0.113.77"}
    try:
        for _ in range(auth_router.FREE_TRIES):
            r = await client.post(
                "/api/pair/complete",
                headers=ip,
                json={"code": "ZZZZZZZZ", "username": "farmowner", "password": "longpassword"},
            )
            assert r.status_code == 401
        r = await client.post(
            "/api/pair/complete",
            headers=ip,
            json={"code": "ZZZZZZZZ", "username": "farmowner", "password": "longpassword"},
        )
        assert r.status_code == 429 and int(r.headers["retry-after"]) > 0
        login = await client.post("/api/auth/login", json={"username": "farmowner", "password": "longpassword"})
        assert login.status_code == 429
    finally:
        await login_throttle.reset_all()


async def test_non_owner_refused_by_core_policy(client, owner):
    manager_password = uuid.uuid4().hex
    async with SessionLocal() as session:
        mgr = User(
            username="pairmanager",
            display_name="Pair Manager",
            role="manager",
            password_hash=hash_secret(manager_password),
        )
        session.add(mgr)
        await session.commit()
    code = await _new_code(client, owner)
    r = await _pair(client, code["code"], username="pairmanager", password=manager_password)
    assert r.status_code == 403
    # The refused attempt did not consume the code.
    assert (await _pair(client, code["code"])).status_code == 200


async def test_revoked_device_token_is_rejected(client, owner):
    code = await _new_code(client, owner)
    body = (await _pair(client, code["code"])).json()
    device_id = body["device_id"]
    token = {"Authorization": f"Bearer {body['token']}"}
    assert (await client.get("/api/auth/me", headers=token)).status_code == 200

    r = await client.post(f"/api/pair/devices/{device_id}/revoke", headers=owner)
    assert r.status_code == 200 and r.json()["revoked_at"]
    denied = await client.get("/api/auth/me", headers=token)
    assert denied.status_code == 401 and denied.json()["detail"] == "device_revoked"
    devices = (await client.get("/api/pair/devices", headers=owner)).json()
    assert any(d["id"] == device_id and d["revoked_at"] for d in devices)


async def test_last_seen_updates_at_most_once_per_minute(client, owner):
    code = await _new_code(client, owner)
    body = (await _pair(client, code["code"])).json()
    token = {"Authorization": f"Bearer {body['token']}"}
    async def read_last_seen():
        async with SessionLocal() as session:
            return (await session.get(SyncDevice, uuid.UUID(body["device_id"]))).last_seen_at

    await client.get("/api/auth/me", headers=token)
    first = await read_last_seen()
    await client.get("/api/auth/me", headers=token)
    assert await read_last_seen() == first  # within one minute: no write
    async with SessionLocal() as session:
        device = await session.get(SyncDevice, uuid.UUID(body["device_id"]))
        device.last_seen_at = datetime.now(UTC) - timedelta(minutes=2)
        await session.commit()
    await client.get("/api/auth/me", headers=token)
    assert await read_last_seen() > first


async def test_personal_qr_pairs_without_password(client, owner):
    """One-scan QR (21 Dec): the code names the person; no username/password typing."""
    code = await _new_code(client, owner)
    payload = pairing.decode_qr_payload(code["qr"])
    assert payload["p"] == 1 and payload["u"] == "Somchai"
    assert code["for_user_name"] == "Somchai"
    r = await client.post(
        "/api/pair/complete",
        json={
            "code": code["code"],
            "device_name": "Somchai's phone",
            "platform": "android",
            "app_version": "1.0.0",
        },
    )
    assert r.status_code == 200, r.text
    body = r.json()
    assert body["user"]["username"] == "farmowner" and body["user"]["role"] == "owner"
    me = await client.get("/api/auth/me", headers={"Authorization": f"Bearer {body['token']}"})
    assert me.status_code == 200 and me.json()["username"] == "farmowner"
    # A blank username behaves like an omitted one.
    code2 = await _new_code(client, owner)
    r2 = await client.post("/api/pair/complete", json={"code": code2["code"], "username": "", "device_name": "Second phone"})
    assert r2.status_code == 200 and r2.json()["user"]["username"] == "farmowner"


async def test_personal_qr_for_another_person_one_scan(client, owner):
    from app.auth import create_token

    async with SessionLocal() as session:
        helper = User(
            username=f"malee{uuid.uuid4().hex[:6]}", display_name="Malee Khamdee", nickname=None,
            role="worker", active=True, password_hash=hash_secret("x-password-1"), pin_hash=hash_secret("123456"),
        )
        session.add(helper)
        await session.commit()
        await session.refresh(helper)
        helper_id, helper_username = helper.id, helper.username
    r = await client.post("/api/pair/codes", headers=owner, json={"for_user_id": str(helper_id)})
    assert r.status_code == 201, r.text
    code = r.json()
    payload = pairing.decode_qr_payload(code["qr"])
    assert payload["p"] == 1 and payload["u"] == "Malee"  # first name, not the full name
    assert code["for_user_id"] == str(helper_id) and code["for_user_name"] == "Malee"
    done = await client.post(
        "/api/pair/complete",
        json={"code": code["code"], "device_name": "Malee's phone", "platform": "android", "app_version": "1.0.0"},
    )
    assert done.status_code == 200, done.text
    assert done.json()["user"]["username"] == helper_username and done.json()["user"]["role"] == "worker"
    # A helper cannot make a code for someone else.
    helper_token = create_token(await _helper_obj(helper_id))
    r = await client.post("/api/pair/codes", headers={"Authorization": f"Bearer {helper_token}"}, json={"for_user_id": str(helper_id)})
    assert r.status_code == 403


async def _helper_obj(user_id):
    async with SessionLocal() as session:
        return await session.get(User, user_id)


async def test_short_name_first_name_and_nickname(client, owner):
    r = await client.patch("/api/auth/me", headers=owner, json={"display_name": "Somchai Thongdee"})
    assert r.status_code == 200 and r.json()["display_name"] == "Somchai Thongdee"
    # No nickname yet: screens get the first name, the backend keeps the full name for records.
    assert r.json()["short_name"] == "Somchai"
    r = await client.patch("/api/auth/me", headers=owner, json={"nickname": "Chai"})
    assert r.status_code == 200 and r.json()["nickname"] == "Chai" and r.json()["short_name"] == "Chai"
    # Clearing the nickname falls back to the first name.
    r = await client.patch("/api/auth/me", headers=owner, json={"nickname": ""})
    assert r.status_code == 200 and r.json()["nickname"] is None and r.json()["short_name"] == "Somchai"
    # The login screen list carries the short name too.
    users = (await client.get("/api/auth/users", headers=owner)).json()
    assert any(u["username"] == "farmowner" and u["short_name"] == "Somchai" for u in users)
    # Restore the fixture name for other tests.
    await client.patch("/api/auth/me", headers=owner, json={"display_name": "Somchai"})
