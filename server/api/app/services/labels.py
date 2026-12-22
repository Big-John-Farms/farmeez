"""QR labels. Each QR encodes https://<farm-host>/i/<code>, so a phone camera opens
the item page directly and the in-app scanner reads the code from the URL."""

import io
import secrets

import segno
from fpdf import FPDF

# Crockford-style alphabet without 0/O, 1/I/L, U: easy to read off a label.
ALPHABET = "23456789ABCDEFGHJKMNPQRSTVWXYZ"


def new_code(length: int = 6) -> str:
    return "".join(secrets.choice(ALPHABET) for _ in range(length))


def label_url(base_url: str, code: str) -> str:
    return f"{base_url.rstrip('/')}/i/{code}"


def labels_pdf(items: list[dict], base_url: str, farm_name: str) -> bytes:
    """A4 sheet, 3 columns x 8 rows (70 x 37 mm labels). items: {code, name, name_th}."""
    pdf = FPDF(unit="mm", format="A4")
    pdf.set_auto_page_break(False)
    pdf.set_margins(0, 0)
    cols, rows, w, h, top = 3, 8, 70.0, 37.0, 0.5
    per_page = cols * rows
    for i, item in enumerate(items):
        if i % per_page == 0:
            pdf.add_page()
        slot = i % per_page
        x = (slot % cols) * w
        y = top + (slot // cols) * h
        buf = io.BytesIO()
        segno.make(label_url(base_url, item["code"]), error="m").save(buf, kind="png", scale=8, border=1)
        buf.seek(0)
        pdf.image(buf, x=x + 2, y=y + 2.5, w=32, h=32)
        pdf.set_xy(x + 35, y + 5)
        pdf.set_font("Helvetica", "B", 16)
        pdf.cell(33, 8, item["code"])
        pdf.set_xy(x + 35, y + 14)
        pdf.set_font("Helvetica", "", 9)
        # Built-in PDF fonts cannot render Thai, so labels carry the Latin name only.
        name = item["name"].encode("latin-1", "replace").decode("latin-1")
        pdf.multi_cell(33, 4, name[:60])
        pdf.set_xy(x + 35, y + 30)
        pdf.set_font("Helvetica", "", 6)
        footer = f"{farm_name} · Farmeez Hub"
        pdf.cell(33, 3, footer.encode("latin-1", "replace").decode("latin-1")[:40])
    return bytes(pdf.output())
