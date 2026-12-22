// Sender-made ids (B2.2/C2): each create form keeps one UUID per open form and
// sends it on every attempt, so a double tap or a retry after a timeout makes
// one record, not two. Static checks only: the wiring, not a browser.
import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { join } from "node:path";

const ROOT = join(process.cwd(), "src");
const app = readFileSync(join(ROOT, "lib", "app.tsx"), "utf8");
const PAGES = { "holds.tsx": "Holds.tsx", "weigh.tsx": "Weigh.tsx", "stock.tsx": "Stock.tsx", "sales.tsx": "Sales.tsx" };
const pageFile = (name) => {
  assert.ok(PAGES[name], `${name} is a core page`);
  return readFileSync(join(ROOT, "pages", PAGES[name]), "utf8");
};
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

function appImport(src) {
  return src.split("\n").find((line) => line.includes('/lib/app"')) ?? "";
}

// One id per open form: it is in the create body, renewed after the save
// succeeds, and kept unchanged in the error path so the retry reuses it.
function assertStableId(src, startMarker, endMarker, idVar) {
  const block = sliceBetween(src, startMarker, endMarker);
  const catchAt = block.indexOf("} catch");
  assert.ok(catchAt > 0, `${startMarker}: the save has an error path`);
  const success = block.slice(0, catchAt);
  const retry = block.slice(catchAt);
  const setter = `set${idVar[0].toUpperCase()}${idVar.slice(1)}`;
  assert.ok(success.includes(`id: ${idVar}`), `${startMarker}: the create body sends ${idVar}`);
  assert.ok(success.includes(`${setter}(newId())`), `${startMarker}: ${setter} renews the id after success`);
  assert.ok(!retry.includes("newId("), `${startMarker}: a failed save keeps the id for the retry`);
}

test("newId builds a UUID v4 and never a timestamp", () => {
  assert.match(app, /export function newId\(\): string \{/, "newId is exported with a string result");
  const fn = sliceBetween(app, "export function newId", "\n}");
  assert.ok(fn.includes("crypto.randomUUID"), "it uses crypto.randomUUID when available");
  assert.ok(fn.includes("crypto.getRandomValues"), "it falls back to crypto.getRandomValues");
  assert.ok(fn.includes("new Uint8Array(16)"), "the fallback reads 16 random bytes");
  assert.ok(fn.includes("0x40"), "the fallback sets the version 4 bits");
  assert.ok(fn.includes("0x80"), "the fallback sets the variant bits");
  assert.ok(!fn.includes("Date.now"), "a timestamp is never used as an id");
});

test("sales forms send one id per form and renew it only after success", () => {
  const sales = pageFile("sales.tsx");
  assert.ok(appImport(sales).includes("newId"), "sales.tsx imports newId from lib/app");
  assert.ok(count(sales, "useState(() => newId())") >= 2, "harvest and sale forms each keep an id");
  assertStableId(sales, "const saveHarvest = async", "const saveSale = async", "harvestId");
  assertStableId(sales, "const saveSale = async", "const [dispositionBusy", "saleId");
  assert.ok(!sales.includes("String(Date.now())"), "no id falls back to a timestamp");
});

test("stock move form sends one id per form and renews it only after success", () => {
  const stock = pageFile("stock.tsx");
  assert.ok(appImport(stock).includes("newId"), "stock.tsx imports newId from lib/app");
  assert.ok(stock.includes("const [moveId, setMoveId] = useState(() => newId())"), "the move form keeps an id");
  assertStableId(stock, 'await api("/api/stock/moves"', "}}>", "moveId");
});

test("treatment hold forms send one id per form and renew it only after success", () => {
  const holds = pageFile("holds.tsx");
  assert.ok(appImport(holds).includes("newId"), "holds.tsx imports newId from lib/app");
  assert.ok(count(holds, "useState(() => newId())") >= 2, "the item and page hold forms each keep an id");
  assertStableId(holds, "const saveHold = async", "const submitRelease", "holdId");
  const page = holds.slice(holds.indexOf("export function HoldsPage("));
  assertStableId(page, "const saveHold = async", "const submitRelease", "holdId");
});

test("weighing form sends one id per form and renews it only after success", () => {
  const weigh = pageFile("weigh.tsx");
  assert.ok(appImport(weigh).includes("newId"), "weigh.tsx imports newId from lib/app");
  assert.ok(weigh.includes("const [sampleId, setSampleId] = useState(() => newId())"), "the sample form keeps an id");
  assertStableId(weigh, "const save = async", "const rows", "sampleId");
});

test("package.json test script runs this file", () => {
  assert.ok(pkg.scripts.test.includes("tests/sender-ids.test.mjs"), "test script includes sender-ids.test.mjs");
});
