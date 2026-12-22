// HC7: pure calendar helpers (run with: node --experimental-strip-types --test tests/calendar.test.mjs)
import { test } from "node:test";
import assert from "node:assert/strict";
import { groupTasks, monthGrid, plannedDates } from "../src/lib/calendar.ts";

test("monthGrid starts on Monday and covers the month", () => {
  const grid = monthGrid(2026, 11); // December 2026
  assert.equal(grid.length, 42);
  assert.equal(grid[0], "2026-11-30"); // Monday before 1 Dec
  assert.ok(grid.includes("2026-12-18"));
  const jan = monthGrid(2027, 0); // January 2027 starts on a Friday
  assert.equal(jan[0], "2026-12-28");
});

test("groupTasks splits late, today, upcoming and done", () => {
  const g = groupTasks(
    [
      { due_date: "2026-12-17", status: "pending" },
      { due_date: "2026-12-18", status: "pending" },
      { due_date: "2026-12-25", status: "pending" },
      { due_date: null, status: "pending" },
      { due_date: "2026-12-18", status: "done" },
    ],
    "2026-12-18",
  );
  assert.equal(g.late.length, 1);
  assert.equal(g.today.length, 1);
  assert.equal(g.upcoming.length, 2);
  assert.equal(g.done.length, 1);
});

test("plannedDates reads nested details and ignores other keys", () => {
  const rows = plannedDates([
    { id: "a1", name: "Mango", name_th: "มะม่วง", details: { plant: { expected_harvest_date: "2027-01-10", variety: "x" } } },
    { id: "a2", name: "Cow", details: { expected_birth_date: "2026-12-20", next_service_date: "2026-12-22" } },
    { id: "a3", name: "Pump", details: { hours: "120" } },
    { id: "a4", name: "Bad", details: { next_service_date: "soon" } },
  ]);
  assert.deepEqual(rows.map((r) => r.day), ["2026-12-20", "2026-12-22", "2027-01-10"]);
  assert.equal(rows[2].assetName, "Mango");
  assert.equal(rows[2].assetNameTh, "มะม่วง");
  assert.equal(rows[0].assetNameTh, null);
});
