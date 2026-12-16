"""Server-side notification text in English and Thai. Each user gets their own language."""

POINT_NAMES = {
    "ph": {"en": "pH", "th": "ค่า pH"},
    "do_mg_l": {"en": "Dissolved oxygen", "th": "ออกซิเจนละลายน้ำ"},
    "temp1_c": {"en": "Water temperature", "th": "อุณหภูมิน้ำ"},
    "temp2_c": {"en": "Air temperature", "th": "อุณหภูมิอากาศ"},
    "tds_ppm": {"en": "TDS", "th": "TDS (ของแข็งละลายน้ำ)"},
    "ec_us_cm": {"en": "EC", "th": "ค่าการนำไฟฟ้า (EC)"},
    "humidity_pct": {"en": "Humidity", "th": "ความชื้นอากาศ"},
    "soil_moisture": {"en": "Soil moisture", "th": "ความชื้นดิน"},
}

TEXT = {
    "alert_title": {"en": "Farm alert", "th": "แจ้งเตือนฟาร์ม"},
    "below": {"en": "below", "th": "ต่ำกว่า"},
    "above": {"en": "above", "th": "สูงกว่า"},
    "offline": {"en": "{serial} stopped reporting", "th": "{serial} หยุดส่งข้อมูล"},
    "new_task": {"en": "New task", "th": "งานใหม่"},
    "due_at": {"en": "Due {when}", "th": "ครบกำหนด {when}"},
    "today": {"en": "today", "th": "วันนี้"},
    "test": {"en": "Notifications are working.", "th": "การแจ้งเตือนใช้งานได้แล้ว"},
}

LANGS = ("en", "th")


def t(key: str, lang: str, **kw) -> str:
    entry = TEXT[key]
    return entry.get(lang, entry["en"]).format(**kw)


def point_name(point: str, lang: str) -> str:
    return POINT_NAMES.get(point, {}).get(lang) or POINT_NAMES.get(point, {}).get("en") or point


def both(fn) -> dict[str, str]:
    """Build {'en': ..., 'th': ...} from a function of the language."""
    return {lang: fn(lang) for lang in LANGS}


def alert_message(point: str, value: float | None, min_value: float | None, max_value: float | None,
                  serial: str, lang: str) -> str:
    if point == "offline":
        return t("offline", lang, serial=serial)
    low = min_value is not None and value is not None and value < min_value
    bound = f"{t('below', lang)} {min_value:g}" if low else f"{t('above', lang)} {max_value:g}"
    return f"{point_name(point, lang)} {value:g} {bound} ({serial})"
