// F6 page walker: 0 bare person names (B5), 0 English values on Thai pages (B6),
// 0 raw codes / ISO dates / UUIDs on screen. Runs when HUB_URL and CHROME_PATH are set.
import { test } from "node:test";
import assert from "node:assert/strict";
import { chromium } from "playwright-core";

const HUB = process.env.HUB_URL;
const CHROME = process.env.CHROME_PATH;
const USER = process.env.HUB_USER || "demo";
const PASS = process.env.HUB_PASS || "demo-farmeez-2026";

const ROUTES = ["/", "/items", "/animals", "/crops", "/places", "/map", "/calendar", "/logs", "/tasks",
  "/tasks/day-sheet", "/crop-plan", "/sensors", "/settings", "/conflicts", "/board", "/stock", "/money",
  "/people", "/reports", "/schedules", "/care", "/audit"];

const EN_VALUES = /\b(healthy|sick|injured|pregnant|lactating|male|female|cattle|pig|chicken|goat|tilapia|catfish|duck|quail|rabbit|buffalo|feed|fertilizer|fuel|medicine|chemical|livestock|poultry|field crops|rice field|mango orchard|vegetable plot|fish pond|jasmine|unassigned|hours?|wheelbarrows?|traps?|bags?|bottles?|trays?|pcs|job|bed|beds|kg|cm|ml)\b/i;
// Bare gram/liter units: lowercase only, so item codes such as F6TG2G never count.
const EN_UNITS = /(?<![A-Za-z])(g|l)(?![A-Za-z])/;
// Uppercase enums and compound codes are always code-like. Ordinary words that
// are also log types (treatment, harvest, purchase, ...) are left out: normal
// prose uses them ("No treatment holds"), so flagging them is a false alarm.
const RAW_CODES = /\b(ANIMAL|PLANT|EQUIPMENT|INVENTORY_ITEM|MANUAL|RECEIPT|CERTIFICATE|low_stock|stock_move|cash_count|bank_transfer)\b/;
const ISO_DATE = /\b\d{4}-\d{2}-\d{2}\b|\d{4}-\d{2}-\d{2}T\d{2}:\d{2}/;
const UUID = /[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/i;
const TITLES = ["Khun ", "Nai ", "Nang Sao ", "Nang ", "คุณ", "นาย", "นางสาว", "นาง"];

async function api(path, token) {
  const res = await fetch(HUB + path, { headers: token ? { Authorization: `Bearer ${token}` } : {} });
  assert.ok(res.ok, `${path} ${res.status}`);
  return res.json();
}

function bareNames(text, names) {
  const hits = [];
  for (const name of names) {
    const raw = String(name || "").trim();
    if (raw.length < 2) continue;
    if (TITLES.some((t) => raw.startsWith(t.trim()))) continue;
    let from = 0;
    while (true) {
      const at = text.indexOf(raw, from);
      if (at < 0) break;
      const before = text.slice(Math.max(0, at - 12), at);
      if (!TITLES.some((t) => before.endsWith(t))) hits.push(`${raw} @ "${before}[${raw}]"`);
      from = at + raw.length;
    }
  }
  return hits;
}

function scrubText(text, values) {
  let out = text;
  for (const v of values.slice().sort((a, b) => b.length - a.length)) {
    if (v.length >= 3) out = out.split(v).join(" ");
  }
  return out;
}

for (const lang of (process.env.I18N_LANGS || "th,en").split(",")) {
  test(`page walker: bare names, raw codes, dates and Thai values (${lang})`, { skip: !HUB || !CHROME, timeout: 300000 }, async () => {
    const login = await fetch(HUB + "/api/auth/login", {
      method: "POST", headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ username: USER, password: PASS }),
    }).then((r) => r.json());
    const token = login.token;
    const auth = { Authorization: `Bearer ${token}` };
    await fetch(HUB + "/api/auth/me", {
      method: "PATCH", headers: { ...auth, "Content-Type": "application/json" },
      body: JSON.stringify({ lang, theme: "farmeez", ui_mode: "light" }),
    });
    const [setup, assets, logs, tasksPending, tasksDone, areas, users, schedules, plans, cash] = await Promise.all([
      api("/api/setup", token), api("/api/assets?limit=1000&include_archived=1", token),
      api("/api/logs?limit=500", token), api("/api/tasks?limit=500&due_to=2099-12-31", token),
      api("/api/tasks?status=done&limit=500", token), api("/api/areas", token),
      api("/api/users", token), api("/api/schedules", token),
      // No such route in this build.
      fetch(HUB + "/api/care/plans", { headers: { Authorization: `Bearer ${token}` } })
        .then((r) => (r.ok ? r.json() : [])),
      api("/api/cash-entries", token),
    ]);
    const names = users.map((u) => u.display_name);
    const free = new Set([setup.farm_name || ""]);
    const add = (v) => { if (typeof v === "string" && v.trim()) free.add(v.trim()); };
    for (const a of assets) {
      add(a.name); add(a.name_th); add(a.notes);
      const d = a.details || {};
      for (const block of Object.values(d)) {
        if (!block || typeof block !== "object") continue;
        for (const k of ["variety", "breed", "supplier", "model", "serial", "brand"]) add(block[k]);
      }
    }
    for (const x of [...logs, ...tasksPending, ...tasksDone]) {
      add(x.title); add(x.notes);
      for (const q of x.quantities || []) add(q.label);
    }
    for (const x of areas) { add(x.name); add(x.name_th); add(x.notes); }
    for (const x of schedules) { add(x.title); add(x.notes); }
    for (const x of plans) add(x.title);
    for (const x of cash) add(x.note);

    const browser = await chromium.launch({ executablePath: CHROME, args: ["--no-sandbox"] });
    const ctx = await browser.newContext({ viewport: { width: 1440, height: 1000 } });
    await ctx.addInitScript((t) => localStorage.setItem("farmeez.token", t), token);
    const page = await ctx.newPage();
    const errs = [];
    page.on("pageerror", (e) => errs.push(String(e).slice(0, 120)));
    page.on("console", (m) => { if (m.type() === "error") errs.push(m.text().slice(0, 120)); });

    // Every sidebar/subnav link plus the main routes and one item detail page.
    const paths = new Set(ROUTES);
    await page.goto(HUB + "/", { waitUntil: "load", timeout: 60000 });
    await page.waitForTimeout(1200);
    for (const href of await page.locator(".side-nav a, .sub-nav a").evaluateAll((as) => as.map((a) => new URL(a.href).pathname))) paths.add(href);
    const seenTypes = new Set();
    for (const a of assets) {
      if (seenTypes.has(a.type)) continue;
      seenTypes.add(a.type);
      paths.add(`/items/${a.id}`);
    }

    const failures = [];
    for (const path of paths) {
      const localErrs = [];
      const onConsole = (m) => { if (m.type() === "error") localErrs.push(m.text().slice(0, 140)); };
      page.on("console", onConsole);
      await page.goto(HUB + path, { waitUntil: "load", timeout: 60000 });
      await page.waitForTimeout(1500);
      const text = await page.evaluate(() => document.body.innerText);
      page.off("console", onConsole);
      if (localErrs.length) failures.push(`${path}: console errors ${localErrs.join(" | ")}`);
      const bare = bareNames(text, names);
      if (bare.length) failures.push(`${path}: bare names ${bare.slice(0, 3).join("; ")}`);
      const clean = scrubText(text, [...free]);
      if (ISO_DATE.test(clean)) failures.push(`${path}: ISO date ${clean.match(ISO_DATE)[0]}`);
      if (UUID.test(clean)) failures.push(`${path}: UUID ${clean.match(UUID)[0]}`);
      if (RAW_CODES.test(clean)) failures.push(`${path}: raw code ${clean.match(RAW_CODES)[0]}`);
      if (lang === "th") {
        const hit = clean.match(EN_VALUES) || clean.match(EN_UNITS);
        if (hit) {
          const i = clean.indexOf(hit[0]);
          failures.push(`${path}: English value "${hit[0]}" near "${clean.slice(Math.max(0, i - 30), i + 40).replace(/\n/g, " | ")}"`);
        }
      }
      if (process.env.I18N_DEBUG) console.log(lang, path, "ok");
    }
    await browser.close();
    assert.deepEqual(errs, [], "console/page errors: " + errs.join(" | "));
    assert.deepEqual(failures, []);
  });
}
