"""Plain sentences for storage failures (H46 rough conditions).

A full disk, a read-only card or a backup share that went away used to reach
the owner as "Internal Server Error" or a Python errno string. These helpers
turn the storage cases we can recognize into one clear sentence; anything else
is left for the caller.
"""

from __future__ import annotations

import errno

from sqlalchemy.exc import DBAPIError

HUB_DISK_FULL = "The Hub's disk is full. Free space on the Hub and try again."
HUB_STORAGE_READ_ONLY = "The Hub's storage is read-only. Check the Hub's disk and try again."
HUB_STORAGE_UNAVAILABLE = "The Hub's storage is not available. Check the Hub's disk and try again."
HUB_GENERIC = "The Hub could not finish that. Try again."

BACKUP_DISK_FULL = "The backup could not be written because a disk is full. Free space and try again."
BACKUP_READ_ONLY = "The backup location is read-only. Check the backup disk or network share and try again."
BACKUP_NOT_CONNECTED = "The backup location is not connected. Check the backup disk or network share and try again."
BACKUP_GENERIC = "The backup could not be completed. Check the backup disk or network share and try again."

_FULL_WORDS = ("no space left on device", "disk full", "could not extend file", "quota exceeded")
# "permission denied" is intentionally not here: it is ambiguous (not always read-only).
_READ_ONLY_WORDS = ("read-only file system", "read-only transaction")
_GONE_WORDS = (
    "no such file or directory",
    "input/output error",
    "stale file handle",
    "transport endpoint is not connected",
    "not connected",
    "permission denied",
)


def _message_text(exc: BaseException) -> str:
    parts = [str(exc)]
    orig = getattr(exc, "orig", None)
    if orig is not None:
        parts.append(str(orig))
    return " ".join(parts).lower()


def _db_sqlstate(exc: BaseException) -> str | None:
    orig = getattr(exc, "orig", None)
    for value in (exc, orig):
        state = getattr(value, "sqlstate", None) or getattr(value, "pgcode", None)
        if isinstance(state, str) and state:
            return state
    return None


def storage_message(exc: BaseException) -> str | None:
    """Return one clear sentence for a full/read-only/unavailable storage error."""
    if isinstance(exc, DBAPIError):
        state = _db_sqlstate(exc)
        text = _message_text(exc)
        if state == "53100" or any(word in text for word in _FULL_WORDS):
            return HUB_DISK_FULL
        if state == "25006" or any(word in text for word in _READ_ONLY_WORDS):
            return HUB_STORAGE_READ_ONLY
        # "permission denied" is ambiguous; treat as unavailable, not read-only.
        if any(word in text for word in _GONE_WORDS):
            return HUB_STORAGE_UNAVAILABLE
        return None
    if isinstance(exc, OSError):
        code = exc.errno
        if code in (errno.ENOSPC, errno.EDQUOT):
            return HUB_DISK_FULL
        if code == errno.EROFS:
            return HUB_STORAGE_READ_ONLY
        if code in (errno.EACCES, errno.EPERM, errno.EIO, errno.ENOTCONN, errno.ESTALE, errno.ENODEV, errno.ETIMEDOUT):
            return HUB_STORAGE_UNAVAILABLE
        text = _message_text(exc)
        if any(word in text for word in _FULL_WORDS):
            return HUB_DISK_FULL
        if any(word in text for word in _READ_ONLY_WORDS):
            return HUB_STORAGE_READ_ONLY
        if any(word in text for word in _GONE_WORDS):
            return HUB_STORAGE_UNAVAILABLE
    return None


def backup_error_message(exc: BaseException) -> str:
    """One clear sentence for a failed backup write or target, else a generic one."""
    code = getattr(exc, "errno", None)
    text = _message_text(exc)
    if code in (errno.ENOSPC, errno.EDQUOT) or any(word in text for word in _FULL_WORDS):
        return BACKUP_DISK_FULL
    # EROFS is clearly read-only; EACCES/EPERM are ambiguous (not always read-only).
    if code == errno.EROFS or any(word in text for word in _READ_ONLY_WORDS):
        return BACKUP_READ_ONLY
    if code in (errno.EACCES, errno.EPERM, errno.ENOENT, errno.EIO, errno.ESTALE, errno.ENOTCONN, errno.ENODEV, errno.ETIMEDOUT) or any(
        word in text for word in _GONE_WORDS
    ):
        return BACKUP_NOT_CONNECTED
    return BACKUP_GENERIC
