"""H15: sync columns, rev backfill (core migration 0014) and indexes."""

import uuid
from datetime import date

import asyncpg
from sqlalchemy.ext.asyncio import async_sessionmaker, create_async_engine

from app.models import SyncDevice, TreatmentHold, User, WeighSample
from app.services import sync as sync_service
from tests.test_sync_schema import (
    _asyncpg_dsn,
    _create_temp_db,
    _db_url_for,
    _drop_temp_db,
    _run_alembic,
)


def test_h15_sync_columns_have_no_rev_default_and_a_rev_index():
    assert TreatmentHold.__table__.c.rev.server_default is None
    assert WeighSample.__table__.c.rev.server_default is None
    assert WeighSample.__table__.c.updated_at.onupdate is not None
    assert "ix_treatment_holds_rev" in {i.name for i in TreatmentHold.__table__.indexes}
    assert "ix_weigh_samples_rev" in {i.name for i in WeighSample.__table__.indexes}


async def test_h15_migration_upgrade_backfills_distinct_increasing_revs():
    name = f"farmeez_h15_{uuid.uuid4().hex[:10]}"
    await _create_temp_db(name)
    db_url = _db_url_for(name)
    dsn = _asyncpg_dsn(name)
    try:
        _run_alembic(db_url, "upgrade", "0016_sensor_passwords")
        conn = await asyncpg.connect(dsn)
        owner = uuid.uuid4()
        asset = uuid.uuid4()
        hold_ids = [uuid.uuid4(), uuid.uuid4()]
        weigh_ids = [uuid.uuid4(), uuid.uuid4()]
        await conn.execute(
            "INSERT INTO users (id, username, display_name, role, lang, active) "
            "VALUES ($1, 'h15owner', 'Owner', 'owner', 'en', true)",
            owner,
        )
        await conn.execute(
            "INSERT INTO assets (id, code, type, name, details, status) "
            "VALUES ($1, 'H15MIG', 'animal', 'H15 Cow', '{}'::jsonb, 'active')",
            asset,
        )
        for index, hold_id in enumerate(hold_ids):
            await conn.execute(
                "INSERT INTO treatment_holds "
                "(id, asset_id, product_name, reason, treated_on, output_type, release_source, note, created_by) "
                "VALUES ($1, $2, $3, 'Wound', $4, 'meat', 'Product label', NULL, $5)",
                hold_id, asset, f"Product {index}", date(2034, 5, 1), owner,
            )
        for index, weigh_id in enumerate(weigh_ids):
            await conn.execute(
                "INSERT INTO weigh_samples "
                "(id, asset_id, day, sample_count, total_weight, avg_weight, unit, created_by) "
                "VALUES ($1, $2, $3, $4, $5, $6, 'kg', $7)",
                weigh_id, asset, date(2034, 5, 2), index + 2, "30.000", "10.000", owner,
            )
        state_before = await conn.fetchval("SELECT rev FROM sync_state WHERE id = 1")
        await conn.close()

        _run_alembic(db_url, "upgrade", "head")

        conn = await asyncpg.connect(dsn)
        holds = await conn.fetch(
            "SELECT id, rev FROM treatment_holds WHERE asset_id = $1 ORDER BY created_at, id",
            asset,
        )
        weighs = await conn.fetch(
            "SELECT id, rev FROM weigh_samples WHERE asset_id = $1 ORDER BY created_at, id",
            asset,
        )
        all_revs = [r["rev"] for r in holds] + [r["rev"] for r in weighs]
        assert all(rev is not None and rev > 0 for rev in all_revs)
        assert len(set(all_revs)) == 4
        assert sorted(all_revs) == list(range(state_before + 1, state_before + 5))
        assert [r["rev"] for r in holds] == sorted(r["rev"] for r in holds)
        assert [r["rev"] for r in weighs] == sorted(r["rev"] for r in weighs)
        assert await conn.fetchval("SELECT rev FROM sync_state WHERE id = 1") == state_before + 4
        assert await conn.fetchval("SELECT count(*) FROM treatment_holds WHERE asset_id = $1", asset) == 2
        assert await conn.fetchval("SELECT count(*) FROM weigh_samples WHERE asset_id = $1", asset) == 2
        for index in ("ix_treatment_holds_rev", "ix_weigh_samples_rev"):
            assert await conn.fetchval(
                "SELECT 1 FROM pg_indexes WHERE schemaname = 'public' AND indexname = $1", index
            ) is not None

        new_id = uuid.uuid4()
        await conn.execute(
            "INSERT INTO treatment_holds "
            "(id, asset_id, product_name, reason, treated_on, output_type, release_source) "
            "VALUES ($1, $2, 'New product', 'Wound', '2034-05-01', 'meat', 'Product label')",
            new_id, asset,
        )
        new_rev = await conn.fetchval("SELECT rev FROM treatment_holds WHERE id = $1", new_id)
        assert new_rev == state_before + 5
        await conn.close()

        # The real sync pull function sees all rows made before the upgrade.
        engine = create_async_engine(db_url)
        try:
            maker = async_sessionmaker(engine, expire_on_commit=False)
            async with maker() as session:
                user = await session.get(User, owner)
                device = SyncDevice(
                    id=uuid.uuid4(), user_id=owner, name="H15 migration phone",
                    platform="android", app_version="1.0.0", app_capabilities=["sync"],
                )
                session.add(device)
                await session.commit()
                page = await sync_service.pull(session, user, device, since=0, limit=1000)
        finally:
            await engine.dispose()
        changed = {(c["entity"], c["id"]) for c in page["changes"]}
        for hold_id in hold_ids:
            assert ("treatment_hold", str(hold_id)) in changed
        for weigh_id in weigh_ids:
            assert ("weigh_sample", str(weigh_id)) in changed
        assert ("treatment_hold", str(new_id)) in changed
        assert page["next_since"] >= state_before + 5
    finally:
        await _drop_temp_db(name)
