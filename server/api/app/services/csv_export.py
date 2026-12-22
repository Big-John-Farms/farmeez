"""The one CSV writer for every export (M1C F4/A13).

A cell beginning with a spreadsheet formula trigger (=, +, -, @, tab, CR) is
prefixed with a single quote so it stays plain text instead of executing.
Every CSV route and ZIP entry goes through ``csv_bytes`` so the guard can
never be skipped by a new export.
"""

import csv
import io

FORMULA_PREFIXES = ("=", "+", "-", "@", "\t", "\r")


def safe_csv_cell(value):
    if isinstance(value, str) and value and value[0] in FORMULA_PREFIXES:
        return "'" + value
    return value


def csv_bytes(headers: list, rows: list[list]) -> bytes:
    """UTF-8 CSV with BOM (Excel-friendly) and every cell formula-guarded."""
    buf = io.StringIO()
    writer = csv.writer(buf)
    writer.writerow([safe_csv_cell(v) for v in headers])
    for row in rows:
        writer.writerow([safe_csv_cell(v) for v in row])
    return ("\ufeff" + buf.getvalue()).encode("utf-8")
