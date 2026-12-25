"""Backup archive manifest, validation and comparison helpers (M2.3/A4).

A backup is a .tar.gz with ``manifest.json``, ``db.dump`` and ``photos/``.
The manifest records the database snapshot, schema migrations, settings digest
and attachment checksums so a restore can be verified against the archive
before an owner switches the live Hub (and restore into an isolated target).
Legacy archives without a manifest are still accepted and reported as legacy.
"""

from __future__ import annotations

import hashlib
import json
import os
import secrets
import shutil
import struct
import tarfile
import tempfile
from contextlib import contextmanager
from pathlib import Path
from typing import Any, BinaryIO, Iterator

import asyncpg
from cryptography.exceptions import InvalidTag
from cryptography.hazmat.primitives.ciphers.aead import AESGCM
from cryptography.hazmat.primitives.kdf.scrypt import Scrypt
from sqlalchemy.engine import make_url

from ..auth import verify_secret
from ..config import get_settings

MANIFEST_FORMAT = 1
MANIFEST_NAME = "manifest.json"
DUMP_NAME = "db.dump"
PHOTOS_DIR = "photos"
CHUNK = 1024 * 1024

# Password-locked backup container (H42 / SRP B4.2). The whole tar.gz stream
# (manifest, dump and photos) is encrypted in 1 MiB AES-256-GCM chunks. Each
# chunk and the end of the stream are authenticated, and the header is bound
# into every chunk's AAD, so a wrong password, a changed byte, a reordered
# chunk or a cut file is refused before the archive is extracted.
ENC_MAGIC = b"FARMEEZBK1\n"
ENC_FORMAT = 1
ENC_SUFFIX = ".tar.gz.enc"
ENC_CHUNK_SIZE = 1024 * 1024
ENC_SALT_BYTES = 16
ENC_NONCE_PREFIX_BYTES = 8
ENC_KEY_BYTES = 32
ENC_SCRYPT_N = 2**15
ENC_SCRYPT_R = 8
ENC_SCRYPT_P = 1
LOCK_WARNING_EN = "Without this password nobody can open the backup, not even us."
LOCK_WARNING_TH = "ถ้าไม่มีรหัสผ่านนี้ ไม่มีใครเปิดไฟล์สำรองได้ แม้แต่เราเอง"  # TH-REVIEW


class ArchiveError(ValueError):
    """Archive or manifest failed validation (reported to the admin screen)."""


def libpq_url(url: str | None = None) -> str:
    value = url or get_settings().database_url
    return value.replace("postgresql+asyncpg://", "postgresql://", 1)


def postgres_urls(database: str) -> tuple[str, str]:
    url = make_url(get_settings().database_url)
    admin = url.set(drivername="postgresql", database="postgres").render_as_string(hide_password=False)
    dest = url.set(drivername="postgresql", database=database).render_as_string(hide_password=False)
    return admin, dest


def pg_env(url: str | None = None) -> tuple[str, dict]:
    """Return a password-free connection URL and env with PGPASSWORD set.

    PostgreSQL tools accept the password from PGPASSWORD, keeping it out of
    process arguments (T8). The full URL is still used by asyncpg in memory.
    """
    target = url or get_settings().database_url
    parsed = make_url(target)
    password = parsed.password
    from sqlalchemy.engine import URL

    safe_url = URL.create(
        "postgresql",
        username=parsed.username,
        password=None,
        host=parsed.host,
        port=parsed.port,
        database=parsed.database,
        query=dict(parsed.query),
    )
    safe = safe_url.render_as_string(hide_password=False)
    env = os.environ.copy()
    if password:
        env["PGPASSWORD"] = str(password)
    else:
        env.pop("PGPASSWORD", None)
    return safe, env


def disk_free(path: Path) -> int:
    """Free bytes on the filesystem holding path (walks up to the nearest existing parent)."""
    probe = path
    while not probe.exists() and probe != probe.parent:
        probe = probe.parent
    return int(shutil.disk_usage(probe).free)


