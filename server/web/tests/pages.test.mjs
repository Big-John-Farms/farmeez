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

// W27: the Listen button reads a job in the page's language, offline.
test("job words for the Listen button: title, notes, then the due day", async () => {
  const { jobWords } = await import("../src/lib/speak.ts");
  assert.equal(
    jobWords({ title: "Feed the fish", notes: "Pond A", due_date: "2026-12-24", due_time: "07:30" }, "en", "24 Dec 2026"),
    "Feed the fish. Pond A. Due 24 Dec 2026 07:30",
  );
  assert.equal(
    jobWords({ title: "ให้อาหารปลา", due_date: "2026-12-24" }, "th", "24 ธ.ค. 2026"),
    "ให้อาหารปลา. กำหนด 24 ธ.ค. 2026",
  );
  // Nothing to say is an empty sentence, never "undefined".
  assert.equal(jobWords({ title: " " }, "en", ""), "");
  const panel = readFileSync(new URL("../src/ui/TaskPanel.tsx", import.meta.url), "utf8");
  assert.ok(panel.includes('name="sound"') && panel.includes("speak(jobWords("), "the read-only job view has Listen");
});

// R3: settings-group pages (audit trail, license) are reachable as Settings tabs.
test("Settings tabs include the settings-group pages and check fields sit on one row", () => {
  const shell = readFileSync(new URL("../src/ui/Shell.tsx", import.meta.url), "utf8");
  assert.ok(shell.includes('{ group: "settings", parent: "/settings" }'), "settings is a tab group");
  assert.match(shell, /\{\s*to:\s*"\/settings"[^}]*group:\s*"settings"/, "Settings has a tab entry in the settings group");
  const css = readFileSync(new URL("../src/style.css", import.meta.url), "utf8");
  assert.match(css, /\.ui-checkfield\s*\{[^}]*flex-direction:\s*row/, "checkbox and label sit side by side");
});

// W42: Settings parts for sensor logins (H41) and locked backups (H42).
test("Settings: locked backup and sensor login parts have plain words, a warning and both languages", () => {
  const settings = readFileSync(new URL("../src/pages/Settings.tsx", import.meta.url), "utf8");
  const i18n = readFileSync(new URL("../src/lib/i18n.tsx", import.meta.url), "utf8");
  const en = i18n.slice(0, i18n.indexOf("const th: Dict"));
  const th = i18n.slice(i18n.indexOf("const th: Dict"));
  const settingsPage = settings.slice(0, settings.indexOf("function OpenConflicts("));
  const farm = settings.slice(settings.indexOf("function FarmAndBackups("), settings.indexOf("function RestorePanel("));
  const restore = settings.slice(settings.indexOf("function RestorePanel("));

  // The backup password is only sent when typed, and only cleared when the Hub says ok.
  assert.ok(settings.includes('backupPassword ? { password: backupPassword } : {}'), "backup run sends the password only when typed");
  assert.ok(settings.includes("...(backupPassword ? { backup_password: backupPassword } : {})"), "restore sends the password only when typed");
  assert.match(farm, /const r = await api<\{ ok: boolean; error\?: string \}>\("\/api\/backups\/run"/, "backup run reads the ok result");
  assert.match(farm, /if \(r\.ok\) \{ setMsg\(s\.saved\); setBackupPassword\(""\); \}\s*else setBackupErr\(r\.error \|\| s\.backupFailed\);/, "a failed backup does not say Saved and keeps the password");
  assert.ok(farm.includes("catch (x) { setBackupErr((x as Error).message); }"), "a rejected backup request is shown as an error, not Saved");

  // The warning is H42's exact sentence, from the server when loaded, and is not reused in RestorePanel.
  assert.ok(en.includes('backupLockWarning: "Without this password nobody can open the backup, not even us."'), "EN warning is the exact H42 sentence");
  assert.ok(th.includes('backupLockWarning: "ถ้าไม่มีรหัสผ่านนี้ ไม่มีใครเปิดไฟล์สำรองได้ แม้แต่เราเอง", // TH-REVIEW'), "TH warning matches H42 lock warning");
  assert.ok(farm.includes("st?.lock_warning?.[lang] ?? s.backupLockWarning"), "backup card prefers the server lock warning");
  assert.ok(!restore.includes("backupLockWarning"), "RestorePanel does not repeat the lock-creation warning");

  // The recovery sheet opens H42's printable HTML endpoint with the auth header; it never prints the Settings page.
  assert.ok(farm.includes("/api/backups/recovery-sheet?lang=${encodeURIComponent(lang)}"), "recovery sheet calls the H42 endpoint in the current language");
  assert.ok(farm.includes("Authorization: `Bearer ${getToken() ?? \"\"}`"), "recovery sheet request sends the bearer token");
  assert.ok(farm.includes('window.open("", "_blank")'), "recovery sheet opens in a new window or tab");
  assert.ok(!settings.includes("window.print()"), "Settings never prints its own page");
  const sheetFetch = farm.slice(farm.indexOf("const res = await fetch("), farm.indexOf("const url = URL.createObjectURL("));
  assert.ok(sheetFetch.length > 0 && !sheetFetch.includes("backupPassword"), "the recovery sheet request carries no password");
  assert.ok(settings.includes("getToken"), "token helper is imported");

  // Managers and owners see the sensor logins card with a client-side Link; workers do not.
  assert.ok(settingsPage.includes("{isManager(user) && <SensorLoginsCard />}"), "sensor logins card is behind isManager");
  assert.ok(!farm.includes("s.sensorLogins"), "sensor logins card is no longer inside the owner-only block");
  assert.ok(settings.includes('<Link className="btn secondary" to="/sensors">{s.sensorLoginsOpen}</Link>'), "the card uses Link, not a full reload");
  assert.ok(!settings.includes('href="/sensors"'), "no plain <a href> to /sensors");
  const warnings = [...settings.matchAll(/role="alert">\{s\.(\w+)\}/g)].map((m) => m[1]);
  assert.ok(warnings.includes("sensorLoginsWarning"), "the sensor login warning");
  assert.ok(en.includes('sensorLoginsWarning: "Making a new login stops the old password for that sensor right away. Then enter the new login on the sensor."'), "sensor warning has no implied grace period");

  // Locked backups are marked in the restore dropdown.
  assert.ok(restore.includes("x.encrypted ? ` · ${s.backupLocked}` : \"\""), "restore options mark locked backups");
  assert.match(settings, /files: \{ name: string; size: number; encrypted\?: boolean \}\[\]/, "backup status type carries the encrypted flag");

  // Every key used by the Settings parts is in both dictionaries, Thai marked as a draft.
  for (const key of ["backupLockPassword", "backupLockWarning", "backupLockedHint", "backupLocked", "recoverySheet", "recoverySheetWhat", "recoverySheetPrint", "sensorLogins", "sensorLoginsHint", "sensorLoginsWarning", "sensorLoginsOpen"]) {
    assert.ok(new RegExp(`^\\s{2}${key}:`, "m").test(en), `en ${key}`);
    assert.match(th, new RegExp(`^\\s{2}${key}: .*, // TH-REVIEW$`, "m"), `th ${key}`);
  }
});
