"""Server-side notification text in English and Thai. Each user gets their own language."""

POINT_NAMES = {
    "ph": {"en": "pH", "th": "ค่า pH"},
    "do_mg_l": {"en": "Dissolved oxygen", "th": "ออกซิเจนละลายน้ำ"},
    "do_falling": {"en": "Oxygen is falling fast,", "th": "ออกซิเจนลดลงเร็ว"},  # TH-REVIEW
    "do_lost": {"en": "Oxygen sensor: no signal", "th": "ตัววัดออกซิเจน: ไม่มีสัญญาณ"},  # TH-REVIEW
    "temp1_c": {"en": "Pond temperature", "th": "อุณหภูมิน้ำในบ่อ"},
    "temp2_c": {"en": "Greenhouse air temperature", "th": "อุณหภูมิอากาศในโรงเรือน"},
    "tds_ppm": {"en": "TDS", "th": "TDS (ของแข็งละลายน้ำ)"},
    "ec_us_cm": {"en": "EC", "th": "ค่าการนำไฟฟ้า (EC)"},
    "humidity_pct": {"en": "Greenhouse humidity", "th": "ความชื้นในโรงเรือน"},
    "soil_moisture": {"en": "Soil moisture", "th": "ความชื้นดิน"},
    "tank_level_pct": {"en": "Water tank level", "th": "ระดับน้ำในแทงก์"},
    "pump_on": {"en": "Pump", "th": "ปั๊มน้ำ"},
    "flow_lpm": {"en": "Water flow", "th": "อัตราการไหลของน้ำ"},
    "solar_battery_pct": {"en": "Solar battery", "th": "แบตเตอรี่โซลาร์"},
    "solar_watts": {"en": "Solar power", "th": "ไฟฟ้าโซลาร์"},
}

TEXT = {
    "app_name": {"en": "Farmeez Hub", "th": "ฟาร์มีซ ฮับ"},  # TH-REVIEW
    "alert_title": {"en": "Farm alert", "th": "แจ้งเตือนฟาร์ม"},
    "below": {"en": "below", "th": "ต่ำกว่า"},
    "above": {"en": "above", "th": "สูงกว่า"},
    "offline": {"en": "{serial} stopped reporting", "th": "{serial} หยุดส่งข้อมูล"},
    "test": {"en": "Notifications are working.", "th": "การแจ้งเตือนใช้งานได้แล้ว"},
    # M2.5 reminders / tasks / simple money
    "new_task": {"en": "New task", "th": "งานใหม่"},
    "due_at": {"en": "Due {when}", "th": "ครบกำหนด {when}"},
    "today": {"en": "today", "th": "วันนี้"},
    # TH-REVIEW: morning summary strings
    "morning_title": {"en": "Today's tasks", "th": "งานวันนี้"},
    "morning_body": {"en": "{count} tasks due", "th": "งานครบกำหนด {count} รายการ"},
    # TH-REVIEW: money overview insight line
    "money_ok": {"en": "Cash on hand: {amount}", "th": "เงินสดในมือ: {amount}"},
    "money_low": {"en": "Cash on hand is low: {amount}", "th": "เงินสดในมือเหลือน้อย: {amount}"},
}

LANGS = ("en", "th")


def t(key: str, lang: str, **kw) -> str:
    entry = TEXT[key]
    return entry.get(lang, entry["en"]).format(**kw)


def point_name(point: str, lang: str) -> str:
    return POINT_NAMES.get(point, {}).get(lang) or POINT_NAMES.get(point, {}).get("en") or point


