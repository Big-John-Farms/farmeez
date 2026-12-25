"""Backups: database dump + photos in one .tar.gz, written to the backup mount.

The mount (BACKUP_DIR) can be a local disk or a network share mounted on the
host. Admin settings choose the sub-folder, the hour and how many to keep."""

import asyncio
import errno
import html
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
from ..storage_errors import backup_error_message
from . import archive, settings_store
from .archive import ArchiveError, disk_free

log = logging.getLogger("farmeez.backup")
PREFIX = "farmeez-"
PLAIN_SUFFIX = ".tar.gz"


def is_backup_filename(name: str) -> bool:
    return archive.is_backup_filename(name)


def backup_files(folder: Path) -> list[Path]:
    """Newest first: both unlocked .tar.gz and password-locked .tar.gz.enc."""
    if not folder.is_dir():
        return []
    files = list(folder.glob(f"{PREFIX}*{PLAIN_SUFFIX}")) + list(folder.glob(f"{PREFIX}*{archive.ENC_SUFFIX}"))
    return sorted(files, reverse=True)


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
    return [
        {
            "name": f.name,
            "size": f.stat().st_size,
            "encrypted": f.name.endswith(archive.ENC_SUFFIX),
        }
        for f in backup_files(folder)
    ]


async def run_backup(session: AsyncSession, password: str | None = None) -> dict:
    cfg = await settings_store.get_all(session)
    started = datetime.now(UTC)
    if password == "":
        password = None
    result: dict = {"at": started.isoformat(), "ok": False, "encrypted": bool(password)}
    try:
        if password is not None and not isinstance(password, str):
            raise ValueError("backup password must be text")
        # A missing mount is not a folder to create on the Hub's own disk: the
        # backup would look good while sitting on the wrong drive (H46).
        base = Path(get_settings().backup_dir)
        if not base.is_dir():
            raise FileNotFoundError(errno.ENOENT, "backup location is not connected", str(base))
        folder = backup_folder(cfg["backup_subdir"])
        folder.mkdir(parents=True, exist_ok=True)
        suffix = archive.ENC_SUFFIX if password else PLAIN_SUFFIX
        name = f"{PREFIX}{started:%Y%m%d-%H%M%S}-{started.microsecond // 1000:03d}{suffix}"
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
            await asyncio.to_thread(_write_archive, folder / name, dump, manifest_path, password)
        _prune(folder, int(cfg["backup_keep"]))
        result.update(ok=True, file=name, size=(folder / name).stat().st_size, encrypted=bool(password))
    except Exception as exc:  # noqa: BLE001 - report every failure to the admin screen
        log.exception("backup failed")
        message = backup_error_message(exc)
        for secret_value in (make_url(get_settings().database_url).password, password):
            if secret_value:
                message = message.replace(str(secret_value), "***")
        result["error"] = message[:500]
    await settings_store.put(session, "_last_backup", result)
    if result["ok"]:
        await settings_store.put(session, "_last_good_backup", result)
    await session.commit()
    return result


def _write_archive(
    target: Path,
    dump: Path,
    manifest_path: Path | None = None,
    password: str | None = None,
) -> None:
    partial = target.with_name(target.name + ".partial")
    photos = Path(get_settings().data_dir) / "photos"
    try:
        if password:
            with partial.open("wb") as raw:
                writer = archive.EncryptedBackupWriter(raw, password)
                with tarfile.open(fileobj=writer, mode="w:gz") as tar:
                    if manifest_path is not None:
                        tar.add(manifest_path, arcname=archive.MANIFEST_NAME)
                    tar.add(dump, arcname=archive.DUMP_NAME)
                    if photos.is_dir():
                        tar.add(photos, arcname=archive.PHOTOS_DIR)
                writer.close()
        else:
            with tarfile.open(partial, "w:gz") as tar:
                if manifest_path is not None:
                    tar.add(manifest_path, arcname=archive.MANIFEST_NAME)
                tar.add(dump, arcname=archive.DUMP_NAME)
                if photos.is_dir():
                    tar.add(photos, arcname=archive.PHOTOS_DIR)
        os.replace(partial, target)
    except BaseException:
        partial.unlink(missing_ok=True)
        raise


