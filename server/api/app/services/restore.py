"""Owner-only browser restore workflow (M2.3/A4).

Three guarded phases keep the live Hub intact until an owner accepts the
replacement:

1. inventory: snapshot of the live database, settings, attachments, schema,
   checksums and recovery material (backup target/space/recent copies/jobs).
2. prepare: validate archive, check space, take a safety backup, restore into
   an isolated database + staging folder, compare manifests, verify owner
   sign-in against the restored copy. Nothing live is changed.
3. activate: only a successful prepared job with a matching owner sign-in and
   typed confirmation takes a fresh safety backup, swaps the restored copy in
   (old database and photos are kept), rotates the sync epoch so phones reset
   their cursor, and reports the new epoch. Rollback/accept are available until
   the owner accepts the result.
"""

from __future__ import annotations

import asyncio
import json
import logging
import os
import re
import shutil
import uuid
from datetime import UTC, datetime
from pathlib import Path

from sqlalchemy.engine import make_url

from ..config import get_settings
from ..db import SessionLocal
from . import archive, backups, settings_store
from .sync_epoch import get_sync_epoch, rotate_sync_epoch

log = logging.getLogger("farmeez.restore")
SAFETY_PREFIX = "farmeez-safety-"
JOB_ID_RE = re.compile(r"^[a-f0-9]{8,32}$")


class RestoreRequestError(Exception):
    def __init__(self, message: str, status_code: int = 422):
        super().__init__(message)
        self.status_code = status_code


def _data_dir() -> Path:
    return Path(get_settings().data_dir)


def _jobs_dir() -> Path:
    path = _data_dir() / "restore_jobs"
    path.mkdir(parents=True, exist_ok=True)
    return path


def _stage_root() -> Path:
    path = _data_dir() / "restore_stage"
    path.mkdir(parents=True, exist_ok=True)
    return path


def _job_id(value: str) -> str:
    if not isinstance(value, str) or not JOB_ID_RE.fullmatch(value):
        raise RestoreRequestError("invalid restore job id", 404)
    return value


def _stage_dir(job_id: str) -> Path:
    root = _stage_root().resolve()
    path = (root / job_id).resolve()
    if root not in path.parents:
        raise RestoreRequestError("invalid restore job id", 404)
    return path


def _job_path(job_id: str) -> Path:
    root = _jobs_dir().resolve()
    path = (root / f"{job_id}.json").resolve()
    if root not in path.parents:
        raise RestoreRequestError("invalid restore job id", 404)
    return path


def _write_job(job: dict) -> None:
    path = _job_path(job["id"])
    tmp = path.with_suffix(".tmp")
    tmp.write_text(json.dumps(job, ensure_ascii=False, indent=2), encoding="utf-8")
    os.replace(tmp, path)


def _read_job(job_id: str) -> dict:
    path = _job_path(job_id)
    if not path.is_file():
        raise RestoreRequestError("restore job not found", 404)
    try:
        job = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        raise RestoreRequestError("restore job is unreadable", 409) from exc
    if job.get("id") != job_id:
        raise RestoreRequestError("restore job is invalid", 409)
    return job


def _public_job(job: dict) -> dict:
    """Job view without secrets (passwords are never stored on disk)."""
    return {
        key: value
        for key, value in job.items()
        if key not in ("username", "secret", "password")
    }


def list_jobs(include_secrets: bool = False) -> list[dict]:
    jobs: list[dict] = []
    for path in sorted(_jobs_dir().glob("*.json"), reverse=True):
        try:
            job = json.loads(path.read_text(encoding="utf-8"))
        except (OSError, json.JSONDecodeError):
            continue
        jobs.append(job if include_secrets else _public_job(job))
    return sorted(jobs, key=lambda j: j.get("created_at", ""), reverse=True)


def _checksum_files(folder: Path) -> list[dict]:
    result: list[dict] = []
    for path in backups.backup_files(folder):
        stat = path.stat()
        result.append(
            {
                "name": path.name,
                "size": stat.st_size,
                "modified_at": datetime.fromtimestamp(stat.st_mtime, UTC).isoformat(),
                "sha256": archive.sha256_file(path),
                "encrypted": path.name.endswith(archive.ENC_SUFFIX),
            }
        )
    return result


