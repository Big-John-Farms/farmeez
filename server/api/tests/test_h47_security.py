"""H47 security pass proofs: hostile uploads, QR/code pages, sign-in throttle.

The concurrent-throttle cases are regressions for the H47 fix: before it, 20
parallel wrong PINs/passwords/codes were all tried (20 x 401); now only the
FREE_TRIES allowed attempts run and the rest get 429 at once.
"""

import asyncio
import io
import uuid
from pathlib import Path

import pytest
from PIL import Image

from app.config import get_settings
from app.services import login_throttle
from app.services.photos import PhotoError, photo_file


def jpg_bytes(w: int = 64, h: int = 48) -> bytes:
    buf = io.BytesIO()
    Image.new("RGB", (w, h), (30, 120, 60)).save(buf, "JPEG")
    return buf.getvalue()


def png_bytes(w: int = 64, h: int = 48) -> bytes:
    buf = io.BytesIO()
    Image.new("RGB", (w, h), (30, 120, 60)).save(buf, "PNG")
    return buf.getvalue()


async def test_upload_rejects_wrong_types_and_ignores_hostile_filenames(client, owner):
    data_dir = Path(get_settings().data_dir)
    before = {p for p in data_dir.rglob("*")} if data_dir.exists() else set()

    for name, body, ctype in [
        ("evil.svg", b'<svg xmlns="http://www.w3.org/2000/svg"><script>alert(1)</script></svg>', "image/svg+xml"),
        ("shell.php", b"<?php system($_GET['c']); ?>", "application/x-php"),
        ("page.html", b"<html><script>alert(1)</script></html>", "text/html"),
        ("empty.jpg", b"", "image/jpeg"),
        ("text.jpg", b"not an image at all", "image/jpeg"),
    ]:
        r = await client.post("/api/photos", headers=owner, files={"file": (name, body, ctype)})
        assert r.status_code == 422, (name, r.status_code, r.text)

    # Path traversal, absolute, unicode, NUL and very long names are ignored:
    # the server names files by generated UUID under DATA_DIR/photos/YYYY/MM.
    for name in [
        "../../evil.jpg",
        "..\\..\\evil.jpg",
        "/etc/passwd",
        "/tmp/h47-evil.jpg",
        "ต้นไม้.jpg",
        "a" * 300 + ".jpg",
        "%2e%2e%2fevil.jpg",
        "a\x00.jpg",
    ]:
        r = await client.post("/api/photos", headers=owner, files={"file": (name, jpg_bytes(), "image/jpeg")})
        assert r.status_code == 201, (name, r.status_code, r.text)
        assert (await client.get(f"/api/photos/{r.json()['id']}", headers=owner)).status_code == 200

    after = {p for p in data_dir.rglob("*")}
    for p in after - before:
        if p.is_file():
            rel = p.relative_to(data_dir).as_posix()
            assert rel.startswith(("photos/", "branding/")) and p.name.endswith((".jpg", ".png")), rel
            assert "evil" not in rel and "passwd" not in rel
    assert not (data_dir.parent / "evil.jpg").exists()
    with pytest.raises(PhotoError):
        photo_file("../etc/passwd")
    with pytest.raises(PhotoError):
        photo_file("/etc/passwd")


async def test_upload_size_and_logo_limits(client, owner):
    big = b"\xff\xd8\xff" + b"0" * (25 * 1024 * 1024)
    r = await client.post("/api/photos", headers=owner, files={"file": ("big.jpg", big, "image/jpeg")})
    assert r.status_code in (413, 422)

    # A small file that names a huge image is refused before it is decoded.
    r = await client.post("/api/photos", headers=owner, files={"file": ("bomb.png", png_bytes(6000, 5000), "image/png")})
    assert r.status_code == 422
    assert "25 million" in r.text

    big_logo = b"\x89PNG\r\n\x1a\n" + b"0" * (2 * 1024 * 1024)
    r = await client.post("/api/settings/logo", headers=owner, files={"file": ("big.png", big_logo, "image/png")})
    assert r.status_code == 413

    # Tiny file on disk but over the 6000 px dimension cap.
    r = await client.post("/api/settings/logo", headers=owner, files={"file": ("wide.png", png_bytes(7000, 10), "image/png")})
    assert r.status_code == 422

    r = await client.post("/api/settings/logo", headers=owner, files={"file": ("../../evil.png", png_bytes(), "image/png")})
    assert r.status_code == 200
    base = Path(get_settings().data_dir)
    assert (base / "branding" / "farm-logo.png").is_file()
    assert not (base.parent / "evil.png").exists()


async def test_restore_and_settings_path_validation(client, owner):
    for name in ["../x.tar.gz", "/etc/x.tar.gz", "sub/x.tar.gz", "x.zip"]:
        r = await client.post("/api/backups/restore-check", headers=owner, json={"file": name})
        assert r.status_code in (422, 404), (name, r.status_code)
    r = await client.put("/api/settings", headers=owner, json={"backup_subdir": "../outside"})
    assert r.status_code == 422


