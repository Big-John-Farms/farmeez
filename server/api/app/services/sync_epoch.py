"""Sync restore generation ("sync epoch").

Kept in a small file under DATA_DIR, outside the database backup: a fresh
replacement Hub (new DATA_DIR) starts a new random epoch, and a browser
restore must call rotate_sync_epoch() after switching databases. Phones that
see a different epoch reset their cursor and re-offer local rows instead of
silently missing changes after a backup restore (T1/A4).
"""

from __future__ import annotations

import uuid
from pathlib import Path

from ..config import get_settings

EPOCH_FILE = "sync_epoch"


def _epoch_path() -> Path:
    return Path(get_settings().data_dir) / EPOCH_FILE


def get_sync_epoch() -> str:
    path = _epoch_path()
    try:
        value = path.read_text(encoding="utf-8").strip()
        if value:
            return value
    except OSError:
        pass
    value = uuid.uuid4().hex
    path.parent.mkdir(parents=True, exist_ok=True)
    # Unique temp file per call: concurrent rotate/get never share a partial file.
    tmp = path.with_name(f"{EPOCH_FILE}.{uuid.uuid4().hex}.tmp")
    try:
        tmp.write_text(value, encoding="utf-8")
        tmp.replace(path)
    finally:
        tmp.unlink(missing_ok=True)
    return value


def rotate_sync_epoch() -> str:
    """Start a new restore generation (call after a real database restore)."""
    value = uuid.uuid4().hex
    path = _epoch_path()
    path.parent.mkdir(parents=True, exist_ok=True)
    # Unique temp file per call: concurrent rotate/get never share a partial file.
    tmp = path.with_name(f"{EPOCH_FILE}.{uuid.uuid4().hex}.tmp")
    try:
        tmp.write_text(value, encoding="utf-8")
        tmp.replace(path)
    finally:
        tmp.unlink(missing_ok=True)
    return value
