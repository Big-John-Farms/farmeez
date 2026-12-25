"""Phone restore drill (H43 drill 2): simulated phone with 20 unsent records.

DESTRUCTIVE: THROWAWAY STACK ONLY
---------------------------------
This script seeds owner `drillowner` with a known drill password, writes
synthetic rows, swaps the active database through restore.prepare ->
restore.activate -> restore.accept (accept permanently drops the previous
database and photos), then pushes and retries phone records. Never run it
against a live Hub or production data.

Usage
-----
Preferred (creates an empty throwaway database plus temp DATA_DIR/BACKUP_DIR
and removes them on exit):

    FARMEEZ_TEST_BIN=/path/to/m1-test/bin bash tools/phone-restore-drill.sh

Or against an already prepared disposable stack:

    FARMEEZ_H43_DRILL=1 \
    DATABASE_URL=postgresql+asyncpg://farmeez:farmeez@127.0.0.1:55434/farmeez_drill_xyz \
    DATA_DIR=/tmp/farmeez-h43-drill/data \
    BACKUP_DIR=/tmp/farmeez-h43-drill/backups \
    /path/to/venv/bin/python api/scripts/phone_restore_drill.py

The script refuses to run unless all of these hold:
- FARMEEZ_H43_DRILL=1 (explicit throwaway-stack acknowledgment);
- the database url is PostgreSQL on a loopback host or local unix socket;
- the database name contains drill, test, or throwaway;
- the database has the core schema from `alembic upgrade head` and is empty
  (no users, areas, assets, logs, sync devices, or sync ops);
- DATA_DIR and BACKUP_DIR are under a temp directory or a path containing
  drill, test, or throwaway (never /data or /backups), and are different.

Flow: make a backup after baseline phone sync, add a post-backup edit, run
prepare -> activate -> accept, then push 20 assets (PHN0001..PHN0020) + 10
logs = 30 records as the simulated phone. Assertions verify 0 lost / 0 doubled
in the restored Hub, then retry the same op/record UUIDs and verify every
retry is duplicate with row counts/revs unchanged.

This is an in-process service-level drill (it calls sync.push directly, not
the HTTP router) and does not replace the browser dead-Hub walk or the
real-phone drill.
"""

# H43 drill 2 — throwaway stack only. See the docstring above and
# tools/phone-restore-drill.sh for the disposable database/directory wrapper.

from __future__ import annotations

import asyncio
import copy
import json
import os
import sys
import tempfile
import time
import uuid
from pathlib import Path

API_DIR = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(API_DIR))

DRILL_FLAG_ENV = "FARMEEZ_H43_DRILL"
DRILL_USERNAME = "drillowner"
DRILL_PASSWORD = "drill-password-123"
LOOPBACK_HOSTS = {"localhost", "127.0.0.1", "::1"}
LOCAL_SOCKET_PREFIXES = ("/tmp/", "/var/run/postgresql", "/run/postgresql")
THROWAWAY_WORDS = ("drill", "test", "throwaway")
PRODUCTION_ROOTS = (
    Path("/data"),
    Path("/backups"),
    Path("/var/lib/farmeez"),
    Path("/srv/farmeez"),
)


def check(condition: bool, message: str) -> None:
    if not condition:
        raise AssertionError(message)
    print(f"PASS {message}")


def _has_throwaway_word(value: str) -> bool:
    lowered = value.lower()
    return any(word in lowered for word in THROWAWAY_WORDS)


def _is_throwaway_path(raw: str) -> bool:
    path = Path(raw).expanduser().resolve()
    for root in PRODUCTION_ROOTS:
        if path == root or root in path.parents:
            return False
    temp_roots = {Path(tempfile.gettempdir()).resolve(), Path("/tmp"), Path("/var/tmp")}
    if any(path == root or root in path.parents for root in temp_roots):
        return True
    return _has_throwaway_word(str(path))


