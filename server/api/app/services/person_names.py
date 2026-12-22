"""Short display names for screens (records and exports keep the full name).

Thai names on Go/Hub screens are just the first name, or the
nickname when one is set. The full name stays in users.display_name for records.
"""

from __future__ import annotations

TITLES_EN = ("khun", "nai", "nang sao", "nang")
TITLES_TH = ("คุณ", "นางสาว", "นาย", "นาง")


def first_name(full_name: str | None) -> str:
    """First name from a full name, with any leading title removed."""
    name = (full_name or "").strip()
    if not name:
        return ""
    lowered = name.lower()
    for title in TITLES_EN:
        if lowered.startswith(title + " "):
            name = name[len(title):].strip()
            break
    else:
        for title in TITLES_TH:
            if name.startswith(title):
                name = name[len(title):].strip()
                break
    parts = name.split()
    return parts[0] if parts else name


def short_person_name(display_name: str | None, nickname: str | None) -> str:
    """Nickname when one is set, else the first name (never the full name)."""
    nick = (nickname or "").strip()
    if nick:
        return nick
    return first_name(display_name)