def _prune(folder: Path, keep: int) -> None:
    files = backup_files(folder)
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
    backup_password: str | None = None,
) -> dict:
    """Restore the newest (or named) backup into a temporary database and verify it.

    The temporary database and extracted attachments are always removed. The
    live database and settings are never changed; only `_last_restore_check`
    is recorded. The report compares the archive manifest with the restored
    copy, checks schema, settings, attachments and (when credentials are
    supplied) owner sign-in against the restored copy. A password-locked
    backup needs ``backup_password``; the password is never stored or logged.
    """
    cfg = await settings_store.get_all(session)
    started = datetime.now(UTC)
    result: dict = {"at": started.isoformat(), "ok": False, "checks": [], "encrypted": False}
    tmp_db = f"farmeez_restore_{uuid.uuid4().hex[:10]}"
    admin_url, dest_url = archive.postgres_urls(tmp_db)
    created = False
    try:
        folder = backup_folder(cfg["backup_subdir"])
        if filename:
            if not is_backup_filename(filename):
                raise ValueError("invalid backup file")
            path = folder / filename
        else:
            files = backup_files(folder)
            if not files:
                raise FileNotFoundError("no backup files")
            path = files[0]
        if not path.is_file():
            raise FileNotFoundError("backup file not found")
        current_snapshot = await archive.db_snapshot()
        with tempfile.TemporaryDirectory() as tmp:
            stage = Path(tmp) / "stage"
            info = await asyncio.to_thread(
                archive.inspect_and_extract, path, stage, backup_password
            )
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
        for hidden in (backup_password, secret):
            if hidden:
                message = message.replace(str(hidden), "***")
        result["ok"] = False
        result["error"] = message[:300]
        result["checks"] = [{"id": "archive", "ok": False, "detail": message[:300]}]
    except Exception as exc:  # noqa: BLE001 - report every failure to the admin screen
        message = str(exc)
        for hidden in (make_url(get_settings().database_url).password, backup_password, secret):
            if hidden:
                message = message.replace(str(hidden), "***")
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


# Printable recovery sheet (H42). Thai lines are drafts marked TH-REVIEW.
RECOVERY_TEXT = {
    "en": {
        "title": "Backup recovery sheet",
        "print_button": "Print this page",
        "subtitle": "Print this page and keep it somewhere safe, away from the Hub.",
        "warning": archive.LOCK_WARNING_EN,
        "warning_note": (
            "The Hub does not store the backup password and cannot reset it. "
            "If you lose the password, a password-locked backup cannot be restored."
        ),
        "password_place": "Where the password is kept: ______________________________________",
        "no_password_note": (
            "The Hub prints this sheet without the password. Keep the password "
            "somewhere else, safe from the Hub and from the backup files."
        ),
        "farm": "Farm",
        "hub": "Hub id",
        "generated": "Printed",
        "folder": "Backup folder",
        "backups": "Backups on this Hub",
        "selected": "This backup",
        "file": "File",
        "size": "Size",
        "locked": "Locked with a password",
        "unlocked": "No password",
        "none": "No backup files found.",
        "restore_heading": "How to restore",
        "steps": [
            "In Settings, open Data and backup, then Restore.",
            "Choose the backup file and type the backup password when the file is locked.",
            "Enter the owner username and password that exist in that backup, then run the check.",
            "If the check passes, type RESTORE to switch. The Hub keeps a safety copy so you can undo.",
            "Keep this sheet and the password in separate safe places.",
        ],
        "footer": "Farmeez Hub printed this sheet without the password.",
    },
    "th": {  # TH-REVIEW
        "title": "ใบข้อมูลสำรองสำหรับกู้คืน",
        "print_button": "พิมพ์หน้านี้",
        "subtitle": "พิมพ์หน้านี้และเก็บไว้ในที่ปลอดภัย ห่างจาก Hub",
        "warning": archive.LOCK_WARNING_TH,
        "warning_note": (
            "Hub ไม่เก็บรหัสผ่านของข้อมูลสำรองและไม่สามารถตั้งรหัสใหม่ได้ "
            "ถ้าลืมรหัสผ่าน ข้อมูลสำรองที่ล็อกไว้จะกู้คืนไม่ได้"
        ),
        "password_place": "เก็บรหัสผ่านไว้ที่: ______________________________________",
        "no_password_note": (
            "Hub พิมพ์หน้านี้โดยไม่ใส่รหัสผ่าน เก็บรหัสผ่านไว้ที่อื่นให้ปลอดภัย "
            "ห่างจาก Hub และห่างจากไฟล์สำรอง"
        ),
        "farm": "ฟาร์ม",
        "hub": "รหัส Hub",
        "generated": "พิมพ์เมื่อ",
        "folder": "โฟลเดอร์ข้อมูลสำรอง",
        "backups": "ข้อมูลสำรองใน Hub นี้",
        "selected": "ข้อมูลสำรองนี้",
        "file": "ไฟล์",
        "size": "ขนาด",
        "locked": "ล็อกด้วยรหัสผ่าน",
        "unlocked": "ไม่มีรหัสผ่าน",
        "none": "ไม่พบไฟล์ข้อมูลสำรอง",
        "restore_heading": "วิธีกู้คืน",
        "steps": [
            "ในหน้าตั้งค่า เปิด ข้อมูลและการสำรอง แล้วเลือก กู้คืน",
            "เลือกไฟล์ข้อมูลสำรอง และใส่รหัสผ่านของข้อมูลสำรองเมื่อไฟล์ถูกล็อก",
            "ใส่ชื่อผู้ใช้และรหัสผ่านเจ้าของที่มีอยู่ในข้อมูลสำรองนั้น แล้วตรวจสอบ",
            "ถ้าผ่าน พิมพ์ RESTORE เพื่อสลับข้อมูล Hub จะเก็บสำเนาปลอดภัยไว้ให้ย้อนกลับได้",
            "เก็บใบนี้กับรหัสผ่านไว้คนละที่ที่ปลอดภัย",
        ],
        "footer": "Farmeez Hub พิมพ์หน้านี้โดยไม่ใส่รหัสผ่าน",
    },
}


