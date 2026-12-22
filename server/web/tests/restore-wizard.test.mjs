// Owner restore (Settings.tsx): restore-prepare
// runs checks into an isolated copy, then activate/rollback/accept behind
// typed confirmations. Confirmation is an in-page input, never window.confirm.
import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { join } from "node:path";

const ROOT = join(process.cwd(), "src");
const settings = readFileSync(join(ROOT, "pages", "Settings.tsx"), "utf8");
const i18n = readFileSync(join(ROOT, "lib", "i18n.tsx"), "utf8");

function sliceBetween(src, startMarker, endMarker) {
  const start = src.indexOf(startMarker);
  assert.ok(start >= 0, `start marker not found: ${startMarker}`);
  const end = src.indexOf(endMarker, start);
  assert.ok(end > start, `end marker not found after: ${startMarker}`);
  return src.slice(start, end);
}

test("backup, restore and downloads are one section with one Restore button", () => {
  const farm = sliceBetween(settings, "function FarmAndBackups()", "function RestorePanel(");
  assert.ok(farm.includes("s.dataBackup") && farm.includes("s.backupNow") && farm.includes("<Downloads />"), "one card holds the backup and the downloads");
  assert.ok(farm.includes("<RestorePanel") && farm.includes("s.restore"), "Restore opens the panel");
  for (const gone of ["testRestore", "restoreRecovery", "refreshInventory", "syncEpoch", "schemaVersion"])
    assert.ok(!settings.includes(`s.${gone}`), `${gone} is not shown any more`);
});

test("restore checks the backup first, then switches, and can be undone or kept", () => {
  const panel = settings.slice(settings.indexOf("function RestorePanel("));
  for (const path of ["restore-prepare", "restore-activate", "restore-rollback", "restore-accept", "restore-jobs"])
    assert.ok(panel.includes(`/api/backups/${path}`), `panel calls ${path}`);
  assert.match(panel, /if \(r\.ok && r\.job_id\) ask\("activate"/, "only a backup that passed can be used");
});

test("activation sends the typed confirm plus owner username and secret", () => {
  const wizard = settings.slice(settings.indexOf("function RestorePanel("));
  assert.ok(wizard.includes("confirm: confirmText"), "activate body carries confirm: confirmText");
  assert.match(wizard, /\/api\/backups\/restore-activate", \{ body: \{ job_id: action\.jobId, confirm: confirmText, username, secret \} \}/, "activate body includes username and secret");
  for (const phrase of ['"RESTORE"', '"ROLLBACK"', '"ACCEPT"']) {
    assert.ok(wizard.includes(phrase), `expectation ${phrase} is present`);
  }
  assert.ok(wizard.includes("confirmText !== expected"), "submit stays disabled until the typed phrase matches");
});

test("restore confirmation never uses window.confirm or window.prompt", () => {
  const wizard = settings.slice(settings.indexOf("function RestorePanel("));
  assert.doesNotMatch(wizard, /window\.confirm\(/, "no window.confirm in RestorePanel");
  assert.doesNotMatch(wizard, /window\.prompt\(/, "no window.prompt in RestorePanel");
  assert.doesNotMatch(settings, /window\.confirm\(/, "no window.confirm in Settings.tsx");
  assert.doesNotMatch(settings, /window\.prompt\(/, "no window.prompt in Settings.tsx");
});

test("restore words exist in both languages", () => {
  for (const key of ["dataBackup", "restore", "restoreHint", "restoreNotSafe", "restoreReady", "keepOrUndo", "keepRestore", "undoRestore", "typeRestoreConfirm"])
    assert.equal(i18n.match(new RegExp(`\\b${key}: "`, "g"))?.length, 2, `${key} is there in EN and TH`);
});
