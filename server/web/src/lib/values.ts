// F6/B6: Thai words for structured detail values and units. Free text the farmer
// typed (names, notes, supplier names, variety names) is left exactly as entered.

const SPECIES_TH: Record<string, string> = {
  "tomato": "มะเขือเทศ",
  "bird's eye chili": "พริกขี้หนู",
  "eggplant": "มะเขือยาว",
  "cucumber": "แตงกวา",
  "holy basil": "กะเพรา",
  "thai basil": "โหระพา",
  "okra": "กระเจี๊ยบเขียว",
  "water spinach": "ผักบุ้งจีน",
  "lettuce": "ผักกาดหอม",
  "cabbage": "กะหล่ำปลี",
  "pumpkin": "ฟักทอง",
  "lemongrass": "ตะไคร้",
  "pineapple": "สับปะรด",
  "watermelon": "แตงโม",
  "long bean": "ถั่วฝักยาว",
  "taro": "เผือก",
  "ginger": "ขิง",
  "garlic": "กระเทียม",
  "shallot": "หอมแดง",
  "dragon fruit": "แก้วมังกร",
  "jackfruit": "ขนุน",
  "rice (wet)": "ข้าวนา",
  "corn": "ข้าวโพด",
  "mango": "มะม่วง",
  "banana": "กล้วย",
  "papaya": "มะละกอ",
  "guava": "ฝรั่ง",
  "longan": "ลำไย",
  "cassava": "มันสำปะหลัง",
  "sugarcane": "อ้อย",
  "pig (fattening)": "หมูขุน",
  "chicken (broiler)": "ไก่เนื้อ",
  "chicken (layer)": "ไก่ไข่",
  "duck (meat)": "เป็ดเนื้อ",
  "muscovy duck": "เป็ดเทศ",
  "goat": "แพะ",
  "beef cattle": "วัวเนื้อ",
  "water buffalo": "ควาย",
  "tilapia": "ปลานิล",
  "catfish": "ปลาดุก",
  "frog (meat)": "กบ",
  "rabbit": "กระต่าย",
  "quail": "นกกระทา",
  "cattle": "วัว",
  "cow": "วัว",
  "pig": "หมู",
  "chicken": "ไก่",
  "fish": "ปลา",
  "rice": "ข้าว",
  "jasmine": "มะลิ",
  "basil": "โหระพา",
  "duck": "เป็ด",
  "buffalo": "ควาย",
  "oryza sativa": "ข้าว",
  "mangifera indica": "มะม่วง",
  "jasminum sambac": "มะลิ",
  "ocimum basilicum": "โหระพา",
  "musa paradisiaca": "กล้วย"
};

const HEALTH_TH: Record<string, string> = {
  "healthy": "ปกติ",
  "good": "ปกติ",
  "normal": "ปกติ",
  "sick": "ป่วย",
  "ill": "ป่วย",
  "injured": "บาดเจ็บ",
  "wounded": "บาดเจ็บ",
  "pregnant": "ท้อง",
  "lactating": "ให้นม",
  "breeding": "ผสมพันธุ์",
  "in_heat": "เป็นสัด",
  "treatment": "กำลังรักษา",
  "under_treatment": "กำลังรักษา",
  "sick_under_treatment": "กำลังรักษา",
  "dead": "ตาย",
  "deceased": "ตาย",
  "sold": "ขายแล้ว",
  "culled": "คัดออก",
  "quarantined": "กักตัว",
  "attention": "ต้องดูแล",
  "maintenance_due": "ถึงกำหนดซ่อม",
  "maintenance": "ต้องซ่อม",
  "unknown": "ไม่ทราบ",
  "suspected_pregnant": "สงสัยท้อง",
  "recovered": "หายแล้ว"
};

const SEX_TH: Record<string, string> = {
  "male": "ตัวผู้",
  "female": "ตัวเมีย",
  "mixed": "หลายเพศ",
  "unknown": "ไม่ทราบ",
  "castrated": "ตอนแล้ว",
  "neutered": "ตอนแล้ว"
};

