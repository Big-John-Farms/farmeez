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
    "battery_soc_pct": {"en": "Battery charge", "th": "ระดับแบตเตอรี่"},
    "battery_v": {"en": "Battery voltage", "th": "แรงดันแบตเตอรี่"},
    "battery_w": {"en": "Battery power", "th": "กำลังไฟแบตเตอรี่"},
    "battery_temp_c": {"en": "Battery temperature", "th": "อุณหภูมิแบตเตอรี่"},
    "pv_w": {"en": "Solar power now", "th": "กำลังไฟโซลาร์ตอนนี้"},
    "pv_kwh_today": {"en": "Solar energy today", "th": "พลังงานโซลาร์วันนี้"},
    "load_w": {"en": "Power in use", "th": "กำลังไฟที่ใช้อยู่"},
    "load_kwh_today": {"en": "Energy used today", "th": "พลังงานที่ใช้วันนี้"},
    "grid_w": {"en": "Grid power", "th": "กำลังไฟจากการไฟฟ้า"},
    "grid_kwh_today": {"en": "Grid energy today", "th": "พลังงานจากการไฟฟ้าวันนี้"},
    "grid_on": {"en": "Grid supply", "th": "ไฟการไฟฟ้า"},
    "pump1_on": {"en": "Pump 1", "th": "ปั๊ม 1"},
    "pump2_on": {"en": "Pump 2", "th": "ปั๊ม 2"},
    "pump1_w": {"en": "Pump 1 power", "th": "กำลังไฟปั๊ม 1"},
    "pump2_w": {"en": "Pump 2 power", "th": "กำลังไฟปั๊ม 2"},
    "aerator_on": {"en": "Aerator", "th": "เครื่องเติมอากาศ"},
    "air_pressure_kpa": {"en": "Air line pressure", "th": "แรงดันท่อลม"},
    "water_level_pct": {"en": "Water level", "th": "ระดับน้ำ"},
    "flow_l_min": {"en": "Water flow", "th": "อัตราการไหลของน้ำ"},
    "feeder_on": {"en": "Feeder", "th": "เครื่องให้อาหาร"},
    "feeder_level_pct": {"en": "Feed left in feeder", "th": "อาหารที่เหลือในเครื่อง"},
    "feed_today_kg": {"en": "Feed given today", "th": "อาหารที่ให้วันนี้"},
}

TEXT = {
    "alert_title": {"en": "Farm alert", "th": "แจ้งเตือนฟาร์ม"},
    "below": {"en": "below", "th": "ต่ำกว่า"},
    "above": {"en": "above", "th": "สูงกว่า"},
    "is_on": {"en": "is on", "th": "เปิดอยู่"},
    "is_off": {"en": "is off", "th": "ปิดอยู่"},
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
                  serial: str, lang: str, state: bool = False) -> str:
    if point == "offline":
        return t("offline", lang, serial=serial)
    if state:
        return f"{point_name(point, lang)} {t('is_on' if value else 'is_off', lang)} ({serial})"
    low = min_value is not None and value is not None and value < min_value
    bound = f"{t('below', lang)} {min_value:g}" if low else f"{t('above', lang)} {max_value:g}"
    return f"{point_name(point, lang)} {value:g} {bound} ({serial})"
