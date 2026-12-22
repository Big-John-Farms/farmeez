"""B4 core pieces: printable work record CSV and the optional farm logo setting."""

import io
import os
from pathlib import Path

from PIL import Image
from sqlalchemy import select

from app.db import SessionLocal
from app.models import Log
from app.services.money_format import format_money
from app.services.scheduler import local_today


def _png(color="green", size=(120, 60)) -> bytes:
    buf = io.BytesIO()
    Image.new("RGB", size, color).save(buf, "PNG")
    return buf.getvalue()


async def test_work_record_csv_matches_work_logs(client, owner):
    today = str(local_today())
    area = (await client.post("/api/areas", headers=owner, json={"name": "B4 Rice Field", "name_th": "นา B4"})).json()
    asset = (await client.post("/api/assets", headers=owner, json={
        "type": "plant", "name": "B4 Jasmine Rice", "name_th": "ข้าวหอม B4", "area_id": area["id"],
    })).json()
    r = await client.post("/api/logs", headers=owner, json={
        "type": "harvest",
        "title": "B4 harvest record",
        "notes": "first line\nsecond line",
        "quantities": [{"value": 12, "unit": "kg", "label": "Rice"}],
        "asset_ids": [asset["id"]],
        "area_id": area["id"],
    })
    assert r.status_code == 201, r.text
    log_id = r.json()["id"]

    r = await client.get(f"/api/work-sheet.csv?start={today}&end={today}&lang=en&person=all", headers=owner)
    assert r.status_code == 200, r.text
    assert r.headers["content-type"].startswith("text/csv")
    assert r.content.startswith(b"\xef\xbb\xbf")
    text = r.content.decode("utf-8-sig")
    lines = text.splitlines()
    assert lines[0] == "Date,Type,Work,Person,Place,Items,Quantity,Notes"
    row = next(line for line in lines if "B4 harvest record" in line)
    assert "Harvest" in row and "Somchai" in row and "B4 Rice Field" in row and "B4 Jasmine Rice" in row
    assert "12 kg" in row and "first line second line" in row

    r_th = await client.get(f"/api/work-sheet.csv?start={today}&end={today}&lang=th&person=all", headers=owner)
    assert r_th.status_code == 200
    th_text = r_th.content.decode("utf-8-sig")
    assert th_text.splitlines()[0] == "วันที่,ประเภท,งาน,ผู้ทำ,สถานที่,รายการ,ปริมาณ,บันทึก"
    # Formula-looking user text must not execute when the CSV is opened in a spreadsheet.
    r = await client.post("/api/logs", headers=owner, json={
        "type": "observation", "title": "=1+1 title", "notes": "+cmd test",
    })
    assert r.status_code == 201, r.text
    csv_text = (await client.get(f"/api/work-sheet.csv?start={today}&end={today}&lang=en", headers=owner)).content.decode("utf-8-sig")
    assert "'=1+1 title" in csv_text and "'+cmd test" in csv_text
    th_row = next(line for line in th_text.splitlines() if "B4 harvest record" in line)
    assert "เก็บเกี่ยว" in th_row and "นา B4" in th_row and "ข้าวหอม B4" in th_row

    # "Anyone" means work with no completed_by, so this owner-completed record is absent.
    r_any = await client.get(f"/api/work-sheet.csv?start={today}&end={today}&lang=en&person=anyone", headers=owner)
    assert r_any.status_code == 200 and "B4 harvest record" not in r_any.content.decode("utf-8-sig")
    assert (await client.get(f"/api/work-sheet.csv?person=not-a-person", headers=owner)).status_code == 422
    assert (await client.get(f"/api/work-sheet.csv?start={today}&end=1999-01-01", headers=owner)).status_code == 422

    async with SessionLocal() as session:
        entry = (await session.execute(select(Log).where(Log.id == __import__("uuid").UUID(log_id)))).scalar_one()
        assert entry.status == "done"


async def test_farm_logo_upload_public_flag_and_remove(client, owner):
    r = await client.post("/api/settings/logo", headers=owner, files={"file": ("farm.png", _png(), "image/png")})
    assert r.status_code == 200 and r.json()["farm_logo"] is True
    stored = Path(os.environ["DATA_DIR"]) / "branding" / "farm-logo.png"
    assert stored.is_file()
    r = await client.get("/api/settings", headers=owner)
    assert r.json()["farm_logo"] is True and "_farm_logo" not in r.json()
    r = await client.post("/api/settings/logo", headers=owner, files={"file": ("bad.png", b"not an image", "image/png")})
    assert r.status_code == 422
    r = await client.post("/api/settings/logo", headers=owner, files={"file": ("huge.png", _png(size=(6001, 10)), "image/png")})
    assert r.status_code == 422 and "too large" in r.text
    r = await client.delete("/api/settings/logo", headers=owner)
    assert r.status_code == 200 and r.json()["farm_logo"] is False
    assert not stored.exists()
    r = await client.get("/api/settings", headers=owner)
    assert r.json()["farm_logo"] is False
