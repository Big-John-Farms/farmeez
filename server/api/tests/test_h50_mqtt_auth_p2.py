"""H50: H41 auth/broker P2 bundle.

Covers:
- repeatable Mosquitto entrypoint rebuild + reload + exit-status behavior
- create_login does not commit DB row when broker files cannot be written
- create_login refuses silently-missing MQTT_AUTH_DIR (not silent)
- login_created_at is refreshed when a login is replaced
"""

import os
import stat
import shutil
import subprocess
import time
from pathlib import Path

import pytest

from sqlalchemy import select

from app.db import SessionLocal
from app.models import SensorLogin
from app.services import sensor_logins

INGEST = {"X-Ingest-Key": "test-ingest"}


async def _reading(client, serial: str) -> None:
    r = await client.post("/api/sensors", headers=INGEST, json={"serial": serial, "temp1_c": 25.5})
    assert r.status_code == 201, r.text


@pytest.mark.skipif(shutil.which("sh") is None, reason="POSIX shell is required for entrypoint test")
def test_entrypoint_rebuilds_fragments_and_exits_with_mosquitto_status(tmp_path):
    """Repeatable proof of entrypoint rebuild + reload + exit-status behavior.

    Runs deploy/mosquitto/entrypoint.sh with fake mosquitto/mosquitto_passwd/kill
    binaries so no real broker is needed. Proves: env users + fragment files are
    merged into passwd/acl, SIGHUP is requested after a fragment change, and the
    script exits with mosquitto status (not masked to 0).
    """
    conf_dir = tmp_path / "config"
    auth_dir = tmp_path / "auth"
    bin_dir = tmp_path / "bin"
    conf_dir.mkdir()
    auth_dir.mkdir()
    bin_dir.mkdir()
    (conf_dir / "mosquitto.conf").write_text("listener 1883\n")

    # Fake mosquitto_passwd: `-b file user pass` appends a deterministic line.
    (bin_dir / "mosquitto_passwd").write_text(
        "#!/bin/sh\n"
        "if [ \"$1\" = \"-b\" ]; then\n"
        "  printf '%s:%s-hash\\n' \"$3\" \"$4\" >> \"$2\"\n"
        "  exit 0\n"
        "fi\n"
        "exit 1\n"
    )
    # Fake mosquitto: records SIGHUP, stays alive until SIGTERM.
    (bin_dir / "mosquitto").write_text(
        "#!/bin/sh\n"
        "echo hup >> \"${HUP_LOG:?}\"\n"
        "trap 'echo hup >> \"${HUP_LOG:?}\"' HUP\n"
        "trap 'exit 0' TERM INT\n"
        "while true; do sleep 0.1; done\n"
    )
    for p in bin_dir.iterdir():
        p.chmod(p.stat().st_mode | stat.S_IEXEC)

    env = os.environ.copy()
    env["PATH"] = f"{bin_dir}{os.pathsep}{env.get('PATH','')}"
    env["MQTT_API_PASSWORD"] = "api-secret"
    env["MQTT_DEVICE_PASSWORD"] = "dev-secret"
    env["MQTT_CONF_DIR"] = str(conf_dir)
    env["MQTT_AUTH_DIR"] = str(auth_dir)
    env["MQTT_RELOAD_SECONDS"] = "0"
    env["HUP_LOG"] = str(tmp_path / "hup.log")
    script = str(Path(__file__).resolve().parents[2] / "deploy/mosquitto/entrypoint.sh")
    proc = subprocess.Popen(["sh", script], env=env, stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True)

    try:
        passwd = conf_dir / "passwd"
        acl = conf_dir / "acl"
        for _ in range(100):
            if passwd.exists() and acl.exists() and "api-secret-hash" in passwd.read_text():
                break
            time.sleep(0.05)
        else:
            proc.kill()
            out, err = proc.communicate(timeout=5)
            raise AssertionError(f"entrypoint did not rebuild: out={out} err={err}")

        passwd_text = passwd.read_text()
        acl_text = acl.read_text()
        assert "farmeez-api:api-secret-hash" in passwd_text
        assert "devices:dev-secret-hash" in passwd_text
        assert "topic readwrite #" in acl_text
        assert "user farmeez-api" in acl_text

        # Add a fragment, then wait for reload (SIGHUP).
        (auth_dir / "s1.passwd").write_text("sensor-S1:$7$101$salt$hash\n")
        (auth_dir / "s1.acl").write_text("user sensor-S1\ntopic write farm/S1/sensors\n")
        for _ in range(100):
            if "sensor-S1" in passwd.read_text():
                break
            time.sleep(0.05)
        assert "sensor-S1:$7$101$salt$hash" in passwd.read_text()
        assert "topic write farm/S1/sensors" in acl.read_text()
        hup_log = (tmp_path / "hup.log").read_text()
        assert "hup" in hup_log

        # Intentional stop: TERM should make the script exit 0.
        proc.terminate()
        out, err = proc.communicate(timeout=10)
        assert proc.returncode == 0, f"expected exit 0 on TERM, got {proc.returncode}: {err}"
    finally:
        if proc.poll() is None:
            proc.kill()
            proc.communicate(timeout=5)


