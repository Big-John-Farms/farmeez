"""Two-phase browser-restore drill against a disposable database (M2.3/A4).

Run with DATABASE_URL, DATA_DIR and BACKUP_DIR pointing at a disposable stack
(see tools/restore-drill.sh). Verifies prepare -> activate -> rollback and a
second prepare -> activate -> accept, including safety copies and sync epoch.
"""

from __future__ import annotations

import asyncio
import json
import os
import shutil
import sys
import time
from pathlib import Path

API_DIR = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(API_DIR))


def check(condition: bool, message: str) -> None:
    if not condition:
        raise AssertionError(message)
    print(f"PASS {message}")


async def main() -> dict:
    from sqlalchemy import select

    from app import models  # noqa: F401
    from app.auth import hash_secret
    from app.config import get_settings
    from app.db import SessionLocal
    from app.extensions import run_extension_migrations
    from app.models import Area, User
    from app.services import archive, backups, restore, settings_store
    from app.services.hub_identity import ensure_hub_id
    from app.services.sync_epoch import get_sync_epoch

    await run_extension_migrations()

    settings = get_settings()
    data_dir = Path(settings.data_dir)
    (data_dir / "photos").mkdir(parents=True, exist_ok=True)
    (data_dir / "photos" / "drill-photo.txt").write_text("synthetic drill attachment", encoding="utf-8")
    subdir = "drill-restore"
    started = time.monotonic()

    async with SessionLocal() as session:
        owner = User(
            username="drillowner",
            display_name="Drill Owner",
            role="owner",
            password_hash=hash_secret("drill-password-123"),
        )
        session.add(owner)
        await settings_store.put(session, "farm_name", "Drill Farm")
        await settings_store.put(session, "backup_subdir", subdir)
        await session.commit()
        hub_id = await ensure_hub_id(session)
        session.add(Area(name="Original Area"))
        await session.commit()

    epoch_before = get_sync_epoch()
    async with SessionLocal() as session:
        backup_a = await backups.run_backup(session)
    check(bool(backup_a.get("ok")), "initial backup created with manifest")
    archive_a = backup_a["file"]
    folder = Path(settings.backup_dir) / subdir
    with __import__("tarfile").open(folder / archive_a, "r:gz") as tar:
        manifest_a = json.loads(tar.extractfile("manifest.json").read())
    original_areas = manifest_a["database"]["tables"]["areas"]

    # Post-backup edit must survive in the safety copy, not in the restored copy.
    async with SessionLocal() as session:
        await settings_store.put(session, "farm_name", "Edited After Backup")
        session.add(Area(name="Post-backup edit"))
        await session.commit()

    # Phase 1: prepare -> activate -> rollback.
    prep = await restore.prepare(archive_a, "drillowner", "drill-password-123")
    check(prep["ok"] is True, "prepare succeeds on archive A")
    check(all(c["ok"] is True for c in prep["checks"] if c["ok"] is not None), "all prepare checks pass")
    job1 = prep["job_id"]
    safety_a = prep["safety_copy"]["file"]
    with __import__("tarfile").open(folder / safety_a, "r:gz") as tar:
        safety_manifest = json.loads(tar.extractfile("manifest.json").read())
    check(
        safety_manifest["database"]["tables"]["areas"] == original_areas + 1,
        "safety copy includes the post-backup edit",
    )

    activated = await restore.activate(job1, "RESTORE", "drillowner", "drill-password-123")
    check(activated["ok"] is True and activated["sync_epoch"] != epoch_before, "activation rotates sync epoch")
    check(activated["old_db"] != "", "previous database is kept under an old name")
    async with SessionLocal() as session:
        farm = await settings_store.get(session, "farm_name")
        areas = (await session.execute(select(Area.name))).scalars().all()
        user = (await session.execute(select(User).where(User.username == "drillowner"))).scalar_one_or_none()
    check(farm == "Drill Farm", "activated copy has the backup farm name")
    check("Post-backup edit" not in areas and "Original Area" in areas, "activated copy has backup rows only")
    check(user is not None, "owner account restored")
    check((data_dir / "photos" / "drill-photo.txt").is_file(), "attachments restored from archive")
    check((data_dir / f"photos_old_{job1}").is_dir(), "previous photos folder kept")
    check(activated["safety_file"] != safety_a, "fresh safety copy taken at activation")

    rolled = await restore.rollback(job1, "ROLLBACK")
    check(rolled["ok"] is True and rolled["sync_epoch"] != activated["sync_epoch"], "rollback rotates epoch and restores")
    async with SessionLocal() as session:
        farm = await settings_store.get(session, "farm_name")
        areas = (await session.execute(select(Area.name))).scalars().all()
    check(farm == "Edited After Backup", "rollback restores the pre-restore live copy")
    check("Post-backup edit" in areas, "rollback brings back the post-backup edit")

    # Phase 2: prepare -> activate -> accept.
    prep2 = await restore.prepare(archive_a, "drillowner", "drill-password-123")
    check(prep2["ok"] is True, "second prepare succeeds")
    job2 = prep2["job_id"]
    activated2 = await restore.activate(job2, "RESTORE", "drillowner", "drill-password-123")
    check(activated2["ok"] is True, "second activation succeeds")
    old_db = activated2["old_db"]
    accepted = await restore.accept(job2, "ACCEPT")
    check(accepted["ok"] is True, "accept succeeds")
    admin_url, _ = archive.postgres_urls("postgres")
    import asyncpg

    admin = await asyncpg.connect(admin_url)
    try:
        exists = await admin.fetchval("SELECT 1 FROM pg_database WHERE datname = $1", old_db)
    finally:
        await admin.close()
    check(exists is None, "accept drops the kept old database")
    check(not (data_dir / f"photos_old_{job2}").exists(), "accept removes kept old photos")
    async with SessionLocal() as session:
        farm = await settings_store.get(session, "farm_name")
    check(farm == "Drill Farm", "accepted restore stays active")

    # Phase 3: password-locked backup (H42) -> refused wrong password -> prepare/activate/accept.
    locked_password = "drill-locked-password-123"
    before_locked = await archive.db_snapshot()
    async with SessionLocal() as session:
        backup_locked = await backups.run_backup(session, password=locked_password)
    check(
        bool(backup_locked.get("ok")) and backup_locked.get("encrypted") is True,
        "locked backup created with encryption flag",
    )
    archive_locked = backup_locked["file"]
    check(archive_locked.endswith(".tar.gz.enc"), "locked backup has encrypted suffix")
    locked_path = folder / archive_locked
    raw_locked = locked_path.read_bytes()
    check(
        b"drill-photo.txt" not in raw_locked and b"Drill Farm" not in raw_locked,
        "locked backup hides names and farm name",
    )
    async with SessionLocal() as session:
        await settings_store.put(session, "farm_name", "Edited After Locked Backup")
        session.add(Area(name="Post-locked edit"))
        await session.commit()

    files_before_bad = sorted(p.name for p in folder.iterdir())
    prep_bad = await restore.prepare(
        archive_locked,
        "drillowner",
        "drill-password-123",
        backup_password="wrong-locked-password",
    )
    check(prep_bad["ok"] is False, "locked backup refuses wrong password")
    check(
        sorted(p.name for p in folder.iterdir()) == files_before_bad,
        "wrong locked password writes no safety copy",
    )
    prep_locked = await restore.prepare(
        archive_locked,
        "drillowner",
        "drill-password-123",
        backup_password=locked_password,
    )
    check(prep_locked["ok"] is True, "locked backup prepare succeeds with its password")
    locked_checks = {c["id"]: c for c in prep_locked["checks"]}
    check(
        locked_checks["encryption"]["ok"] is True
        and locked_checks["tables"]["ok"] is True
        and locked_checks["photos"]["ok"] is True,
        "locked backup tables and photo checksums match manifest",
    )
    check(
        all(
            prep_locked["counts"][table] == before_locked["tables"].get(table, 0)
            for table in backups.RESTORE_TABLES
        ),
        "locked backup restored counts equal the pre-backup snapshot",
    )
    job3 = prep_locked["job_id"]
    activated3 = await restore.activate(job3, "RESTORE", "drillowner", "drill-password-123")
    check(activated3["ok"] is True, "locked backup activates")
    async with SessionLocal() as session:
        farm = await settings_store.get(session, "farm_name")
        areas = (await session.execute(select(Area.name))).scalars().all()
    check(farm == "Drill Farm", "activated locked backup has the backup farm name")
    check(
        "Post-locked edit" not in areas and "Original Area" in areas,
        "activated locked backup has backup rows only",
    )
    check(
        (data_dir / "photos" / "drill-photo.txt").read_text(encoding="utf-8")
        == "synthetic drill attachment",
        "locked backup restores the photo with its checksum intact",
    )
    accepted3 = await restore.accept(job3, "ACCEPT")
    check(accepted3["ok"] is True, "accept cleans up locked restore")

    jobs = {j["id"]: j for j in restore.list_jobs()}
    check(jobs[job1]["status"] == "rolled_back", "rollback job recorded")
    check(jobs[job2]["status"] == "accepted", "accepted job recorded")
    check(jobs[job3]["status"] == "accepted", "accepted locked job recorded")
    elapsed = round(time.monotonic() - started, 1)
    return {
        "ok": True,
        "elapsed_seconds": elapsed,
        "hub_id": hub_id,
        "backup": archive_a,
        "locked_backup": archive_locked,
        "locked_counts": prep_locked["counts"],
        "jobs": [job1, job2, job3],
    }


if __name__ == "__main__":
    result = asyncio.run(main())
    print(json.dumps(result))
