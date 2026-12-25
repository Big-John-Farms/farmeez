"""Printable receipt PDF for a simple sale (core).

A receipt, not a tax invoice. Uses the bundled Noto Sans Thai font
(assets/fonts, SIL Open Font License). Thai strings are marked TH-REVIEW.
"""

from __future__ import annotations

from decimal import Decimal
from pathlib import Path

from fpdf import FPDF
from sqlalchemy.ext.asyncio import AsyncSession

from ..extensions import hooks
from ..models import Sale, User
from . import sales as sales_svc
from . import settings_store
from .money_format import format_money

FONT_DIR = Path(__file__).resolve().parent.parent / "assets" / "fonts"
FONT_REG = FONT_DIR / "NotoSansThai-Regular.ttf"
FONT_BOLD = FONT_DIR / "NotoSansThai-Bold.ttf"

LINE_H = 6.0
MARGIN = 12.0

# TH-REVIEW: receipt labels (EN / TH)
LABELS = {
    "en": {
        "title": "Receipt",
        "disclaimer": "Receipt, not a tax invoice",
        "receipt_no": "Receipt no.",
        "date": "Date",
        "customer": "Customer",
        "item": "Item",
        "qty": "Quantity",
        "unit_price": "Unit price",
        "amount": "Amount",
        "total": "Total",
        "note": "Note",
        "received_by": "Received by",
        "returned": "Returned",
    },
    "th": {
        "title": "ใบเสร็จรับเงิน",  # TH-REVIEW
        "disclaimer": "ใบเสร็จรับเงิน ไม่ใช่ใบกำกับภาษี",  # TH-REVIEW
        "receipt_no": "เลขที่ใบเสร็จ",  # TH-REVIEW
        "date": "วันที่",  # TH-REVIEW
        "customer": "ลูกค้า",  # TH-REVIEW
        "item": "รายการ",  # TH-REVIEW
        "qty": "จำนวน",  # TH-REVIEW
        "unit_price": "ราคาต่อหน่วย",  # TH-REVIEW
        "amount": "จำนวนเงิน",  # TH-REVIEW
        "total": "รวมทั้งสิ้น",  # TH-REVIEW
        "note": "หมายเหตุ",  # TH-REVIEW
        "received_by": "ผู้รับเงิน",  # TH-REVIEW
        "returned": "รับคืนสินค้า",  # TH-REVIEW
    },
}


def labels(lang: str) -> dict[str, str]:
    return LABELS["th" if lang == "th" else "en"]


def _qty_text(value) -> str:
    try:
        q = Decimal(str(value if value is not None else 0))
    except Exception:  # noqa: BLE001 - a receipt never fails on a bad qty string
        q = Decimal("0")
    q = q.quantize(Decimal("0.001"))
    text = format(q, "f")
    if "." in text:
        text = text.rstrip("0").rstrip(".")
    return text or "0"


def wrap_text(pdf: FPDF, text, width: float, line_h: float = LINE_H) -> list[str]:
    """Split text to fit width; long Thai names without spaces still wrap."""
    clean = " ".join(str(text or "").split())
    if not clean:
        return [""]
    lines = pdf.multi_cell(width, line_h, clean, dry_run=True, output="LINES")
    if isinstance(lines, list) and lines:
        return [str(line) for line in lines]
    return [clean]


def _new_pdf() -> FPDF:
    pdf = FPDF(orientation="P", unit="mm", format="A5")
    pdf.set_margins(MARGIN, MARGIN, MARGIN)
    pdf.set_auto_page_break(auto=True, margin=MARGIN)
    pdf.add_font("noto", "", str(FONT_REG))
    pdf.add_font("noto", "B", str(FONT_BOLD))
    return pdf


def _write_lines(pdf: FPDF, text, width: float, line_h: float = LINE_H, align: str = "L") -> None:
    for line in wrap_text(pdf, text, width, line_h):
        pdf.cell(width, line_h, line, align=align, new_x="LMARGIN", new_y="NEXT")


def _table_row(
    pdf: FPDF,
    cells: list[str],
    widths: list[float],
    aligns: list[str],
    line_h: float,
    *,
    rule: bool = False,
) -> None:
    wrapped = [wrap_text(pdf, text, max(1.0, width - 1.5), line_h) for text, width in zip(cells, widths)]
    height = max(len(lines) for lines in wrapped) * line_h + 1.4
    if pdf.get_y() + height > pdf.page_break_trigger:
        pdf.add_page()
    y0 = pdf.get_y()
    x = pdf.l_margin
    for lines, width, align in zip(wrapped, widths, aligns):
        y = y0
        for line in lines:
            pdf.set_xy(x, y)
            pdf.cell(width, line_h, line, align=align)
            y += line_h
        x += width
    if rule:
        pdf.set_draw_color(140, 140, 140)
        pdf.line(pdf.l_margin, y0 + height, pdf.l_margin + sum(widths), y0 + height)
    pdf.set_y(y0 + height)