def _backup_folder_writable(folder: Path) -> bool:
    probe = folder
    while not probe.exists() and probe != probe.parent:
        probe = probe.parent
    return os.access(probe, os.W_OK)


async def inventory() -> dict:
    """Read-only inventory of live data and recovery material."""
    settings = get_settings()
    async with SessionLocal() as session:
        cfg = await settings_store.get_all(session)
    snapshot = await archive.db_snapshot()
    photos = await asyncio.to_thread(archive.scan_photos, _data_dir() / "photos")
    folder = backups.backup_folder(cfg["backup_subdir"])
    files = await asyncio.to_thread(_checksum_files, folder)
    free_bytes = archive.disk_free(folder)
    last_good = cfg.get("_last_good_backup")
    age_hours = None
    if last_good and last_good.get("at"):
        age_hours = max(
            0.0,
            round((datetime.now(UTC) - datetime.fromisoformat(last_good["at"])).total_seconds() / 3600, 1),
        )
    stale = bool(cfg.get("backup_enabled", True)) and (age_hours is None or age_hours > 48)
    writable = _backup_folder_writable(folder)
    epoch = get_sync_epoch()
    photo_summary = archive.photos_summary(photos)
    return {
        "generated_at": datetime.now(UTC).isoformat(),
        "hub_id": snapshot.get("hub_id"),
        "version": settings.version,
        "app_version": settings.version,
        "schema": snapshot["migrations"],
        "database": {
            "tables": snapshot["tables"],
            "tables_digest": snapshot["tables_digest"],
            "settings_count": snapshot["settings"]["count"],
            "settings_digest": snapshot["settings"]["digest"],
        },
        "settings": {
            "count": snapshot["settings"]["count"],
            "digest": snapshot["settings"]["digest"],
            "keys": snapshot["settings"]["keys"],
        },
        "attachments": photo_summary,
        "photos": photo_summary,
        "sync_epoch": epoch,
        "checksums": {
            "tables": snapshot["tables_digest"],
            "settings": snapshot["settings"]["digest"],
            "photos": photo_summary["digest"],
        },
        "backup": {
            "mount": settings.backup_dir,
            "folder": cfg["backup_subdir"],
            "writable": writable,
            "free_bytes": free_bytes,
            "free_gb": round(free_bytes / (1024**3), 2),
            "last": cfg.get("_last_backup"),
            "last_good": last_good,
            "age_hours": age_hours,
            "stale_after_48h": stale,
            "files": files,
        },
        "recovery": {
            "backup_mount": settings.backup_dir,
            "backup_folder": cfg["backup_subdir"],
            "backup_writable": writable,
            "free_bytes": free_bytes,
            "free_gb": round(free_bytes / (1024**3), 2),
            "last_good_backup": last_good,
            "backup_age_hours": age_hours,
            "stale_after_48h": stale,
            "last_restore": cfg.get("_last_restore_check"),
            "last_prepare": cfg.get("_last_restore_prepare"),
            "sync_epoch": epoch,
            "restore_jobs": list_jobs(),
        },
    }


def _resolve_backup_path(folder: Path, filename: str | None) -> Path:
    if filename:
        if not backups.is_backup_filename(filename):
            raise RestoreRequestError("invalid backup file")
        path = folder / filename
    else:
        files = backups.backup_files(folder)
        if not files:
            raise FileNotFoundError("no backup files")
        path = files[0]
    if not path.is_file():
        raise FileNotFoundError("backup file not found")
    return path


async def _counts_for_tables(dest_url: str) -> dict:
    import asyncpg

    conn = await asyncpg.connect(dest_url)
    try:
        counts: dict[str, int] = {}
        for table in backups.RESTORE_TABLES:
            exists = await conn.fetchval("SELECT to_regclass($1)", f"public.{table}")
            counts[table] = int(await conn.fetchval(f'SELECT count(*) FROM "{table}"')) if exists else 0
        return counts
    finally:
        await conn.close()


