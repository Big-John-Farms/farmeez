// C3: basic care card facts from the same read-only species list as care_templates.
// Lines are lifted from the care text; a line is left out when the text has no such fact.

export interface SpeciesCare {
  key: string;
  type: string; // "plant" | "animal"
  species_en: string;
  species_th: string;
  aliases: string[];
  growing_days: number;
  gestation_days: number;
  care_en: string;
  care_th: string;
}

export type CareLineKey = "feed" | "water" | "space" | "temp" | "warn" | "days_harvest" | "days_birth";
export interface CareLine {
  key: CareLineKey;
  text: string;
}

type Lang = "en" | "th";

function normText(s: string): string {
  return s.toLowerCase().replace(/\s+/g, " ").trim();
}

function detailSpeciesValues(details: unknown): string[] {
  const out: string[] = [];
  let depth = 0;
  const walk = (v: unknown) => {
    if (depth > 4 || v == null || typeof v !== "object") return;
    depth += 1;
    if (Array.isArray(v)) v.forEach(walk);
    else {
      for (const [k, x] of Object.entries(v as Record<string, unknown>)) {
        if (
          /^(species|species_en|speciesEn|equipment_type|equipmentType|category|kind|subtype|variety)$/i.test(k) &&
          typeof x === "string"
        ) {
          out.push(x);
        } else walk(x);
      }
    }
    depth -= 1;
  };
  walk(details);
  return out;
}

/** Pick the closest species row for an item by details.species, names and aliases. */
export function matchSpecies(
  item: { name: string; name_th?: string | null; details?: unknown },
  rows: SpeciesCare[],
): SpeciesCare | null {
  const nameText = normText(`${item.name} ${item.name_th ?? ""}`);
  const detailsVals = detailSpeciesValues(item.details).map(normText).filter(Boolean);
  let best: SpeciesCare | null = null;
  let bestScore = 0;
  for (const row of rows) {
    if (row.type !== "plant" && row.type !== "animal") continue;
    const aliases = [row.key, row.key.replace(/_/g, " "), row.species_en, row.species_th, ...(row.aliases ?? [])]
      .map(normText)
      .filter((a) => a.length > 0);
    let nameScore = 0;
    for (const a of aliases) if (nameText.includes(a)) nameScore = Math.max(nameScore, 500 + a.length);
    let detailScore = 0;
    for (const v of detailsVals) {
      for (const a of aliases) {
        if (v === a) detailScore = Math.max(detailScore, 2000 + a.length);
        else if (a.length >= 4 && v.includes(a)) detailScore = Math.max(detailScore, 1000 + a.length);
      }
    }
    const score = detailScore + nameScore;
    if (score > bestScore) {
      bestScore = score;
      best = row;
    }
  }
  return best;
}

function splitEnglish(text: string): string[] {
  const parts: string[] = [];
  let cur = "";
  let depth = 0;
  for (let i = 0; i < text.length; i += 1) {
    const ch = text[i];
    if (ch === "(") depth += 1;
    else if (ch === ")") depth = Math.max(0, depth - 1);
    let split = false;
    if (depth === 0) {
      if (",;—–".includes(ch)) split = true;
      else if (ch === "." && (i + 1 === text.length || [" ", "\t", ",", ";"].includes(text[i + 1]))) split = true;
      else if (ch === "+" && i > 0 && text[i - 1] === " " && text[i + 1] === " ") split = true;
    }
    if (split) {
      if (cur.trim()) parts.push(cur.trim());
      cur = "";
    } else cur += ch;
  }
  if (cur.trim()) parts.push(cur.trim());
  return parts
    .map((p) => p.replace(/\s+/g, " ").replace(/^[\s.;—–-]+|[\s.;—–-]+$/g, ""))
    .filter(Boolean);
}