# First thing to check for each sensor type (F1/B4), plus a safe general step.
FIRST_STEPS = {
    "do_mg_l": {"en": "Go now. Make sure the aerator is running and bubbling. Stop feeding.",
                "th": "ไปดูทันที ตรวจเครื่องเติมอากาศว่าทำงานและมีฟองขึ้น หยุดให้อาหาร"},  # TH-REVIEW
    "do_falling": {"en": "Go now. Turn on every aerator and stop feeding.",
                   "th": "ไปดูทันที เปิดเครื่องเติมอากาศทุกตัว หยุดให้อาหาร"},  # TH-REVIEW
    "do_lost": {"en": "Nobody is watching the oxygen now. Go and look at the fish and the aerator, then the sensor's cable.",
                "th": "ตอนนี้ไม่มีตัววัดเฝ้าออกซิเจน ไปดูปลาและเครื่องเติมอากาศก่อน แล้วตรวจสายของตัววัด"},  # TH-REVIEW
    "ph": {"en": "Check the water and test the pH again.", "th": "ตรวจน้ำและวัดค่า pH ซ้ำอีกครั้ง"},
    "temp1_c": {"en": "Check the pond water level and shade.", "th": "ตรวจระดับน้ำในบ่อและร่มเงา"},
    "temp2_c": {"en": "Check ventilation and shade in the greenhouse.", "th": "ตรวจการระบายอากาศและร่มเงาในโรงเรือน"},
    "soil_moisture": {"en": "Check the drip lines and water the soil.", "th": "ตรวจท่อน้ำหยดและรดน้ำดิน"},
    "tank_level_pct": {"en": "Check the pump and the water tank.", "th": "ตรวจปั๊มน้ำและแทงก์น้ำ"},
    "flow_lpm": {"en": "Check the pump and the pipes for a blockage.", "th": "ตรวจปั๊มและท่อว่ามีสิ่งอุดตันหรือไม่"},
    "pump_on": {"en": "Check the pump power and switch.", "th": "ตรวจไฟและสวิตช์ปั๊ม"},
    "solar_battery_pct": {"en": "Check the solar panel and battery connections.", "th": "ตรวจแผงโซลาร์และขั้วแบตเตอรี่"},
    "solar_watts": {"en": "Check the solar panel for shade or dirt.", "th": "ตรวจแผงโซลาร์ว่ามีเงาหรือฝุ่นหรือไม่"},
    "humidity_pct": {"en": "Check ventilation and misting in the greenhouse.", "th": "ตรวจการระบายอากาศและระบบพ่นหมอกในโรงเรือน"},
    "tds_ppm": {"en": "Check the water source and test again.", "th": "ตรวจแหล่งน้ำและวัดซ้ำอีกครั้ง"},
    "ec_us_cm": {"en": "Check the water source and test again.", "th": "ตรวจแหล่งน้ำและวัดซ้ำอีกครั้ง"},
    "offline": {"en": "Nobody is watching this place now. Go and look: animals and water first, then the sensor's power and signal.",
                "th": "ตอนนี้ไม่มีตัววัดเฝ้าที่นี่ ไปดูสัตว์และน้ำก่อน แล้วตรวจไฟและสัญญาณของตัววัด"},
    "low_stock": {"en": "Count the stock and refill it.", "th": "นับของคงเหลือและเติมให้พอ"},
    "stock_expiry": {"en": "Use it first, or take it out.", "th": "ใช้ก่อน หรือเอาออก"},
}
FIRST_STEP_GENERAL = {"en": "Go to the sensor and check it and its equipment.",
                      "th": "ไปที่ตัววัด ตรวจตัววัดและอุปกรณ์ของมัน"}


def first_step(point: str, lang: str) -> str:
    entry = FIRST_STEPS.get(point) or FIRST_STEP_GENERAL
    return entry.get(lang) or entry["en"]


def both(fn) -> dict[str, str]:
    """Build {'en': ..., 'th': ...} from a function of the language."""
    return {lang: fn(lang) for lang in LANGS}


def alert_message(point: str, value: float | None, min_value: float | None, max_value: float | None,
                  serial: str, lang: str) -> str:
    if point == "offline":
        return t("offline", lang, serial=serial)
    if point == "do_lost":
        return f"{point_name(point, lang)} ({serial})"
    low = min_value is not None and value is not None and value < min_value
    bound = f"{t('below', lang)} {min_value:g}" if low else f"{t('above', lang)} {max_value:g}"
    return f"{point_name(point, lang)} {value:g} {bound} ({serial})"


ACTION_WORDS = {
    "checked": {"en": "Checked", "th": "ตรวจแล้ว"},
    "fixed": {"en": "Fixed", "th": "แก้ไขแล้ว"},
    "changed_water": {"en": "Changed water", "th": "เปลี่ยนน้ำแล้ว"},
    "cleaned_sensor": {"en": "Cleaned sensor", "th": "ทำความสะอาดเซนเซอร์แล้ว"},
    "ordered": {"en": "Ordered more", "th": "สั่งเพิ่มแล้ว"},
    "not_in_use": {"en": "Sensor no longer in use", "th": "เลิกใช้ตัววัดนี้"},  # TH-REVIEW
    "false_alarm": {"en": "False alarm", "th": "แจ้งเตือนผิดพลาด"},
    "other": {"en": "Handled", "th": "จัดการแล้ว"},
}

POINT_UNITS = {"low_stock": "", "stock_expiry": "", "offline": ""}


def action_word(action: str, lang: str) -> str:
    return ACTION_WORDS.get(action, ACTION_WORDS["other"]).get(lang, ACTION_WORDS["other"]["en"])


def alert_title(action: str, *, what: str, value: float | None, unit: str, bound: str, lang: str) -> str:
    """One plain sentence for the work record: 'Checked: Pond temperature 35.1 °C, above 32'."""
    reading = ""
    if value is not None:
        reading = f" {value:g}" + (f" {unit}" if unit else "")
    tail = f", {bound}" if bound else ""
    return f"{action_word(action, lang)}: {what}{reading}{tail}"[:255]