def render_receipt(data: dict) -> bytes:
    """Render the receipt data dict to PDF bytes (A5)."""
    L = data["labels"]
    pdf = _new_pdf()
    pdf.add_page()
    width = pdf.w - pdf.l_margin - pdf.r_margin

    pdf.set_font("noto", "B", 13)
    _write_lines(pdf, data["farm_name"], width, 6.5)
    pdf.set_font("noto", "B", 17)
    pdf.cell(width, 9, data["title"], new_x="LMARGIN", new_y="NEXT")
    pdf.set_font("noto", "B", 10)
    _write_lines(pdf, data["disclaimer"], width, 5.5)
    pdf.ln(2)

    pdf.set_font("noto", "", 10)
    for key in ("date", "receipt_no", "customer"):
        _write_lines(pdf, f"{L[key]}: {data.get(key) or '—'}", width)
    pdf.ln(2)

    desc_w = width * 0.48
    qty_w = width * 0.17
    price_w = width * 0.17
    amount_w = width - desc_w - qty_w - price_w
    widths = [desc_w, qty_w, price_w, amount_w]
    aligns = ["L", "R", "R", "R"]
    pdf.set_font("noto", "B", 9)
    _table_row(
        pdf,
        [L["item"], L["qty"], L["unit_price"], L["amount"]],
        widths,
        aligns,
        5.5,
        rule=True,
    )
    pdf.set_font("noto", "", 9)
    for row in data.get("lines") or []:
        _table_row(
            pdf,
            [
                str(row.get("description") or ""),
                str(row.get("quantity") or ""),
                str(row.get("unit_price") or ""),
                str(row.get("amount") or ""),
            ],
            widths,
            aligns,
            5.5,
        )
    pdf.ln(1)
    pdf.set_font("noto", "B", 12)
    _write_lines(pdf, f"{L['total']}: {data['total']}", width, 7, "R")
    pdf.set_font("noto", "", 10)
    for label, value in data.get("extra") or []:
        _write_lines(pdf, f"{label}: {value}", width, LINE_H, "R")
    if data.get("note"):
        _write_lines(pdf, f"{L['note']}: {data['note']}", width)
    pdf.ln(4)
    pdf.set_font("noto", "B", 10)
    _write_lines(pdf, f"{L['received_by']}: {data.get('received_by') or '—'}", width)
    return bytes(pdf.output())


def _given(out: dict, key: str, fallback: str):
    """A sale field when a sale extension supplied it, else the recorded value."""
    value = out.get(key)
    return fallback if value is None else value


def receipt_body(
    out: dict,
    *,
    farm_name: str,
    receipt_no: str,
    day: str,
    received_by: str,
    lang: str = "en",
    extra_rows=None,
) -> dict:
    """The receipt as plain data, so every figure can be checked without a PDF.

    The line and the Total are the net figures after returns when the sale
    carries them (``net_quantity`` / ``net_total``); a plain sale falls back
    to its recorded quantity and total. Any extra rows are printed under
    the Total and must add up with it.
    """
    lang = "th" if lang == "th" else "en"
    L = labels(lang)
    quantity = _given(out, "net_quantity", out.get("quantity"))
    total = format_money(_given(out, "net_total", out.get("total")))
    extra = [(str(label), str(value)) for label, value in (extra_rows or [])]
    returned = out.get("returned_quantity")
    if returned is not None and _qty_number(returned) > 0:
        unit = f" {out.get('unit')}" if out.get("unit") else ""
        extra.insert(0, (L["returned"], f"{_qty_text(returned)}{unit}"))
    line = {
        "description": out.get("product_name") or "",
        "quantity": f"{_qty_text(quantity)} {out.get('unit') or ''}".strip(),
        "unit_price": format_money(out.get("unit_price")),
        "amount": total,
    }
    return {
        "lang": lang,
        "labels": L,
        "farm_name": farm_name,
        "title": L["title"],
        "disclaimer": L["disclaimer"],
        "receipt_no": receipt_no,
        "date": day,
        "customer": out.get("customer") or "",
        "lines": [line],
        "total": total,
        "note": out.get("note"),
        "received_by": received_by,
        "extra": extra,
    }


def _qty_number(value) -> Decimal:
    try:
        return Decimal(str(value or 0))
    except Exception:  # noqa: BLE001 - a bad number prints as nothing
        return Decimal(0)


async def receipt_data(session: AsyncSession, sale: Sale, lang: str = "en") -> dict:
    """Everything printed on the receipt, from the recorded sale."""
    lang = "th" if lang == "th" else "en"
    out = await sales_svc.sale_out(session, sale)
    farm_name = str(await settings_store.get(session, "farm_name") or "My Farm")
    user = await session.get(User, sale.created_by) if sale.created_by is not None else None
    received_by = (user.display_name or user.username) if user is not None else "—"
    extra: list[tuple[str, str]] = []
    for hook in hooks.sale_receipt_rows:
        for row in (await hook(session, sale, out, lang)) or []:
            extra.append((str(row[0]), str(row[1])))
    return receipt_body(
        out,
        farm_name=farm_name,
        receipt_no=(sale.receipt or "").strip() or str(sale.id)[:8].upper(),
        day=sale.day.isoformat(),
        received_by=received_by,
        lang=lang,
        extra_rows=extra,
    )


async def sale_receipt_pdf(session: AsyncSession, sale: Sale, lang: str = "en") -> bytes:
    return render_receipt(await receipt_data(session, sale, lang))
