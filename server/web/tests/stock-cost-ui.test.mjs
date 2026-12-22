// M4.2/B2: stock cost UI shows weighted average, stock value, cost moves and uncosted warning.
import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { join } from "node:path";

const stock = readFileSync(join(process.cwd(), "src", "pages", "Stock.tsx"), "utf8");
const shared = stock; // the page carries its own labels now

test("stock page uses weighted-average cost and shows uncosted moves", () => {
  assert.ok(stock.includes("avg_unit_cost") && stock.includes("stock_value"), "level type carries cost fields");
  assert.ok(stock.includes("uncosted_moves"), "uncosted legacy moves are visible");
  assert.ok(stock.includes("total_cost"), "purchase total cost is sent/shown");
  assert.ok(stock.includes("l.avgCost") && stock.includes("l.totalCost") && stock.includes("l.cost"), "cost labels shown");
  assert.ok(stock.includes("l.uncostedCost.replace"), "uncosted warning label used");
  for (const key of ["avgCost", "totalCost", "cost", "uncostedCost"]) {
    assert.ok(new RegExp(`${key}:\\s*"[^"]+"`, "g").test(shared), `${key} has EN/TH text in shared L`);
    const matches = shared.match(new RegExp(`${key}:\\s*"[^"]+"`, "g")) || [];
    assert.ok(matches.length >= 2, `${key} exists in EN and TH dictionaries`);
  }
});

test("stock page supports an optional receipt photo on purchase moves", () => {
  assert.ok(stock.includes("receipt_photo_id"), "move type carries the receipt photo id");
  assert.ok(stock.includes("PhotoInput"), "receipt photo can be added with PhotoInput");
  assert.ok(stock.includes("<PhotoInput"), "PhotoInput is rendered in the move form");
  assert.ok(stock.includes("<Photo id={m.receipt_photo_id}"), "moves table renders the receipt photo");
  assert.ok(stock.includes('key: "receipt"'), "moves table has a receipt column");
  for (const key of ["receiptPhoto", "addReceiptPhoto", "removeReceipt", "receipt"]) {
    assert.ok(stock.includes(`l.${key}`), `${key} label used in stock page`);
  }
  assert.ok(stock.includes("receipt_photo_id: receiptPhoto"), "receipt photo id is sent on submit");
  assert.ok(stock.includes("setReceiptPhoto(\"\")"), "receipt photo resets after save");
});

test("receipt labels exist in EN and TH dictionaries", () => {
  for (const key of ["receiptPhoto", "addReceiptPhoto", "removeReceipt", "receipt"]) {
    const matches = shared.match(new RegExp(`${key}:\\s*"[^"]+"`, "g")) || [];
    assert.ok(matches.length >= 2, `${key} exists in EN and TH dictionaries`);
  }
});

test("receipt labels add no money strings outside the money helper", () => {
  const forbidden = ["THB", "฿"];
  const hits = shared.split("\n").flatMap((line, i) => {
    const trimmed = line.trim();
    if (trimmed.startsWith("//") || trimmed.startsWith("*")) return [];
    return forbidden.filter((token) => line.includes(token)).map((token) => `${i + 1} ${token}`);
  });
  assert.deepEqual(hits, []);
});