def check_throwaway_environment(settings, env=None) -> None:
    """Refuse unless explicitly pointed at a disposable throwaway stack."""
    from sqlalchemy.engine import make_url

    env = os.environ if env is None else env
    if env.get(DRILL_FLAG_ENV) != "1":
        raise SystemExit(
            f"REFUSED: {DRILL_FLAG_ENV}=1 is required. This drill creates owner "
            f"'{DRILL_USERNAME}' with a known password, writes synthetic rows, swaps the "
            "database and permanently drops the previous copy on accept. Use "
            "tools/phone-restore-drill.sh or point DATABASE_URL, DATA_DIR and BACKUP_DIR "
            f"at a disposable throwaway stack and set {DRILL_FLAG_ENV}=1."
        )

    url = make_url(settings.database_url)
    if not (url.drivername or "").startswith("postgresql"):
        raise SystemExit(f"REFUSED: DATABASE_URL must use PostgreSQL (got {url.drivername!r}).")
    query_host = url.query.get("host")
    socket_host = query_host if isinstance(query_host, str) else None
    if url.host:
        if url.host not in LOOPBACK_HOSTS:
            raise SystemExit(
                f"REFUSED: database host {url.host!r} is not local; this drill only runs "
                "against loopback or local unix-socket throwaway PostgreSQL."
            )
        host_label = url.host
    elif socket_host:
        if not socket_host.startswith(LOCAL_SOCKET_PREFIXES):
            raise SystemExit(
                f"REFUSED: database socket {socket_host!r} is not a local throwaway socket."
            )
        host_label = socket_host
    else:
        raise SystemExit("REFUSED: DATABASE_URL must name a local host or local unix socket.")

    db_name = url.database or ""
    if not db_name or not _has_throwaway_word(db_name):
        raise SystemExit(
            f"REFUSED: database name {db_name!r} must contain drill, test, or throwaway; "
            "never point this drill at a live Hub database."
        )

    data_dir = Path(settings.data_dir).expanduser().resolve()
    backup_dir = Path(settings.backup_dir).expanduser().resolve()
    for label, raw in (("DATA_DIR", settings.data_dir), ("BACKUP_DIR", settings.backup_dir)):
        if not _is_throwaway_path(raw):
            raise SystemExit(
                f"REFUSED: {label}={raw!r} is not a throwaway path; use a temp directory "
                "or a path containing drill, test, or throwaway (never /data or /backups)."
            )
    if data_dir == backup_dir:
        raise SystemExit("REFUSED: DATA_DIR and BACKUP_DIR must be different throwaway folders.")

    print("WARNING: H43 restore drill runs on a THROWAWAY stack only.")
    print(f"  database: {db_name} @ {host_label}")
    print(f"  DATA_DIR={data_dir}  BACKUP_DIR={backup_dir}")
    print(
        f"  Creates owner '{DRILL_USERNAME}' with a known drill password, writes synthetic "
        "rows, swaps the database and drops the previous copy on accept. Never run on a live Hub."
    )


async def verify_empty_throwaway_database() -> None:
    """Refuse a non-empty or unmigrated database before any drill writes."""
    from sqlalchemy import text

    from app.db import SessionLocal

    tables = ("users", "areas", "assets", "logs", "sync_devices", "sync_ops")
    try:
        async with SessionLocal() as session:
            counts = {}
            for table in tables:
                counts[table] = int(
                    (await session.execute(text(f"SELECT count(*) FROM {table}"))).scalar_one()
                )
    except Exception as exc:
        raise SystemExit(
            "REFUSED: throwaway database is missing the core schema; run "
            "`alembic upgrade head` on the disposable database first (or use "
            "tools/phone-restore-drill.sh)."
        ) from exc
    nonempty = {table: count for table, count in counts.items() if count}
    if nonempty:
        raise SystemExit(
            f"REFUSED: throwaway database is not empty ({nonempty}); this drill needs a "
            "fresh disposable database and refuses to seed or swap a live Hub."
        )


