// Playwright walk of the Hub console pages (HC4+). Runs when HUB_URL and CHROME_PATH
// are set (a live Hub, local only); skipped otherwise.
import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { chromium } from "playwright-core";

const HUB = process.env.HUB_URL;
const CHROME = process.env.CHROME_PATH;
const USER = process.env.HUB_USER || "demo";
const PASS = process.env.HUB_PASS || "demo-farmeez-2026";
const PAGES = ["/", "/items", "/map", "/calendar", "/logs", "/tasks", "/sensors", "/settings", "/board"];

for (const width of [1440, 390]) {
  test(`every console page loads at ${width}px`, { skip: !HUB || !CHROME }, async () => {
    // Sign in once so pages load real data instead of 401 errors (like layout/i18n walkers).
    const login = await fetch(HUB + "/api/auth/login", {
      method: "POST", headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ username: USER, password: PASS }),
    }).then((r) => r.json());
    assert.ok(login.token, "Hub sign-in returned a token");
    const browser = await chromium.launch({ executablePath: CHROME });
    const ctx = await browser.newContext({
      ignoreHTTPSErrors: true,
      viewport: { width, height: 900 },
      colorScheme: "dark",
    });
    await ctx.addInitScript((t) => localStorage.setItem("farmeez.token", t), login.token);
    const page = await ctx.newPage();
    const pages = [...PAGES];
    try {
    for (const path of pages) {
      const errors = [];
      const onConsole = (m) => {
        if (m.type() === "error") errors.push(m.text());
      };
      page.on("console", onConsole);
      const t0 = Date.now();
      // Route-aware heading: /board has a visually hidden h1 (its visible
      // screens use h2 cards), so wait for it to be attached, not visible.
      const isBoard = path.split("?")[0] === "/board";
      const heading = isBoard ? ".board-tv h1" : "h1";
      try {
        // The console keeps an EventSource open, so "networkidle" never fires: wait for the page content.
        await page.goto(HUB + path, { waitUntil: "load", timeout: 60000 });
        await page.locator(heading).first().waitFor({ timeout: 15000, state: isBoard ? "attached" : "visible" });
      } catch (e) {
        throw new Error(`${path}: page did not load its heading (${heading}): ${e.message}`);
      }
      const ms = Date.now() - t0;
      // Walk every sidebar page this Hub actually has (extension pages only exist on a Hub with the extension).
      // Work, places and settings pages are tabs, so the walk follows those too.
      {
        const links = await page.locator(".side-nav a, .sub-nav a").evaluateAll((as) => as.map((a) => new URL(a.href).pathname));
        for (const href of links) if (!pages.includes(href)) pages.push(href);
      }
      page.off("console", onConsole);
      assert.ok(ms < 5000, `${path} took ${ms}ms (target < 1.5s on a small Hub computer; hard cap 5s)`);
      assert.deepEqual(errors, [], `${path} console errors: ${errors.join(" | ")}`);
    }
    } finally {
      await browser.close();
    }
  });
}

// Static checks (always run): a failed or pending check must never read as
// all-clear on Overview, /board carries an accessible heading, and an empty
// people list says no helpers instead of everyone present.
test("overview truthful states, board heading and empty people list (static)", () => {
  const read = (p) => readFileSync(new URL(p, import.meta.url), "utf8");
  const overview = read("../src/pages/Overview.tsx");
  assert.ok(overview.includes("const checkFailed = critical.some((x) => x.error)"), "overview tracks failed critical checks");
  assert.ok(overview.includes("const checking = critical.some((x) => !x.data && !x.error)"), "overview tracks pending critical checks");
  assert.ok(overview.includes("!unknown && needs.length === 0"), "allGood only after every critical check succeeded");
  assert.ok(overview.includes("s.checkFailed") && overview.includes("reloadCritical"), "failed check shows an unknown state with retry");
  assert.ok(!overview.includes("{tasks.error &&"), "a tasks error alone must not be the only failure path");
  const app = read("../src/lib/app.tsx");
  assert.ok(app.includes("setAt(Date.now())"), "useLoad records last successful load time");
  assert.ok(app.includes("status, at,") || app.includes("{ data, error, status, at,"), "useLoad returns at");
  assert.ok(overview.includes("lastChecked") && overview.includes("checkedAt"), "overview shows last checked time");
  const board = read("../src/pages/Board.tsx");
  assert.ok(board.includes('className="visually-hidden"') && board.includes("<h1"), "board has an accessible heading");
});
