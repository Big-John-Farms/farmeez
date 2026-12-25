// A8/A9: Overview totals come from the database summary endpoint, not the
// capped task and asset lists. Static checks on the page source and the test
// script wiring.
import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { join } from "node:path";

const overview = readFileSync(join(process.cwd(), "src", "pages", "Overview.tsx"), "utf8");
const pkg = JSON.parse(readFileSync(join(process.cwd(), "package.json"), "utf8"));

function sliceBetween(src, startMarker, endMarker) {
  const start = src.indexOf(startMarker);
  assert.ok(start >= 0, `start marker not found: ${startMarker}`);
  const end = src.indexOf(endMarker, start);
  assert.ok(end > start, `end marker not found after: ${startMarker}`);
  return src.slice(start, end);
}

test("Overview loads the database summary and types every count", () => {
  assert.ok(
    overview.includes('api<OverviewSummary>("/api/overview/summary")'),
    "Overview calls /api/overview/summary with the OverviewSummary type",
  );
  const type = sliceBetween(overview, "type OverviewSummary = {", "\n};");
  for (const field of ["late", "due_today", "done_today", "total_today", "low_stock", "alive"]) {
    assert.ok(type.includes(field), `OverviewSummary declares ${field}`);
  }
});

test("summary is a critical check and workUnknown waits for it", () => {
  const critical = sliceBetween(overview, "const critical = [", "];");
  assert.ok(/\bsummary\b/.test(critical), "summary is in the critical check list");
  assert.ok(
    overview.includes("const workUnknown = !summary.data || !!summary.error || !tasks.data || !!tasks.error || !done.data || !!done.error;"),
    "workUnknown requires summary data and no summary error",
  );
});

test("counts prefer summary values and fall back to the loaded arrays", () => {
  for (const line of [
    "const doneCount = summary.data?.tasks.done_today ?? (done.data?.length ?? 0);",
    "const dueCount = summary.data?.tasks.due_today ?? due.length;",
    "const total = summary.data?.tasks.total_today ?? (doneCount + due.length);",
    "const lateCount = summary.data?.tasks.late ?? late.length;",
    "const lowCount = summary.data?.assets.low_stock ?? low.length;",
    "const aliveCount = summary.data?.assets.alive ?? alive.length;",
  ]) {
    assert.ok(overview.includes(line), `Overview has: ${line}`);
  }
});

test("needs-you count swaps the capped list contributions for database counts", () => {
  const needsCount = sliceBetween(overview, "const needsCount =", ";");
  assert.ok(needsCount.includes("Math.max(0,"), "needsCount is clamped at zero");
  assert.ok(needsCount.includes("summary.data.tasks.late"), "needsCount uses the database late count");
  assert.ok(needsCount.includes("summary.data.assets.low_stock"), "needsCount uses the database low-stock count");
});

test("package.json test script runs this file", () => {
  assert.ok(pkg.scripts.test.includes("tests/overview-summary.test.mjs"), "test script includes overview-summary.test.mjs");
});

// W22: the needs order and the honest-number rules, tested on the pure helper.
import {
  NEED_ORDER, daysBetween, nextHarvest, overdueHolds, sortNeeds, stalePhones,
} from "../src/lib/overviewNeeds.ts";

test("needs are ranked in the owner's order", () => {
  assert.deepEqual(NEED_ORDER, ["alarm", "hold", "expiry", "lowStock", "lateJob", "phone", "backup"]);
  const rows = [
    { kind: "backup", id: 1 }, { kind: "lateJob", id: 2 }, { kind: "alarm", id: 3 },
    { kind: "lowStock", id: 4 }, { kind: "hold", id: 5 }, { kind: "expiry", id: 6 },
    { kind: "phone", id: 7 }, { kind: "alarm", id: 8 },
  ];
  assert.deepEqual(sortNeeds(rows).map((r) => r.id), [3, 8, 5, 6, 4, 2, 7, 1]);
});

test("days are counted between calendar days, not by the clock", () => {
  assert.equal(daysBetween("2026-12-30", "2027-01-02"), 3);
  assert.equal(daysBetween("2026-12-23", "2026-12-23"), 0);
  assert.equal(daysBetween("2026-12-24", "2026-12-23"), -1);
});

