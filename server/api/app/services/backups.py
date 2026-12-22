"""Backups: database dump + photos in one .tar.gz, written to the backup mount.

The mount (BACKUP_DIR) can be a local disk or a network share mounted on the
host. Admin settings choose the sub-folder, the hour and how many to keep."""

import asyncio
import json
import logging
import os
import shutil
import tarfile
import tempfile
import uuid
from datetime import UTC, datetime
from pathlib import Path

import asyncpg
from sqlalchemy.engine import make_url
from sqlalchemy.ext.asyncio import AsyncSession

from ..config import get_settings
from . import archive, settings_store
from .archive import ArchiveError, disk_free

log = logging.getLogger("farmeez.backup")
PREFIX = "farmeez-"


def _libpq_url(url: str) -> str:
    return url.replace("postgresql+asyncpg://", "postgresql://", 1)


def backup_folder(subdir: str) -> Path:
    base = Path(get_settings().backup_dir).resolve()
    folder = (base / subdir).resolve()
    if folder != base and base not in folder.parents:
        raise ValueError("backup folder must be inside the backup mount")
    return folder


def list_backups(subdir: str) -> list[dict]:
    folder = backup_folder(subdir)
    if not folder.is_dir():
        return []
    files = sorted(folder.glob(f"{PREFIX}*.tar.gz"), reverse=True)
    return [{"name": f.name, "size": f.stat().st_size} for f in files]


async def run_backup(session: AsyncSession) -> dict:
    cfg = await settings_store.get_all(session)
    started = datetime.now(UTC)
    result: dict = {"at": started.isoformat(), "ok": False}
    try:
        folder = backup_folder(cfg["backup_subdir"])
        folder.mkdir(parents=True, exist_ok=True)
        name = f"{PREFIX}{started:%Y%m%d-%H%M%S}-{started.microsecond // 1000:03d}.tar.gz"
        with tempfile.TemporaryDirectory() as tmp:
            dump = Path(tmp) / "db.dump"
            dump_url, pg_env = archive.pg_env()
            proc = await asyncio.create_subprocess_exec(
                "pg_dump",
                "--format=custom",
                f"--file={dump}",
                f"--dbname={dump_url}",
                stderr=asyncio.subprocess.PIPE,
                env=pg_env,
            )
            _, err = await proc.communicate()
            if proc.returncode != 0:
                raise RuntimeError(f"pg_dump failed: {err.decode(errors='replace')[:300]}")
            dump_sha = await asyncio.to_thread(archive.sha256_file, dump)
            snapshot = await archive.db_snapshot()
            photos = await asyncio.to_thread(archive.scan_photos, Path(get_settings().data_dir) / "photos")
            manifest_path = Path(tmp) / archive.MANIFEST_NAME
            manifest = archive.build_manifest(
                created_at=started.isoformat(),
                dump_sha256=dump_sha,
                dump_size=dump.stat().st_size,
                snapshot=snapshot,
                photos=photos,
            )
            manifest_path.write_text(json.dumps(manifest, ensure_ascii=False, separators=(",", ":")), encoding="utf-8")
            await asyncio.to_thread(_write_archive, folder / name, dump, manifest_path)
        _prune(folder, int(cfg["backup_keep"]))
        result.update(ok=True, file=name, size=(folder / name).stat().st_size)
    except Exception as exc:  # noqa: BLE001 - report every failure to the admin screen
        log.exception("backup failed")
        message = str(exc)
        password = make_url(get_settings().database_url).password
        if password:
            message = message.replace(str(password), "***")
        result["error"] = message[:500]
    await settings_store.put(session, "_last_backup", result)
    if result["ok"]:
        await settings_store.put(session, "_last_good_backup", result)
    await session.commit()
    return result


def _write_archive(target: Path, dump: Path, manifest_path: Path | None = None) -> None:
    partial = target.with_suffix(".partial")
    photos = Path(get_settings().data_dir) / "photos"
    with tarfile.open(partial, "w:gz") as tar:
        if manifest_path is not None:
            tar.add(manifest_path, arcname=archive.MANIFEST_NAME)
        tar.add(dump, arcname=archive.DUMP_NAME)
        if photos.is_dir():
            tar.add(photos, arcname=archive.PHOTOS_DIR)
    os.replace(partial, target)


def _prune(folder: Path, keep: int) -> None:
    files = sorted(folder.glob(f"{PREFIX}*.tar.gz"), reverse=True)
    for old in files[max(keep, 1) :]:
        old.unlink(missing_ok=True)


RESTORE_TABLES = ("areas", "users", "assets", "logs", "photos", "devices", "alerts", "sync_devices")


async def drop_database(db_name: str) -> None:
    """Drop a temporary/old restore database (reported failures are ignored)."""
    if not db_name or '"' in db_name or "/" in db_name or not all(c.isalnum() or c in "_-" for c in db_name):
        raise ValueError("invalid database name")
    admin_url, _ = archive.postgres_urls(db_name)
    admin = await asyncpg.connect(admin_url)
    try:
        await admin.execute(f'DROP DATABASE IF EXISTS "{db_name}" WITH (FORCE)')
    finally:
        await admin.close()