async def prepare(
    filename: str | None,
    username: str,
    secret: str,
    backup_password: str | None = None,
) -> dict:
    """Run all restore checks into an isolated target; live data stays untouched.

    A password-locked archive is authenticated and unpacked into the isolated
    staging folder first; a wrong password, cut file or changed byte fails
    before a safety copy, target database or restore job exists.
    """
    cur_settings = get_settings()
    job_id = uuid.uuid4().hex[:12]
    stage = _stage_dir(job_id)
    target_db = f"farmeez_restore_{job_id}"
    started = datetime.now(UTC)
    result: dict = {"at": started.isoformat(), "ok": False, "checks": [], "job_id": None, "encrypted": False}
    created = False
    keep_stage = False
    try:
        async with SessionLocal() as session:
            cfg = await settings_store.get_all(session)
        folder = backups.backup_folder(cfg["backup_subdir"])
        path = _resolve_backup_path(folder, filename)
        info = await asyncio.to_thread(archive.inspect_and_extract, path, stage, backup_password)
        result["archive"] = info["archive"]
        result["space"] = info["space"]
        result["encrypted"] = info["encrypted"]
        manifest = info["manifest"]
        if manifest is not None:
            result["manifest"] = {
                "format": manifest["format"],
                "created_at": manifest["created_at"],
                "app_version": manifest.get("app_version"),
                "hub_id": manifest.get("hub_id"),
                "schema": manifest["database"]["migrations"],
                "photos": manifest["photos_summary"],
            }
        # Take a safety copy of the live Hub only after the archive was accepted.
        async with SessionLocal() as session:
            safety = await backups.run_backup(session)
        result["safety_copy"] = safety
        if not safety.get("ok"):
            raise RuntimeError("safety backup failed: " + str(safety.get("error") or "unknown error"))
        current_snapshot = await archive.db_snapshot()
        dest_url = await backups.restore_to_database(info["dump_path"], target_db)
        created = True
        restored_snapshot = await archive.db_snapshot(dest_url)
        extracted_photos = await asyncio.to_thread(archive.scan_photos, info["photos_dir"])
        sign_in = await archive.verify_signin(dest_url, username, secret, require_owner=True)
        checks = archive.compare_manifests(
            info=info,
            restored=restored_snapshot,
            current=current_snapshot,
            extracted_photos=extracted_photos,
            sign_in=sign_in,
        )
        counts = await _counts_for_tables(dest_url)
        failed = [
            c for c in checks
            if c["ok"] is not True and not (c["id"] == "sign_in" and c["ok"] is None)
        ]
        result.update(
            checks=checks,
            counts=counts,
            total=sum(counts.values()),
            sign_in={k: v for k, v in sign_in.items() if k != "secret"},
            ok=not failed,
            file=path.name,
        )
        if failed:
            result["error"] = "restore checks failed: " + ", ".join(str(c["id"]) for c in failed)
        else:
            job = {
                "id": job_id,
                "status": "prepared",
                "file": path.name,
                "encrypted": info["encrypted"],
                "created_at": started.isoformat(),
                "archive": info["archive"],
                "manifest": result.get("manifest"),
                "checks": checks,
                "check_summary": [c["id"] for c in checks if c["ok"] is True],
                "counts": counts,
                "total": sum(counts.values()),
                "safety_copy": safety,
                "sign_in": {
                    "ok": True,
                    "detail": sign_in["detail"],
                    "role": sign_in.get("role"),
                    "username": username.strip(),
                },
                "target_db": target_db,
            }
            _write_job(job)
            keep_stage = True
            result["job_id"] = job_id
    except RestoreRequestError:
        raise
    except (archive.ArchiveError, ValueError, FileNotFoundError) as exc:
        message = str(exc)
        for hidden in (backup_password, secret):
            if hidden:
                message = message.replace(str(hidden), "***")
        result["error"] = message[:300]
        result["checks"] = [{"id": "archive", "ok": False, "detail": message[:300]}]
    except Exception as exc:  # noqa: BLE001 - report every failure to the admin screen
        message = str(exc)
        for hidden in (make_url(get_settings().database_url).password, backup_password, secret):
            if hidden:
                message = message.replace(str(hidden), "***")
        log.exception("restore prepare failed")
        result["error"] = message[:300]
        result["checks"] = [{"id": "prepare", "ok": False, "detail": message[:300]}]
    finally:
        if created and not keep_stage:
            try:
                await backups.drop_database(target_db)
            except Exception:  # noqa: BLE001 - leave no temp DB behind if possible
                log.warning("could not drop prepared restore database %s", target_db)
        if not keep_stage:
            shutil.rmtree(stage, ignore_errors=True)
    result["prepared_at"] = datetime.now(UTC).isoformat()
    try:
        async with SessionLocal() as session:
            await settings_store.put(session, "_last_restore_prepare", result)
            await session.commit()
    except Exception:  # noqa: BLE001 - report outcome even if recording failed
        log.warning("could not record restore prepare result")
    return result


