"""H41/T7: one MQTT login per sensor, Mosquitto-compatible hashes and ACL files."""

import asyncio
import base64
import re
from pathlib import Path

from sqlalchemy import select

from app.config import get_settings
from app.db import SessionLocal
from app.models import SensorLogin
from app.services import sensor_logins

INGEST = {"X-Ingest-Key": "test-ingest"}

# Captured from eclipse-mosquitto:2.0.22 `mosquitto_passwd -b` for password
# "s3cretPass": testuser:$7$101$OEjseHdkN/2M66Mm$yG0...
MOSQ_SALT = base64.b64decode("OEjseHdkN/2M66Mm")
MOSQ_HASH = (
    "$7$101$OEjseHdkN/2M66Mm$"
    "yG0TIiFi8HHFQMayD2PQaxy8E0NL88fEYZxRXXiK2RezjCpkQuZ89kK14a8CLayN6xqaFvuXdXKqUi1EovHBRw=="
)


async def _reading(client, serial: str) -> None:
    r = await client.post(
        "/api/sensors", headers=INGEST, json={"serial": serial, "temp1_c": 25.5}
    )
    assert r.status_code == 201, r.text


def test_mosquitto_hash_matches_2_0_22_passwd_format():
    assert sensor_logins.mosquitto_hash("s3cretPass", MOSQ_SALT) == MOSQ_HASH
    hashed = sensor_logins.hash_password("another pass")
    assert re.fullmatch(r"\$7\$101\$[A-Za-z0-9+/]{16}\$[A-Za-z0-9+/]{86}==", hashed)
    assert "another pass" not in hashed
    # A fresh salt each time, so the same password hashes differently.
    assert sensor_logins.hash_password("same") != sensor_logins.hash_password("same")
    # The hash verifies with the standard library the way Mosquitto checks it.
    import hashlib

    salt_b64, digest_b64 = hashed.rsplit("$", 2)[-2:]
    salt = base64.b64decode(salt_b64)
    assert base64.b64encode(
        hashlib.pbkdf2_hmac("sha512", b"another pass", salt, 101, 64)
    ).decode() == digest_b64


def test_username_sanitization_and_safe_topic_serials():
    assert sensor_logins.make_username("POND1") == "sensor-POND1"
    weird = sensor_logins.make_username("pond 1")
    assert weird.startswith("sensor-pond_1_")
    assert re.fullmatch(r"[A-Za-z0-9_.-]{1,96}", weird)
    assert sensor_logins.make_username("pond 1") == weird
    assert sensor_logins.make_username("pond 2") != weird
    assert sensor_logins.make_username("a:b") != sensor_logins.make_username("a_b")
    for ok in ("POND1", "KIT-2_A.b", "sensor01"):
        assert sensor_logins.valid_serial(ok)
    for bad in ("", "a/b", "a+b", "a#b", "a b", "a\nb", "a:b", "$SYS", "เซนเซอร์"):
        assert not sensor_logins.valid_serial(bad), bad


async def test_make_login_returns_password_once_and_writes_broker_files(client, owner):
    serial = "LOGIN_A1"
    await _reading(client, serial)
    r = await client.post(f"/api/devices/{serial}/login", headers=owner, json={})
    assert r.status_code == 200, r.text
    body = r.json()
    assert body["serial"] == serial
    assert body["username"] == "sensor-LOGIN_A1"
    assert re.fullmatch(r"[A-Za-z0-9_-]{24}", body["password"])
    assert body["topic"] == "farm/LOGIN_A1/sensors"
    assert "password_hash" not in body

    async with SessionLocal() as session:
        row = await session.get(SensorLogin, serial)
        assert row is not None
        assert row.username == body["username"]
        assert row.password_hash.startswith("$7$101$")
        assert body["password"] not in row.password_hash and row.password_hash != body["password"]
        assert row.topic_root == "farm"
        stored_hash = row.password_hash

    auth_dir = Path(get_settings().mqtt_auth_dir)
    passwd = (auth_dir / "farmeez-api.passwd").read_text()
    acl = (auth_dir / "farmeez-api.acl").read_text()
    assert f"{body['username']}:{stored_hash}" in passwd
    assert body["password"] not in passwd
    assert f"user {body['username']}\ntopic write farm/{serial}/sensors\n" in acl
    block = acl.split(f"user {body['username']}\n", 1)[1].split("\n\n", 1)[0].strip()
    assert block == f"topic write farm/{serial}/sensors"

    devices = (await client.get("/api/devices", headers=owner)).json()
    dev = next(d for d in devices if d["serial"] == serial)
    assert dev["login_username"] == body["username"] and dev["login_created_at"]
    assert body["password"] not in str(devices) and stored_hash not in str(devices)

    # Asking again makes a new password; the old hash is gone and only one block stays.
    r2 = await client.post(f"/api/devices/{serial}/login", headers=owner, json={})
    assert r2.status_code == 200, r2.text
    body2 = r2.json()
    assert body2["password"] != body["password"]
    assert body2["username"] == body["username"]
    async with SessionLocal() as session:
        row = await session.get(SensorLogin, serial)
        assert row.password_hash != stored_hash
        new_hash = row.password_hash
    passwd = (auth_dir / "farmeez-api.passwd").read_text()
    acl = (auth_dir / "farmeez-api.acl").read_text()
    assert f"{body['username']}:{new_hash}" in passwd
    assert stored_hash not in passwd and body["password"] not in passwd
    assert acl.count(f"user {body['username']}\n") == 1


