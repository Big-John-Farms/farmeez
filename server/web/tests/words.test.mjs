// F6/B5-B11 checks in the web test suite: person names go through personName,
// the Thai word list is applied, and English text is American English.
import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync, readdirSync, statSync } from "node:fs";
import { join } from "node:path";
import { personName, personInitial } from "../src/lib/person.ts";

const ROOT = join(process.cwd(), "src");
const API = join(process.cwd(), "..", "api", "app");

function files(dir, exts) {
  const out = [];
  for (const name of readdirSync(dir)) {
    const path = join(dir, name);
    if (statSync(path).isDirectory()) out.push(...files(path, exts));
    else if (exts.some((e) => name.endsWith(e))) out.push(path);
  }
  return out;
}

test("personName adds the right title, never doubles it, and initials ignore titles", () => {
  assert.equal(personName("Somchai", "en"), "Khun Somchai");
  assert.equal(personName("สมชัย", "th"), "คุณสมชัย");
  assert.equal(personName("Somchai", "th"), "คุณSomchai");
  assert.equal(personName("Khun Malee", "en"), "Khun Malee");
  assert.equal(personName("คุณมาลี", "th"), "คุณมาลี");
  assert.equal(personName("Nai Somchai", "th"), "Nai Somchai");
  assert.equal(personName("", "en"), "");
  assert.equal(personInitial("Khun Somchai"), "S");
  assert.equal(personInitial("คุณมาลี"), "ม");
  assert.equal(personInitial("Nang Sao Malee"), "M");
});

test("no person name is drawn in a .tsx file without personName/personInitial", () => {
  const hits = [];
  for (const path of files(ROOT, [".tsx"])) {
    const lines = readFileSync(path, "utf8").split("\n");
    lines.forEach((line, i) => {
      if (!line.includes("display_name")) return;
      const t = line.trim();
      if (t.startsWith("//") || t.startsWith("*")) return;
      if (line.includes("personName(") || line.includes("personInitial(")) return;
      // plumbing: type/object keys, form input values, state setters and API bodies
      if (/display_name\s*:/.test(line)) return;
      if (/useState|setF\(|setAccount\(/.test(line)) return;
      if (/value=\{.*display_name|<input|<TextField|onChange=/.test(line)) return;
      hits.push(`${path}:${i + 1} ${t}`);
    });
  }
  assert.deepEqual(hits, []);
});

test("Thai word list is applied (no banned words in web source)", () => {
  const banned = ["สต็อก", "เซ็นเซอร์", "ฟิลด์", "ไอเทม", "อินเวนทอรี", "กิจกรรม",
    "การแจ้งเตือนที่ยังเปิดอยู่", "การแจ้งเตือนที่เปิดอยู่"];
  const hits = [];
  for (const path of files(ROOT, [".ts", ".tsx"])) {
    readFileSync(path, "utf8").split("\n").forEach((line, i) => {
      for (const word of banned) if (line.includes(word)) hits.push(`${path}:${i + 1} ${word}`);
    });
  }
  assert.deepEqual(hits, []);
  const i18n = readFileSync(join(ROOT, "lib", "i18n.tsx"), "utf8");
  assert.ok(i18n.includes('lowStock: "ใกล้หมด"'));
  assert.ok(i18n.includes('boardSensors: "เซนเซอร์"'));
  assert.ok(i18n.includes('boardAlerts: "แจ้งเตือน"'));
});

test("English text on screen and in exports is American English", () => {
  const british = /\b(catalogue|catalogues|fertiliser|fertilisers|colours?|coloured|labours?|laboured|litres?|greys?|centres?|behaviours?|organis(?:e|ed|es|ation)|recognis(?:e|ed|es)|favours?|honours?|defences?|licences?|metres?|travell(?:ed|ing|er)|modell(?:ed|ing)|labell(?:ed|ing)|cancell(?:ed|ing)|signall(?:ed|ing)|enrolment|analys(?:e|ed|ing)|judgements?|acknowledgements?)\b/i;
  const hits = [];
  const scan = (path, label) => {
    readFileSync(path, "utf8").split("\n").forEach((line, i) => {
      if (british.test(line)) hits.push(`${label}:${i + 1} ${line.trim().slice(0, 100)}`);
    });
  };
  for (const path of files(ROOT, [".ts", ".tsx", ".css"])) {
    if (path.endsWith(join("lib", "values.ts"))) continue; // unit input aliases (litre), not shown on screen
    scan(path, path);
  }
  const logs = readFileSync(join(API, "routers", "logs.py"), "utf8");
  assert.ok(logs.includes('"Fertilizer / input"'), "work-sheet CSV label should be American English");
  assert.deepEqual(hits, []);
});
