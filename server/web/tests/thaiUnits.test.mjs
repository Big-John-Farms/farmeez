import { test } from "node:test";
import assert from "node:assert/strict";
import { areaToSqm, formatNumber, sqmToThaiLand, sqmToThaiLandText } from "../src/lib/thaiUnits.ts";

test("areaToSqm converts each field unit", () => {
  assert.equal(areaToSqm(1, "rai"), 1600);
  assert.equal(areaToSqm(2, "ngan"), 800);
  assert.equal(areaToSqm(50, "sqwa"), 200);
  assert.equal(areaToSqm(12, "sqm"), 12);
  assert.equal(areaToSqm(12, "unknown"), 12);
});

test("sqmToThaiLand splits rai, ngan and wah", () => {
  assert.deepEqual(sqmToThaiLand(1600 + 400 + 20), { rai: 1, ngan: 1, wah: 5 });
});

test("sqmToThaiLandText is Thai or English", () => {
  assert.equal(sqmToThaiLandText(1600 + 400 + 80), "1 ไร่ 1 งาน 20 ตร.ว.");
  assert.equal(sqmToThaiLandText(1600 + 400 + 80, "en"), "1 rai 1 ngan 20 sq wah");
});

test("formatNumber drops whole decimals and keeps two places", () => {
  assert.equal(formatNumber(50), "50");
  assert.equal(formatNumber(2.5), "2.5");
  assert.equal(formatNumber(1600), "1,600");
});