async def main() -> dict:
    from app.config import get_settings

    settings = get_settings()
    check_throwaway_environment(settings)

    from sqlalchemy import func, select

    from app import models  # noqa: F401
    from app.auth import hash_secret
    from app.db import SessionLocal
    from app.extensions import run_extension_migrations
    from app.models import Area, Asset, Log, SyncDevice, SyncOp, User
    from app.services import backups, restore, settings_store, sync
    from app.services.hub_identity import ensure_hub_id
    from app.services.sync_epoch import get_sync_epoch

    await verify_empty_throwaway_database()
    await run_extension_migrations()

    data_dir = Path(settings.data_dir)
    (data_dir / "photos").mkdir(parents=True, exist_ok=True)
    subdir = "drill-restore"
    started = time.monotonic()

    async def hub_snapshot() -> dict:
        async with SessionLocal() as session:
            counts = {}
            for table in (Area, Asset, Log, SyncDevice, SyncOp, User):
                counts[table.__tablename__] = int(
                    await session.scalar(select(func.count()).select_from(table))
                )
            assets = (await session.execute(select(Asset))).scalars().all()
            logs = (await session.execute(select(Log))).scalars().all()
            sync_ops = (await session.execute(select(SyncOp))).scalars().all()
        return {
            "counts": counts,
            "asset_ids": sorted(str(a.id) for a in assets),
            "asset_codes": sorted(a.code or "" for a in assets),
            "asset_revs": {str(a.id): a.rev for a in assets},
            "log_ids": sorted(str(l.id) for l in logs),
            "log_notes": sorted(l.notes or "" for l in logs),
            "log_revs": {str(l.id): l.rev for l in logs},
            "sync_op_ids": sorted(str(op.op_id) for op in sync_ops),
            "sync_op_statuses": sorted(op.status for op in sync_ops),
        }

    # Set up the Hub with owner and some data
    async with SessionLocal() as session:
        owner = User(
            username=DRILL_USERNAME,
            display_name="Drill Owner",
            role="owner",
            password_hash=hash_secret(DRILL_PASSWORD),
        )
        session.add(owner)
        await settings_store.put(session, "farm_name", "Drill Farm")
        await settings_store.put(session, "backup_subdir", subdir)
        await session.commit()
        owner_id = owner.id
        hub_id = await ensure_hub_id(session)
        session.add(Area(name="Original Area"))
        await session.commit()

    # Create a simulated phone device
    async with SessionLocal() as session:
        phone_device = SyncDevice(
            user_id=owner_id,
            name="Simulated Phone",
            platform="android",
            app_version="1.0.0",
            last_pull_rev=0,  # Phone hasn't pulled anything yet
        )
        session.add(phone_device)
        await session.commit()
        phone_device_id = phone_device.id

    # Add some data that the phone would have synced BEFORE the backup
    async with SessionLocal() as session:
        area = Area(name="Phone Area")
        session.add(area)
        await session.flush()

        asset = Asset(
            name="Phone Cow",
            name_th="วัวโทรศัพท์",
            type="animal",
            code="PHONE001",
            area_id=area.id,
            status="active",
        )
        session.add(asset)
        await session.flush()
        baseline_asset_id = asset.id

        log = Log(
            primary_asset_id=asset.id,
            title="Feeding",
            subtype="feeding",
            quantities=[{"value": 2.0, "unit": "kg", "label": "feed"}],
            notes="Phone recorded feeding",
        )
        session.add(log)
        await session.commit()
        baseline_log_id = log.id

    # Make the backup AFTER the phone has synced this data
    async with SessionLocal() as session:
        backup_a = await backups.run_backup(session)
    check(bool(backup_a.get("ok")), "backup after phone sync created")
    archive_a = backup_a["file"]
    folder = Path(settings.backup_dir) / subdir
    check((folder / archive_a).is_file(), "backup archive exists in drill-restore subfolder")

    # Now simulate the phone creating 20 MORE assets + 10 logs (30 unsent records)
    # Phone uses Go types: ANIMAL, FEED (uppercase).
    phone_local_records = []
    expected_asset_codes = [f"PHN{i+1:04d}" for i in range(20)]
    expected_log_notes = [f"Phone feeding record {i+1}" for i in range(10)]
    for i, expected_code in enumerate(expected_asset_codes):
        record_id = str(uuid.uuid4())
        phone_local_records.append({
            "type": "asset",
            "id": record_id,
            "op_id": str(uuid.uuid4()),
            "data": {
                "name": f"Phone Calf {i+1}",
                "name_th": f"ลูกวัวโทรศัพท์ {i+1}",
                "type": "ANIMAL",
                "code": expected_code,
                "status": "active",
                "details": {},
            },
        })
    for i, expected_note in enumerate(expected_log_notes):
        record_id = str(uuid.uuid4())
        phone_local_records.append({
            "type": "log",
            "id": record_id,
            "op_id": str(uuid.uuid4()),
            "data": {
                "title": "Feeding",
                "activityType": "FEED",
                "quantities": [{"value": 1.0, "unit": "kg", "label": "feed"}],
                "notes": expected_note,
            },
        })

    # Now make a post-backup edit (to test safety copy)
    async with SessionLocal() as session:
        await settings_store.put(session, "farm_name", "Edited After Backup")
        session.add(Area(name="Post-backup edit"))
        await session.commit()

    # Run the restore: prepare -> activate -> accept
    epoch_before = get_sync_epoch()
    prep = await restore.prepare(archive_a, DRILL_USERNAME, DRILL_PASSWORD)
    check(prep["ok"] is True, "prepare succeeds")
    check(
        all(c.get("ok") is True for c in prep.get("checks", []) if c.get("ok") is not None),
        "all restore checks passed on the archive",
    )
    job1 = prep["job_id"]

    activated = await restore.activate(job1, "RESTORE", DRILL_USERNAME, DRILL_PASSWORD)
    check(activated["ok"] is True, "activation succeeds")
    check(activated["sync_epoch"] != epoch_before, "sync epoch rotated")
    check(bool(activated.get("old_db")), "previous database kept until accept")

    accepted = await restore.accept(job1, "ACCEPT")
    check(accepted["ok"] is True, "accept succeeds")

    # The Hub is now restored to the backup state: baseline rows are present and
    # the post-backup edit is gone.
    async with SessionLocal() as session:
        areas = (await session.execute(select(Area))).scalars().all()
        restored_asset = await session.get(Asset, baseline_asset_id)
        restored_log = await session.get(Log, baseline_log_id)
        restored_user = await session.get(User, owner_id)
        restored_device = await session.get(SyncDevice, phone_device_id)
        farm = await settings_store.get(session, "farm_name")
        pre_push_ops = int(await session.scalar(select(func.count()).select_from(SyncOp)))

    area_names = sorted(a.name for a in areas)
    check(area_names == ["Original Area", "Phone Area"], f"restored areas match backup ({area_names})")
    check("Post-backup edit" not in area_names, "post-backup edit is absent from restored copy")
    check(farm == "Drill Farm", "restored farm name matches backup, not post-backup edit")
    check(
        restored_asset is not None
        and restored_asset.code == "PHONE001"
        and restored_asset.name == "Phone Cow",
        "baseline Phone Cow asset survived restore",
    )
    check(
        restored_log is not None and restored_log.notes == "Phone recorded feeding",
        "baseline phone feeding log survived restore",
    )
    check(
        restored_user is not None and restored_user.username == DRILL_USERNAME,
        "owner account survived restore",
    )
    check(
        restored_device is not None and restored_device.id == phone_device_id,
        "simulated phone device survived restore",
    )
    check(pre_push_ops == 0, "no sync ops before phone push")

    # Prepare the push operations in the format the phone would send.
    push_ops = []
    for record in phone_local_records:
        entity = record["type"]
        if entity not in ("asset", "log"):
            raise AssertionError(f"unexpected phone record type {entity!r}")
        push_ops.append({
            "op_id": record["op_id"],
            "id": record["id"],
            "entity": entity,
            "action": "upsert",
            "data": record["data"],
            "changed": [],
        })
    expected_op_ids = [op["op_id"] for op in push_ops]
    expected_asset_ids = [r["id"] for r in phone_local_records if r["type"] == "asset"]
    expected_log_ids = [r["id"] for r in phone_local_records if r["type"] == "log"]

    # First push: simulate the phone pushing its 20 unsent assets and 10 logs.
    async with SessionLocal() as session:
        user = (
            await session.execute(select(User).where(User.username == DRILL_USERNAME))
        ).scalar_one()
        device = await session.get(SyncDevice, phone_device_id)
        check(device is not None, "restored phone device found for push")
        results = await sync.push(session, user, device, push_ops)
        await session.commit()

    statuses = [r.get("status") for r in results]
    created_count = sum(1 for status in statuses if status == "applied")
    duplicate_count = sum(1 for status in statuses if status == "duplicate")
    rejected_count = sum(1 for status in statuses if status == "rejected")
    print(
        f"First push results: applied={created_count}, duplicates={duplicate_count}, "
        f"rejected={rejected_count}"
    )
    for r in results:
        if r.get("status") == "rejected":
            print(f"  Rejected: {r}")
    check(len(results) == 30, f"push returned 30 op results (got {len(results)})")
    check(
        [r.get("op_id") for r in results] == expected_op_ids,
        "push results match phone outbox order and op ids",
    )
    check(created_count == 30, f"all 30 records applied (got {created_count})")
    check(duplicate_count == 0, f"no duplicates on first push (got {duplicate_count})")
    check(rejected_count == 0, f"no rejections on first push (got {rejected_count})")

    # Verify 0 lost / 0 doubled in a fresh session against the restored Hub DB.
    after_push = await hub_snapshot()
    counts = after_push["counts"]
    check(
        counts
        == {
            "areas": 2,
            "assets": 21,
            "logs": 11,
            "sync_devices": 1,
            "sync_ops": 30,
            "users": 1,
        },
        f"restored Hub row counts match expected ({counts})",
    )
    check(
        len(after_push["asset_ids"]) == 21 and len(set(after_push["asset_ids"])) == 21,
        "21 distinct asset ids, no duplicate rows",
    )
    check(
        len(after_push["asset_codes"]) == 21 and len(set(after_push["asset_codes"])) == 21,
        "21 distinct asset codes, no duplicate codes",
    )
    check(after_push["asset_codes"].count("PHONE001") == 1, "baseline asset code PHONE001 present once")
    check(
        str(baseline_asset_id) in after_push["asset_revs"],
        "baseline Phone Cow asset id still present",
    )
    bad_codes = [
        code for code in expected_asset_codes if after_push["asset_codes"].count(code) != 1
    ]
    check(not bad_codes, f"all 20 expected PHN asset codes present once (bad: {bad_codes})")
    missing_asset_ids = [rid for rid in expected_asset_ids if rid not in after_push["asset_revs"]]
    check(not missing_asset_ids, f"all 20 pushed asset ids present (missing: {missing_asset_ids})")
    check(
        len(after_push["log_ids"]) == 11 and len(set(after_push["log_ids"])) == 11,
        "11 distinct log ids, no duplicate rows",
    )
    missing_log_ids = [rid for rid in expected_log_ids if rid not in after_push["log_revs"]]
    check(not missing_log_ids, f"all 10 pushed log ids present (missing: {missing_log_ids})")
    check(
        str(baseline_log_id) in after_push["log_revs"],
        "baseline phone feeding log id still present",
    )
    expected_notes = sorted(["Phone recorded feeding", *expected_log_notes])
    check(
        after_push["log_notes"] == expected_notes,
        "all 10 pushed log notes and baseline log note present once",
    )
    check(
        len(after_push["sync_op_ids"]) == 30 and len(set(after_push["sync_op_ids"])) == 30,
        "30 distinct sync ops recorded",
    )
    check(after_push["sync_op_ids"] == sorted(expected_op_ids), "sync ops match all phone op ids")
    check(
        after_push["sync_op_statuses"] == ["applied"] * 30,
        "all 30 sync ops stored as applied (0 rejected)",
    )

    # Duplicate-retry safety: re-push the SAME op/record UUIDs and prove no
    # duplicates are created and no row counts or revs change.
    async with SessionLocal() as session:
        user = (
            await session.execute(select(User).where(User.username == DRILL_USERNAME))
        ).scalar_one()
        device = await session.get(SyncDevice, phone_device_id)
        check(device is not None, "restored phone device found for retry")
        retry_results = await sync.push(session, user, device, copy.deepcopy(push_ops))
        await session.commit()

    retry_statuses = [r.get("status") for r in retry_results]
    retry_rejected = [r for r in retry_results if r.get("status") == "rejected"]
    print(
        f"Retry results: duplicate={sum(1 for s in retry_statuses if s == 'duplicate')}, "
        f"applied={sum(1 for s in retry_statuses if s == 'applied')}, "
        f"rejected={len(retry_rejected)}"
    )
    check(len(retry_results) == 30, f"retry returned 30 op results (got {len(retry_results)})")
    check(
        [r.get("op_id") for r in retry_results] == expected_op_ids,
        "retry uses the same op ids in order",
    )
    check(retry_statuses == ["duplicate"] * 30, "all 30 retried records answered duplicate")
    check(not retry_rejected, "0 rejections on duplicate retry")

    after_retry = await hub_snapshot()
    check(after_retry["counts"] == after_push["counts"], "retry leaves Hub row counts unchanged")
    check(
        after_retry == after_push,
        "retry leaves ids, codes, notes, revs, and sync ops unchanged",
    )

    elapsed = round(time.monotonic() - started, 1)
    return {
        "ok": True,
        "elapsed_seconds": elapsed,
        "hub_id": hub_id,
        "backup": archive_a,
        "phone_records_pushed": len(phone_local_records),
        "created": created_count,
        "duplicates": duplicate_count,
        "rejected": rejected_count,
        "retry_duplicates": sum(1 for s in retry_statuses if s == "duplicate"),
        "counts": after_push["counts"],
        "verified": {
            "lost": 0,
            "doubled": 0,
            "assets": 20,
            "logs": 10,
            "baseline_assets": 1,
            "baseline_logs": 1,
            "retry_unchanged": True,
        },
    }


if __name__ == "__main__":
    result = asyncio.run(main())
    print(json.dumps(result))