def _quote_ident(name: str) -> str:
    if not name or '"' in name:
        raise ValueError("invalid database identifier")
    return '"' + name + '"'


def _db_name(value: str) -> str:
    if not re.fullmatch(r"[A-Za-z0-9_]+", value or ""):
        raise RestoreRequestError("unsupported database name for restore switch", 409)
    return value


async def _admin_conn():
    import asyncpg

    admin_url, _ = archive.postgres_urls("postgres")
    return await asyncpg.connect(admin_url)


async def _terminate(admin, dbname: str) -> None:
    await admin.execute(
        "SELECT pg_terminate_backend(pid) FROM pg_stat_activity WHERE datname = $1 AND pid <> pg_backend_pid()",
        dbname,
    )


async def _database_exists(admin, dbname: str) -> bool:
    return bool(await admin.fetchval("SELECT 1 FROM pg_database WHERE datname = $1", dbname))


async def _set_apply_record(now: str, job_id: str, safety_file: str | None) -> None:
    import asyncpg

    record = {"at": now, "job_id": job_id, "safety_file": safety_file}
    conn = await asyncpg.connect(archive.libpq_url())
    try:
        await conn.execute(
            "INSERT INTO settings (key, value, updated_at) VALUES ('_last_restore_apply', $1::jsonb, now()) "
            "ON CONFLICT (key) DO UPDATE SET value = EXCLUDED.value, updated_at = now()",
            json.dumps(record),
        )
    finally:
        await conn.close()