test("every blocking hold at or past its date, or with no date, needs a person", () => {
  const holds = [
    { id: "past", asset_name: "Cow", product_name: "A", release_date: "2026-12-20", status: "due_review", blocking: true, days_left: 0 },
    { id: "today", asset_name: "Goat", product_name: "B", release_date: "2026-12-23", status: "due_review", blocking: true, days_left: 0 },
    { id: "future", asset_name: "Pig", product_name: "C", release_date: "2026-12-30", status: "active", blocking: true, days_left: 7 },
    { id: "nodate", asset_name: "Duck", product_name: "D", release_date: null, status: "unknown", blocking: true, days_left: null },
    { id: "released", asset_name: "Hen", product_name: "E", release_date: "2026-12-01", status: "released", blocking: false, days_left: null },
  ];
  const out = overdueHolds(holds, "2026-12-23");
  assert.deepEqual(out.map((h) => h.id), ["nodate", "past", "today"]); // no end date blocks forever: first
  assert.equal(out[1].days_over, 3);
  assert.equal(out[0].days_over, null);
  assert.equal(out[2].days_over, 0);
});

test("a phone nobody heard from is named; TVs, revoked and fresh phones are not", () => {
  const now = new Date("2026-12-23T00:00:00Z");
  const phones = [
    { name: "old", platform: "android", last_seen_at: "2026-12-18T10:00:00Z", revoked_at: null },
    { name: "fresh", platform: "android", last_seen_at: "2026-12-22T10:00:00Z", revoked_at: null },
    { name: "tv", platform: "tv", last_seen_at: "2026-11-01T10:00:00Z", revoked_at: null },
    { name: "revoked", platform: "android", last_seen_at: "2026-11-01T10:00:00Z", revoked_at: "2026-12-01T00:00:00Z" },
    { name: "no-seen", platform: "android", last_seen_at: null, paired_at: "2026-12-01T10:00:00Z", revoked_at: null },
    { name: "no-dates", platform: "android", last_seen_at: null, revoked_at: null },
  ];
  assert.deepEqual(stalePhones(phones, now).map((p) => p.name), ["no-seen", "old"]);
});

test("next harvest is the earliest expected date that is not past", () => {
  const today = "2026-12-23";
  const items = [
    { id: "a", name: "Mango", type: "plant", status: "active", details: { plant: { expected_harvest_date: "2026-12-30" } } },
    { id: "b", name: "Rice", type: "plant", status: "active", details: { expected_harvest_date: "2026-12-26" } },
    { id: "c", name: "Old", type: "plant", status: "active", details: { expected_harvest_date: "2026-12-01" } },
    { id: "d", name: "Sold", type: "plant", status: "sold", details: { expected_harvest_date: "2026-12-25" } },
    { id: "e", name: "Gone", type: "plant", status: "active", deleted_at: "2026-12-20T00:00:00Z", details: { expected_harvest_date: "2026-12-24" } },
    { id: "f", name: "No date", type: "plant", status: "active", details: {} },
  ];
  const next = nextHarvest(items, today);
  assert.equal(next.item.id, "b");
  assert.equal(next.date, "2026-12-26");
  assert.equal(next.days, 3);
  assert.equal(nextHarvest([], today), null);
  assert.equal(nextHarvest(items.filter((x) => x.id === "c"), today), null);
});

test("Overview asks the helper for the order and shows every need it counts", () => {
  assert.ok(overview.includes("sortNeeds(needs)"), "Overview sorts the needs with the helper");
  assert.ok(overview.includes("{ordered.map((n) => {"), "every need is rendered, not a fixed first six");
  assert.ok(!overview.includes("needs.slice(0, 6)"), "no silent six-row cap");
});

// W22: holds and phones are critical checks; a failed holds request must not
// show "All good" or zero needs.
test("holds and phones are in the critical check list", () => {
  const critical = sliceBetween(overview, "const critical = [", "];");
  assert.ok(/\bholds\b/.test(critical), "holds is in the critical check list");
  assert.ok(/\bphones\b/.test(critical), "phones is in the critical check list (manager branch)");
});

test("needs-you KPI shows unknown when holds check fails", () => {
  // The needs-you KPI note uses `unknown` which is derived from `critical`.
  // Since `holds` is now in `critical`, a failed holds request makes `checkFailed` true,
  // which makes `unknown` true, so the KPI shows "?" not "0" or "All good".
  assert.ok(
    overview.includes('value={unknown ? "?" : needsCount}'),
    "needs-you value shows ? when unknown",
  );
  assert.ok(
    overview.includes("note={checkFailed ? s.checkFailedShort : checking ? s.checking : needsCount ? (ordered[0]?.title ?? s.allGood) : s.allGood}"),
    "needs-you note shows checkFailedShort when checkFailed",
  );
  assert.ok(
    overview.includes("tone={checkFailed ? \"bad\" : checking ? \"warn\" : urgent ? \"bad\" : needsCount ? \"warn\" : \"ok\"}"),
    "needs-you tone is bad when checkFailed",
  );
});
