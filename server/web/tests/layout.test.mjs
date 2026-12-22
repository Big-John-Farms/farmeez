// F7 layout checks at 390 px: no sideways page scroll, no cut tables, main touch
// targets at least 44 px. Runs when HUB_URL and CHROME_PATH are set.
import { test } from "node:test";
import assert from "node:assert/strict";
import { chromium } from "playwright-core";

const HUB = process.env.HUB_URL;
const CHROME = process.env.CHROME_PATH;
const USER = process.env.HUB_USER || "demo";
const PASS = process.env.HUB_PASS || "demo-farmeez-2026";
const ROUTES = ["/", "/items", "/animals", "/crops", "/places", "/map", "/calendar", "/logs", "/tasks",
  "/tasks/day-sheet", "/sensors", "/settings", "/conflicts", "/board", "/stock", "/money",
  "/people", "/reports", "/schedules", "/care", "/audit"];

test("390px pages: no sideways scroll, no cut tables, touch targets >= 44px", { skip: !HUB || !CHROME, timeout: 300000 }, async () => {
  const login = await fetch(HUB + "/api/auth/login", {
    method: "POST", headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ username: USER, password: PASS }),
  }).then((r) => r.json());
  const token = login.token;
  const auth = { Authorization: `Bearer ${token}` };
  await fetch(HUB + "/api/auth/me", {
    method: "PATCH", headers: { ...auth, "Content-Type": "application/json" },
    body: JSON.stringify({ lang: "th", theme: "farmeez", ui_mode: "light" }),
  });
  const assets = await fetch(HUB + "/api/assets?limit=1000", { headers: auth }).then((r) => r.json());
  const paths = new Set(ROUTES);
  const types = new Set();
  for (const a of assets) if (!types.has(a.type)) { types.add(a.type); paths.add(`/items/${a.id}`); }

  const browser = await chromium.launch({ executablePath: CHROME, args: ["--no-sandbox"] });
  const ctx = await browser.newContext({ viewport: { width: 390, height: 844 } });
  await ctx.addInitScript((t) => localStorage.setItem("farmeez.token", t), token);
  const page = await ctx.newPage();
  const failures = [];
  for (const path of paths) {
    await page.goto(HUB + path, { waitUntil: "load", timeout: 60000 });
    await page.waitForTimeout(1200);
    const out = await page.evaluate(() => {
      const overflow = document.documentElement.scrollWidth - window.innerWidth;
      const tables = [...document.querySelectorAll("table")].filter((t) => {
        const r = t.getBoundingClientRect();
        return r.width > 0 && r.height > 0 && getComputedStyle(t).visibility !== "hidden";
      }).filter((t) => {
        const r = t.getBoundingClientRect();
        return r.right > window.innerWidth + 1 || t.scrollWidth > t.clientWidth + 1;
      }).map((t) => `${t.className}: right=${Math.round(t.getBoundingClientRect().right)} scroll=${t.scrollWidth}/${t.clientWidth}`);
      const small = [];
      for (const el of document.querySelectorAll("button, a.btn, .btn, select, input:not([type=hidden]):not([type=checkbox]), .linklike, .side-nav a, .sub-nav a, .ui-dt-sort, button.chip, a.chip")) {
        const r = el.getBoundingClientRect();
        if (r.width === 0 || r.height === 0) continue;
        if (getComputedStyle(el).visibility === "hidden" || el.closest("details:not([open])") || el.closest(".btv-alarm")) continue;
        if (el.matches(".search input, .topbar input, .ui-filters input, .ui-dt-tools input")) continue;
        if (r.height < 43.5) small.push(`${el.tagName}.${String(el.className).slice(0, 28)} h=${Math.round(r.height)} "${(el.innerText || el.value || "").slice(0, 22)}"`);
      }
      return { overflow, tables, small: [...new Set(small)].slice(0, 10) };
    });
    if (out.overflow > 1) failures.push(`${path}: horizontal overflow ${out.overflow}px`);
    for (const t of out.tables) failures.push(`${path}: cut table ${t}`);
    for (const s of out.small) failures.push(`${path}: small target ${s}`);
  }
  await browser.close();
  assert.deepEqual(failures, []);
});
