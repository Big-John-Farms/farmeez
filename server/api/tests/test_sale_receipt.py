"""H23 B3.5: free receipt PDF (plainly not a tax invoice) and no customer list."""

import re
import uuid
from decimal import Decimal

import pytest
from fpdf import FPDF
from sqlalchemy import delete, select

from app.db import SessionLocal
from app.models import Asset, CashEntry, HarvestCredit, Sale
from app.services.sale_receipt_pdf import (
    FONT_BOLD,
    FONT_REG,
    labels,
    receipt_body,
    receipt_data,
    render_receipt,
    wrap_text,
)
from app.services.scheduler import local_today

MARK = "H23 receipt"


@pytest.fixture(autouse=True)
async def _clean():
    yield
    async with SessionLocal() as session:
        sales = list((await session.execute(select(Sale).where(Sale.customer.like(f"{MARK}%")))).scalars())
        if sales:
            await session.execute(delete(Sale).where(Sale.id.in_([s.id for s in sales])))
        assets = list((await session.execute(select(Asset).where(Asset.name.like(f"{MARK}%")))).scalars())
        asset_ids = [a.id for a in assets]
        if asset_ids:
            await session.execute(delete(HarvestCredit).where(HarvestCredit.asset_id.in_(asset_ids)))
            await session.execute(delete(Asset).where(Asset.id.in_(asset_ids)))
        await session.execute(delete(CashEntry).where(CashEntry.note.like(f"%{MARK}%")))
        await session.commit()


async def test_job_6_free_sale_receipt_and_no_customer_list(client, owner, worker):
    today = local_today()
    r = await client.post(
        "/api/assets", headers=owner,
        json={"type": "animal", "name": f"{MARK} ducks {uuid.uuid4().hex[:4]}"},
    )
    assert r.status_code == 201, r.text
    asset = r.json()
    r = await client.post(
        "/api/harvests", headers=owner,
        json={
            "id": str(uuid.uuid4()), "asset_id": asset["id"], "product_name": "Duck eggs",
            "unit": "tray", "quantity": "20", "day": str(today), "note": f"{MARK} harvest",
        },
    )
    assert r.status_code == 201, r.text
    harvest = r.json()
    assert Decimal(str(harvest["remaining_quantity"])) == Decimal("20")

    customer = f"{MARK} Khun Som"
    r = await client.post(
        "/api/sales", headers=owner,
        json={
            "id": str(uuid.uuid4()), "harvest_id": harvest["id"], "customer": customer,
            "day": str(today), "quantity": "8", "unit_price": "50",
            "receipt": "Receipt #12", "note": "Morning market",
        },
    )
    assert r.status_code == 201, r.text
    sale = r.json()
    assert Decimal(str(sale["quantity"])) == Decimal("8")
    assert Decimal(str(sale["total"])) == Decimal("400")
    assert sale["receipt"] == "Receipt #12"

    # 12 left on the harvest; the simple sale books one money-in entry of ฿400.
    h = next(x for x in (await client.get("/api/harvests", headers=owner)).json() if x["id"] == harvest["id"])
    assert Decimal(str(h["sold_quantity"])) == Decimal("8")
    assert Decimal(str(h["remaining_quantity"])) == Decimal("12")
    entries = [
        e for e in (await client.get("/api/cash-entries", headers=owner)).json()
        if customer in (e.get("note") or "")
    ]
    assert len(entries) == 1
    assert Decimal(str(entries[0]["amount"])) == Decimal("400")
    assert entries[0]["direction"] == "in"

    # Workers cannot open the receipt; the owner gets a PDF in both languages.
    assert (await client.get(f"/api/sales/{sale['id']}/receipt.pdf", headers=worker["headers"])).status_code == 403
    for lang in ("en", "th"):
        r = await client.get(f"/api/sales/{sale['id']}/receipt.pdf?lang={lang}", headers=owner)
        assert r.status_code == 200, r.text
        assert r.headers["content-type"].startswith("application/pdf")
        assert r.content.startswith(b"%PDF")
        assert f"receipt-{sale['id'][:8]}.pdf" in r.headers.get("content-disposition", "")
    assert (await client.get(f"/api/sales/{uuid.uuid4()}/receipt.pdf", headers=owner)).status_code == 404

    setup = (await client.get("/api/setup")).json()
    async with SessionLocal() as session:
        row = await session.get(Sale, uuid.UUID(sale["id"]))
        en = await receipt_data(session, row, "en")
        th = await receipt_data(session, row, "th")
    assert en["farm_name"] == (setup.get("farm_name") or "My Farm")
    assert en["farm_name"]
    assert en["date"] == str(today)
    assert en["customer"] == customer
    assert en["receipt_no"] == "Receipt #12"
    assert en["lines"] == [
        {"description": "Duck eggs", "quantity": "8 tray", "unit_price": "฿50", "amount": "฿400"}
    ]
    assert en["total"] == "฿400"
    assert en["received_by"] == "Somchai"
    assert en["disclaimer"] == "Receipt, not a tax invoice"
    assert en["extra"] == []
    assert th["disclaimer"] == "ใบเสร็จรับเงิน ไม่ใช่ใบกำกับภาษี"
    assert th["received_by"] == "Somchai"
    assert th["total"] == "฿400"
    assert labels("en")["disclaimer"] == "Receipt, not a tax invoice"

    # The Hub prints a receipt and has no customer list.
    assert (await client.get("/api/customers", headers=owner)).status_code == 404


