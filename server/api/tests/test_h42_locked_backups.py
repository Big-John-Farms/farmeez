"""H42 password-locked backups (SRP B4.2) proof tests.

Peak memory is not measured here: chunking is checked structurally (multiple
1 MiB frames) and with a multi-MB round trip.
"""

from __future__ import annotations

import hashlib
import json
import os
import struct
import tempfile
from pathlib import Path

import pytest

from app.config import get_settings
from app.services import archive, backups

LOCK_PASSWORD = "h42-correct-horse-battery"
WRONG_PASSWORD = "h42-not-the-password"


def _frame_shapes(encrypted: bytes) -> list[tuple[bool, int]]:
    """Read frame headers of an encrypted container: (final, ciphertext length)."""
    assert encrypted.startswith(archive.ENC_MAGIC)
    offset = len(archive.ENC_MAGIC)
    header_len = struct.unpack(">I", encrypted[offset : offset + 4])[0]
    header = json.loads(encrypted[offset + 4 : offset + 4 + header_len].decode("utf-8"))
    assert header["chunk_size"] == archive.ENC_CHUNK_SIZE
    offset += 4 + header_len
    frames: list[tuple[bool, int]] = []
    while offset < len(encrypted):
        word = struct.unpack(">I", encrypted[offset : offset + 4])[0]
        offset += 4
        final = bool(word & 0x80000000)
        length = word & 0x7FFFFFFF
        frames.append((final, length))
        offset += length
    assert offset == len(encrypted)
    return frames