async def activate(job_id: str, confirm: str, username: str, secret: str) -> dict:
    """Swap a prepared restored copy into service after fresh checks and safety copy."""
    if confirm != "RESTORE":
        raise RestoreRequestError('type "RESTORE" to confirm activation')
    job_id = _job_id(job_id)
    job = _read_job(job_id)
    if job.get("status") != "prepared":
        raise RestoreRequestError(f"restore job is not prepared (status: {job.get('status')})", 409)
    stage = _stage_dir(job_id)
    stage_photos = stage / "photos"
    if not stage_photos.is_dir():
        raise RestoreRequestError("prepared restore staging files are missing; prepare again", 409)
    target_db = _db_name(job.get("target_db") or "")
    current_db = _db_name(make_url(get_settings().database_url).database or "")
    admin = await _admin_conn()
    try:
        if not await _database_exists(admin, target_db):
            raise RestoreRequestError("prepared restore database is missing; prepare again", 409)
        target_url = archive.postgres_urls(target_db)[1]
        sign_in = await archive.verify_signin(target_url, username, secret, require_owner=True)
        if not sign_in.get("ok"):
            raise RestoreRequestError(sign_in.get("detail") or "owner sign-in failed", 422)
        old_db = _db_name(f"{current_db}_old_{job_id}"[:60])
        if await _database_exists(admin, old_db):
            raise RestoreRequestError("an old restore copy with this id already exists", 409)
    finally:
        await admin.close()

    # A fresh safety copy catches edits made between prepare and activation.
    async with SessionLocal() as session:
        safety = await backups.run_backup(session)
    if not safety.get("ok"):
        raise RestoreRequestError("safety backup failed: " + str(safety.get("error") or "unknown error"), 409)

    settings = get_settings()
    data_dir = Path(settings.data_dir)
    photos_dir = data_dir / "photos"
    old_photos = data_dir / f"photos_old_{job_id}"
    if photos_dir.exists() and old_photos.exists():
        raise RestoreRequestError("an old photo copy with this id already exists", 409)

    from ..db import engine

    await engine.dispose()
    admin = await _admin_conn()
    old_renamed = False
    new_renamed = False
    photos_backed = False
    photos_installed = False
    try:
        await _terminate(admin, current_db)
        await _terminate(admin, target_db)
        await admin.execute(f"ALTER DATABASE {_quote_ident(current_db)} RENAME TO {_quote_ident(old_db)}")
        old_renamed = True
        await admin.execute(f"ALTER DATABASE {_quote_ident(target_db)} RENAME TO {_quote_ident(current_db)}")
        new_renamed = True
    except Exception as exc:  # noqa: BLE001 - compensate partial database rename
        try:
            if new_renamed:
                await admin.execute(f"ALTER DATABASE {_quote_ident(current_db)} RENAME TO {_quote_ident(target_db)}")
            if old_renamed:
                await admin.execute(f"ALTER DATABASE {_quote_ident(old_db)} RENAME TO {_quote_ident(current_db)}")
        except Exception:  # noqa: BLE001
            log.exception("restore activation database compensation failed")
        await admin.close()
        await engine.dispose()
        raise RestoreRequestError(f"could not switch database: {str(exc)[:200]}", 500) from exc
    await admin.close()
    try:
        # Photos switch after the database rename; keep the old folder until accept.
        # A farm without photos keeps an empty folder, so "undo" always finds the old copy.
        photos_dir.mkdir(parents=True, exist_ok=True)
        photos_dir.rename(old_photos)
        photos_backed = True
        stage_photos.rename(photos_dir)
        photos_installed = True
        epoch = rotate_sync_epoch()
        now = datetime.now(UTC).isoformat()
        await _set_apply_record(now, job_id, safety.get("file"))
        job.update(
            status="activated",
            activated_at=now,
            old_db=old_db,
            old_photos=f"photos_old_{job_id}",
            safety_copy=safety,
            sign_in={
                "ok": True,
                "detail": sign_in["detail"],
                "role": sign_in.get("role"),
                "username": username.strip(),
            },
            sync_epoch=epoch,
        )
        _write_job(job)
        return {
            "ok": True,
            "job_id": job_id,
            "activated_at": now,
            "file": job.get("file"),
            "safety_file": safety.get("file"),
            "old_db": old_db,
            "sync_epoch": epoch,
            "checks": job.get("checks", []),
            "counts": job.get("counts", {}),
        }
    except Exception as exc:  # noqa: BLE001 - put the old copy back if swapping files failed
        log.exception("restore activation failed after database switch; rolling back")
        await engine.dispose()
        admin = await _admin_conn()
        try:
            await _terminate(admin, current_db)
            await admin.execute(f"ALTER DATABASE {_quote_ident(current_db)} RENAME TO {_quote_ident(target_db)}")
            await admin.execute(f"ALTER DATABASE {_quote_ident(old_db)} RENAME TO {_quote_ident(current_db)}")
        except Exception:  # noqa: BLE001
            log.exception("could not put old database back after failed activation")
        finally:
            await admin.close()
        try:
            if photos_installed and photos_dir.exists():
                photos_dir.rename(stage_photos)
            if photos_backed and old_photos.exists():
                old_photos.rename(photos_dir)
        except Exception:  # noqa: BLE001
            log.exception("could not put old photos back after failed activation")
        await engine.dispose()
        raise RestoreRequestError(f"activation failed and was rolled back: {str(exc)[:200]}", 500) from exc


