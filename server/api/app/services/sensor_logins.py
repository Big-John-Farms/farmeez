"""Per-sensor MQTT logins (H41/T7).

Each sensor gets its own Mosquitto username and password. The database stores
only the mosquitto_passwd-compatible hash; the plain password is returned once.
The Hub writes password and ACL fragments for the broker entrypoint to merge
into its password and ACL files, with no extra service.
"""

from __future__ import annotations

import asyncio
import base64
import hashlib
import logging
import os
import re
import secrets
import threading
from datetime import UTC, datetime
from pathlib import Path
from typing import Any

from sqlalchemy import select, text
from sqlalchemy.ext.asyncio import AsyncSession

from ..config import get_settings
from ..models import Device, SensorLogin, User

log = logging.getLogger("farmeez.sensor_logins")

HASH_PREFIX = "$7$101$"
SAFE_SERIAL = re.compile(r"^[A-Za-z0-9_.-]{1,64}$")
SAFE_USERNAME = re.compile(r"^[A-Za-z0-9_.-]{1,96}$")
SAFE_TOPIC_ROOT = re.compile(r"^[A-Za-z0-9_.-]+(?:/[A-Za-z0-9_.-]+)*$")

_WRITE_LOCK = threading.Lock()
_REFRESH_LOCK = asyncio.Lock()


class AuthFilesError(RuntimeError):
    """The login was saved but the broker files could not be written."""


def mosquitto_hash(password: str, salt: bytes | None = None) -> str:
    """Hash in Mosquitto 2.0's default sha512-pbkdf2 format ($7$101$...).

    101 PBKDF2-HMAC-SHA512 rounds over a 12-byte salt, 64-byte key, base64.
    Verified against eclipse-mosquitto:2.0.22 mosquitto_passwd output.
    """
    if salt is None:
        salt = secrets.token_bytes(12)
    digest = hashlib.pbkdf2_hmac("sha512", password.encode("utf-8"), salt, 101, 64)
    salt_b64 = base64.b64encode(salt).decode("ascii")
    digest_b64 = base64.b64encode(digest).decode("ascii")
    return f"{HASH_PREFIX}{salt_b64}${digest_b64}"


def hash_password(password: str) -> str:
    return mosquitto_hash(password)


def generate_password() -> str:
    """A random 24-character password (144 bits), safe in dotenv and MQTT client configs."""
    return secrets.token_urlsafe(18)


def valid_serial(serial: str) -> bool:
    """A serial may become part of an MQTT topic and an ACL line, so keep it strict."""
    return bool(SAFE_SERIAL.fullmatch(serial or ""))


def make_username(serial: str) -> str:
    """A Mosquitto username for one sensor, readable and safe in password/ACL files."""
    clean = re.sub(r"[^A-Za-z0-9_.-]", "_", serial)
    if not clean or clean != serial:
        digest = hashlib.sha256(serial.encode("utf-8")).hexdigest()[:8]
        clean = f"{clean[:40]}_{digest}"
    return f"sensor-{clean}"[:96]


def topic_for(serial: str, topic_root: str = "farm") -> str:
    return f"{topic_root.strip('/')}/{serial}/sensors"


def render_fragments(rows: list[Any]) -> tuple[str, str]:
    """Render the Hub's password and ACL fragment contents from login rows."""
    passwd_lines: list[str] = []
    acl_blocks: list[str] = []
    for row in sorted(rows, key=lambda r: r.device_serial):
        if not SAFE_USERNAME.fullmatch(row.username or ""):
            raise ValueError("invalid MQTT username")
        if not valid_serial(row.device_serial):
            raise ValueError("invalid serial for an MQTT topic")
        if not SAFE_TOPIC_ROOT.fullmatch(row.topic_root or ""):
            raise ValueError("invalid MQTT topic root")
        passwd_lines.append(f"{row.username}:{row.password_hash}\n")
        acl_blocks.append(
            f"user {row.username}\n"
            f"topic write {row.topic_root}/{row.device_serial}/sensors\n\n"
        )
    return "".join(passwd_lines), "".join(acl_blocks)