const CATEGORY_TH: Record<string, string> = {
  "feed": "อาหารสัตว์",
  "fertilizer": "ปุ๋ย",
  "fuel": "น้ำมันเชื้อเพลิง",
  "seed": "เมล็ดพันธุ์",
  "medicine": "ยา",
  "chemical": "สารเคมี",
  "material": "วัสดุ",
  "other": "อื่น ๆ"
};

const SOIL_TH: Record<string, string> = {
  "loam": "ดินร่วน",
  "clay": "ดินเหนียว",
  "sandy": "ดินทราย",
  "silt": "ดินตะกอน"
};

const WATER_SOURCE_TH: Record<string, string> = {
  "well": "บ่อบาดาล",
  "canal": "คลอง",
  "pond": "บ่อ",
  "rain": "น้ำฝน",
  "river": "แม่น้ำ"
};

const FUEL_TYPE_TH: Record<string, string> = {
  "diesel": "ดีเซล",
  "petrol": "เบนซิน",
  "gasoline": "เบนซิน",
  "electric": "ไฟฟ้า",
  "lpg": "แอลพีจี"
};

const EQUIPMENT_TYPE_TH: Record<string, string> = {
  "tractor": "รถแทรกเตอร์",
  "water pump": "ปั๊มน้ำ",
  "pump": "ปั๊มน้ำ",
  "truck": "รถกระบะ",
  "car": "รถยนต์",
  "motorcycle": "รถจักรยานยนต์"
};

const BREED_TH: Record<string, string> = {
  "thai native": "ไทยพื้นเมือง",
  "large white": "ลาร์จไวต์",
  "layer hen": "ไก่ไข่",
  "nam dok mai": "น้ำดอกไม้",
  "mali": "มะลิ",
  "horapha": "โหระพา",
  "nam wa": "กล้วยน้ำว้า",
  "jasmine 105": "หอมมะลิ 105"
};

const UNIT_TH: Record<string, string> = {
  "kg": "กก.",
  "kgs": "กก.",
  "g": "ก.",
  "gram": "ก.",
  "grams": "ก.",
  "mg": "มก.",
  "l": "ล.",
  "liter": "ล.",
  "liters": "ล.",
  "litre": "ล.",
  "litres": "ล.",
  "ml": "มล.",
  "cm": "ซม.",
  "mm": "มม.",
  "m": "ม.",
  "km": "กม.",
  "hour": "ชม.",
  "hours": "ชม.",
  "hr": "ชม.",
  "h": "ชม.",
  "day": "วัน",
  "days": "วัน",
  "week": "สัปดาห์",
  "weeks": "สัปดาห์",
  "month": "เดือน",
  "months": "เดือน",
  "year": "ปี",
  "years": "ปี",
  "bag": "กระสอบ",
  "bags": "กระสอบ",
  "sack": "กระสอบ",
  "sacks": "กระสอบ",
  "bottle": "ขวด",
  "bottles": "ขวด",
  "tray": "ถาด",
  "trays": "ถาด",
  "pcs": "ชิ้น",
  "pc": "ชิ้น",
  "piece": "ชิ้น",
  "pieces": "ชิ้น",
  "box": "กล่อง",
  "boxes": "กล่อง",
  "pack": "แพ็ก",
  "packs": "แพ็ก",
  "rai": "ไร่",
  "ngan": "งาน",
  "sqwa": "ตารางวา",
  "sqm": "ตร.ม.",
  "job": "งาน",
  "jobs": "งาน",
  "bed": "แปลง",
  "beds": "แปลง",
  "wheelbarrow": "รถเข็น",
  "wheelbarrows": "รถเข็น",
  "trap": "กับดัก",
  "traps": "กับดัก",
  "bunch": "กำ",
  "bunches": "กำ",
  "load": "เที่ยว",
  "loads": "เที่ยว",
  "ton": "ตัน",
  "tons": "ตัน",
  "tonne": "ตัน",
  "tonnes": "ตัน",
  "kw": "kW",
  "kwh": "kWh",
  "mg/l": "มก./ล.",
  "µs/cm": "µS/ซม.",
  "us/cm": "µS/ซม.",
  "l/min": "ล./นาที",
  "ph": "pH",
  "ppm": "ppm",
  "°c": "°C",
  "baht": "บาท",
  "thb": "บาท",
  "unit": "หน่วย",
  "units": "หน่วย"
};

