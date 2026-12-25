// Weighing samples UI (M4.3/I15): the item weighing section, its trend table
// and the manager-only add form. Static checks only: the strings and wiring
// that keep workers read-only and validate count and weight before saving.
import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { join } from "node:path";

const ROOT = join(process.cwd(), "src");
const weighFile = readFileSync(join(ROOT, "pages", "Weigh.tsx"), "utf8");
const index = readFileSync(join(ROOT, "pages", "Items.tsx"), "utf8") + readFileSync(join(ROOT, "pages", "ItemDetail.tsx"), "utf8");
const pkg = JSON.parse(readFileSync(join(process.cwd(), "package.json"), "utf8"));

function count(haystack, needle) {
  return haystack.split(needle).length - 1;
}

function sliceBetween(src, startMarker, endMarker) {
  const start = src.indexOf(startMarker);
  assert.ok(start >= 0, `start marker not found: ${startMarker}`);
  const end = src.indexOf(endMarker, start);
  assert.ok(end > start, `end marker not found after: ${startMarker}`);
  return src.slice(start, end);
}

test("ItemWeigh is exported and loads the weighing trend", () => {
  assert.ok(weighFile.includes("export function ItemWeigh("), "ItemWeigh is exported");
  assert.ok(weighFile.includes("/api/weigh-samples"), "weigh.tsx calls the weighing API");
  assert.match(
    weighFile,
    /useLoad\(\(\) => api<WeighSample\[\]>\(`\/api\/weigh-samples\?asset_id=\$\{assetId\}`\)/,
    "the trend query filters by asset id",
  );
});

test("a saved sample carries every contract field", () => {
  const save = sliceBetween(weighFile, "const save = async", "const rows");
  for (const needle of [
    "asset_id: assetId",
    "id: sampleId",
    "sample_count: Number(f.sample_count)",
    "total_weight: f.total_weight",
    "unit: f.unit.trim()",
    "note: f.note.trim() || null",
  ]) {
    assert.ok(save.includes(needle), `save sends ${needle}`);
  }
  assert.ok(save.includes('method: "POST"'), "save POSTs the sample");
  for (const field of ["avg_weight", "sample_count", "total_weight", "unit", "asset_id"]) {
    assert.ok(weighFile.includes(field), `weigh.tsx uses ${field}`);
  }
});

test("only managers get the add button and form; workers keep the read-only trend", () => {
  assert.ok(weighFile.includes("isManager("), "weigh.tsx gates on isManager");
  assert.ok(weighFile.includes("useUser()"), "weigh.tsx reads the signed-in user");
  const addButton = sliceBetween(weighFile, "{manager && (", "{manager && open && (");
  assert.ok(addButton.includes("t.addWeigh"), "the add button sits inside the manager condition");
  assert.ok(weighFile.includes("{manager && open && ("), "the add panel is manager-only");
});

test("form fields use the shared inputs and validate count and weight", () => {
  for (const needle of ["<DateField", "<NumberField", 'step="1"', 'step="0.001"', "min={1}", "min={0.001}"]) {
    assert.ok(weighFile.includes(needle), `weigh.tsx uses ${needle}`);
  }
  assert.ok(weighFile.includes("Number(f.sample_count) < 1"), "zero or empty samples are rejected");
  assert.ok(weighFile.includes("Number(f.total_weight) <= 0"), "zero or empty weight is rejected");
  assert.ok(weighFile.includes("setErr(t.invalid)"), "the validation error is shown");
  assert.match(weighFile, /catch \(x\) \{ setErr\(/, "API errors are shown too");
});

test("core registers the weighing item section", () => {
  assert.ok(index.includes("ItemWeigh"), "ItemWeigh is imported");
  const sections = sliceBetween(index, "const coreSections = [", "  ];");
  assert.ok(sections.includes('key: "weigh"'), "item section key is weigh");
  assert.ok(sections.includes("<ItemWeigh assetId={id} />"), "the section renders ItemWeigh with the asset id");
  assert.ok(weighFile.includes("export function ItemWeigh"), "ItemWeigh is a core section");
});

test("EN and TH dictionaries define every label and Thai drafts are marked", () => {
  assert.match(
    weighFile,
    /const W: Record<"en" \| "th", Record<string, string>> = \{/,
    "W is the local bilingual dictionary",
  );
  for (const key of ["weighTitle", "weighHint", "addWeigh", "samples", "totalWeight", "avgWeight", "unit", "noWeigh", "saved"]) {
    assert.ok(count(weighFile, `${key}:`) >= 2, `${key} appears in EN and TH`);
  }
  const th = sliceBetween(weighFile, "  th: {", "};");
  assert.ok(th.includes("// TH-REVIEW"), "Thai drafts are marked TH-REVIEW");
});

test("package.json test script runs this file", () => {
  assert.ok(pkg.scripts.test.includes("tests/weigh-ui.test.mjs"), "test script includes weigh-ui.test.mjs");
});