def test_wrong_password_cut_and_changed_byte_refused_before_anything_written():
    with tempfile.TemporaryDirectory() as tmp:
        root = Path(tmp)
        source = root / "payload.bin"
        source.write_bytes(b"locked backup proof payload\n" * 4096)
        locked = root / "locked.bin.enc"
        archive.encrypt_file(source, locked, LOCK_PASSWORD)
        raw = locked.read_bytes()

        cases = [
            ("wrong password", locked, WRONG_PASSWORD, "password"),
            ("cut tail", root / "cut-tail.enc", LOCK_PASSWORD, "cut short"),
            ("cut middle", root / "cut-mid.enc", LOCK_PASSWORD, "cut short"),
            ("changed byte", root / "changed.enc", LOCK_PASSWORD, "changed"),
            ("changed header", root / "changed-header.enc", LOCK_PASSWORD, "header"),
        ]
        (root / "cut-tail.enc").write_bytes(raw[:-20])
        (root / "cut-mid.enc").write_bytes(raw[: len(raw) // 2])
        changed = bytearray(raw)
        changed[-10] ^= 0x01
        (root / "changed.enc").write_bytes(bytes(changed))
        changed_header = bytearray(raw)
        changed_header[20] ^= 0x01
        (root / "changed-header.enc").write_bytes(bytes(changed_header))

        fresh = root / "fresh-target"
        for _label, path, password, expected in cases:
            with pytest.raises(archive.ArchiveError, match=expected):
                archive.inspect_and_extract(path, fresh, password)
            assert not fresh.exists(), f"{_label} created the restore target"

        sentinel = root / "existing-target"
        sentinel.mkdir()
        marker = sentinel / "keep.txt"
        marker.write_text("untouched", encoding="utf-8")
        for _label, path, password, expected in cases:
            with pytest.raises(archive.ArchiveError, match=expected):
                archive.inspect_and_extract(path, sentinel, password)
            assert sorted(p.name for p in sentinel.iterdir()) == ["keep.txt"]
            assert marker.read_text(encoding="utf-8") == "untouched"


def test_multi_chunk_payload_round_trips_with_authenticated_frames():
    with tempfile.TemporaryDirectory() as tmp:
        root = Path(tmp)
        source = root / "big.bin"
        # Three full chunks plus a short final chunk.
        payload = os.urandom(3 * archive.ENC_CHUNK_SIZE + 12345)
        source.write_bytes(payload)
        locked = root / "big.bin.enc"
        archive.encrypt_file(source, locked, LOCK_PASSWORD)
        frames = _frame_shapes(locked.read_bytes())
        assert len(frames) == 4
        assert [final for final, _length in frames] == [False, False, False, True]
        assert all(length == archive.ENC_CHUNK_SIZE + 16 for _final, length in frames[:3])
        assert 16 < frames[-1][1] < archive.ENC_CHUNK_SIZE + 16

        opened = root / "opened.bin"
        archive.decrypt_file(locked, opened, LOCK_PASSWORD)
        assert hashlib.sha256(opened.read_bytes()).hexdigest() == hashlib.sha256(payload).hexdigest()
        with pytest.raises(archive.ArchiveError):
            archive.decrypt_file(locked, root / "bad.bin", WRONG_PASSWORD)
        assert not (root / "bad.bin").exists()


async def _use_subdir(client, owner, subdir: str) -> str:
    original = (await client.get("/api/settings", headers=owner)).json()["backup_subdir"]
    r = await client.put("/api/settings", headers=owner, json={"backup_subdir": subdir})
    assert r.status_code == 200, r.text
    return original


async def test_unlocked_still_restores_and_locked_restore_matches_counts_and_photos(client, owner):
    settings = get_settings()
    photos_dir = Path(settings.data_dir) / "photos"
    photos_dir.mkdir(parents=True, exist_ok=True)
    photo = photos_dir / "h42-proof-photo.bin"
    photo_bytes = os.urandom(2 * 1024 * 1024 + 4321)
    photo.write_bytes(photo_bytes)
    photo_sha = hashlib.sha256(photo_bytes).hexdigest()
    original = await _use_subdir(client, owner, "h42-locked-api")
    try:
        # Old-style unlocked backup still restores.
        r = await client.post("/api/backups/run", headers=owner)
        assert r.status_code == 200, r.text
        unlocked = r.json()
        assert unlocked["ok"] is True and unlocked["encrypted"] is False
        assert unlocked["file"].endswith(".tar.gz")
        r = await client.post(
            "/api/backups/restore-check",
            headers=owner,
            json={"file": unlocked["file"], "username": "farmowner", "secret": "longpassword"},
        )
        assert r.status_code == 200, r.text
        old_report = r.json()
        assert old_report["ok"] is True, old_report
        assert old_report["encrypted"] is False
        old_checks = {c["id"]: c for c in old_report["checks"]}
        assert old_checks["tables"]["ok"] is True and old_checks["photos"]["ok"] is True

        snapshot = await archive.db_snapshot()
        # Locked backup: the password is never stored in the response or settings.
        r = await client.post(
            "/api/backups/run", headers=owner, json={"password": LOCK_PASSWORD}
        )
        assert r.status_code == 200, r.text
        locked = r.json()
        assert locked["ok"] is True and locked["encrypted"] is True, locked
        assert locked["file"].endswith(".tar.gz.enc")
        assert LOCK_PASSWORD not in r.text
        folder = Path(settings.backup_dir) / "h42-locked-api"
        locked_path = folder / locked["file"]
        raw = locked_path.read_bytes()
        assert raw.startswith(archive.ENC_MAGIC)
        assert b"h42-proof-photo.bin" not in raw
        assert photo_sha.encode("ascii") not in raw

        status = (await client.get("/api/backups", headers=owner)).json()
        assert LOCK_PASSWORD not in json.dumps(status)
        entry = next(f for f in status["files"] if f["name"] == locked["file"])
        assert entry["encrypted"] is True
        assert status["lock_warning"]["en"] == archive.LOCK_WARNING_EN
        assert status["lock_warning"]["en"] == (
            "Without this password nobody can open the backup, not even us."
        )
        unlocked_entry = next(f for f in status["files"] if f["name"] == unlocked["file"])
        assert unlocked_entry["encrypted"] is False

        # No password / wrong password: refused, nothing written to a restore target.
        for payload in ({}, {"backup_password": WRONG_PASSWORD}):
            r = await client.post(
                "/api/backups/restore-check",
                headers=owner,
                json={"file": locked["file"], "username": "farmowner", "secret": "longpassword", **payload},
            )
            assert r.status_code == 200, r.text
            refused = r.json()
            assert refused["ok"] is False
            assert refused["checks"][0]["id"] == "archive"
            assert refused["checks"][0]["ok"] is False
            assert "password" in refused["error"]
            assert "counts" not in refused
            if payload:
                assert WRONG_PASSWORD not in r.text

        # Right password: equal counts, equal photo checksums.
        r = await client.post(
            "/api/backups/restore-check",
            headers=owner,
            json={
                "file": locked["file"],
                "username": "farmowner",
                "secret": "longpassword",
                "backup_password": LOCK_PASSWORD,
            },
        )
        assert r.status_code == 200, r.text
        report = r.json()
        assert report["ok"] is True, report
        assert report["encrypted"] is True
        assert report["archive"]["encrypted"] is True
        checks = {c["id"]: c for c in report["checks"]}
        assert checks["encryption"]["ok"] is True
        assert checks["tables"]["ok"] is True
        assert checks["photos"]["ok"] is True
        assert checks["sign_in"]["ok"] is True
        assert LOCK_PASSWORD not in r.text
        for table in backups.RESTORE_TABLES:
            assert report["counts"][table] == snapshot["tables"].get(table, 0)

        # The encrypted archive really carries the same manifest and photo checksum.
        with tempfile.TemporaryDirectory() as tmp:
            info = archive.inspect_and_extract(locked_path, Path(tmp) / "stage", LOCK_PASSWORD)
            manifest_photo = next(p for p in info["manifest"]["photos"] if p["path"] == photo.name)
            assert manifest_photo["sha256"] == photo_sha
            extracted = archive.scan_photos(info["photos_dir"])
            assert extracted == info["manifest"]["photos"]
            assert info["encrypted"] is True
    finally:
        photo.unlink(missing_ok=True)
        await client.put("/api/settings", headers=owner, json={"backup_subdir": original})


async def test_prepare_refuses_wrong_password_cut_and_changed_byte_before_writing(client, owner):
    settings = get_settings()
    original = await _use_subdir(client, owner, "h42-locked-prepare")
    folder = Path(settings.backup_dir) / "h42-locked-prepare"
    data_dir = Path(settings.data_dir)
    jobs_dir = data_dir / "restore_jobs"
    stage_root = data_dir / "restore_stage"
    try:
        r = await client.post("/api/backups/run", headers=owner, json={"password": LOCK_PASSWORD})
        assert r.status_code == 200 and r.json()["ok"], r.text
        good_name = r.json()["file"]
        good_path = folder / good_name
        raw = good_path.read_bytes()

        cut_name = f"{backups.PREFIX}h42-cut.tar.gz.enc"
        (folder / cut_name).write_bytes(raw[:-25])
        changed_name = f"{backups.PREFIX}h42-changed.tar.gz.enc"
        mutated = bytearray(raw)
        mutated[-5] ^= 0x01
        (folder / changed_name).write_bytes(bytes(mutated))

        jobs_before = set(p.name for p in jobs_dir.glob("*.json")) if jobs_dir.is_dir() else set()
        stages_before = set(p.name for p in stage_root.iterdir()) if stage_root.is_dir() else set()
        cases = [
            (good_name, WRONG_PASSWORD, "password"),
            (cut_name, LOCK_PASSWORD, "cut short"),
            (changed_name, LOCK_PASSWORD, "changed"),
        ]
        for filename, backup_password, expected in cases:
            files_before = sorted(p.name for p in folder.iterdir())
            r = await client.post(
                "/api/backups/restore-prepare",
                headers=owner,
                json={
                    "file": filename,
                    "username": "farmowner",
                    "secret": "longpassword",
                    "backup_password": backup_password,
                },
            )
            assert r.status_code == 200, r.text
            failed = r.json()
            assert failed["ok"] is False, failed
            assert failed["job_id"] is None
            assert expected in failed["error"]
            assert failed["checks"][0]["id"] == "archive"
            assert sorted(p.name for p in folder.iterdir()) == files_before, "a failure wrote a safety copy"
            jobs_after = set(p.name for p in jobs_dir.glob("*.json")) if jobs_dir.is_dir() else set()
            assert jobs_after == jobs_before
            stages_after = set(p.name for p in stage_root.iterdir()) if stage_root.is_dir() else set()
            assert stages_after == stages_before
            assert WRONG_PASSWORD not in r.text
            r = await client.post(
                "/api/backups/restore-check",
                headers=owner,
                json={"file": filename, "backup_password": backup_password},
            )
            assert r.status_code == 200, r.text
            check_failed = r.json()
            assert check_failed["ok"] is False
            assert expected in check_failed["error"]
            assert "counts" not in check_failed
    finally:
        await client.put("/api/settings", headers=owner, json={"backup_subdir": original})


async def test_recovery_sheet_is_printable_has_warning_and_no_password(client, owner):
    original = await _use_subdir(client, owner, "h42-locked-sheet")
    try:
        r = await client.post("/api/backups/run", headers=owner, json={"password": LOCK_PASSWORD})
        assert r.status_code == 200 and r.json()["ok"], r.text
        filename = r.json()["file"]

        r = await client.get(
            "/api/backups/recovery-sheet", headers=owner, params={"file": filename, "lang": "en"}
        )
        assert r.status_code == 200, r.text
        assert r.headers["content-type"].startswith("text/html")
        sheet = r.text
        assert "Without this password nobody can open the backup, not even us." in sheet
        assert "Backup recovery sheet" in sheet
        assert filename in sheet
        assert "Locked with a password" in sheet
        assert LOCK_PASSWORD not in sheet
        assert "window.print()" in sheet
        assert "@media print" in sheet

        r = await client.get(
            "/api/backups/recovery-sheet", headers=owner, params={"file": filename, "lang": "th"}
        )
        assert r.status_code == 200, r.text
        thai = r.text
        assert archive.LOCK_WARNING_TH in thai
        assert "ใบข้อมูลสำรองสำหรับกู้คืน" in thai
        assert filename in thai
        assert LOCK_PASSWORD not in thai

        # No file chosen: still printable, uses the latest backup.
        r = await client.get("/api/backups/recovery-sheet", headers=owner, params={"lang": "en"})
        assert r.status_code == 200 and filename in r.text and LOCK_PASSWORD not in r.text

        r = await client.get("/api/backups/recovery-sheet", headers=owner, params={"lang": "fr"})
        assert r.status_code == 422
        r = await client.get(
            "/api/backups/recovery-sheet", headers=owner, params={"file": "../escape.tar.gz"}
        )
        assert r.status_code == 422
        r = await client.get(
            "/api/backups/recovery-sheet",
            headers=owner,
            params={"file": f"{backups.PREFIX}missing.tar.gz.enc"},
        )
        assert r.status_code == 404
    finally:
        await client.put("/api/settings", headers=owner, json={"backup_subdir": original})
