import { test } from "node:test";
import assert from "node:assert/strict";
import { latePlans, nextUp, sectionOf, span } from "../src/lib/itemFacts.ts";

const item = (over) => ({ id: "x", type: "plant", name: "Plot 1", details: {}, ...over });

test("animals go by kind and crops by the way they are grown", () => {
  assert.equal(sectionOf(item({ type: "animal" }), "buffalo"), "cattle");
  assert.equal(sectionOf(item({ type: "group" }), "layer"), "poultry");
  assert.equal(sectionOf(item({ type: "animal" }), "animal"), "otherAnimals");
  assert.equal(sectionOf(item({}), "rice"), "rice");
  assert.equal(sectionOf(item({}), "sweet_basil"), "vegetable");
  assert.equal(sectionOf(item({ details: { plant: { species: "Jasminum sambac" } } }), "plant"), "flower");
  assert.equal(sectionOf(item({}), "plant"), "otherCrops");
});

test("what comes next: late jobs first, planned dates mixed in, old planned dates left out but listed as late", () => {
  const it = item({ details: { plant: { expected_harvest_date: "2026-12-26" }, next_service_date: "2026-01-01" } });
  const job = (id, due_date, asset = "x") => ({ id, due_date, assets: [{ id: asset }] });
  const next = nextUp(it, [job("b", "2026-12-30"), job("a", "2026-12-19"), job("other", "2026-12-20", "y")], "2026-12-21");
  assert.deepEqual(next.map((n) => n.task?.id ?? n.plan.key), ["a", "expected_harvest_date", "b"]);
  // The service date is more than 14 days late: not a next step, but the card says it quietly.
  assert.deepEqual(latePlans(it, [], "2026-12-21").map((p) => p.key), ["next_service_date"]);
  // A job that covers the plan hides the quiet line too.
  assert.deepEqual(latePlans(it, [job("svc", "2026-01-01")], "2026-12-21", (_t, p) => p.key === "next_service_date"), []);
});

test("ages use the unit that reads best", () => {
  assert.deepEqual(span(12), { n: 12, unit: "days" });
  assert.deepEqual(span(100), { n: 3, unit: "months" });
  assert.deepEqual(span(365 * 5 + 2), { n: 5, unit: "years" });
});