const WARN_EN = /\b(watch|warn(?:ing)?|beware|avoid|don'?t|do not|risk|disease|mildew|borer|thrips|moth|fruit fly|pest|fung\w*|rot|scald|diarrh\w*|powdery|dry out)\b/i;
const WATER_EN = /\b(water|watering|waterer|irrigat\w*|drip|flooded|moist)\b/i;
const FEED_EN = /\b(feed(?:ing)?|starter|fertiliz\w*|manure|compost|pellet\w*|forage|graz\w*|grass|straw|mineral|supplement|oyster shell|food|insects?)\b/i;
const SPACE_EN = /(m²|m2|per (?:laying )?cage|per clump|stems per|birds per|fish\/m|stock \d|\d+\s*[-–]\s*\d+\s*(?:fish|birds|stems)|spacing|space)/i;
const TEMP_EN = /\b(temperature|hot|shade|shady|ventilat\w*|heat|warm|sunlight|cool[- ]?(?:season|months?|water|damp|nights?|weather))\b/i;

function classifyEn(clause: string): CareLineKey | null {
  if (WARN_EN.test(clause)) return "warn";
  if (WATER_EN.test(clause)) return "water";
  if (FEED_EN.test(clause)) return "feed";
  if (SPACE_EN.test(clause)) return "space";
  if (TEMP_EN.test(clause)) return "temp";
  return null;
}

const TH_WARN = ["ระวัง", "โรค", "หนอน", "เพลี้ย", "แมลง", "ศัตรู", "อย่าให้", "แฉะ", "ราแป้ง", "ราขาว", "ราดำ"];
const TH_WATER = ["รดน้ำ", "ให้น้ำ", "น้ำสะอาด", "น้ำเย็น", "งดน้ำ", "รักษาระดับน้ำ", "เปลี่ยนน้ำ", "ระดับน้ำ", "ปล่อยแห้ง", "น้ำท่วม", "น้ำ"];
const TH_FEED = ["อาหาร", "ปุ๋ย", "หญ้า", "ฟาง", "แร่ธาตุ", "เปลือกหอย", "เสริม", "ปล่อยแทะ", "แทะเล็ม"];
const TH_SPACE = ["ตัว/", "ตัว /", "ต่อกรง", "ต่อกอ", "หลุม", "ระยะ", "/กรง", "/กอ", "/ตร.ม", "ตร.ม.", "ลำ/กอ"];
const TH_TEMP = ["ร้อน", "หนาว", "เย็น", "ร่ม", "แสง", "อุณหภูมิ", "พรางแสง", "ระบายอากาศ", "อากาศ"];
const TH_KEEP = new Set([
  "ทุก", "สัปดาห์", "วัน", "เดือน", "ครั้ง", "มื้อ", "โมง", "ซม.", "ม.", "ตัว", "กก.", "กรัม", "%",
  "และ", "หรือ", "กับ", "ใน", "ต่อ", "ตอน", "ก่อน", "หลัง", "ตอนเช้า", "เช้า", "บ่าย", "เย็น", "คืน", "ๆ",
]);

function keepThai(tok: string): boolean {
  if (TH_KEEP.has(tok)) return true;
  if (/^[0-9xX×\-–—.,%/ๆ]+$/.test(tok)) return true;
  return /^(ทุก|วันละ|เดือนละ|สัปดาห์ละ|ปีละ|[0-9]|ตอน|ก่อน|หลัง|ครั้ง)/.test(tok);
}

function classifyTh(tok: string): CareLineKey | null {
  if (tok.includes("อาหาร")) return "feed";
  if (TH_WARN.some((w) => tok.includes(w))) return "warn";
  if (!tok.includes("น้ำหนัก") && TH_WATER.some((w) => tok.includes(w))) return "water";
  if (TH_FEED.some((w) => tok.includes(w))) return "feed";
  if (TH_SPACE.some((w) => tok.includes(w))) return "space";
  if (TH_TEMP.some((w) => tok.includes(w))) return "temp";
  return null;
}

function careText(row: SpeciesCare, lang: Lang): string {
  return (lang === "th" ? row.care_th : row.care_en) || "";
}

function linesFromText(text: string, lang: Lang): CareLine[] {
  const merged = new Map<CareLineKey, string[]>();
  const order: CareLineKey[] = [];
  const add = (key: CareLineKey, value: string) => {
    const v = value.trim();
    if (!v) return;
    let arr = merged.get(key);
    if (!arr) {
      arr = [];
      merged.set(key, arr);
      order.push(key);
    }
    if (!arr.includes(v)) arr.push(v);
  };
  if (lang === "en") {
    for (const clause of splitEnglish(text)) {
      const key = classifyEn(clause);
      if (key) add(key, clause);
    }
  } else {
    const toks = text.split(/\s+/).filter(Boolean);
    const labels = toks.map(classifyTh);
    const groups: { key: CareLineKey; parts: string[] }[] = [];
    let cur: { key: CareLineKey; parts: string[] } | null = null;
    let open = false;
    for (let i = 0; i < toks.length; i += 1) {
      const tok = toks[i];
      const lab = labels[i];
      if (lab) {
        if (cur && open && cur.key === lab) cur.parts.push(tok);
        else {
          cur = { key: lab, parts: [tok] };
          groups.push(cur);
          open = true;
        }
      } else if (keepThai(tok)) {
        if (cur && open) cur.parts.push(tok);
        else if (/^[0-9]/.test(tok) && i + 1 < toks.length && labels[i + 1]) {
          cur = { key: labels[i + 1]!, parts: [tok] };
          groups.push(cur);
          open = true;
        }
      } else {
        open = false;
        cur = null;
      }
    }
    for (const g of groups) add(g.key, g.parts.join(" "));
  }
  const out: CareLine[] = [];
  for (const key of order) {
    const arr = (merged.get(key) ?? []).filter(Boolean);
    if (arr.length) out.push({ key, text: arr.join(" · ") });
  }
  return out;
}

/** Short care lines for one species: feed, water, space, temperature, warning signs, days. */
export function careLines(row: SpeciesCare, lang: Lang): CareLine[] {
  const out: CareLine[] = [];
  const text = careText(row, lang);
  const unit = lang === "th" ? "วัน" : "days";
  const growing = Number(row.growing_days) || 0;
  const gestation = Number(row.gestation_days) || 0;
  const harvestMentioned = row.type === "plant" || /harvest|เก็บได้|เก็บเกี่ยว/i.test(text);
  if (growing > 0 && harvestMentioned) out.push({ key: "days_harvest", text: `${growing} ${unit}` });
  if (gestation > 0) out.push({ key: "days_birth", text: `${gestation} ${unit}` });
  const lines = linesFromText(text, lang);
  const order: CareLineKey[] = ["feed", "water", "space", "temp", "warn"];
  for (const key of order) {
    const hit = lines.find((l) => l.key === key);
    if (hit) {
      const textValue =
        lang === "en" && hit.text ? hit.text.charAt(0).toUpperCase() + hit.text.slice(1) : hit.text;
      out.push({ key, text: textValue });
    }
  }
  return out;
}
