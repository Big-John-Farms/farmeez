"""H46 rough conditions: clear owner sentences and clock-safe sessions.

Drills on throwaway Hubs found three failures these tests pin down:
- a full disk returned raw 500 "Internal Server Error" (DB, photo or backup);
- a missing backup target was created on the wrong disk and reported success;
- a Hub clock set back a day rejected every open session and paired phone token,
  and backup age showed negative hours.
"""

from __future__ import annotations

import errno
import os
import uuid
from datetime import UTC, datetime, timedelta
from pathlib import Path

import jwt
from sqlalchemy.exc import DBAPIError

from app.config import get_settings
from app.db import SessionLocal
from app.routers import records
from app.services import backups, settings_store
from app.storage_errors import (
    BACKUP_DISK_FULL,
    BACKUP_GENERIC,
    BACKUP_NOT_CONNECTED,
    BACKUP_READ_ONLY,
    HUB_DISK_FULL,
    HUB_GENERIC,
)


async def test_photo_upload_full_disk_returns_one_clear_sentence(client, owner, monkeypatch):
    def full(*_args, **_kwargs):
        raise OSError(errno.ENOSPC, "No space left on device")

    monkeypatch.setattr(records, "save_photo", full)
    r = await client.post(
        "/api/photos",
        headers=owner,
        files={"file": ("full.jpg", b"fake-image-bytes", "image/jpeg")},
    )
    assert r.status_code == 507, r.text
    assert r.json() == {"detail": HUB_DISK_FULL}
    assert "No space" not in r.text and "Traceback" not in r.text


async def test_database_full_disk_returns_one_clear_sentence(client, owner, monkeypatch):
    class BrokenSessionFactory:
        def __call__(self):
            raise DBAPIError(
                "INSERT INTO areas ...",
                {},
                Exception('could not extend file "base/16384/16548": No space left on device'),
            )

    monkeypatch.setattr(records, "SessionLocal", BrokenSessionFactory())
    r = await client.post("/api/areas", headers=owner, json={"name": "Full disk area"})
    assert r.status_code == 507, r.text
    assert r.json() == {"detail": HUB_DISK_FULL}

    class OtherFailure(BrokenSessionFactory):
        def __call__(self):
            raise DBAPIError("SELECT 1", {}, Exception("unexpected database fault"))

    monkeypatch.setattr(records, "SessionLocal", OtherFailure())
    r = await client.post("/api/areas", headers=owner, json={"name": "Other fault area"})
    assert r.status_code == 500, r.text
    assert r.json() == {"detail": HUB_GENERIC}
    assert "unexpected database fault" not in r.text


async def test_backup_missing_share_is_refused_not_created_locally(client, owner, monkeypatch, tmp_path):
    missing = tmp_path / "share-is-gone"
    monkeypatch.setattr(get_settings(), "backup_dir", str(missing))
    r = await client.post("/api/backups/run", headers=owner)
    assert r.status_code == 200, r.text
    body = r.json()
    assert body["ok"] is False
    assert body["error"] == BACKUP_NOT_CONNECTED
    assert not missing.exists(), "a missing backup mount must not be recreated on the Hub disk"

    status = (await client.get("/api/backups", headers=owner)).json()
    assert status["last"]["ok"] is False and status["last"]["error"] == BACKUP_NOT_CONNECTED