def _format_size(size: int) -> str:
    if size >= 1024 * 1024:
        return f"{size / (1024 * 1024):.1f} MB"
    if size >= 1024:
        return f"{size / 1024:.1f} KB"
    return f"{size} B"


async def recovery_sheet(session: AsyncSession, filename: str | None = None, lang: str = "en") -> str:
    """Printable HTML recovery sheet with the exact lock warning and no password."""
    if lang not in RECOVERY_TEXT:
        raise ValueError("unsupported language")
    text = RECOVERY_TEXT[lang]
    cfg = await settings_store.get_all(session)
    folder = backup_folder(cfg["backup_subdir"])
    entries = list_backups(cfg["backup_subdir"])
    if filename:
        if not is_backup_filename(filename):
            raise ValueError("invalid backup file")
        if not (folder / filename).is_file():
            raise FileNotFoundError("backup file not found")
        selected = filename
    else:
        selected = entries[0]["name"] if entries else None
    selected_entry = next((e for e in entries if e["name"] == selected), None)
    now = datetime.now(UTC).strftime("%Y-%m-%d %H:%M UTC")
    esc = html.escape
    rows = []
    for entry in entries[:50]:
        marked = ' class="chosen"' if entry["name"] == selected else ""
        lock = text["locked"] if entry["encrypted"] else text["unlocked"]
        rows.append(
            f"<tr{marked}><td>{esc(entry['name'])}</td>"
            f"<td>{esc(_format_size(entry['size']))}</td><td>{esc(lock)}</td></tr>"
        )
    table = (
        "<table><thead><tr>"
        f"<th>{esc(text['file'])}</th><th>{esc(text['size'])}</th><th></th>"
        "</tr></thead><tbody>" + "".join(rows) + "</tbody></table>"
        if rows
        else f"<p>{esc(text['none'])}</p>"
    )
    if selected_entry:
        selected_lock = text["locked"] if selected_entry["encrypted"] else text["unlocked"]
        selected_box = (
            f"<div class=\"box\"><p><b>{esc(text['selected'])}</b></p>"
            f"<p>{esc(selected_entry['name'])}<br>"
            f"{esc(_format_size(selected_entry['size']))} · {esc(selected_lock)}</p></div>"
        )
    else:
        selected_box = ""
    steps = "".join(f"<li>{esc(step)}</li>" for step in text["steps"])
    return f"""<!doctype html>
<html lang="{esc(lang)}">
<meta charset="utf-8">
<title>{esc(text['title'])}</title>
<style>
  body {{ font-family: system-ui, "Noto Sans Thai", sans-serif; margin: 0 auto; max-width: 820px; padding: 24px; color: #111; line-height: 1.45; }}
  h1 {{ margin: 0 0 4px; }}
  .warning {{ border: 3px solid #a00; padding: 14px 16px; margin: 18px 0; font-size: 1.2em; font-weight: 700; }}
  .box, .info {{ border: 1px solid #555; padding: 10px 14px; margin: 12px 0; }}
  table {{ border-collapse: collapse; width: 100%; margin: 10px 0; font-size: 0.92em; }}
  th, td {{ border: 1px solid #777; padding: 6px 8px; text-align: left; }}
  tr.chosen td {{ font-weight: 700; }}
  .line {{ margin: 20px 0 8px; font-size: 1.1em; }}
  .print {{ padding: 8px 16px; }}
  @media print {{ .no-print {{ display: none; }} body {{ max-width: none; padding: 0; }} @page {{ size: A4; margin: 16mm; }} }}
</style>
<body>
<button type="button" class="no-print print" onclick="window.print()">{esc(text['print_button'])}</button>
<h1>{esc(text['title'])}</h1>
<p>{esc(text['subtitle'])}</p>
<div class="warning">{esc(text['warning'])}</div>
<p>{esc(text['warning_note'])}</p>
<div class="info">
  <p>{esc(text['farm'])}: {esc(str(cfg.get('farm_name') or ''))}<br>
  {esc(text['hub'])}: {esc(str(cfg.get('hub_id') or ''))}<br>
  {esc(text['generated'])}: {esc(now)}<br>
  {esc(text['folder'])}: {esc(str(cfg.get('backup_subdir') or ''))}</p>
</div>
<h2>{esc(text['selected'])}</h2>
{selected_box}
<h2>{esc(text['backups'])}</h2>
{table}
<div class="line">{esc(text['password_place'])}</div>
<p>{esc(text['no_password_note'])}</p>
<h2>{esc(text['restore_heading'])}</h2>
<ol>{steps}</ol>
<footer><p>{esc(text['footer'])}</p></footer>
</body>
</html>
"""
