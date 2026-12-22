// C3: basic care card lines and species matching (run with node --experimental-strip-types --test).
import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { careLines, matchSpecies } from "../src/lib/care.ts";

const raw = JSON.parse(readFileSync(new URL("../../api/app/data/species_care.json", import.meta.url), "utf8"));
const rows = raw.map((r) => ({
  key: r.key,
  type: r.type.toLowerCase(),
  species_en: r.speciesEn,
  species_th: r.speciesTh,
  aliases: r.aliases ?? [],
  growing_days: r.growingDays ?? 0,
  gestation_days: r.gestationDays ?? 0,
  care_en: r.careEn ?? "",
  care_th: r.careTh ?? "",
}));

test("care list has all 43 species and every species gives EN and TH lines", () => {
  assert.equal(rows.length, 43);
  const allowed = new Set(["feed", "water", "space", "temp", "warn", "days_harvest", "days_birth"]);
  for (const row of rows) {
    for (const lang of ["en", "th"]) {
      const lines = careLines(row, lang);
      assert.ok(lines.length >= 1, `${row.key} ${lang} has no lines`);
      for (const line of lines) {
        assert.ok(allowed.has(line.key), `${row.key} ${lang} bad key ${line.key}`);
        assert.ok(line.text.trim().length > 0, `${row.key} ${lang} empty ${line.key}`);
        assert.ok(!/undefined|NaN|null/.test(line.text), `${row.key} ${lang} bad text ${line.text}`);
      }
    }
  }
});

test("care lines keep days, warnings and only facts in the text", () => {
  const tomato = rows.find((r) => r.key === "tomato");
  const en = careLines(tomato, "en");
  assert.equal(en.find((l) => l.key === "days_harvest")?.text, "60 days");
  assert.match(en.find((l) => l.key === "warn")?.text ?? "", /fruit borer/i);
  assert.match(en.find((l) => l.key === "water")?.text ?? "", /water/i);
  const th = careLines(tomato, "th");
  assert.equal(th.find((l) => l.key === "days_harvest")?.text, "60 วัน");
  assert.match(th.find((l) => l.key === "warn")?.text ?? "", /ระวัง/);
  const goat = rows.find((r) => r.key === "goat");
  assert.equal(careLines(goat, "en").find((l) => l.key === "days_birth")?.text, "150 days");
  assert.equal(careLines(goat, "th").find((l) => l.key === "days_birth")?.text, "150 วัน");
  const tilapia = rows.find((r) => r.key === "tilapia");
  assert.match(careLines(tilapia, "en").find((l) => l.key === "space")?.text ?? "", /3-5/);
  const lemongrass = rows.find((r) => r.key === "lemongrass");
  assert.match(careLines(lemongrass, "en").find((l) => l.key === "feed")?.text ?? "", /No special feeding needed/);
});

test("matchSpecies picks the right template by name and details", () => {
  assert.equal(
    matchSpecies({ name: "Layer Hens (25 hens)", details: { animal: { species: "chicken" } } }, rows)?.key,
    "layer",
  );
  assert.equal(
    matchSpecies({ name: "Crop Bed 2 — Thai Basil & Herbs", details: { plant: { species: "Ocimum basilicum" } } }, rows)?.key,
    "thai_basil",
  );
  assert.equal(matchSpecies({ name: "Mali", details: { animal: { species: "goat" } } }, rows)?.key, "goat");
  assert.equal(
    matchSpecies({ name: "Fish Batch 1 — Nile Tilapia", details: { animal: { species: "tilapia" } } }, rows)?.key,
    "tilapia",
  );
  assert.equal(matchSpecies({ name: "Kubota Tractor", details: { equipment: { equipment_type: "tractor" } } }, rows), null);
});