async def restore_to_database(dump_path: Path, db_name: str) -> str:
    """Create db_name and pg_restore dump_path into it; returns the target URL.

    On failure the newly created database is dropped before raising.
    """
    if not db_name or '"' in db_name or "/" in db_name:
        raise ValueError("invalid database name")
    admin_url, dest_url = archive.postgres_urls(db_name)
    pg_restore = shutil.which("pg_restore")
    if not pg_restore:
        raise RuntimeError("pg_restore is not available")
    admin = await asyncpg.connect(admin_url)
    try:
        try:
            await admin.execute(f'CREATE DATABASE "{db_name}"')
        except Exception:
            # A leftover database from an earlier attempt must not block retries.
            await drop_database(db_name)
            raise
    finally:
        await admin.close()
    try:
        safe_url, pg_env = archive.pg_env(dest_url)
        proc = await asyncio.create_subprocess_exec(
            pg_restore,
            "--no-owner",
            "--no-privileges",
            f"--dbname={safe_url}",
            str(dump_path),
            stdout=asyncio.subprocess.PIPE,
            stderr=asyncio.subprocess.PIPE,
            env=pg_env,
        )
        _, err = await proc.communicate()
        if proc.returncode != 0:
            raise RuntimeError("pg_restore failed: " + err.decode(errors="replace")[:300])
    except Exception:
        await drop_database(db_name)
        raise
    return dest_url


def _postgres_urls(database: str) -> tuple[str, str]:
    return archive.postgres_urls(database)


async def restore_check(
    session: AsyncSession,
    filename: str | None = None,
    *,
    username: str | None = None,
    secret: str | None = None,
) -> dict:
    """Restore the newest (or named) backup into a temporary database and verify it.

    The temporary database and extracted attachments are always removed. The
    live database and settings are never changed; only `_last_restore_check`
    is recorded. The report compares the archive manifest with the restored
    copy, checks schema, settings, attachments and (when credentials are
    supplied) owner sign-in against the restored copy.
    """
    cfg = await settings_store.get_all(session)
    started = datetime.now(UTC)
    result: dict = {"at": started.isoformat(), "ok": False, "checks": []}
    tmp_db = f"farmeez_restore_{uuid.uuid4().hex[:10]}"
    admin_url, dest_url = archive.postgres_urls(tmp_db)
    created = False
    try:
        folder = backup_folder(cfg["backup_subdir"])
        if filename:
            if Path(filename).name != filename or not filename.endswith(".tar.gz"):
                raise ValueError("invalid backup file")
            path = folder / filename
        else:
            files = sorted(folder.glob(f"{PREFIX}*.tar.gz"), reverse=True)
            if not files:
                raise FileNotFoundError("no backup files")
            path = files[0]
        if not path.is_file():
            raise FileNotFoundError("backup file not found")
        current_snapshot = await archive.db_snapshot()
        with tempfile.TemporaryDirectory() as tmp:
            stage = Path(tmp) / "stage"
            info = await asyncio.to_thread(archive.inspect_and_extract, path, stage)
            result["archive"] = info["archive"]
            result["space"] = info["space"]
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
            dest_url = await restore_to_database(info["dump_path"], tmp_db)
            created = True
            restored_snapshot = await archive.db_snapshot(dest_url)
            extracted_photos = await asyncio.to_thread(archive.scan_photos, info["photos_dir"])
            sign_in = None
            if username and secret:
                sign_in = await archive.verify_signin(dest_url, username, secret, require_owner=True)
            checks = archive.compare_manifests(
                info=info,
                restored=restored_snapshot,
                current=current_snapshot,
                extracted_photos=extracted_photos,
                sign_in=sign_in,
            )
            conn = await asyncpg.connect(dest_url)
            try:
                counts: dict[str, int | None] = {}
                for table in RESTORE_TABLES:
                    exists = await conn.fetchval("SELECT to_regclass($1)", f"public.{table}")
                    counts[table] = (
                        int(await conn.fetchval(f'SELECT count(*) FROM "{table}"')) if exists else None
                    )
            finally:
                await conn.close()
            missing = sorted(t for t, n in counts.items() if n is None)
            if missing:
                checks = [*checks, {"id": "tables_present", "ok": False,
                                    "detail": f"missing tables: {', '.join(missing)}"}]
            failed = [
                c for c in checks
                if c["ok"] is not True and not (c["id"] == "sign_in" and c["ok"] is None)
            ]
            result.update(
                checks=checks,
                counts=counts,
                total=sum(n for n in counts.values() if n is not None),
                ok=not failed,
                file=path.name,
            )
            if failed:
                result["error"] = "restore checks failed: " + ", ".join(str(c["id"]) for c in failed)
    except (ArchiveError, ValueError, FileNotFoundError) as exc:
        message = str(exc)
        result["ok"] = False
        result["error"] = message[:300]
        result["checks"] = [{"id": "archive", "ok": False, "detail": message[:300]}]
    except Exception as exc:  # noqa: BLE001 - report every failure to the admin screen
        message = str(exc)
        password = make_url(get_settings().database_url).password
        if password:
            message = message.replace(str(password), "***")
        result["error"] = message[:300]
        result["checks"] = [{"id": "restore", "ok": False, "detail": message[:300]}]
    finally:
        if created:
            try:
                admin = await asyncpg.connect(admin_url)
                try:
                    await admin.execute(f'DROP DATABASE IF EXISTS "{tmp_db}" WITH (FORCE)')
                finally:
                    await admin.close()
            except Exception:  # noqa: BLE001 - leave no temp DB behind if possible
                log.warning("could not drop restore-check database %s", tmp_db)
    result["checked_at"] = datetime.now(UTC).isoformat()
    await settings_store.put(session, "_last_restore_check", result)
    await session.commit()
    return result