async def rollback(job_id: str, confirm: str) -> dict:
    """Undo an activated restore before the owner accepts it."""
    if confirm != "ROLLBACK":
        raise RestoreRequestError('type "ROLLBACK" to confirm rollback')
    job_id = _job_id(job_id)
    job = _read_job(job_id)
    if job.get("status") != "activated":
        raise RestoreRequestError(f"restore job is not active (status: {job.get('status')})", 409)
    old_db = _db_name(job.get("old_db") or "")
    current_db = _db_name(make_url(get_settings().database_url).database or "")
    if old_db != f"{current_db}_old_{job_id}"[:60] or job.get("old_photos") != f"photos_old_{job_id}":
        raise RestoreRequestError("restore job names do not match this Hub; refusing to move data", 409)
    admin = await _admin_conn()
    try:
        if not await _database_exists(admin, old_db):
            raise RestoreRequestError("previous database copy is missing; cannot roll back", 409)
    finally:
        await admin.close()
    settings = get_settings()
    data_dir = Path(settings.data_dir)
    photos_dir = data_dir / "photos"
    old_photos = data_dir / str(job.get("old_photos") or "")
    if not old_photos.is_dir() or data_dir.resolve() not in old_photos.resolve().parents:
        raise RestoreRequestError("previous photos copy is missing; cannot roll back", 409)
    failed_db = _db_name(f"{current_db}_rollback_{job_id}"[:60])
    failed_photos = data_dir / f"photos_rollback_{job_id}"

    from ..db import engine

    await engine.dispose()
    admin = await _admin_conn()
    try:
        await _terminate(admin, current_db)
        await _terminate(admin, old_db)
        await admin.execute(f"ALTER DATABASE {_quote_ident(current_db)} RENAME TO {_quote_ident(failed_db)}")
        await admin.execute(f"ALTER DATABASE {_quote_ident(old_db)} RENAME TO {_quote_ident(current_db)}")
    except Exception as exc:  # noqa: BLE001
        await admin.close()
        await engine.dispose()
        raise RestoreRequestError(f"could not roll back database: {str(exc)[:200]}", 500) from exc
    else:
        await admin.close()
    try:
        if photos_dir.exists():
            photos_dir.rename(failed_photos)
        old_photos.rename(photos_dir)
        epoch = rotate_sync_epoch()
        now = datetime.now(UTC).isoformat()
        job.update(
            status="rolled_back",
            rolled_back_at=now,
            failed_db=failed_db,
            failed_photos=failed_photos.name,
            sync_epoch=epoch,
        )
        _write_job(job)
        return {
            "ok": True,
            "job_id": job_id,
            "rolled_back_at": now,
            "sync_epoch": epoch,
            "previous_database_kept_as": failed_db,
        }
    except Exception as exc:  # noqa: BLE001
        log.exception("restore rollback photo switch failed")
        await engine.dispose()
        raise RestoreRequestError(f"database rolled back but photos did not switch: {str(exc)[:200]}", 500) from exc


async def accept(job_id: str, confirm: str) -> dict:
    """Accept an activated restore and clean up the kept old database/photos."""
    if confirm != "ACCEPT":
        raise RestoreRequestError('type "ACCEPT" to confirm the restored copy')
    job_id = _job_id(job_id)
    job = _read_job(job_id)
    if job.get("status") != "activated":
        raise RestoreRequestError(f"restore job is not active (status: {job.get('status')})", 409)
    current_db = _db_name(make_url(get_settings().database_url).database or "")
    old_db = _db_name(job.get("old_db") or "")
    if old_db != f"{current_db}_old_{job_id}"[:60] or job.get("old_photos") != f"photos_old_{job_id}":
        raise RestoreRequestError("restore job names do not match this Hub; refusing to delete data", 409)
    admin = await _admin_conn()
    try:
        if await _database_exists(admin, old_db):
            await admin.execute(f"DROP DATABASE IF EXISTS {_quote_ident(old_db)} WITH (FORCE)")
    finally:
        await admin.close()
    settings = get_settings()
    data_dir = Path(settings.data_dir).resolve()
    old_photos = (data_dir / str(job.get("old_photos") or "")).resolve()
    if old_photos.is_dir() and data_dir in old_photos.parents:
        shutil.rmtree(old_photos, ignore_errors=True)
    stage = _stage_dir(job_id)
    if stage.exists():
        shutil.rmtree(stage, ignore_errors=True)
    now = datetime.now(UTC).isoformat()
    job.update(status="accepted", accepted_at=now)
    _write_job(job)
    return {"ok": True, "job_id": job_id, "accepted_at": now}
