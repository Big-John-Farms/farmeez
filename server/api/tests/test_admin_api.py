"""WP-H6 admin API: backup target/status, restore check and paired device listing."""

import uuid

from app.routers import auth as auth_router
from app.services import backups, login_throttle


async def _device_token(client, owner) -> dict:
    await login_throttle.reset_all()
    r = await client.post("/api/pair/codes", headers=owner)
    assert r.status_code == 201, r.text
    r = await client.post(
        "/api/pair/complete",
        json={
            "code": r.json()["code"],
            "username": "farmowner",
            "password": "longpassword",
            "device_name": "Admin test phone",
            "platform": "android",
            "app_version": "1.2.3",
            "app_capabilities": ["tasks"],
        },
    )
    assert r.status_code == 200, r.text
    return r.json()


async def test_backup_settings_validation_and_target(client, owner):
    original = (await client.get("/api/settings", headers=owner)).json()["backup_subdir"]
    try:
        for bad in ("../escape", "/etc", "..", "a/../../b", "/backups"):
            r = await client.put("/api/settings", headers=owner, json={"backup_subdir": bad})
            assert r.status_code == 422, (bad, r.text)
        # A nested folder under /backups (for example a mounted share mounted under it) is allowed.
        r = await client.put("/api/settings", headers=owner, json={"backup_subdir": "farm/share"})
        assert r.status_code == 200, r.text
        assert r.json()["backup_subdir"] == "farm/share"
        status = (await client.get("/api/backups", headers=owner)).json()
        assert status["mount"] and status["folder"] == "farm/share"
        assert status["free_bytes"] > 0 and status["free_gb"] >= 0
        assert "stale_after_48h" in status and "last_restore" in status and "age_hours" in status
    finally:
        await client.put("/api/settings", headers=owner, json={"backup_subdir": original})


async def test_restore_check_on_fixture_backup(client, owner):
    original = (await client.get("/api/settings", headers=owner)).json()["backup_subdir"]
    try:
        r = await client.put("/api/settings", headers=owner, json={"backup_subdir": "h6-restore-test"})
        assert r.status_code == 200, r.text
        r = await client.post("/api/backups/run", headers=owner)
        assert r.status_code == 200 and r.json()["ok"], r.text
        files = (await client.get("/api/backups", headers=owner)).json()["files"]
        assert files

        r = await client.post("/api/backups/restore-check", headers=owner, json={})
        assert r.status_code == 200, r.text
        result = r.json()
        assert result["ok"] is True, result
        assert result["file"] == files[0]["name"]
        assert result["counts"]["users"] >= 1
        assert result["total"] >= result["counts"]["users"]
        status = (await client.get("/api/backups", headers=owner)).json()
        assert status["last_restore"]["ok"] is True
        assert status["last_restore"]["file"] == files[0]["name"]

        # Invalid/missing backup names are reported without touching the live database.
        r = await client.post("/api/backups/restore-check", headers=owner, json={"file": "../x.tar.gz"})
        assert r.status_code == 422
        r = await client.post("/api/backups/restore-check", headers=owner, json={"file": "missing.tar.gz"})
        assert r.status_code == 200
        assert r.json()["ok"] is False and "not found" in r.json()["error"]
    finally:
        await client.put("/api/settings", headers=owner, json={"backup_subdir": original})


async def test_device_listing_for_admin(client, owner):
    created = await _device_token(client, owner)
    r = await client.get("/api/pair/devices", headers=owner)
    assert r.status_code == 200, r.text
    devices = r.json()
    device = next(d for d in devices if d["id"] == created["device_id"])
    assert device["name"] == "Admin test phone"
    assert device["platform"] == "android" and device["app_version"] == "1.2.3"
    assert device["app_capabilities"] == ["tasks"]
    assert device["paired_at"] and device["revoked_at"] is None
    assert device["user_id"] == created["user"]["id"]
    r = await client.post(f"/api/pair/devices/{device['id']}/revoke", headers=owner)
    assert r.status_code == 200 and r.json()["revoked_at"]
    devices = (await client.get("/api/pair/devices", headers=owner)).json()
    assert next(d for d in devices if d["id"] == device["id"])["revoked_at"] is not None
    # Unknown device id is a 404.
    r = await client.post(f"/api/pair/devices/{uuid.uuid4()}/revoke", headers=owner)
    assert r.status_code == 404


def _repack_archive(src, dst, mutate_manifest) -> None:
    """Copy an existing backup archive while editing its manifest.json."""
    import io
    import json
    import tarfile

    with tarfile.open(src, "r:gz") as tin, tarfile.open(dst, "w:gz") as tout:
        for member in tin.getmembers():
            data = tin.extractfile(member).read() if member.isreg() else None
            if member.name == "manifest.json":
                manifest = json.loads(data.decode("utf-8"))
                mutate_manifest(manifest)
                data = json.dumps(manifest).encode("utf-8")
            info = tarfile.TarInfo(member.name.replace("./", "", 1) if member.name.startswith("./") else member.name)
            info.type = member.type
            info.mode = member.mode
            if data is not None:
                info.size = len(data)
                tout.addfile(info, io.BytesIO(data))
            else:
                tout.addfile(info)