def _safe_key(client_id: str) -> str:
    key = re.sub(r"[^A-Za-z0-9_.-]", "_", client_id or "farmeez-api").strip(".")
    return (key or "farmeez-api")[:64]


def write_auth_files(auth_dir: str, client_id: str, rows: list[Any]) -> tuple[Path, Path]:
    """Atomically replace this Hub's password and ACL fragments."""
    passwd, acl = render_fragments(rows)
    base = Path(auth_dir)
    base.mkdir(parents=True, exist_ok=True)
    key = _safe_key(client_id)
    paths: list[Path] = []
    with _WRITE_LOCK:
        for suffix, content in ((".passwd", passwd), (".acl", acl)):
            target = base / f"{key}{suffix}"
            tmp = base / f".{key}{suffix}.{os.getpid()}.{secrets.token_hex(4)}.tmp"
            tmp.write_text(content, encoding="utf-8")
            os.chmod(tmp, 0o644)
            os.replace(tmp, target)
            paths.append(target)
    return paths[0], paths[1]


async def refresh_auth_files(session: AsyncSession, settings=None) -> None:
    """Write the broker fragments from the current logins; no-op when unset."""
    s = settings or get_settings()
    auth_dir = (s.mqtt_auth_dir or "").strip()
    if not auth_dir:
        log.warning("MQTT auth directory is not configured; sensor broker files were not written")
        return
    # Read and write under one lock so two logins made at the same moment
    # cannot overwrite each other's fragment with an older list.
    async with _REFRESH_LOCK:
        rows = list(
            (await session.execute(select(SensorLogin).order_by(SensorLogin.device_serial))).scalars()
        )
        write_auth_files(auth_dir, s.mqtt_client_id or "farmeez-api", rows)


async def create_login(
    session: AsyncSession, serial: str, actor: User, settings=None
) -> tuple[SensorLogin, str]:
    """Make or replace one sensor's login. Returns the row and the one-time password."""
    s = settings or get_settings()
    if not valid_serial(serial):
        raise ValueError("this sensor serial cannot be used in an MQTT topic")
    topic_root = (s.mqtt_topic_root or "farm").strip("/")
    if not SAFE_TOPIC_ROOT.fullmatch(topic_root):
        raise ValueError("MQTT topic root is not valid")
    auth_dir = (s.mqtt_auth_dir or "").strip()
    if not auth_dir:
        raise AuthFilesError("MQTT auth directory is not configured; cannot provision a broker login")
    if await session.get(Device, serial) is None:
        raise LookupError("no such device")
    # One writer per sensor so two taps cannot create two hashes at once.
    await session.execute(
        text("SELECT pg_advisory_xact_lock(hashtext(:key))"), {"key": f"sensor-login:{serial}"}
    )
    row = await session.get(SensorLogin, serial, with_for_update=True)
    password = generate_password()
    username = make_username(serial)
    password_hash = hash_password(password)
    now = datetime.now(UTC)
    if row is None:
        row = SensorLogin(
            device_serial=serial,
            username=username,
            password_hash=password_hash,
            topic_root=topic_root,
            created_by=actor.id,
            created_at=now,
        )
        session.add(row)
    else:
        row.username = username
        row.password_hash = password_hash
        row.topic_root = topic_root
        row.created_by = actor.id
        row.created_at = now
    # Write broker fragments before commit so a file failure does not leave a
    # DB login that the broker does not know about (H50 P2). The commit runs
    # INSIDE the lock: a concurrent login's fragment write must see this row
    # too (pi P1 race).
    await session.flush()
    async with _REFRESH_LOCK:
        rows = list(
            (await session.execute(select(SensorLogin).order_by(SensorLogin.device_serial))).scalars()
        )
        try:
            write_auth_files(auth_dir, s.mqtt_client_id or "farmeez-api", rows)
        except OSError as exc:
            log.exception("could not write MQTT auth files for %s", serial)
            await session.rollback()
            raise AuthFilesError(
                "the broker password files could not be updated; try again"
            ) from exc
        await session.commit()
    await session.refresh(row)
    return row, password