async def test_concurrent_create_login_writes_both_rows(client, owner):
    """P1 race fix: two logins started at once must both reach the auth files.

    With the commit outside the refresh lock, the second login's fragment
    write could see only its own row, dropping the first login.
    """
    import asyncio

    from app.db import SessionLocal
    from app.models import User
    from app.services import sensor_logins

    for serial in ("RACE_A1", "RACE_B1"):
        await _reading(client, serial)
    async with SessionLocal() as session:
        actor = (await session.execute(select(User).limit(1))).scalar_one()

    sessions = []
    for _ in range(2):
        cm = SessionLocal()
        sessions.append((cm, await cm.__aenter__()))
    try:

        # Delay session 1's commit so, with the buggy order (commit outside
        # the refresh lock), task 2's fragment write sees only its own row.
        orig_commit = sessions[0][1].commit

        async def slow_commit():
            await asyncio.sleep(0.3)
            await orig_commit()

        sessions[0][1].commit = slow_commit
        tasks = [
            asyncio.create_task(sensor_logins.create_login(sessions[0][1], "RACE_A1", actor)),
            asyncio.create_task(sensor_logins.create_login(sessions[1][1], "RACE_B1", actor)),
        ]
        await asyncio.gather(*tasks)
    finally:
        for cm, session in sessions:
            await cm.__aexit__(None, None, None)

    auth_dir = Path(get_settings().mqtt_auth_dir)
    passwd = (auth_dir / "farmeez-api.passwd").read_text()
    assert "sensor-RACE_A1:" in passwd
    assert "sensor-RACE_B1:" in passwd


async def test_two_sensor_logins_only_get_their_own_topic(client, owner):
    for serial in ("ISO_A1", "ISO_B1"):
        await _reading(client, serial)
    a = (await client.post("/api/devices/ISO_A1/login", headers=owner, json={})).json()
    b = (await client.post("/api/devices/ISO_B1/login", headers=owner, json={})).json()
    acl = (Path(get_settings().mqtt_auth_dir) / "farmeez-api.acl").read_text()

    def block(user: str) -> str:
        return acl.split(f"user {user}\n", 1)[1].split("\n\n", 1)[0].strip()

    assert block(a["username"]) == "topic write farm/ISO_A1/sensors"
    assert block(b["username"]) == "topic write farm/ISO_B1/sensors"
    assert "ISO_B1" not in block(a["username"]) and "ISO_A1" not in block(b["username"])
    # Shared logins are handled by the entrypoint and are not in the Hub fragment.
    assert "farmeez-api" not in acl and "devices" not in acl


async def test_two_login_requests_at_once_leave_one_active_login(client, owner):
    serial = "RACE_KIT1"
    await _reading(client, serial)
    first, second = await asyncio.gather(
        client.post(f"/api/devices/{serial}/login", headers=owner, json={}),
        client.post(f"/api/devices/{serial}/login", headers=owner, json={}),
    )
    assert (first.status_code, second.status_code) == (200, 200), (first.text, second.text)
    assert first.json()["password"] != second.json()["password"]
    async with SessionLocal() as session:
        rows = list((await session.execute(
            select(SensorLogin).where(SensorLogin.device_serial == serial)
        )).scalars())
        assert len(rows) == 1
        final_hash = rows[0].password_hash
    auth_dir = Path(get_settings().mqtt_auth_dir)
    passwd = (auth_dir / "farmeez-api.passwd").read_text()
    acl = (auth_dir / "farmeez-api.acl").read_text()
    assert passwd.count(f"sensor-{serial}:") == 1
    assert f"sensor-{serial}:{final_hash}" in passwd
    assert acl.count(f"user sensor-{serial}\n") == 1


async def test_two_sensors_created_at_once_both_reach_the_files(client, owner):
    for serial in ("PAR_A1", "PAR_B1"):
        await _reading(client, serial)
    a, b = await asyncio.gather(
        client.post("/api/devices/PAR_A1/login", headers=owner, json={}),
        client.post("/api/devices/PAR_B1/login", headers=owner, json={}),
    )
    assert (a.status_code, b.status_code) == (200, 200)
    auth_dir = Path(get_settings().mqtt_auth_dir)
    passwd = (auth_dir / "farmeez-api.passwd").read_text()
    acl = (auth_dir / "farmeez-api.acl").read_text()
    for body in (a.json(), b.json()):
        assert f"{body['username']}:" in passwd
        assert f"user {body['username']}\ntopic write farm/{body['serial']}/sensors\n" in acl


async def test_login_action_requires_manager_and_a_real_safe_serial(client, owner, worker):
    r = await client.post("/api/devices/NOSUCH_KIT/login", headers=owner, json={})
    assert r.status_code == 404

    await _reading(client, "ROLE_KIT")
    r = await client.post("/api/devices/ROLE_KIT/login", headers=worker["headers"], json={})
    assert r.status_code == 403
    r = await client.post("/api/devices/ROLE_KIT/login", json={})
    assert r.status_code == 401

    # A serial with a character unsafe in a topic is refused before any file changes.
    await _reading(client, "BAD KIT")
    auth_dir = Path(get_settings().mqtt_auth_dir)
    before = {
        p.name: p.read_bytes() for p in auth_dir.glob("*") if p.is_file()
    } if auth_dir.exists() else {}
    r = await client.post("/api/devices/BAD%20KIT/login", headers=owner, json={})
    assert r.status_code == 422 and "serial" in r.text
    async with SessionLocal() as session:
        assert await session.get(SensorLogin, "BAD KIT") is None
    after = {
        p.name: p.read_bytes() for p in auth_dir.glob("*") if p.is_file()
    } if auth_dir.exists() else {}
    assert before == after
    devices = (await client.get("/api/devices", headers=owner)).json()
    bad = next(d for d in devices if d["serial"] == "BAD KIT")
    assert bad["login_username"] is None
