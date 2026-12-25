// W26 TV and tablet: screen order from Settings, crops rows and paging, and the
// smallest board text at TV and tablet widths.
import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { join } from "node:path";
import { cropRows, orderedBoardScreens, pageCount, pageSlice } from "../src/lib/board.ts";

test("board follows the order chosen in Settings", () => {
  assert.deepEqual(orderedBoardScreens(["crops", "work", "farm"]), ["crops", "work", "farm"]);
  assert.deepEqual(orderedBoardScreens(["farm", "nope", "power"]), ["farm", "power"]);
  // A screen with no data is skipped but the rest keep their order.
  assert.deepEqual(
    orderedBoardScreens(["farm", "cameras", "power"], (id) => id !== "cameras"),
    ["farm", "power"],
  );
});

test("crops rows are plants only, each plant once", () => {
  const harvest = [{ id: "p1", type: "plant" }, { id: "a1", type: "animal" }, { id: "p2", type: "plant" }];
  const cards = [{ id: "p1", type: "plant" }, { id: "p3", type: "plant" }, { id: "a2", type: "animal" }];
  assert.deepEqual(cropRows(harvest, cards).map((r) => r.id), ["p1", "p2", "p3"]);
});

test("crops paging never returns an invalid page", () => {
  assert.equal(pageCount(0, 6), 1);
  assert.equal(pageCount(7, 6), 2);
  assert.deepEqual(pageSlice([1, 2, 3, 4, 5, 6, 7], 1, 6), [7]);
  assert.deepEqual(pageSlice([1, 2], 5, 6), []);
});

test("board text is at least 26 px at TV and tablet widths", () => {
  const css = readFileSync(join(process.cwd(), "src", "style.css"), "utf8");
  const block = css.slice(css.indexOf(".board-tv {"), css.indexOf("/* Weather on TV board */"));
  const floor = Number(block.match(/font-size: clamp\((\d+)px/)[1]);
  assert.ok(floor >= 28, `base floor is ${floor}px`);
  const sizes = [...block.matchAll(/font-size: ([\d.]+)em/g)].map((m) => Number(m[1]));
  assert.ok(sizes.length > 0);
  const smallest = Math.min(...sizes);
  assert.ok(smallest >= 0.95, `smallest board text is ${smallest}em`);
  // 1024 px is a tablet: the clamp floor applies, so the smallest line must clear 26 px.
  assert.ok(floor * smallest >= 26, `${floor}px x ${smallest}em is under 26px`);
});

test("board reads the stored order and Settings can change it", () => {
  const board = readFileSync(join(process.cwd(), "src", "pages", "Board.tsx"), "utf8");
  const settings = readFileSync(join(process.cwd(), "src", "pages", "Settings.tsx"), "utf8");
  assert.match(board, /orderedBoardScreens\(data\.board\.screens/);
  assert.match(settings, /pickedScreens\.indexOf/);
  assert.match(settings, /board_screens: next/);
});

test("TV board shows expiry day count for stock_expiry alerts (W44)", () => {
  const board = readFileSync(join(process.cwd(), "src", "pages", "Board.tsx"), "utf8");
  // stock_expiry must not hide the day count: show expires/expired days like other expiry lines.
  assert.match(board, /need\.point === "stock_expiry"[\s\S]*expiresInDays/);
  assert.match(board, /expiredDaysAgo/);
  assert.match(board, /Math\.round\(Number\(need\.value\)\)/);
});