const GROUP_TH: Record<string, string> = {
  "livestock": "ปศุสัตว์",
  "mango orchard": "สวนมะม่วง",
  "vegetable plot": "แปลงผัก",
  "jasmine": "มะลิ",
  "poultry": "สัตว์ปีก",
  "other": "อื่น ๆ",
  "rice field": "นาข้าว",
  "field crops": "พืชไร่",
  "team": "ทีมงาน",
  "fish pond": "บ่อปลา",
  "unassigned": "ยังไม่จัดกลุ่ม",
  "farm": "ฟาร์ม",
  "orchard": "สวนผลไม้",
  "garden": "สวนผัก",
  "pond": "บ่อปลา",
  "rice": "ข้าว",
  "mango": "มะม่วง",
  "vegetables": "ผัก"
};

const CARE_TYPE_TH: Record<string, string> = {
  "plant": "พืช",
  "animal": "สัตว์"
};
const CARE_TYPE_EN: Record<string, string> = { plant: "Plant", animal: "Animal" };


function lookup(map: Record<string, string>, value: unknown): string | null {
  const raw = String(value ?? "").trim();
  if (!raw) return null;
  const hit = map[raw.toLowerCase()];
  if (hit) return hit;
  // Handle "Label (detail)" forms if the base name is known.
  const base = raw.replace(/\s*\([^)]*\)\s*$/, "").toLowerCase();
  return map[base] ?? null;
}

/** Translate a structured value (health, sex, species, unit-like enums) on Thai pages. */
export function valueLabel(key: string, value: unknown, lang: string): string {
  const raw = String(value ?? "");
  if (lang !== "th" || !raw) return raw;
  const k = key.toLowerCase();
  let hit: string | null = null;
  if (k === "health" || k === "status" || k === "condition") hit = lookup(HEALTH_TH, raw);
  else if (k === "sex" || k === "gender") hit = lookup(SEX_TH, raw);
  else if (k === "species" || k === "fish_species" || k === "species_en") hit = lookup(SPECIES_TH, raw);
  else if (k === "category" || k === "category_en" || k === "inventory_category") hit = lookup(CATEGORY_TH, raw);
  else if (k === "soil") hit = lookup(SOIL_TH, raw);
  else if (k === "water_source") hit = lookup(WATER_SOURCE_TH, raw);
  else if (k === "fuel_type") hit = lookup(FUEL_TYPE_TH, raw);
  else if (k === "equipment_type" || k === "equipmentType") hit = lookup(EQUIPMENT_TYPE_TH, raw);
  else if (k === "breed" || k === "variety") hit = lookup(BREED_TH, raw);
  else if (k === "type" || k === "template_type") hit = lookup(CARE_TYPE_TH, raw);
  else if (k === "unit" || k === "yield_unit") hit = lookup(UNIT_TH, raw);
  return hit ?? raw;
}

export function unitLabel(unit: string | null | undefined, lang: string): string {
  const raw = String(unit ?? "").trim();
  if (lang !== "th" || !raw) return raw;
  return lookup(UNIT_TH, raw) ?? raw;
}

export function groupLabel(value: string | null | undefined, lang: string): string {
  const raw = String(value ?? "").trim();
  if (lang !== "th" || !raw) return raw;
  return lookup(GROUP_TH, raw) ?? raw;
}

export function careTypeLabel(value: string | null | undefined, lang: string): string {
  const raw = String(value ?? "");
  if (lang !== "th") return lookup(CARE_TYPE_EN, raw) ?? raw;
  return lookup(CARE_TYPE_TH, raw) ?? raw;
}

export function healthBad(raw: string | null | undefined): boolean {
  return /sick|bad|poor|injured|ป่วย|บาดเจ็บ/i.test(String(raw ?? ""));
}

/** Quantities: trim trailing zeros (3 decimals max), keep small numbers readable. */
export function fmtQty(value: unknown, lang = "en"): string {
  const n = Number(value);
  if (!Number.isFinite(n)) return String(value ?? "");
  return n.toLocaleString(lang === "th" ? "th-TH" : "en-US", { maximumFractionDigits: 3 });
}