def sha256_bytes(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as fh:
        for chunk in iter(lambda: fh.read(CHUNK), b""):
            digest.update(chunk)
    return digest.hexdigest()


def _json_digest(value: Any) -> str:
    raw = json.dumps(value, ensure_ascii=False, sort_keys=True, separators=(",", ":"))
    return sha256_bytes(raw.encode("utf-8"))


def is_encrypted(path: Path) -> bool:
    """True when the file is a password-locked backup container (H42)."""
    with path.open("rb") as fh:
        return fh.read(len(ENC_MAGIC)) == ENC_MAGIC


def is_backup_filename(name: str) -> bool:
    """A plain backup name (no path parts): unlocked .tar.gz or locked .tar.gz.enc."""
    if not isinstance(name, str) or not name or Path(name).name != name:
        return False
    if "\\" in name or name in (".", ".."):
        return False
    return name.endswith(".tar.gz") or name.endswith(ENC_SUFFIX)


def _header_dict(salt: bytes, nonce_prefix: bytes, chunk_size: int) -> dict:
    return {
        "format": ENC_FORMAT,
        "cipher": "AES-256-GCM",
        "kdf": "scrypt",
        "kdf_n": ENC_SCRYPT_N,
        "kdf_r": ENC_SCRYPT_R,
        "kdf_p": ENC_SCRYPT_P,
        "salt": salt.hex(),
        "nonce_prefix": nonce_prefix.hex(),
        "chunk_size": chunk_size,
    }


def _header_digest(header_bytes: bytes) -> bytes:
    raw = ENC_MAGIC + struct.pack(">I", len(header_bytes)) + header_bytes
    return hashlib.sha256(raw).digest()


def _aad(header_digest: bytes, index: int, final: bool) -> bytes:
    return b"FARMEEZ-AEAD1" + header_digest + struct.pack(">QB", index, 1 if final else 0)


def _derive_key(password: str, salt: bytes, n: int, r: int, p: int) -> bytes:
    if not isinstance(password, str) or not password:
        raise ArchiveError("this backup is locked with a password: enter the backup password")
    return Scrypt(salt=salt, length=ENC_KEY_BYTES, n=n, r=r, p=p).derive(password.encode("utf-8"))


def _read_exact(fh: BinaryIO, length: int) -> bytes | None:
    parts: list[bytes] = []
    remaining = length
    while remaining > 0:
        piece = fh.read(remaining)
        if not piece:
            return None
        parts.append(piece)
        remaining -= len(piece)
    return b"".join(parts)


def _parse_header(header: Any, header_bytes: bytes) -> dict:
    if not isinstance(header, dict):
        raise ArchiveError("invalid encrypted backup header")
    if header.get("format") != ENC_FORMAT:
        raise ArchiveError(f"unsupported encrypted backup format: {header.get('format')!r}")
    if header.get("cipher") != "AES-256-GCM":
        raise ArchiveError("unsupported encrypted backup cipher")
    if header.get("kdf") != "scrypt":
        raise ArchiveError("unsupported encrypted backup key derivation")
    n = header.get("kdf_n")
    r = header.get("kdf_r")
    p = header.get("kdf_p")
    if any(not isinstance(v, int) or isinstance(v, bool) for v in (n, r, p)):
        raise ArchiveError("invalid encrypted backup key derivation parameters")
    if n < 2**14 or n > 2**17 or n & (n - 1) or r < 1 or r > 16 or p < 1 or p > 4:
        raise ArchiveError("invalid encrypted backup key derivation parameters")
    if 128 * n * r > 64 * 1024 * 1024:
        raise ArchiveError("invalid encrypted backup key derivation parameters")
    salt_hex = header.get("salt")
    nonce_hex = header.get("nonce_prefix")
    if not isinstance(salt_hex, str) or len(salt_hex) < 32 or len(salt_hex) > 128 or len(salt_hex) % 2:
        raise ArchiveError("invalid encrypted backup header")
    if not isinstance(nonce_hex, str) or len(nonce_hex) != ENC_NONCE_PREFIX_BYTES * 2:
        raise ArchiveError("invalid encrypted backup header")
    try:
        salt = bytes.fromhex(salt_hex)
        nonce_prefix = bytes.fromhex(nonce_hex)
    except ValueError as exc:
        raise ArchiveError("invalid encrypted backup header") from exc
    chunk_size = header.get("chunk_size")
    if not isinstance(chunk_size, int) or isinstance(chunk_size, bool):
        raise ArchiveError("invalid encrypted backup header")
    if chunk_size < 64 * 1024 or chunk_size > 4 * 1024 * 1024:
        raise ArchiveError("invalid encrypted backup chunk size")
    return {
        "salt": salt,
        "nonce_prefix": nonce_prefix,
        "chunk_size": chunk_size,
        "n": n,
        "r": r,
        "p": p,
        "digest": _header_digest(header_bytes),
    }


def _read_header(src: BinaryIO) -> tuple[dict, bytes]:
    magic = src.read(len(ENC_MAGIC))
    if magic != ENC_MAGIC:
        raise ArchiveError("invalid encrypted backup header")
    raw_len = _read_exact(src, 4)
    if raw_len is None:
        raise ArchiveError("locked backup is cut short")
    length = struct.unpack(">I", raw_len)[0]
    if length <= 0 or length > 64 * 1024:
        raise ArchiveError("invalid encrypted backup header")
    header_bytes = _read_exact(src, length)
    if header_bytes is None:
        raise ArchiveError("locked backup is cut short")
    try:
        header = json.loads(header_bytes.decode("utf-8"))
    except (UnicodeDecodeError, json.JSONDecodeError) as exc:
        raise ArchiveError("invalid encrypted backup header") from exc
    return header, header_bytes


def _iter_plaintext(src: BinaryIO, aes: AESGCM, parsed: dict) -> Iterator[bytes]:
    chunk_size = parsed["chunk_size"]
    prefix = parsed["nonce_prefix"]
    digest = parsed["digest"]
    index = 0
    while True:
        raw_word = src.read(4)
        if len(raw_word) == 0:
            raise ArchiveError("locked backup is cut short (missing end of stream)")
        if len(raw_word) != 4:
            raise ArchiveError("locked backup is cut short")
        word = struct.unpack(">I", raw_word)[0]
        final = bool(word & 0x80000000)
        length = word & 0x7FFFFFFF
        if final:
            if length < 16 or length > chunk_size + 16:
                raise ArchiveError("invalid encrypted backup chunk")
        elif length != chunk_size + 16:
            raise ArchiveError("invalid encrypted backup chunk")
        if index > 0xFFFFFFFF:
            raise ArchiveError("encrypted backup has too many chunks")
        body = _read_exact(src, length)
        if body is None:
            raise ArchiveError("locked backup is cut short")
        nonce = prefix + struct.pack(">I", index)
        aad = _aad(digest, index, final)
        try:
            plain = aes.decrypt(nonce, body, aad)
        except InvalidTag as exc:
            raise ArchiveError("wrong backup password or the locked backup was changed") from exc
        yield plain
        if final:
            if src.read(1):
                raise ArchiveError("unexpected data after the end of the locked backup")
            return
        index += 1


class EncryptedBackupWriter:
    """File-like writer that encrypts a stream in authenticated chunks.

    ``tarfile.open(fileobj=writer, mode="w:gz")`` writes compressed bytes into
    this object; memory stays bounded at one chunk plus compressor buffers.
    Call ``close()`` after the tar stream is finished so the final chunk (and
    its end-of-stream marker) is emitted.
    """

    def __init__(self, out: BinaryIO, password: str, *, chunk_size: int = ENC_CHUNK_SIZE):
        if not isinstance(password, str) or not password:
            raise ArchiveError("backup password is required to lock a backup")
        if not 64 * 1024 <= chunk_size <= 4 * 1024 * 1024:
            raise ValueError("invalid encrypted chunk size")
        self._out = out
        self._chunk_size = chunk_size
        salt = secrets.token_bytes(ENC_SALT_BYTES)
        self._nonce_prefix = secrets.token_bytes(ENC_NONCE_PREFIX_BYTES)
        key = _derive_key(password, salt, ENC_SCRYPT_N, ENC_SCRYPT_R, ENC_SCRYPT_P)
        self._aes = AESGCM(key)
        header = _header_dict(salt, self._nonce_prefix, chunk_size)
        header_bytes = json.dumps(header, sort_keys=True, separators=(",", ":")).encode("utf-8")
        self._digest = _header_digest(header_bytes)
        self._index = 0
        self._buf = bytearray()
        self._closed = False
        self._out.write(ENC_MAGIC)
        self._out.write(struct.pack(">I", len(header_bytes)))
        self._out.write(header_bytes)

    def write(self, data: bytes) -> int:
        if self._closed:
            raise ValueError("write to a closed encrypted backup")
        if not data:
            return 0
        self._buf.extend(data)
        while len(self._buf) > self._chunk_size:
            chunk = bytes(self._buf[: self._chunk_size])
            del self._buf[: self._chunk_size]
            self._emit(chunk, final=False)
        return len(data)

    def flush(self) -> None:
        self._out.flush()

    def _emit(self, chunk: bytes, *, final: bool) -> None:
        if self._index > 0xFFFFFFFF:
            raise ArchiveError("encrypted backup has too many chunks")
        nonce = self._nonce_prefix + struct.pack(">I", self._index)
        aad = _aad(self._digest, self._index, final)
        ciphertext = self._aes.encrypt(nonce, chunk, aad)
        word = len(ciphertext) | (0x80000000 if final else 0)
        self._out.write(struct.pack(">I", word))
        self._out.write(ciphertext)
        self._index += 1

    def close(self) -> None:
        if self._closed:
            return
        chunk = bytes(self._buf)
        self._buf.clear()
        self._emit(chunk, final=True)
        self._closed = True
        self._out.flush()


def encrypt_file(source: Path, target: Path, password: str) -> None:
    """Encrypt source into target (atomically via a partial file)."""
    partial = target.with_name(target.name + ".partial")
    try:
        with source.open("rb") as src, partial.open("wb") as out:
            writer = EncryptedBackupWriter(out, password)
            while True:
                chunk = src.read(CHUNK)
                if not chunk:
                    break
                writer.write(chunk)
            writer.close()
        os.replace(partial, target)
    except Exception:
        partial.unlink(missing_ok=True)
        raise


def decrypt_file(source: Path, target: Path, password: str) -> dict:
    """Decrypt and authenticate an encrypted backup into target.

    Every chunk tag, the end-of-stream marker and the exact header are checked
    before this returns success. On any failure target is removed and
    ArchiveError is raised. Callers still pass a temporary target so the
    restore destination is untouched until authentication completes.
    """
    if not isinstance(password, str) or not password:
        raise ArchiveError("this backup is locked with a password: enter the backup password")
    ok = False
    try:
        with source.open("rb") as src, target.open("wb") as out:
            header, header_bytes = _read_header(src)
            parsed = _parse_header(header, header_bytes)
            key = _derive_key(password, parsed["salt"], parsed["n"], parsed["r"], parsed["p"])
            aes = AESGCM(key)
            for plain in _iter_plaintext(src, aes, parsed):
                out.write(plain)
        ok = True
    except ArchiveError:
        raise
    except (OSError, ValueError) as exc:
        raise ArchiveError(f"could not read locked backup: {exc}") from exc
    finally:
        if not ok:
            target.unlink(missing_ok=True)
    return header


@contextmanager
def unlocked_archive(path: Path, password: str | None) -> Iterator[tuple[Path, bool]]:
    """Yield (readable archive path, encrypted) using a temporary plaintext copy.

    For a locked backup the temporary copy exists only inside this context and
    is removed on exit or failure.
    """
    if not is_encrypted(path):
        yield path, False
        return
    if not password:
        raise ArchiveError("this backup is locked with a password: enter the backup password")
    with tempfile.TemporaryDirectory(prefix="farmeez-unlock-") as tmp:
        unlocked = Path(tmp) / "backup.tar.gz"
        decrypt_file(path, unlocked, password)
        yield unlocked, True


async def db_snapshot(url: str | None = None) -> dict:
    """Count every public table and read schema/settings fingerprints."""
    conn = await asyncpg.connect(libpq_url(url))
    try:
        rows = await conn.fetch(
            "SELECT tablename FROM pg_tables WHERE schemaname = 'public' ORDER BY tablename"
        )
        tables: dict[str, int] = {}
        for row in rows:
            name = row["tablename"]
            ident = '"' + name.replace('"', '""') + '"'
            tables[name] = int(await conn.fetchval(f"SELECT count(*) FROM {ident}"))
        migrations: dict[str, str | None] = {}
        for key, table in (("core", "alembic_version"), ("ext", "alembic_version_ext")):
            exists = await conn.fetchval("SELECT to_regclass($1)", f"public.{table}")
            migrations[key] = (
                await conn.fetchval(f'SELECT version_num FROM "{table}" WHERE version_num IS NOT NULL ORDER BY version_num LIMIT 1')
                if exists
                else None
            )
        setting_rows = await conn.fetch("SELECT key, value::text AS value FROM settings ORDER BY key")
        keys = [r["key"] for r in setting_rows]
        pairs = [[r["key"], r["value"]] for r in setting_rows]
        hub_id = await conn.fetchval("SELECT value #>> '{}' FROM settings WHERE key = 'hub_id'")
        tables_digest = _json_digest(sorted(tables.items()))
        return {
            "hub_id": hub_id,
            "tables": tables,
            "tables_digest": tables_digest,
            "migrations": migrations,
            "settings": {
                "count": len(setting_rows),
                "digest": _json_digest(pairs),
                "keys": keys,
            },
        }
    finally:
        await conn.close()


def scan_photos(photos_dir: Path) -> list[dict]:
    """Sorted attachment manifest: relative path, bytes and sha256."""
    files: list[dict] = []
    if not photos_dir.is_dir():
        return files
    for path in sorted(photos_dir.rglob("*")):
        if path.is_symlink() or not path.is_file():
            continue
        rel = path.relative_to(photos_dir).as_posix()
        files.append({"path": rel, "size": path.stat().st_size, "sha256": sha256_file(path)})
    return files


def photos_summary(files: list[dict]) -> dict:
    canonical = [[f["path"], f["size"], f["sha256"]] for f in files]
    return {
        "count": len(files),
        "bytes": sum(int(f["size"]) for f in files),
        "digest": _json_digest(canonical),
    }


def build_manifest(
    *,
    created_at: str,
    dump_sha256: str,
    dump_size: int,
    snapshot: dict,
    photos: list[dict],
) -> dict:
    return {
        "format": MANIFEST_FORMAT,
        "created_at": created_at,
        "app_version": get_settings().version,
        "hub_id": snapshot.get("hub_id"),
        "database": {
            "tables": snapshot["tables"],
            "tables_digest": snapshot["tables_digest"],
            "migrations": snapshot["migrations"],
            "settings": snapshot["settings"],
        },
        "dump": {"sha256": dump_sha256, "size": dump_size},
        "photos": photos,
        "photos_summary": photos_summary(photos),
    }


def _validate_manifest(manifest: Any) -> dict:
    if not isinstance(manifest, dict):
        raise ArchiveError("invalid backup manifest: not an object")
    fmt = manifest.get("format")
    if not isinstance(fmt, int) or isinstance(fmt, bool):
        raise ArchiveError("invalid backup manifest: missing format")
    if fmt != MANIFEST_FORMAT:
        raise ArchiveError(f"unsupported backup manifest format: {fmt} (expected {MANIFEST_FORMAT})")
    required = ("database", "dump", "photos", "photos_summary", "created_at")
    for key in required:
        if key not in manifest:
            raise ArchiveError(f"invalid backup manifest: missing {key}")
    _validate_database_manifest(manifest["database"])
    _validate_dump(manifest["dump"])
    _validate_photo_list(manifest["photos"])
    summary = manifest["photos_summary"]
    if not isinstance(summary, dict) or not isinstance(summary.get("count"), int):
        raise ArchiveError("invalid backup manifest: malformed photos_summary")
    return manifest


def _validate_database_manifest(database: Any) -> None:
    if not isinstance(database, dict):
        raise ArchiveError("invalid backup manifest: malformed database")
    if not isinstance(database.get("tables"), dict) or not isinstance(database.get("migrations"), dict):
        raise ArchiveError("invalid backup manifest: malformed database snapshot")
    settings = database.get("settings")
    if not isinstance(settings, dict) or not isinstance(settings.get("count"), int) or not isinstance(settings.get("digest"), str):
        raise ArchiveError("invalid backup manifest: malformed settings snapshot")
    for value in database["tables"].values():
        if not isinstance(value, int) or isinstance(value, bool):
            raise ArchiveError("invalid backup manifest: malformed table counts")


def _validate_dump(dump: Any) -> None:
    if not isinstance(dump, dict):
        raise ArchiveError("invalid backup manifest: malformed dump entry")
    digest = dump.get("sha256")
    if not isinstance(digest, str) or len(digest) != 64:
        raise ArchiveError("invalid backup manifest: malformed dump checksum")
    if not isinstance(dump.get("size"), int):
        raise ArchiveError("invalid backup manifest: malformed dump size")


def _validate_photo_list(photos: Any) -> None:
    if not isinstance(photos, list):
        raise ArchiveError("invalid backup manifest: malformed photos list")
    for item in photos:
        if not isinstance(item, dict) or not isinstance(item.get("path"), str):
            raise ArchiveError("invalid backup manifest: malformed photo entry")
        if not isinstance(item.get("size"), int) or not isinstance(item.get("sha256"), str):
            raise ArchiveError("invalid backup manifest: malformed photo checksum")
        rel = item["path"]
        if rel.startswith("/") or ".." in Path(rel).parts or "\\" in rel or not rel:
            raise ArchiveError("invalid backup manifest: unsafe photo path")


def _member_path(name: str) -> str:
    raw = name[2:] if name.startswith("./") else name
    if not raw or raw.startswith("/") or "\\" in raw:
        raise ArchiveError(f"invalid backup archive member: {name}")
    parts = [p for p in raw.rstrip("/").split("/") if p]
    if not parts or any(p in (".", "..") for p in parts):
        raise ArchiveError(f"invalid backup archive member: {name}")
    normalized = "/".join(parts)
    if normalized not in (MANIFEST_NAME, DUMP_NAME, PHOTOS_DIR) and not normalized.startswith(f"{PHOTOS_DIR}/"):
        raise ArchiveError(f"unexpected file in backup archive: {normalized}")
    return normalized


def inspect_and_extract(path: Path, dest: Path, password: str | None = None) -> dict:
    """Validate the archive, check space, extract db.dump/photos safely.

    A password-locked backup is decrypted and fully authenticated into a
    temporary copy before ``dest`` is created or written, so a wrong password,
    a cut file or a changed byte leaves the restore target untouched.

    Returns metadata plus the parsed manifest (or None for a legacy archive).
    Raises ArchiveError for malformed/unsafe archives or low space.
    """
    try:
        archive_sha = sha256_file(path)
        archive_size = path.stat().st_size
        with unlocked_archive(path, password) as (source_path, encrypted):
            with tarfile.open(source_path, "r:gz") as tar:
                members = tar.getmembers()
                if not members:
                    raise ArchiveError("backup archive is empty")
                seen: dict[str, tarfile.TarInfo] = {}
                total_size = 0
                for member in members:
                    name = _member_path(member.name)
                    if name in seen:
                        raise ArchiveError(f"duplicate member in backup archive: {name}")
                    seen[name] = member
                    if not (member.isreg() or member.isdir()):
                        raise ArchiveError(f"unsupported member type in backup archive: {name}")
                    if member.isreg():
                        if member.size < 0:
                            raise ArchiveError(f"invalid member size: {name}")
                        total_size += member.size
                if DUMP_NAME not in seen or not seen[DUMP_NAME].isreg():
                    raise ArchiveError("backup archive has no db.dump")
                if MANIFEST_NAME in seen and not seen[MANIFEST_NAME].isreg():
                    raise ArchiveError("invalid backup manifest entry")
                needed = total_size + max(16 * 1024 * 1024, total_size // 10)
                free = disk_free(dest)
                if free < needed:
                    raise ArchiveError(
                        f"not enough free space for restore: need {needed} bytes, have {free} bytes"
                    )
                dest.mkdir(parents=True, exist_ok=True)
                manifest = None
                for name, member in seen.items():
                    target = (dest / name).resolve()
                    root = dest.resolve()
                    if target != root and root not in target.parents:
                        raise ArchiveError(f"backup archive path escapes target: {name}")
                    if member.isdir():
                        target.mkdir(parents=True, exist_ok=True)
                        continue
                    target.parent.mkdir(parents=True, exist_ok=True)
                    src = tar.extractfile(member)
                    if src is None:
                        raise ArchiveError(f"could not read archive member: {name}")
                    with target.open("wb") as out:
                        shutil.copyfileobj(src, out, CHUNK)
                    if name == MANIFEST_NAME:
                        if target.stat().st_size > 20 * 1024 * 1024:
                            raise ArchiveError("backup manifest is too large")
                        try:
                            manifest = _validate_manifest(json.loads(target.read_text(encoding="utf-8")))
                        except (UnicodeDecodeError, json.JSONDecodeError) as exc:
                            raise ArchiveError("invalid backup manifest: not valid JSON") from exc
                        target.unlink()
                photos_dir = dest / PHOTOS_DIR
                photos_dir.mkdir(parents=True, exist_ok=True)
        dump_path = dest / DUMP_NAME
        dump_sha = sha256_file(dump_path)
        return {
            "archive": {"name": path.name, "size": archive_size, "sha256": archive_sha, "encrypted": encrypted},
            "encrypted": encrypted,
            "manifest": manifest,
            "legacy": manifest is None,
            "dump_path": dump_path,
            "dump_sha256": dump_sha,
            "dump_size": dump_path.stat().st_size,
            "photos_dir": photos_dir,
            "uncompressed_bytes": total_size,
            "space": {"free_bytes": free, "needed_bytes": needed},
        }
    except ArchiveError:
        raise
    except (tarfile.TarError, OSError, EOFError) as exc:
        raise ArchiveError(f"invalid backup archive: {exc}") from exc


def compare_manifests(
    *,
    info: dict,
    restored: dict,
    current: dict,
    extracted_photos: list[dict],
    sign_in: dict | None = None,
) -> list[dict]:
    """Build human-readable check rows; ``None`` means skipped/not applicable."""
    manifest = info.get("manifest")
    checks: list[dict] = []

    def add(check_id: str, ok: bool | None, detail: str) -> None:
        checks.append({"id": check_id, "ok": ok, "detail": detail})

    if info.get("encrypted"):
        add("encryption", True, "password-locked backup opened with its password")
    else:
        add("encryption", True, "backup is not password-locked")
    if manifest is None:
        add("format", True, "legacy backup (no manifest)")
        add("checksum", None, "legacy backup has no manifest checksum")
    # A legacy archive has nothing to compare against: its later checks are
    # unknown, never "passed" (a restore must not trust unverified data).
    else:
        add("format", True, f"manifest format {manifest['format']}")
        expected = manifest["dump"]["sha256"]
        ok = expected == info["dump_sha256"]
        add("checksum", ok, "db.dump checksum matches manifest" if ok else "db.dump checksum does not match manifest")

    restored_mig = restored["migrations"]
    current_mig = current["migrations"]
    schema_ok = restored_mig == current_mig
    manifest_mig = manifest["database"]["migrations"] if manifest is not None else {}
    ext_expected = current_mig.get("ext") is not None or manifest_mig.get("ext") is not None
    if restored_mig.get("core") is None or (restored_mig.get("ext") is None and ext_expected):
        add("schema", None, f"schema version unknown (restored {restored_mig}); verify before switching")
    elif manifest is not None and manifest["database"]["migrations"] != restored_mig:
        schema_ok = False
        add(
            "schema",
            False,
            f"restored schema does not match manifest (manifest {manifest['database']['migrations']}, restored {restored_mig})",
        )
    elif restored_mig != current_mig:
        add(
            "schema",
            False,
            f"backup schema differs from current Hub (backup {restored_mig}, current {current_mig}); upgrade required before switch",
        )
    else:
        add("schema", True, f"core {restored_mig.get('core')}, ext {restored_mig.get('ext')}")

    if manifest is None:
        add("tables", None, f"{len(restored['tables'])} tables restored (legacy, no manifest to compare)")
        add("settings", None, f"{restored['settings']['count']} settings restored (legacy)")
        add("photos", None, f"{len(extracted_photos)} attachment file(s) extracted (legacy)")
    else:
        expected_tables = manifest["database"]["tables"]
        restored_tables = restored["tables"]
        if expected_tables == restored_tables:
            add("tables", True, f"{len(restored_tables)} tables match manifest row counts")
        else:
            diffs = []
            for name in sorted(set(expected_tables) | set(restored_tables)):
                exp = expected_tables.get(name)
                got = restored_tables.get(name)
                if exp != got:
                    diffs.append(f"{name} {exp}->{got}")
            detail = "table counts differ: " + ", ".join(diffs[:8])
            if len(diffs) > 8:
                detail += f" (+{len(diffs) - 8} more)"
            add("tables", False, detail)

        expected_hub = manifest.get("hub_id")
        restored_hub = restored.get("hub_id")
        if expected_hub and restored_hub:
            add(
                "hub_id",
                expected_hub == restored_hub,
                "restored copy belongs to this Hub" if expected_hub == restored_hub
                else f"restored copy is from another Hub (backup {str(expected_hub)[:8]}, restored {str(restored_hub)[:8]})",
            )
        elif expected_hub is None and restored_hub is None:
            add("hub_id", True, "no hub id is set on this Hub; settings digest is compared instead")
        else:
            add("hub_id", None, "hub id missing on one side; cannot prove this restore belongs here")

        expected_settings = manifest["database"]["settings"]
        restored_settings = restored["settings"]
        settings_ok = (
            expected_settings.get("digest") == restored_settings.get("digest")
            and expected_settings.get("count") == restored_settings.get("count")
        )
        add(
            "settings",
            settings_ok,
            f"{restored_settings['count']} settings match manifest" if settings_ok else "settings differ from manifest",
        )

        expected_photos = manifest["photos"]
        if expected_photos == extracted_photos:
            add("photos", True, f"{len(extracted_photos)} attachment file(s) match manifest checksums")
        else:
            exp_map = {x["path"]: (x["size"], x["sha256"]) for x in expected_photos}
            got_map = {x["path"]: (x["size"], x["sha256"]) for x in extracted_photos}
            missing = sorted(set(exp_map) - set(got_map))
            extra = sorted(set(got_map) - set(exp_map))
            changed = sorted(p for p in set(exp_map) & set(got_map) if exp_map[p] != got_map[p])
            parts = []
            if missing:
                parts.append(f"missing {len(missing)}")
            if extra:
                parts.append(f"unexpected {len(extra)}")
            if changed:
                parts.append(f"changed {len(changed)}")
            add("photos", False, "attachment mismatch: " + ", ".join(parts or ["checksums differ"]))

    if sign_in is None:
        add("sign_in", None, "not checked (no credentials supplied)")
    else:
        add("sign_in", bool(sign_in.get("ok")), str(sign_in.get("detail") or ""))
    return checks


async def verify_signin(target_url: str, username: str, secret: str, *, require_owner: bool = True) -> dict:
    """Verify an account can sign in to the restored target database."""
    conn = await asyncpg.connect(target_url)
    try:
        row = await conn.fetchrow(
            "SELECT role, active, password_hash, pin_hash, deleted_at FROM users WHERE lower(username) = lower($1)",
            username.strip(),
        )
        if not row or row["deleted_at"] is not None:
            return {"ok": False, "detail": "sign-in account not found in restored copy", "role": None}
        if not row["active"]:
            return {"ok": False, "detail": "sign-in account is disabled in restored copy", "role": row["role"]}
        if require_owner and row["role"] != "owner":
            return {"ok": False, "detail": "sign-in account is not an owner in restored copy", "role": row["role"]}
        ok = verify_secret(row["password_hash"], secret)
        if not ok and row["role"] == "worker":
            ok = verify_secret(row["pin_hash"], secret)
        if not ok:
            return {"ok": False, "detail": "password does not match restored copy", "role": row["role"]}
        return {"ok": True, "detail": f"owner sign-in verified ({username.strip()})", "role": row["role"]}
    finally:
        await conn.close()
