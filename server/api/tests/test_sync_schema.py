"""WP-H2: sync schema migration, rev triggers and join-table touch."""

import asyncio
import os
import subprocess
import sys
import uuid
from datetime import UTC, datetime
from pathlib import Path

import asyncpg
import pytest
from sqlalchemy import select
from sqlalchemy.engine import make_url

from app.db import SessionLocal
from app.models import Area, Asset, Log, log_assets
from app.services.sync import touch

API_DIR = Path(__file__).resolve().parents[1]
ALEMBIC = str(Path(sys.executable).with_name("alembic"))


def _run_alembic(db_url: str, *args: str) -> None:
    env = dict(os.environ)
    env["DATABASE_URL"] = db_url
    proc = subprocess.run(
        [ALEMBIC, *args],
        cwd=API_DIR,
        env=env,
        capture_output=True,
        text=True,
    )
    if proc.returncode:
        raise RuntimeError(f"alembic {' '.join(args)} failed:\n{proc.stdout}\n{proc.stderr}")


def _urls() -> tuple[str, str]:
    url = make_url(os.environ["TEST_DATABASE_URL"])
    admin = url.set(drivername="postgresql", database="postgres").render_as_string(hide_password=False)
    return admin, url.render_as_string(hide_password=False)


async def _create_temp_db(name: str) -> None:
    admin, _ = _urls()
    conn = await asyncpg.connect(admin)
    try:
        await conn.execute(f'CREATE DATABASE "{name}"')
    finally:
        await conn.close()


async def _drop_temp_db(name: str) -> None:
    admin, _ = _urls()
    conn = await asyncpg.connect(admin)
    try:
        await conn.execute(f'DROP DATABASE IF EXISTS "{name}" WITH (FORCE)')
    finally:
        await conn.close()


def _db_url_for(name: str) -> str:
    _, base = _urls()
    return make_url(base).set(database=name).render_as_string(hide_password=False)


def _asyncpg_dsn(name: str) -> str:
    _, base = _urls()
    return make_url(base).set(drivername="postgresql", database=name).render_as_string(hide_password=False)


async def test_migration_upgrade_downgrade_upgrade_with_sample_rows():
    name = f"farmeez_mig_{uuid.uuid4().hex[:10]}"
    await _create_temp_db(name)
    db_url = _db_url_for(name)
    dsn = _asyncpg_dsn(name)
    try:
        _run_alembic(db_url, "upgrade", "25d15f1d8bc1")

        area_id = uuid.uuid4()
        owner_id = uuid.uuid4()
        photo_id = uuid.uuid4()
        asset_id = uuid.uuid4()
        log_id = uuid.uuid4()
        asset_updated_at = datetime(2025, 6, 1, 12, 0, tzinfo=UTC)

        conn = await asyncpg.connect(dsn)
        await conn.execute("INSERT INTO areas (id, name, active) VALUES ($1, 'Field', true)", area_id)
        await conn.execute(
            "INSERT INTO users (id, username, display_name, role, lang, active) "
            "VALUES ($1, 'farmowner', 'Somchai', 'owner', 'th', true)",
            owner_id,
        )
        await conn.execute(
            "INSERT INTO photos (id, path, thumb_path, content_type, width, height, uploaded_by) "
            "VALUES ($1, 'a.jpg', 'a-thumb.jpg', 'image/jpeg', 10, 10, $2)",
            photo_id,
            owner_id,
        )
        await conn.execute(
            "INSERT INTO assets (id, code, type, name, details, status, updated_at) "
            "VALUES ($1, 'ABC123', 'plant', 'Mango', '{}'::jsonb, 'active', $2)",
            asset_id,
            asset_updated_at,
        )
        await conn.execute(
            "INSERT INTO logs (id, type, status, title, quantities) "
            "VALUES ($1, 'activity', 'done', 'Worked', '[]'::jsonb)",
            log_id,
        )
        await conn.close()

        _run_alembic(db_url, "upgrade", "head")

        conn = await asyncpg.connect(dsn)
        counts = await conn.fetchrow(
            "SELECT (SELECT count(*) FROM areas WHERE rev IS NOT NULL) AS areas, "
            "(SELECT count(*) FROM assets WHERE rev IS NOT NULL) AS assets, "
            "(SELECT count(*) FROM logs WHERE rev IS NOT NULL) AS logs, "
            "(SELECT count(*) FROM photos WHERE rev IS NOT NULL) AS photos, "
            "(SELECT count(*) FROM users WHERE rev IS NOT NULL) AS users"
        )
        assert dict(counts) == {"areas": 1, "assets": 1, "logs": 1, "photos": 1, "users": 1}
        assert await conn.fetchval("SELECT rev FROM sync_state WHERE id = 1") == 5
        asset_row = await conn.fetchrow("SELECT rev, updated_at FROM assets WHERE id = $1", asset_id)
        assert asset_row["rev"] is not None
        assert asset_row["updated_at"] == asset_updated_at  # backfill kept the original value
        for table in (
            "sync_state",
            "sync_devices",
            "pair_codes",
            "sync_ops",
            "sync_conflicts",
            "log_inventory_usage",
            "asset_photos",
        ):
            assert await conn.fetchval("SELECT to_regclass($1)", f"public.{table}") is not None

        before = await conn.fetchval("SELECT rev FROM sync_state WHERE id = 1")
        await conn.execute("UPDATE areas SET name = 'Field 2' WHERE id = $1", area_id)
        assert await conn.fetchval("SELECT rev FROM sync_state WHERE id = 1") == before + 1
        await conn.close()

        # Downgrade to the initial revision (undoes 0003_ui_prefs and 0002_sync);
        # written explicitly so later revisions do not break this H2 check.
        _run_alembic(db_url, "downgrade", "25d15f1d8bc1")

        conn = await asyncpg.connect(dsn)
        assert await conn.fetchval("SELECT to_regclass('public.sync_state')") is None
        assert await conn.fetchval(
            "SELECT count(*) FROM information_schema.columns "
            "WHERE table_schema = 'public' AND table_name = 'users' "
            "AND column_name IN ('theme', 'ui_mode')"
        ) == 0
        assert await conn.fetchval(
            "SELECT count(*) FROM information_schema.columns "
            "WHERE table_schema = 'public' AND table_name = 'areas' AND column_name = 'rev'"
        ) == 0
        assert await conn.fetchval("SELECT count(*) FROM users") == 1
        assert await conn.fetchval("SELECT count(*) FROM assets") == 1
        assert await conn.fetchval("SELECT count(*) FROM logs") == 1
        assert await conn.fetchval("SELECT updated_at FROM assets WHERE id = $1", asset_id) == asset_updated_at
        await conn.close()

        _run_alembic(db_url, "upgrade", "head")

        conn = await asyncpg.connect(dsn)
        assert await conn.fetchval("SELECT count(*) FROM areas WHERE rev IS NOT NULL") == 1
        assert await conn.fetchval("SELECT rev FROM sync_state WHERE id = 1") == 5
        assert await conn.fetchval("SELECT updated_at FROM assets WHERE id = $1", asset_id) == asset_updated_at
        await conn.close()
    finally:
        await _drop_temp_db(name)


