import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { cardsForCrop, inSeason, isKnownKind } from "../src/lib/pests.ts";

const readJson = (path) => JSON.parse(readFileSync(new URL(path, import.meta.url), "utf8"));
const cards = readJson("../src/data/pests.json");
// The Hub's own species list: a card may only name a crop that really exists.
const species = new Set(readJson("../../api/app/data/species_care.json").map((r) => r.key));

// ONE clearly fake card, kept only here: the screen and the rules are built, but no
// real card ships until a source from the allowed list has been opened for it.
const fake = {
  key: "fake-test-card",
  crops: ["tomato"],
  kind: "insect",
  name_en: "TEST ONLY - not a real pest",
  name_th: "ทดสอบเท่านั้น - ไม่ใช่ศัตรูพืชจริง",
  look_en: "Test text: what you would see.",
  look_th: "ข้อความทดสอบ: สิ่งที่จะเห็น",
  check_en: "Test text: where you would look.",
  check_th: "ข้อความทดสอบ: จุดที่ควรดู",
  first_steps_en: "Test text: what to do first. Follow the label.",
  first_steps_th: "ข้อความทดสอบ: สิ่งที่ทำก่อน ใช้ตามฉลาก",
  ask_help_en: "Test text: when to ask for help.",
  ask_help_th: "ข้อความทดสอบ: เมื่อใดควรขอความช่วยเหลือ",
  season: [1],
  sources: [{ title: "Test source", url: "https://example.test/source", read_on: "2026-12-22" }],
  review: "draft",
};

function problems(card) {
  const bad = [];
  for (const k of ["key", "name_en", "name_th", "look_en", "look_th", "check_en", "check_th",
    "first_steps_en", "first_steps_th", "ask_help_en", "ask_help_th"]) {
    if (typeof card[k] !== "string" || !card[k].trim()) bad.push(`${card.key}: ${k} is empty`);
  }
  if (!isKnownKind(card.kind)) bad.push(`${card.key}: kind ${card.kind}`);
  if (!card.crops.length || !card.crops.every((x) => species.has(x))) bad.push(`${card.key}: crop key`);
  if (card.review !== "draft") bad.push(`${card.key}: review`);
  if (!card.sources.length) bad.push(`${card.key}: no source, no card`);
  for (const src of card.sources) {
    if (!/^https:\/\//.test(src.url)) bad.push(`${card.key}: ${src.url}`);
    if (!/^\d{4}-\d{2}-\d{2}$/.test(src.read_on)) bad.push(`${card.key}: read_on`);
    if (!src.title.trim()) bad.push(`${card.key}: source title`);
  }
  if (card.season !== null && (!Array.isArray(card.season) || !card.season.every((m) => m >= 1 && m <= 12))) bad.push(`${card.key}: season`);
  // No dose, no waiting days in the first steps: they say "follow the label".
  if (/\d+\s*(ml|g|cc|kg|%|ซีซี)/i.test(`${card.first_steps_en} ${card.first_steps_th}`)) bad.push(`${card.key}: a dose leaked`);
  return bad;
}

test("the fake test card follows every rule (the checker itself works)", () => {
  assert.deepEqual(problems(fake), []);
  assert.deepEqual(problems({ ...fake, sources: [] }), ["fake-test-card: no source, no card"]);
  assert.deepEqual(problems({ ...fake, first_steps_en: "spray 20 ml" }), ["fake-test-card: a dose leaked"]);
});

test("every shipped pest card is complete, sourced and still a draft", () => {
  assert.ok(Array.isArray(cards));
  assert.equal(new Set(cards.map((c) => c.key)).size, cards.length, "keys are unique");
  for (const c of cards) assert.deepEqual(problems(c), [], c.key);
});

test("cards are picked by crop and the season-now ones come first", () => {
  const card = (key, crops, season) => ({ key, crops, season, name_en: key, kind: "insect" });
  const all = [card("b", ["rice"], null), card("a", ["rice"], [1]), card("c", ["mango"], [1])];
  assert.deepEqual(cardsForCrop(all, "rice", 1).map((c) => c.key), ["a", "b"]);
  assert.deepEqual(cardsForCrop(all, "rice", 2).map((c) => c.key), ["b", "a"]); // off-season still listed, after the in-season one
  assert.deepEqual(cardsForCrop(all, "mango", 1).map((c) => c.key), ["c"]);
  assert.deepEqual(cardsForCrop(all, "", 1), []);
  assert.equal(inSeason(all[0], 6), true);
  assert.equal(inSeason(all[1], 6), false);
});
