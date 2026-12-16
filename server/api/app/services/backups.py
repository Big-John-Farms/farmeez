"""Backups: database dump + photos in one .tar.gz, written to the backup mount.

The mount (BACKUP_DIR) can be a local disk or a network share mounted on the
host. Admin settings choose the sub-folder, the hour and how many to keep."""

import asyncio
import logging
import os
import tarfile
import tempfile
from datetime import UTC, datetime
from pathlib import Path

from sqlalchemy.ext.asyncio import AsyncSession

from ..config import get_settings
from . import settings_store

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
            proc = await asyncio.create_subprocess_exec(
                "pg_dump",
                "--format=custom",
                f"--file={dump}",
                f"--dbname={_libpq_url(get_settings().database_url)}",
                stderr=asyncio.subprocess.PIPE,
            )
            _, err = await proc.communicate()
            if proc.returncode != 0:
                raise RuntimeError(f"pg_dump failed: {err.decode(errors='replace')[:300]}")
            await asyncio.to_thread(_write_archive, folder / name, dump)
        _prune(folder, int(cfg["backup_keep"]))
        result.update(ok=True, file=name, size=(folder / name).stat().st_size)
    except Exception as exc:  # noqa: BLE001 - report every failure to the admin screen
        log.exception("backup failed")
        result["error"] = str(exc)[:500]
    await settings_store.put(session, "_last_backup", result)
    if result["ok"]:
        await settings_store.put(session, "_last_good_backup", result)
    await session.commit()
    return result


def _write_archive(target: Path, dump: Path) -> None:
    partial = target.with_suffix(".partial")
    photos = Path(get_settings().data_dir) / "photos"
    with tarfile.open(partial, "w:gz") as tar:
        tar.add(dump, arcname="db.dump")
        if photos.is_dir():
            tar.add(photos, arcname="photos")
    os.replace(partial, target)


def _prune(folder: Path, keep: int) -> None:
    files = sorted(folder.glob(f"{PREFIX}*.tar.gz"), reverse=True)
    for old in files[max(keep, 1) :]:
        old.unlink(missing_ok=True)