async def test_concurrent_writers_rev_follows_commit_order():
    async def run() -> None:
        first_id = uuid.uuid4()
        second_id = uuid.uuid4()
        async with SessionLocal() as first, SessionLocal() as second:
            first.add(Area(id=first_id, name="First writer", active=True))
            await first.flush()
            first_rev = await first.scalar(select(Area.rev).where(Area.id == first_id))
            assert first_rev is not None

            second.add(Area(id=second_id, name="Second writer", active=True))
            blocked = asyncio.create_task(second.flush())
            await asyncio.sleep(0.2)
            assert not blocked.done(), "second writer should wait for the sync_state row lock"

            await first.commit()
            await asyncio.wait_for(blocked, timeout=5)
            await second.commit()

        async with SessionLocal() as check:
            second_rev = await check.scalar(select(Area.rev).where(Area.id == second_id))
        assert second_rev == first_rev + 1

    await asyncio.wait_for(run(), timeout=15)


async def test_touch_bumps_rev_on_join_table_change():
    code = uuid.uuid4().hex[:6].upper()
    async with SessionLocal() as session:
        entry = Log(type="activity", status="done", title="Join table touch")
        asset = Asset(code=code, type="plant", name="Touch plant", details={}, status="active")
        session.add_all([entry, asset])
        await session.commit()
        await session.refresh(entry)
        rev_before = entry.rev
        await session.execute(log_assets.insert().values(log_id=entry.id, asset_id=asset.id))
        await touch(session, Log, entry.id)
        await session.commit()
        rev_after = await session.scalar(select(Log.rev).where(Log.id == entry.id))
    assert rev_after > rev_before


async def test_core_0009_downgrade_refuses_rows_then_succeeds_when_empty():
    """The moved tables are never dropped with a farmer's records inside."""
    name = f"farmeez_mig_{uuid.uuid4().hex[:10]}"
    await _create_temp_db(name)
    db_url = _db_url_for(name)
    dsn = _asyncpg_dsn(name)
    try:
        _run_alembic(db_url, "upgrade", "head")
        conn = await asyncpg.connect(dsn)
        owner = uuid.uuid4()
        asset = uuid.uuid4()
        await conn.execute(
            "INSERT INTO users (id, username, display_name, role, lang, active) "
            "VALUES ($1, 'downowner', 'Owner', 'owner', 'en', true)", owner,
        )
        await conn.execute(
            "INSERT INTO assets (id, code, type, name, details, status) "
            "VALUES ($1, 'DOWN1', 'inventory', 'Feed', '{}'::jsonb, 'active')", asset,
        )
        await conn.execute(
            "INSERT INTO stock_moves (id, item_asset_id, delta, unit, reason, day) "
            "VALUES ($1, $2, 3.0, 'kg', 'purchase', $3)", uuid.uuid4(), asset, datetime(2026, 12, 20).date(),
        )
        await conn.close()
        with pytest.raises(RuntimeError, match="nothing was changed|has 1 row"):
            _run_alembic(db_url, "downgrade", "0008_login_throttle")
        conn = await asyncpg.connect(dsn)
        assert await conn.fetchval("SELECT to_regclass('public.stock_moves')") is not None
        assert await conn.fetchval("SELECT count(*) FROM stock_moves") == 1
        await conn.execute("DELETE FROM stock_moves")
        await conn.close()
        _run_alembic(db_url, "downgrade", "0008_login_throttle")
        conn = await asyncpg.connect(dsn)
        for table in ("stock_moves", "treatment_holds", "weigh_samples", "harvest_credits", "sales"):
            assert await conn.fetchval("SELECT to_regclass($1)", f"public.{table}") is None, table
        await conn.close()
        _run_alembic(db_url, "upgrade", "head")
        conn = await asyncpg.connect(dsn)
        assert await conn.fetchval("SELECT to_regclass('public.stock_moves')") is not None
        await conn.close()
    finally:
        await _drop_temp_db(name)
