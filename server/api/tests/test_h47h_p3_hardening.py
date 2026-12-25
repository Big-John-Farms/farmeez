"""H47h P3 hardening: backup filename backslashes, SECRET_KEY default, throttle cleanup."""

import uuid
from datetime import UTC, datetime, timedelta

import pytest
from sqlalchemy import select, update

from app.config import Settings, check_secret_key
from app.db import SessionLocal
from app.models import LoginThrottle
from app.services import backups, login_throttle


def test_backup_filename_rejects_path_parts_including_backslash():
    assert backups.is_backup_filename("farmeez-2026-12-23-1200.tar.gz")
    for name in [
        "..\\x.tar.gz",
        "sub\\x.tar.gz",
        "x\\y.tar.gz",
        "../x.tar.gz",
        "/etc/x.tar.gz",
        "sub/x.tar.gz",
        "x.zip",
        "",
        ".",
    ]:
        assert not backups.is_backup_filename(name), name


async def test_restore_check_rejects_a_backslash_filename(client, owner):
    r = await client.post("/api/backups/restore-check", headers=owner, json={"file": "..\\x.tar.gz"})
    assert r.status_code == 422, (r.status_code, r.text)


def test_secret_key_default_is_refused_outside_an_explicit_test_flag(monkeypatch):
    monkeypatch.setenv("SECRET_KEY", "change-me")
    monkeypatch.delenv("FARMEEZ_ALLOW_INSECURE_SECRET", raising=False)
    with pytest.raises(RuntimeError):
        check_secret_key(Settings())
    monkeypatch.setenv("SECRET_KEY", "")
    with pytest.raises(RuntimeError):
        check_secret_key(Settings())
    monkeypatch.setenv("SECRET_KEY", "a-real-private-secret")
    check_secret_key(Settings())
    monkeypatch.setenv("SECRET_KEY", "change-me")
    monkeypatch.setenv("FARMEEZ_ALLOW_INSECURE_SECRET", "1")
    check_secret_key(Settings())


async def test_throttle_prunes_idle_rows_but_keeps_active_locks():
    await login_throttle.reset_all()
    now = datetime.now(UTC)
    stale = f"stale{uuid.uuid4().hex[:8]}"
    locked = f"locked{uuid.uuid4().hex[:8]}"
    fresh = f"fresh{uuid.uuid4().hex[:8]}"
    try:
        async with SessionLocal() as s:
            s.add_all(
                [
                    LoginThrottle(key=stale, failures=2, locked_until=None),
                    LoginThrottle(key=locked, failures=6, locked_until=now + timedelta(minutes=30)),
                    LoginThrottle(key=fresh, failures=1, locked_until=None),
                ]
            )
            await s.commit()
            old = now - timedelta(days=2)
            await s.execute(
                update(LoginThrottle).where(LoginThrottle.key.in_([stale, locked])).values(updated_at=old)
            )
            await s.execute(
                update(LoginThrottle)
                .where(LoginThrottle.key == fresh)
                .values(updated_at=now - timedelta(hours=1))
            )
            await s.commit()
        await login_throttle.record_failure(f"probe{uuid.uuid4().hex[:8]}")
        async with SessionLocal() as s:
            keys = set(
                (
                    await s.execute(
                        select(LoginThrottle.key).where(LoginThrottle.key.in_([stale, locked, fresh]))
                    )
                ).scalars()
            )
        assert keys == {locked, fresh}
    finally:
        await login_throttle.reset_all()