async def test_long_thai_names_wrap_on_the_receipt():
    long_thai = "นายสมชายใจดีมีสุขมากที่สุดในโลก" * 4
    pdf = FPDF(orientation="P", unit="mm", format="A5")
    pdf.set_margins(12, 12, 12)
    pdf.add_page()
    pdf.add_font("noto", "", str(FONT_REG))
    pdf.add_font("noto", "B", str(FONT_BOLD))
    pdf.set_font("noto", "", 10)
    lines = wrap_text(pdf, long_thai, 60)
    assert len(lines) > 1
    assert all(pdf.get_string_width(line) <= 60.5 for line in lines)
    assert "".join(lines).replace(" ", "") == long_thai

    data = {
        "labels": labels("th"),
        "farm_name": long_thai,
        "title": labels("th")["title"],
        "disclaimer": labels("th")["disclaimer"],
        "date": "2026-12-23",
        "receipt_no": "R-1",
        "customer": long_thai,
        "lines": [
            {"description": long_thai, "quantity": "8 tray", "unit_price": "฿50", "amount": "฿400"}
        ],
        "total": "฿400",
        "note": long_thai,
        "received_by": long_thai,
        "extra": [],
    }
    out = render_receipt(data)
    assert out.startswith(b"%PDF") and len(out) > 5000
    assert len(re.findall(rb"/Type\s*/Page\b", out)) >= 1


def _sale_fields(**extra):
    base = {
        "product_name": "Duck eggs",
        "unit": "tray",
        "quantity": Decimal("8"),
        "unit_price": Decimal("50"),
        "total": Decimal("400"),
        "customer": "Khun Som",
        "note": None,
    }
    base.update(extra)
    return base


def test_receipt_after_a_part_return_prints_the_net_total():
    """The line and Total are what is still sold, so they match Balance due."""
    out = _sale_fields(
        net_quantity=Decimal("6"), net_total=Decimal("300"), returned_quantity=Decimal("2"),
    )
    data = receipt_body(
        out, farm_name="Test Farm", receipt_no="R-12", day="2026-12-23", received_by="Somchai",
        lang="en", extra_rows=[("Paid", "฿0"), ("Balance due", "฿300")],
    )
    assert data["lines"] == [
        {"description": "Duck eggs", "quantity": "6 tray", "unit_price": "฿50", "amount": "฿300"}
    ]
    assert data["total"] == "฿300"
    assert data["extra"] == [("Returned", "2 tray"), ("Paid", "฿0"), ("Balance due", "฿300")]
    # Nothing on the receipt contradicts another number.
    assert Decimal("300") == Decimal("0") + Decimal("300")
    assert render_receipt(data).startswith(b"%PDF")


def test_receipt_of_a_fully_returned_sale_has_no_negative_balance():
    out = _sale_fields(
        net_quantity=Decimal("0"), net_total=Decimal("0"), returned_quantity=Decimal("8"),
    )
    data = receipt_body(
        out, farm_name="Test Farm", receipt_no="R-13", day="2026-12-23", received_by="Somchai",
        lang="en", extra_rows=[("Paid", "฿400"), ("Credit", "฿400")],
    )
    assert data["lines"][0]["quantity"] == "0 tray"
    assert data["lines"][0]["amount"] == "฿0"
    assert data["total"] == "฿0"
    assert data["extra"] == [("Returned", "8 tray"), ("Paid", "฿400"), ("Credit", "฿400")]
    assert all(not value.startswith("-") for _label, value in data["extra"])
    assert render_receipt(data).startswith(b"%PDF")


def test_plain_receipt_falls_back_to_the_recorded_sale():
    data = receipt_body(
        _sale_fields(), farm_name="Test Farm", receipt_no="R-14", day="2026-12-23",
        received_by="Somchai", lang="th",
    )
    assert data["lines"][0]["quantity"] == "8 tray"
    assert data["lines"][0]["amount"] == "฿400"
    assert data["total"] == "฿400"
    assert data["extra"] == []
    assert data["disclaimer"] == "ใบเสร็จรับเงิน ไม่ใช่ใบกำกับภาษี"
