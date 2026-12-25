import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync, readdirSync, statSync } from "node:fs";
import { join } from "node:path";
import { CURRENCY_CODE, CURRENCY_SYMBOL, THB, formatMoney, formatMoneyShort } from "../src/lib/money.ts";

test("formatMoney renders THB as ฿1,250 in whole baht", () => {
  assert.equal(THB, "THB");
  assert.equal(CURRENCY_CODE, "THB");
  assert.equal(CURRENCY_SYMBOL, "฿");
  assert.equal(formatMoney(1250), "฿1,250");
  assert.equal(formatMoney("1250.50"), "฿1,251");
  assert.equal(formatMoney(0), "฿0");
  assert.equal(formatMoney(1234567.89), "฿1,234,568");
  assert.equal(formatMoney(-1250), "-฿1,250");
  assert.equal(formatMoney(1250.049), "฿1,250");
});

test("no money strings built outside the helper", () => {
  const src = join(process.cwd(), "src");
  const helper = join(src, "lib", "money.ts");
  const forbidden = ["THB", "฿", "toLocaleString"];
  const hits = [];
  const walk = (dir) => {
    for (const name of readdirSync(dir)) {
      const path = join(dir, name);
      if (statSync(path).isDirectory()) walk(path);
      else if (/\.(ts|tsx)$/.test(name) && path !== helper && !name.includes(".test.")) {
        const lines = readFileSync(path, "utf8").split("\n");
        lines.forEach((line, i) => {
          const trimmed = line.trim();
          if (trimmed.startsWith("//") || trimmed.startsWith("*")) return;
          for (const token of forbidden) {
            if (line.includes(token) && (token !== "toLocaleString" || /Number\([^)]*\)\.toLocaleString/.test(line))) {
              hits.push(`${path}:${i + 1} ${token}`);
            }
          }
        });
      }
    }
  };
  walk(src);
  assert.deepEqual(hits, []);
});

test("unknown money is a dash; a real zero stays ฿0", () => {
  for (const unknown of [null, undefined, "", NaN]) {
    assert.equal(formatMoney(unknown), "–");
    assert.equal(formatMoneyShort(unknown), "–");
  }
  assert.equal(formatMoney(0), "฿0");
  assert.equal(formatMoney("0"), "฿0");
  assert.equal(formatMoneyShort(0), "0");
});
