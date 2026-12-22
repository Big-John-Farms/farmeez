"""F4 A13 build check: one CSV writer (api/app/services/csv_export.py) for all exports."""

from pathlib import Path

APP_DIR = Path(__file__).resolve().parents[1] / "app"
ALLOWED = {APP_DIR / "services" / "csv_export.py"}


def test_only_shared_csv_writer_used():
    offenders = []
    for path in sorted(APP_DIR.rglob("*.py")):
        if path in ALLOWED:
            continue
        lines = [line.strip() for line in path.read_text(encoding="utf-8").splitlines()]
        if "csv.writer(" in "\n".join(lines) or any(line == "import csv" or line.startswith("from csv ") for line in lines):
            offenders.append(path.relative_to(APP_DIR).as_posix())
    assert offenders == [], f"Use services/csv_export.py for CSV writes, not a local csv writer: {offenders}"
