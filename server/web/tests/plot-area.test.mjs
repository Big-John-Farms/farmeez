// M2: plot area from a drawn outline (run with node --experimental-strip-types --test).
import { test } from "node:test";
import assert from "node:assert/strict";
import { ringAreaSquareMeters } from "../src/lib/plotArea.ts";
import { sqmToThaiLandText } from "../src/lib/thaiUnits.ts";

const square = [[100.5, 15.0], [100.501, 15.0], [100.501, 15.001], [100.5, 15.001]];
const triangle = [[100.5, 15.0], [100.502, 15.0], [100.5, 15.001]];

function close(actual, expected) {
  assert.ok(actual != null, "expected a number");
  assert.ok(Math.abs(actual - expected) <= expected * 0.001, `${actual} vs ${expected}`);
}

test("the given vectors give 11,943 m2 = 7.46 rai", () => {
  close(ringAreaSquareMeters(square), 11943.0);
  close(ringAreaSquareMeters(triangle), 11943.0);
  for (const ring of [square, triangle]) {
    const text = sqmToThaiLandText(ringAreaSquareMeters(ring), "en");
    assert.match(text, /^7 rai 1 ngan 85\.75/);
  }
});

test("an open ring is closed first, and the winding direction does not matter", () => {
  const open = square.slice(0, 3);
  assert.equal(ringAreaSquareMeters(open), ringAreaSquareMeters([...open, open[0]]));
  close(ringAreaSquareMeters([...square].reverse()), ringAreaSquareMeters(square));
});

test("no honest number for a bow-tie, a line or a repeated point", () => {
  assert.equal(ringAreaSquareMeters([[0, 0], [1, 1], [1, 0], [0, 1]]), null); // crossing
  assert.equal(ringAreaSquareMeters([[100.5, 15], [100.51, 15], [100.52, 15]]), null); // a line
  assert.equal(ringAreaSquareMeters([[100.5, 15], [100.5, 15], [100.5, 15]]), null); // one point
  assert.equal(ringAreaSquareMeters([]), null);
});
