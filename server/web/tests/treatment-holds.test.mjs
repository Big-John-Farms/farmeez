// Treatment holds UI (M4.1/B1): the item holds section, the /holds page and
// the safe-release flow. Static checks only: the strings and wiring that keep
// worker controls hidden and never invent a release date.
import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { join } from "node:path";

const ROOT = join(process.cwd(), "src");
const holds = readFileSync(join(ROOT, "pages", "Holds.tsx"), "utf8");
const index = readFileSync(join(ROOT, "pages", "Items.tsx"), "utf8") + readFileSync(join(ROOT, "pages", "ItemDetail.tsx"), "utf8");
const consoleShell = readFileSync(join(ROOT, "Console.tsx"), "utf8");
const nav = readFileSync(join(ROOT, "ui", "Shell.tsx"), "utf8");
const extensions = readFileSync(join(ROOT, "lib", "extensions.ts"), "utf8");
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

test("both holds UI components are exported", () => {
  assert.ok(holds.includes("export function ItemHolds("), "ItemHolds is exported");
  assert.ok(holds.includes("export function HoldsPage("), "HoldsPage is exported");
});

test("holds API endpoints, filters and payloads are used", () => {
  for (const needle of ["/api/treatment-holds", "active_only", "/release", "asset_id"]) {
    assert.ok(holds.includes(needle), `holds.tsx uses ${needle}`);
  }
  assert.match(holds, /\/api\/treatment-holds\?asset_id=\$\{assetId\}&active_only=/, "item holds query filters by asset");
  assert.match(holds, /`\/api\/treatment-holds\/\$\{holdId\}\/release`/, "release posts to the hold release endpoint");
});

test("workers get no create, edit or release controls", () => {
  assert.ok(holds.includes("isManager("), "holds.tsx gates on isManager");
  assert.ok(holds.includes("useUser()"), "holds.tsx reads the signed-in user");
  const item = sliceBetween(holds, "export function ItemHolds(", "export function HoldsPage(");
  assert.ok(item.includes("{manager &&"), "ItemHolds renders manager-only blocks");
  assert.ok(item.includes("manager && hold.blocking"), "release and edit need a manager and a blocking hold");
});

test("status logic covers every hold state and review flags", () => {
  for (const status of ["active", "unknown", "due_review", "released"]) {
    assert.ok(holds.includes(`case "${status}":`), `status ${status} is handled`);
  }
  for (const key of ["needs_review", "blocking"]) {
    assert.ok(holds.includes(key), `${key} from the API is used`);
  }
  assert.ok(holds.includes("statusLabel("), "statuses render a translated label");
  assert.ok(holds.includes("flagText("), "statuses render a translated flag");
  assert.ok(holds.includes("days_over"), "the overdue count from the API is used");
  assert.ok(holds.includes("daysPast.replace"), "an overdue hold says how many days past the date");
  assert.ok(holds.includes("itemText("), "a removed item is shown in plain words");
});

test("release payload carries review_note, override_early, reason and said_by", () => {
  const release = sliceBetween(holds, "const submitRelease", "const saveEdit");
  assert.ok(release.includes("review_note: release.review_note"), "release sends the review note");
  assert.ok(release.includes("override_early: release.override_early"), "release sends the early override flag");
  assert.ok(release.includes("reason: release.reason || null"), "release sends the chosen reason");
  assert.ok(release.includes("said_by: release.said_by.trim() || null"), "release sends who said so");
  assert.ok(release.includes('method: "POST"'), "release POSTs");
  assert.match(holds, /method: "PATCH"/, "edits PATCH the hold");
  assert.ok(holds.includes("releaseNeedsReason("), "early or undated releases are detected");
  assert.ok(holds.includes("needsReason && ("), "the reason fields show only when needed");
  assert.ok(holds.includes("early && ("), "the early override shows only for a future date");
});

test("core registers the holds page, nav item and item section", () => {
  assert.ok(consoleShell.includes('"/holds"'), "holds route path is registered");
  assert.ok(consoleShell.includes("LazyHolds"), "HoldsPage is lazy-loaded and routed");
  assert.ok(nav.includes('to: "/holds"'), "holds has a menu entry");
  assert.ok(index.includes('key: "holds"'), "item section key is holds");
  assert.ok(index.includes("<ItemHolds assetId={id} />"), "item section renders ItemHolds with the asset id");
  assert.ok(extensions.includes("itemSections"), "extensions expose item sections");
});

test("HoldsTile puts blocking holds on the Overview and links to the holds page", () => {
  const start = holds.indexOf("export function HoldsTile(");
  assert.ok(start >= 0, "HoldsTile is exported");
  const tile = holds.slice(start);
  assert.ok(tile.includes('api<TreatmentHold[]>("/api/treatment-holds?active_only=true")'), "the tile loads active holds");
  assert.ok(tile.includes("<KpiTile"), "the tile renders a KpiTile");
  assert.ok(tile.includes('to="/holds"'), "the tile opens the holds page");
  assert.ok(tile.includes("h.blocking"), "the tile counts only blocking holds");
  const overview = readFileSync(join(ROOT, "pages", "Overview.tsx"), "utf8");
  assert.ok(overview.includes("<HoldsTile />"), "Overview renders the holds tile");
});

test("EN and TH dictionaries define every new label and Thai drafts are marked", () => {
  assert.match(holds, /const H: Record<"en" \| "th", Record<string, string>> = \{/, "H is the local bilingual dictionary");
  for (const key of [
    "holdsTitle", "addHold", "release", "reviewNote", "overrideEarly", "blockedWarning", "unknownRelease",
    "overviewLabel", "overviewClear", "overviewBlocking", "overviewSomeBlocking",
    "daysPast", "itemRemoved", "releaseReason", "reasonVet", "saidBy",
  ]) {
    assert.ok(count(holds, `${key}:`) >= 2, `${key} appears in EN and TH`);
  }
  const th = sliceBetween(holds, "  th: {", "};");
  assert.ok(th.includes("// TH-REVIEW"), "Thai drafts are marked TH-REVIEW");
});

test("package.json test script runs this file", () => {
  assert.ok(pkg.scripts.test.includes("tests/treatment-holds.test.mjs"), "test script includes treatment-holds.test.mjs");
});