async def test_qr_and_code_pages_refuse_injection_and_check_access(client, owner, worker):
    headers = worker["headers"]
    for code in ["<script>alert(1)</script>", "' OR 1=1--", "../../etc/passwd", "ABCDEF"]:
        r = await client.get(f"/api/assets/by-code/{code}", headers=headers)
        assert r.status_code in (404, 422), (code, r.status_code)

    asset = await client.post(
        "/api/assets", headers=owner, json={"type": "plant", "name": 'Mango <script>alert(1)</script>', "name_th": "มะม่วง"}
    )
    assert asset.status_code == 201, asset.text
    aid, code = asset.json()["id"], asset.json()["code"]
    assert len(code) == 6 and all(c in "23456789ABCDEFGHJKMNPQRSTVWXYZ" for c in code)

    assert (await client.get(f"/api/assets/{aid}/qr.svg")).status_code == 401
    assert (await client.get(f"/api/labels.pdf?ids={aid}")).status_code == 401

    r = await client.get(f"/api/assets/{aid}/qr.svg", headers=headers)
    assert r.status_code == 200 and r.headers["content-type"].startswith("image/svg+xml")
    assert "<script" not in r.text.lower()
    r = await client.get(f"/api/labels.pdf?ids={aid}", headers=headers)
    assert r.status_code == 200 and r.content[:4] == b"%PDF"
    assert (await client.get(f"/api/labels.pdf?ids={aid}&ids=not-a-uuid", headers=headers)).status_code == 422

    # Unlisted Host header cannot hijack the pairing QR URL or inject SVG.
    r = await client.post("/api/pair/codes", headers={**owner, "X-Forwarded-Host": "evil.example"}, json={})
    assert r.status_code == 201
    assert "<script" not in r.json()["qr_svg"].lower()
    import base64, json as _json

    payload = _json.loads(base64.urlsafe_b64decode(r.json()["qr"].split("d=", 1)[1] + "=="))
    assert payload["hub"] != "https://evil.example"


async def test_login_throttle_sequential_lock_and_expiry(client, owner):
    await login_throttle.reset_all()
    uname = f"pin{uuid.uuid4().hex[:6]}"
    r = await client.post(
        "/api/users", headers=owner,
        json={"username": uname, "display_name": "Pin Probe", "role": "worker", "pin": "123456"},
    )
    assert r.status_code == 201
    try:
        for _ in range(5):
            assert (await client.post("/api/auth/login", json={"username": uname, "pin": "000000"})).status_code == 401
        r = await client.post("/api/auth/login", json={"username": uname, "pin": "123456"})
        assert r.status_code == 429 and int(r.headers["retry-after"]) > 0
        await login_throttle.expire_lock(uname)
        r = await client.post("/api/auth/login", json={"username": uname, "pin": "123456"})
        assert r.status_code == 200
        assert await login_throttle.state(uname) is None
    finally:
        await login_throttle.reset_all()


async def test_concurrent_wrong_pin_is_capped(client, owner):
    await login_throttle.reset_all()
    uname = f"burst{uuid.uuid4().hex[:6]}"
    r = await client.post(
        "/api/users", headers=owner,
        json={"username": uname, "display_name": "Burst Probe", "role": "worker", "pin": "123456"},
    )
    assert r.status_code == 201
    try:
        results = await asyncio.gather(*[
            client.post("/api/auth/login", json={"username": uname, "pin": "000000"}) for _ in range(20)
        ])
        codes = [x.status_code for x in results]
        assert codes.count(401) == 5 and codes.count(429) == 15, codes
        state = await login_throttle.state(uname)
        assert state is not None and state[0] == 5 and state[1] is not None
    finally:
        await login_throttle.reset_all()


async def test_concurrent_wrong_password_is_capped(client, owner):
    await login_throttle.reset_all()
    uname = f"pw{uuid.uuid4().hex[:6]}"
    r = await client.post(
        "/api/users", headers=owner,
        json={"username": uname, "display_name": "Pw Probe", "role": "worker", "password": "longpassword"},
    )
    assert r.status_code == 201
    try:
        results = await asyncio.gather(*[
            client.post("/api/auth/login", json={"username": uname, "password": "wrongpassword"}) for _ in range(20)
        ])
        codes = [x.status_code for x in results]
        assert codes.count(401) == 5 and codes.count(429) == 15, codes
    finally:
        await login_throttle.reset_all()


async def test_concurrent_pair_complete_is_capped_without_pool_timeout(client, owner):
    await login_throttle.reset_all()
    try:
        results = await asyncio.gather(*[
            client.post(
                "/api/pair/complete",
                json={"code": "ZZZZZZZZ", "device_name": "p", "platform": "android"},
            )
            for _ in range(20)
        ])
        codes = [x.status_code for x in results]
        assert codes.count(401) == 5 and codes.count(429) == 15, codes
    finally:
        await login_throttle.reset_all()
