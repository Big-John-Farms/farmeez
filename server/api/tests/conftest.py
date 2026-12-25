"""Tests run against a real PostgreSQL database named by TEST_DATABASE_URL.

The core suite runs with no extension installed.
"""

import shutil
import io
import os
import subprocess
import sys
import tempfile
from pathlib import Path

import pytest
from sqlalchemy import text

_tmp = tempfile.mkdtemp(prefix="farmeez-test-")
os.environ.setdefault(
    "TEST_DATABASE_URL", "postgresql+asyncpg://farmeez:farmeez@/farmeez_test?host=/tmp/pg&port=55432"
)
os.environ["DATABASE_URL"] = os.environ["TEST_DATABASE_URL"]
os.environ["MQTT_ENABLED"] = "false"
os.environ["SCHEDULER_ENABLED"] = "false"
os.environ["SECRET_KEY"] = "test-secret-key-that-is-long-enough-123"
os.environ["INGEST_KEY"] = "test-ingest"
os.environ["DATA_DIR"] = os.path.join(_tmp, "data")
os.environ["BACKUP_DIR"] = os.path.join(_tmp, "backups")
os.makedirs(os.environ["BACKUP_DIR"], exist_ok=True)
os.environ["MQTT_AUTH_DIR"] = os.path.join(_tmp, "mqtt-auth")


import httpx  # noqa: E402
from PIL import Image  # noqa: E402

from app import models  # noqa: E402,F401
from app.db import Base, engine  # noqa: E402
from app.main import app  # noqa: E402

API_DIR = Path(__file__).resolve().parents[1]
ALEMBIC = os.environ.get("ALEMBIC_BIN") or shutil.which("alembic") or str(Path(sys.executable).with_name("alembic"))


def run_alembic(*args: str) -> None:
    env = dict(os.environ)
    env["DATABASE_URL"] = os.environ["TEST_DATABASE_URL"]
    subprocess.run(
        [ALEMBIC, *args],
        cwd=API_DIR,
        env=env,
        check=True,
        capture_output=True,
        text=True,
    )


@pytest.fixture(scope="session", autouse=True)
async def schema():
    async with engine.begin() as conn:
        await conn.execute(text("DROP SCHEMA public CASCADE"))
        await conn.execute(text("CREATE SCHEMA public"))
    await engine.dispose()
    run_alembic("upgrade", "head")
    yield
    await engine.dispose()


@pytest.fixture(scope="session")
async def client():
    transport = httpx.ASGITransport(app=app)
    async with httpx.AsyncClient(transport=transport, base_url="https://farm.test") as c:
        yield c


@pytest.fixture(scope="session")
async def owner(client):
    r = await client.post(
        "/api/setup",
        json={"farm_name": "Test Farm", "username": "farmowner", "display_name": "Somchai", "password": "longpassword"},
    )
    assert r.status_code == 200, r.text
    return {"Authorization": f"Bearer {r.json()['token']}"}


def jpeg_bytes() -> bytes:
    buf = io.BytesIO()
    Image.new("RGB", (3000, 2000), (40, 160, 60)).save(buf, "JPEG")
    return buf.getvalue()


@pytest.fixture
async def worker(client, owner):
    """A signed-in helper (worker role) with its own headers."""
    import uuid

    name = f"worker{uuid.uuid4().hex[:6]}"
    r = await client.post(
        "/api/users", headers=owner,
        json={"username": name, "display_name": "Helper", "role": "worker", "pin": "123412"},
    )
    assert r.status_code == 201, r.text
    r = await client.post("/api/auth/login", json={"username": name, "pin": "123412"})
    assert r.status_code == 200, r.text
    return {"headers": {"Authorization": f"Bearer {r.json()['token']}"}, "id": r.json()["user"]["id"]}
