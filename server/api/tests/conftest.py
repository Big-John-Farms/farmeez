"""Tests run against a real PostgreSQL database named by TEST_DATABASE_URL."""

import io
import os
import tempfile

import pytest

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

import httpx  # noqa: E402
from PIL import Image  # noqa: E402

from app import models  # noqa: E402,F401
from app.db import Base, engine  # noqa: E402
from app.main import app  # noqa: E402


@pytest.fixture(scope="session", autouse=True)
async def schema():
    async with engine.begin() as conn:
        await conn.run_sync(Base.metadata.drop_all)
        await conn.run_sync(Base.metadata.create_all)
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
        json={"farm_name": "Test Farm", "username": "owner", "display_name": "Farm Owner", "password": "longpassword"},
    )
    assert r.status_code == 200, r.text
    return {"Authorization": f"Bearer {r.json()['token']}"}


@pytest.fixture(scope="session")
async def worker(client, owner):
    r = await client.post(
        "/api/users",
        headers=owner,
        json={"username": "somchai", "display_name": "Somchai", "role": "worker", "pin": "123412"},
    )
    assert r.status_code == 201, r.text
    r = await client.post("/api/auth/login", json={"username": "somchai", "pin": "123412"})
    assert r.status_code == 200, r.text
    return {"headers": {"Authorization": f"Bearer {r.json()['token']}"}, "id": r.json()["user"]["id"]}


def jpeg_bytes() -> bytes:
    buf = io.BytesIO()
    Image.new("RGB", (3000, 2000), (40, 160, 60)).save(buf, "JPEG")
    return buf.getvalue()