async def test_backup_full_or_read_only_share_gives_clear_sentence(client, owner, monkeypatch, tmp_path):
    # Portable fake pg_dump: no shell script or PATH assumptions on Windows.
    class _FakeProc:
        returncode = 0
        async def communicate(self):
            return b"", b""

    async def _fake_exec(*args, **kwargs):
        for a in args:
            if isinstance(a, str) and a.startswith("--file="):
                Path(a[len("--file="):]).write_bytes(b"PGDMP")
        return _FakeProc()

    monkeypatch.setattr(backups.asyncio, "create_subprocess_exec", _fake_exec)

    cases = [
        (OSError(errno.ENOSPC, "No space left on device"), BACKUP_DISK_FULL),
        # Permission denied is ambiguous (not always read-only) -> not-connected sentence.
        (PermissionError(errno.EACCES, "Permission denied"), BACKUP_NOT_CONNECTED),
        (OSError(errno.EROFS, "Read-only file system"), BACKUP_READ_ONLY),
        (OSError(errno.EIO, "Input/output error"), BACKUP_NOT_CONNECTED),
        (OSError(errno.ESTALE, "Stale file handle"), BACKUP_NOT_CONNECTED),
        # Unknown/unmatched errors must not leak raw internals.
        (RuntimeError("pg_dump failed: secret-details"), BACKUP_GENERIC),
    ]
    for exc, sentence in cases:
        def fail(*_args, _exc=exc, **_kwargs):
            raise _exc

        monkeypatch.setattr(backups, "_write_archive", fail)
        r = await client.post("/api/backups/run", headers=owner)
        assert r.status_code == 200, r.text
        body = r.json()
        assert body["ok"] is False, body
        assert body["error"] == sentence, body
        status = (await client.get("/api/backups", headers=owner)).json()
        assert status["last"]["error"] == sentence


async def test_clock_back_one_day_keeps_open_sessions_and_phone_tokens(client, owner):
    settings = get_settings()
    me = (await client.get("/api/auth/me", headers=owner)).json()
    now = datetime.now(UTC)
    future_iat = now + timedelta(days=1)
    owner_token = jwt.encode(
        {
            "sub": me["id"],
            "role": "owner",
            "tv": 0,
            "iat": future_iat,
            "exp": now + timedelta(days=30),
        },
        settings.secret_key,
        algorithm="HS256",
    )
    r = await client.get("/api/auth/me", headers={"Authorization": f"Bearer {owner_token}"})
    assert r.status_code == 200, r.text

    # Real expiry still applies.
    expired = jwt.encode(
        {
            "sub": me["id"],
            "role": "owner",
            "tv": 0,
            "iat": now - timedelta(days=31),
            "exp": now - timedelta(days=1),
        },
        settings.secret_key,
        algorithm="HS256",
    )
    r = await client.get("/api/auth/me", headers={"Authorization": f"Bearer {expired}"})
    assert r.status_code == 401

    # A phone paired before the clock moved back still syncs with its token.
    code = (await client.post("/api/pair/codes", headers=owner)).json()["code"]
    paired = await client.post(
        "/api/pair/complete",
        json={"code": code, "device_name": "Clock drill phone", "platform": "android"},
    )
    assert paired.status_code == 200, paired.text
    device = paired.json()
    device_token = jwt.encode(
        {
            "sub": device["user"]["id"],
            "did": device["device_id"],
            "typ": "device",
            "tv": 0,
            "iat": future_iat,
            "exp": now + timedelta(days=365),
        },
        settings.secret_key,
        algorithm="HS256",
    )
    r = await client.get(
        "/api/sync/pull?since=0&limit=5",
        headers={"Authorization": f"Bearer {device_token}"},
    )
    assert r.status_code == 200, r.text


async def test_clock_back_one_day_never_shows_negative_backup_age(client, owner):
    now = datetime.now(UTC)
    future = {"at": (now + timedelta(days=1)).isoformat(), "ok": True, "file": "future.tar.gz"}
    async with SessionLocal() as session:
        previous = await settings_store.get(session, "_last_good_backup")
        await settings_store.put(session, "_last_good_backup", future)
        await session.commit()
    try:
        health = (await client.get("/api/health")).json()
        assert health["backup_age_hours"] == 0.0
        status = (await client.get("/api/backups", headers=owner)).json()
        assert status["age_hours"] == 0.0
        assert status["stale_after_48h"] is False
        inventory = (await client.get("/api/backups/inventory", headers=owner)).json()
        assert inventory["recovery"]["backup_age_hours"] == 0.0
        assert inventory["backup"]["age_hours"] == 0.0
    finally:
        async with SessionLocal() as session:
            await settings_store.put(session, "_last_good_backup", previous)
            await session.commit()