async def test_backup_manifest_inventory_and_restore_checks(client, owner, monkeypatch):
    import os
    import tarfile
    from pathlib import Path

    from app.config import get_settings

    original = (await client.get("/api/settings", headers=owner)).json()["backup_subdir"]
    photos_dir = Path(get_settings().data_dir) / "photos"
    photos_dir.mkdir(parents=True, exist_ok=True)
    photo = photos_dir / "manifest-test.txt"
    photo.write_text("synthetic attachment", encoding="utf-8")
    try:
        r = await client.put("/api/settings", headers=owner, json={"backup_subdir": "m23-manifest-test"})
        assert r.status_code == 200, r.text
        r = await client.post("/api/backups/run", headers=owner)
        assert r.status_code == 200 and r.json()["ok"], r.text
        files = (await client.get("/api/backups", headers=owner)).json()["files"]
        assert files
        folder = Path(get_settings().backup_dir) / "m23-manifest-test"
        archive_path = folder / files[0]["name"]

        with tarfile.open(archive_path, "r:gz") as tar:
            names = tar.getnames()
            assert "manifest.json" in names and "db.dump" in names
            assert any(n.startswith("photos/") and n.endswith("manifest-test.txt") for n in names)
            manifest = __import__("json").loads(tar.extractfile("manifest.json").read())
        assert manifest["format"] == 1
        assert manifest["hub_id"]
        assert manifest["database"]["tables"]["users"] >= 1
        assert manifest["dump"]["sha256"]
        assert any(p["path"] == "manifest-test.txt" for p in manifest["photos"])

        inventory = (await client.get("/api/backups/inventory", headers=owner)).json()
        assert inventory["hub_id"] == manifest["hub_id"]
        assert inventory["schema"] == manifest["database"]["migrations"]
        assert inventory["attachments"]["count"] >= 1
        assert inventory["checksums"]["tables"] == manifest["database"]["tables_digest"]
        assert inventory["sync_epoch"]
        assert inventory["recovery"]["backup_writable"] is True
        assert any(f["name"] == files[0]["name"] and len(f["sha256"]) == 64 for f in inventory["backup"]["files"])

        # Restore check with the owner sign-in verifies all manifest checks.
        r = await client.post(
            "/api/backups/restore-check",
            headers=owner,
            json={"file": files[0]["name"], "username": "farmowner", "secret": "longpassword"},
        )
        assert r.status_code == 200, r.text
        report = r.json()
        assert report["ok"] is True, report
        checks = {c["id"]: c for c in report["checks"]}
        assert checks["format"]["ok"] is True
        assert checks["checksum"]["ok"] is True
        assert checks["schema"]["ok"] is True
        assert checks["tables"]["ok"] is True
        assert checks["settings"]["ok"] is True
        assert checks["photos"]["ok"] is True
        assert checks["sign_in"]["ok"] is True
        assert report["archive"]["sha256"]

        # Wrong sign-in fails the check without touching the live DB.
        r = await client.post(
            "/api/backups/restore-check",
            headers=owner,
            json={"file": files[0]["name"], "username": "farmowner", "secret": "wrong-password"},
        )
        assert r.status_code == 200
        bad = r.json()
        assert bad["ok"] is False
        assert {c["id"]: c for c in bad["checks"]}["sign_in"]["ok"] is False
        assert "sign_in" in bad["error"]

        # Malformed/truncated archive.
        bad_path = folder / f"{backups.PREFIX}broken.tar.gz"
        bad_path.write_bytes(archive_path.read_bytes()[:120])
        r = await client.post("/api/backups/restore-check", headers=owner, json={"file": bad_path.name})
        assert r.status_code == 200 and r.json()["ok"] is False
        assert "invalid backup archive" in r.json()["error"]

        # Wrong manifest version.
        wrong_ver = folder / f"{backups.PREFIX}wrong-version.tar.gz"
        _repack_archive(archive_path, wrong_ver, lambda m: m.update(format=999))
        r = await client.post("/api/backups/restore-check", headers=owner, json={"file": wrong_ver.name})
        assert r.status_code == 200 and r.json()["ok"] is False
        assert "unsupported backup manifest format" in r.json()["error"]

        # Attachment digest mismatch.
        mismatch = folder / f"{backups.PREFIX}bad-photo.tar.gz"
        _repack_archive(archive_path, mismatch, lambda m: m["photos"][0].update(sha256="0" * 64))
        r = await client.post("/api/backups/restore-check", headers=owner, json={"file": mismatch.name})
        assert r.status_code == 200
        mreport = r.json()
        assert mreport["ok"] is False
        assert {c["id"]: c for c in mreport["checks"]}["photos"]["ok"] is False
        assert "photos" in mreport["error"]

        # Low space is rejected before extraction.
        from app.services import archive as archive_service

        monkeypatch.setattr(archive_service, "disk_free", lambda _path: 1)
        r = await client.post("/api/backups/restore-check", headers=owner, json={"file": files[0]["name"]})
        assert r.status_code == 200 and r.json()["ok"] is False
        assert "not enough free space" in r.json()["error"]
    finally:
        photo.unlink(missing_ok=True)
        await client.put("/api/settings", headers=owner, json={"backup_subdir": original})


