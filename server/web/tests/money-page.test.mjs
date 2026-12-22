// Money page in a real browser (needs HUB_URL and CHROME_PATH), plus the period maths.
import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { formatMoneyShort } from "../src/lib/money.ts";

test("short money for the chart columns", () => {
  assert.deepEqual([0, 950, 1000, 28500, 999_960, 1_250_000, -6700].map(formatMoneyShort), ["0", "950", "1k", "28.5k", "1M", "1.3M", "−6.7k"]);
});

test("money colors keep enough contrast, dark and light", () => {
  const css = readFileSync(new URL("../src/style.css", import.meta.url), "utf8");
  const tokens = readFileSync(new URL("../src/theme/tokens.css", import.meta.url), "utf8");
  const lum = (hex) => [1, 3, 5].map((i) => parseInt(hex.slice(i, i + 2), 16) / 255).map((c) => (c <= 0.03928 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4)).reduce((n, c, i) => n + c * [0.2126, 0.7152, 0.0722][i], 0);
  const ratio = (a, b) => { const [x, y] = [lum(a), lum(b)].sort((m, n) => n - m); return (x + 0.05) / (y + 0.05); };
  const colors = (block) => [...block.matchAll(/--money-(in|out|net|bad): (#[0-9A-Fa-f]{6})/g)].map((m) => [m[1], m[2]]);
  const light = colors(css.match(/\.money-page \{[^}]*\}/)[0]);
  const dark = colors(css.match(/\[data-mode="dark"\] \.money-page \{[^}]*\}/)[0]);
  assert.equal(light.length, 4); assert.equal(dark.length, 4);
  let checked = 0;
  for (const block of tokens.matchAll(/([^{}]*data-mode="?(dark|light)"?[^{}]*)\{([^}]*)\}/g)) {
    const surface = block[3].match(/--surface: (#[0-9A-Fa-f]{6})/)?.[1];
    if (!surface) continue;
    for (const [name, hex] of block[2] === "dark" ? dark : light) {
      checked += 1;
      assert.ok(ratio(hex, surface) >= 4.5, `${name} ${hex} on ${surface} (${block[1].trim()}): ${ratio(hex, surface).toFixed(2)}`);
    }
  }
  assert.ok(checked >= 80, `all themes were checked (${checked})`);
});

const HUB = process.env.HUB_URL, CHROME = process.env.CHROME_PATH;
test("money page works: periods, sort, filters, chart, text size, no sideways scroll", { skip: !HUB || !CHROME }, async () => {
  const { chromium } = await import("playwright-core");
  const { token } = await fetch(`${HUB}/api/auth/login`, {
    method: "POST", headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ username: process.env.HUB_USER || "demo", password: process.env.HUB_PASS || "demo-farmeez-2026" }),
  }).then((r) => r.json());
  const browser = await chromium.launch({ executablePath: CHROME });
  try {
    for (const width of [1440, 390]) {
      const ctx = await browser.newContext({ viewport: { width, height: 900 }, colorScheme: "dark" });
      await ctx.addInitScript((t) => localStorage.setItem("farmeez.token", t), token);
      const page = await ctx.newPage();
      const errors = [];
      page.on("pageerror", (e) => errors.push(e.message));
      page.on("response", (r) => { if (r.status() >= 500) errors.push(`${r.status()} ${r.url()}`); });
      await page.goto(`${HUB}/money`);
      const entries = page.locator(".money-entries"), rows = entries.locator("tbody tr");
      await rows.first().waitFor();
      const settle = () => page.waitForTimeout(500);

      // chart: amounts on the columns, last year beside them, day / month / year
      assert.equal(await page.locator(".money-col").count(), 12);
      assert.match(await page.locator(".money-col b").first().textContent(), /^\d/);
      assert.ok((await page.locator(".money-chart .mb.old").count()) > 0);
      for (const [n, count] of [[0, 30], [2, 3], [1, 12]]) {
        await page.locator(".money-trend-card .segmented button").nth(n).click(); await settle();
        assert.equal(await page.locator(".money-col").count(), count);
      }
      // a column sets the period of the lists
      await page.locator(".money-col").nth(4).click();
      const month = await page.locator(".money-focus-head strong").textContent();
      await page.locator(".money-focus-head button").click(); await settle();
      assert.equal(await entries.locator(".money-period-nav strong").first().textContent(), month);

      // totals equal the rows of a month, and every period answers
      const num = (t) => Number(t.replace(/[^\d.]/g, "")) * (/[−-]/.test(t) ? -1 : 1);
      const sum = (await rows.locator(".amount").allTextContents()).map(num).reduce((a, b) => a + b, 0);
      if ((await entries.getByRole("button", { name: "▶" }).count()) < 2) assert.ok(Math.abs(sum - num(await entries.locator(".money-totals > div strong").nth(2).textContent())) < 0.01);
      for (let i = 0; i < 6; i++) { await entries.locator(".money-period .segmented button").nth(i).click(); await settle(); }
      await entries.locator(".money-period .segmented button").nth(4).click(); await settle();
      assert.equal(await rows.count(), 50, "long lists come in pages");

      // sort by amount, both ways, as shown: money out counts below zero
      const amounts = async () => (await rows.locator(".amount").allTextContents()).map((t) => num(t));
      if (width > 900) await entries.locator("th.amount button").click(); else await entries.locator(".money-sort-narrow select").selectOption("amount");
      await settle();
      let list = await amounts();
      assert.deepEqual(list, [...list].sort((a, b) => b - a), "biggest first");
      if (width > 900) await entries.locator("th.amount button").click(); else await entries.locator(".money-sort-narrow button").click();
      await settle();
      list = await amounts();
      assert.deepEqual(list, [...list].sort((a, b) => a - b), "smallest first");

      // money in only
      await entries.locator(".money-filters select").first().selectOption("in"); await settle();
      assert.equal(await entries.locator("tbody tr.out").count(), 0);

      // largest text: nothing scrolls sideways, and the choice is kept
      const bigger = page.locator(".money-text-size button").last();
      for (let i = 0; i < 3; i++) await bigger.click();
      await settle();
      assert.ok((await page.evaluate(() => document.documentElement.scrollWidth)) <= width, `no sideways scroll at ${width}px, largest text`);
      await page.reload(); await rows.first().waitFor();
      assert.ok(await page.locator(".money-text-size button").last().isDisabled());
      if (process.env.SHOTS) await page.screenshot({ path: `${process.env.SHOTS}/big-${width}.png`, fullPage: true });
      assert.deepEqual(errors, []);
      await ctx.close();
    }
  } finally { await browser.close(); }
});
