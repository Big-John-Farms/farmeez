"""Core species list shared by the care card and the first-run wizard."""

import json
from pathlib import Path

SPECIES_FILE = Path(__file__).resolve().parents[1] / "data" / "species_care.json"


def species_rows() -> list[dict]:
    rows = json.loads(SPECIES_FILE.read_text(encoding="utf-8"))
    return [
        {
            "key": r["key"],
            "type": str(r.get("type", "")).lower(),
            "species_en": r.get("speciesEn", ""),
            "species_th": r.get("speciesTh", ""),
            "aliases": list(r.get("aliases") or []),
            "growing_days": int(r.get("growingDays") or 0),
            "gestation_days": int(r.get("gestationDays") or 0),
            "care_en": r.get("careEn", ""),
            "care_th": r.get("careTh", ""),
        }
        for r in rows
    ]


def species_keys() -> set[str]:
    return {row["key"] for row in species_rows()}