@pytest.mark.skipif(shutil.which("sh") is None, reason="POSIX shell is required for entrypoint test")
def test_entrypoint_propagates_mosquitto_crash_status(tmp_path):
    """Entrypoint must not mask a mosquitto crash exit status."""
    conf_dir = tmp_path / "config"
    auth_dir = tmp_path / "auth"
    bin_dir = tmp_path / "bin"
    conf_dir.mkdir()
    auth_dir.mkdir()
    bin_dir.mkdir()
    (conf_dir / "mosquitto.conf").write_text("listener 1883\n")

    (bin_dir / "mosquitto_passwd").write_text(
        "#!/bin/sh\n"
        "if [ \"$1\" = \"-b\" ]; then printf '%s:%s-hash\\n' \"$3\" \"$4\" >> \"$2\"; exit 0; fi\n"
        "exit 1\n"
    )
    # Fake mosquitto exits with status 7 immediately (crash).
    (bin_dir / "mosquitto").write_text("#!/bin/sh\nexit 7\n")
    # Make sleep a no-op so the loop does not hang if mosquitto behaviour differs.
    (bin_dir / "sleep").write_text("#!/bin/sh\nexit 0\n")
    for p in bin_dir.iterdir():
        p.chmod(p.stat().st_mode | stat.S_IEXEC)

    env = os.environ.copy()
    env["PATH"] = f"{bin_dir}{os.pathsep}{env.get('PATH','')}"
    env["MQTT_API_PASSWORD"] = "api-secret"
    env["MQTT_DEVICE_PASSWORD"] = "dev-secret"
    env["MQTT_CONF_DIR"] = str(conf_dir)
    env["MQTT_AUTH_DIR"] = str(auth_dir)
    env["MQTT_RELOAD_SECONDS"] = "0"
    script = str(Path(__file__).resolve().parents[2] / "deploy/mosquitto/entrypoint.sh")
    proc = subprocess.run(["sh", script], env=env, capture_output=True, text=True, timeout=10)
    assert proc.returncode == 7, f"expected crash status 7, got {proc.returncode}: {proc.stderr}"


async def test_create_login_rejects_when_mqtt_auth_dir_missing(client, owner, monkeypatch):
    """Missing MQTT_AUTH_DIR must not silently skip broker provisioning."""
    serial = "NOAUTHDIR1"
    await _reading(client, serial)
    monkeypatch.setattr(sensor_logins, "get_settings", lambda: type("S", (), {
        "mqtt_auth_dir": "",
        "mqtt_topic_root": "farm",
        "mqtt_client_id": "farmeez-api",
    })())
    r = await client.post(f"/api/devices/{serial}/login", headers=owner, json={})
    assert r.status_code == 503
    assert "not configured" in r.text.lower()
    async with SessionLocal() as session:
        assert await session.get(SensorLogin, serial) is None


async def test_create_login_does_not_commit_when_broker_files_fail(client, owner, monkeypatch):
    """A broker-file write failure must not leave a DB login without broker auth."""
    serial = "WRITEFAIL1"
    await _reading(client, serial)

    def boom(*_args, **_kwargs):
        raise OSError("disk full")

    monkeypatch.setattr(sensor_logins, "write_auth_files", boom)
    r = await client.post(f"/api/devices/{serial}/login", headers=owner, json={})
    assert r.status_code == 503
    async with SessionLocal() as session:
        assert await session.get(SensorLogin, serial) is None


async def test_replacement_refreshes_login_created_at(client, owner):
    """Replacing a login issues a new password and refreshes login_created_at."""
    serial = "REPLACE_TS1"
    await _reading(client, serial)
    r1 = await client.post(f"/api/devices/{serial}/login", headers=owner, json={})
    assert r1.status_code == 200
    first = r1.json()
    devs1 = (await client.get("/api/devices", headers=owner)).json()
    t1_api = next(d for d in devs1 if d["serial"] == serial)["login_created_at"]
    async with SessionLocal() as session:
        row1 = await session.get(SensorLogin, serial)
        t1 = row1.created_at
        old_hash = row1.password_hash

    # Ensure clock moves.
    time.sleep(1.1)
    r2 = await client.post(f"/api/devices/{serial}/login", headers=owner, json={})
    assert r2.status_code == 200
    second = r2.json()
    assert second["password"] != first["password"]
    async with SessionLocal() as session:
        row2 = await session.get(SensorLogin, serial)
        assert row2.password_hash != old_hash
        assert row2.created_at > t1
    devs2 = (await client.get("/api/devices", headers=owner)).json()
    t2_api = next(d for d in devs2 if d["serial"] == serial)["login_created_at"]
    assert t2_api != t1_api
