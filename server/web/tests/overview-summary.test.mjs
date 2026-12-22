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