async def test_restore_prepare_and_guarded_activation_checks(client, owner):
    import shutil
    from pathlib import Path

    from app.config import get_settings
    from app.db import SessionLocal
    from app.services import backups

    original = (await client.get("/api/settings", headers=owner)).json()["backup_subdir"]
    r = await client.put("/api/settings", headers=owner, json={"backup_subdir": "m23-prepare-test"})
    assert r.status_code == 200
    r = await client.post("/api/backups/run", headers=owner)
    assert r.status_code == 200 and r.json()["ok"]
    files = (await client.get("/api/backups", headers=owner)).json()["files"]
    filename = files[0]["name"]
    data_dir = Path(get_settings().data_dir)
    jobs_dir = data_dir / "restore_jobs"
    stage_root = data_dir / "restore_stage"
    before_jobs = set(p.name for p in jobs_dir.glob("*.json")) if jobs_dir.is_dir() else set()
    created_db = None
    job_id = None
    try:
        # Wrong credentials fail preparation and leave no target database/job.
        r = await client.post(
            "/api/backups/restore-prepare",
            headers=owner,
            json={"file": filename, "username": "farmowner", "secret": "wrong-password"},
        )
        assert r.status_code == 200, r.text
        failed = r.json()
        assert failed["ok"] is False and failed["job_id"] is None
        assert {c["id"]: c for c in failed["checks"]}["sign_in"]["ok"] is False
        after_failed = set(p.name for p in jobs_dir.glob("*.json")) if jobs_dir.is_dir() else set()
        assert after_failed == before_jobs

        # Correct owner credentials prepare an isolated target.
        r = await client.post(
            "/api/backups/restore-prepare",
            headers=owner,
            json={"file": filename, "username": "farmowner", "secret": "longpassword"},
        )
        assert r.status_code == 200, r.text
        prepared = r.json()
        assert prepared["ok"] is True, prepared
        job_id = prepared["job_id"]
        assert job_id
        assert prepared["safety_copy"]["ok"] is True
        assert all(c["ok"] is True for c in prepared["checks"] if c["ok"] is not None)
        assert (stage_root / job_id / "photos").is_dir()
        jobs = (await client.get("/api/backups/restore-jobs", headers=owner)).json()
        job = next(j for j in jobs if j["id"] == job_id)
        assert job["status"] == "prepared"
        assert "secret" not in job
        created_db = job["target_db"]

        inv = (await client.get("/api/backups/inventory", headers=owner)).json()
        assert any(j["id"] == job_id for j in inv["recovery"]["restore_jobs"])

        # Activation requires the typed phrase and matching owner sign-in.
        r = await client.post(
            "/api/backups/restore-activate",
            headers=owner,
            json={"job_id": job_id, "confirm": "yes", "username": "farmowner", "secret": "longpassword"},
        )
        assert r.status_code == 422
        r = await client.post(
            "/api/backups/restore-activate",
            headers=owner,
            json={"job_id": job_id, "confirm": "RESTORE", "username": "farmowner", "secret": "wrong-password"},
        )
        assert r.status_code == 422
        r = await client.post(
            "/api/backups/restore-activate",
            headers=owner,
            json={"job_id": "deadbeef0000", "confirm": "RESTORE", "username": "farmowner", "secret": "longpassword"},
        )
        assert r.status_code == 404
        # Live DB still works after refused activation attempts.
        assert (await client.get("/api/backups/restore-jobs", headers=owner)).status_code == 200
        jobs = (await client.get("/api/backups/restore-jobs", headers=owner)).json()
        assert next(j for j in jobs if j["id"] == job_id)["status"] == "prepared"
    finally:
        if job_id:
            job_path = jobs_dir / f"{job_id}.json"
            if job_path.is_file():
                target = __import__("json").loads(job_path.read_text()).get("target_db")
                if target:
                    await backups.drop_database(target)
                job_path.unlink(missing_ok=True)
            shutil.rmtree(stage_root / job_id, ignore_errors=True)
        await client.put("/api/settings", headers=owner, json={"backup_subdir": original})


def test_pg_tool_env_keeps_password_out_of_arguments():
    from app.services import archive

    safe, env = archive.pg_env("postgresql+asyncpg://farmeez:super-secret@db:5432/farmeez")
    assert safe.startswith("postgresql://")
    assert "super-secret" not in safe
    assert env["PGPASSWORD"] == "super-secret"
