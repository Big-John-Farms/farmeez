// D21/M5.4: offline Support Finder checklist + local share card are self-contained
// and do not auto-post. Their scripts are local same-origin files because the
// Hub CSP allows script-src 'self' (no inline scripts or inline handlers).
import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { join } from "node:path";

const pub = join(process.cwd(), "public");
const support = readFileSync(join(pub, "support-checklist.html"), "utf8");
const supportJs = readFileSync(join(pub, "support-checklist.js"), "utf8");
const share = readFileSync(join(pub, "share-card.html"), "utf8");
const shareJs = readFileSync(join(pub, "share-card.js"), "utf8");

test("offline support checklist is self-contained with dated entries and expiring filter", () => {
  assert.ok(supportJs.includes("checked list"), "title/intro present");
  assert.ok(support.includes('<script src="/support-checklist.js"></script>'), "local checklist script");
  assert.ok(supportJs.includes("2026-12-19"), "curated checked date present");
  for (const needle of ["Farmer registration", "Household solar", "Solar water pumps", "BAAC BCG", "fertilizer", "GAP / organic"]) {
    assert.ok(supportJs.includes(needle), `program present: ${needle}`);
  }
  assert.ok(supportJs.includes("Confirm with the office") || supportJs.includes("Confirm the"), "confirm-with-office warning present");
  assert.ok(supportJs.includes("localStorage"), "checkboxes and language persist locally");
  assert.ok(supportJs.includes("e.deadline < todayIso"), "expired entries are moved out of open list");
  assert.ok(!/<script[^>]+src=["'](?:https?:)?\/\//.test(support), "no external/remote scripts loaded");
  assert.ok(!/fetch\("https?:/.test(support + supportJs), "no data sent to remote services");
  assert.ok(supportJs.includes("farm-summary.pdf"), "farm summary PDF linked explicitly");
});

test("local share card draws a canvass and downloads only on explicit action", () => {
  assert.ok(share.includes("<canvas"), "preview canvas present");
  assert.ok(share.includes('<script src="/share-card.js"></script>'), "local share card script");
  assert.ok(shareJs.includes("toDataURL(\"image/png\")"), "PNG export is local");
  assert.ok(share.includes("Nothing is posted or uploaded"), "explicit no-upload wording");
  assert.ok(share.includes("Download PNG"), "explicit download button");
  assert.ok(!/fetch\(/.test(share + shareJs), "share card makes no network requests");
  assert.ok(!/XMLHttpRequest|WebSocket|sendBeacon/.test(share + shareJs), "no background publishing");
});
