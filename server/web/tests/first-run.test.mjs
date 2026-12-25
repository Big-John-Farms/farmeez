// W28a first run wizard: steps, skips, write order, and both languages.
import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { join } from "node:path";

const read = (p) => readFileSync(join(process.cwd(), p), "utf8");
const page = read("src/pages/FirstRun.tsx");
const i18n = read("src/lib/i18n.tsx");

test("the wizard has the planned steps in order and skips all but the owner account", () => {
  const keys = page.match(/type StepKey =([^;]+);/)[1];
  const order = [...keys.matchAll(/"(\w+)"/g)].map((m) => m[1]);
  assert.deepEqual(order, ["language", "farm", "what", "people", "backup", "phone", "example"]);
  // Only the account step is required; the skip button is hidden there.
  assert.match(page, /const canSkip = step !== "farm";/);
});

test("nothing is written before the last button: setup comes before every signed-in call", () => {
  const finish = page.indexOf("const finish = async");
  const at = (needle) => page.indexOf(needle, finish);
  const setup = at('"/api/setup"');
  assert.ok(finish > 0 && setup > finish);
  for (const call of ['"/api/users"', '"/api/settings"', '"/api/example-farm"']) {
    assert.ok(at(call) > setup, `${call} must come after the account exists`);
  }
  // No api() write outside finish and the pairing button on the ready screen.
  const before = page.slice(0, finish);
  assert.doesNotMatch(before, /api\([^)]*method: "(POST|PUT|DELETE)"/);
});

test("the wizard is the only setup screen", () => {
  assert.match(read("src/lazyPages.ts"), /LazyFirstRun = lazy\(\(\) => import\("\.\/pages\/FirstRun"\)/);
  assert.match(read("src/main.tsx"), /<LazyFirstRun onDone=\{signedIn\} \/>/);
  assert.doesNotMatch(read("src/pages/Login.tsx"), /export function Setup/);
});

test("Settings can add and remove the example farm for owners and managers", () => {
  const settings = read("src/pages/Settings.tsx");
  const card = settings.slice(settings.indexOf("function ExampleFarm()"), settings.indexOf("function FarmAndBackups()"));
  assert.ok(card.length > 0, "ExampleFarm card exists");
  assert.match(settings, /\{isManager\(user\) && <ExampleFarm \/>\}/, "shown to owners and managers, like the route role");
  assert.ok(card.includes('api("/api/example-farm", { method: "POST", body: {} })'), "Add calls POST /api/example-farm");
  assert.ok(card.includes('api("/api/example-farm", { method: "DELETE" })'), "Remove calls DELETE /api/example-farm");
  assert.ok(card.includes("s.addExampleFarm") && card.includes("s.exampleFarmRemove"), "both buttons use translated words");
});

test("example farm words exist in EN and TH, with Thai marked TH-REVIEW", () => {
  const en = i18n.slice(0, i18n.indexOf("const th: Dict"));
  const th = i18n.slice(i18n.indexOf("const th: Dict"));
  for (const key of ["firstRunExample", "firstRunExampleHint", "addExampleFarm", "exampleFarmAdded", "exampleFarmNote", "exampleFarm", "exampleFarmRemove", "exampleFarmRemoved"]) {
    assert.ok(new RegExp(`^\\s{2}${key}:`, "m").test(en), `en has ${key}`);
    assert.match(th, new RegExp(`^\\s{2}${key}: ".+",? // TH-REVIEW$`, "m"), `th has ${key} marked TH-REVIEW`);
  }
});

test("a failed example or backup step after setup still reaches the ready screen", () => {
  const postSetup = page.slice(page.indexOf('if (!isSkipped("backup") && backupPath.trim())'), page.indexOf("if (found.length) setProblems(found)"));
  assert.match(postSetup, /try \{\s*await api\("\/api\/settings", \{ method: "PUT", body: \{ backup_subdir/, "backup step failures are caught");
  assert.match(postSetup, /try \{\s*await api\("\/api\/example-farm", \{ method: "POST", body: \{\} \}\)/, "example step failures are caught");
  assert.equal((postSetup.match(/found\.push\(/g) ?? []).length, 2, "both failures go into the problem list, not out of finish");
});

test("every word the wizard uses exists in EN and TH, with Thai drafts marked", () => {
  const used = new Set([...page.matchAll(/\bs\.(\w+)/g)].map((m) => m[1]));
  const en = i18n.slice(0, i18n.indexOf("const th: Dict"));
  const th = i18n.slice(i18n.indexOf("const th: Dict"));
  const missing = [];
  for (const key of used) {
    if (!new RegExp(`^\\s{2}${key}:`, "m").test(en)) missing.push(`en ${key}`);
    if (!new RegExp(`^\\s{2}${key}:`, "m").test(th)) missing.push(`th ${key}`);
  }
  assert.deepEqual(missing, []);
  // New Thai lines are drafts until a native reader checks them.
  assert.match(th, /firstRunLanguage: "[^"]+", \/\/ TH-REVIEW/);
});

test("what you farm loads before sign-in with an error and retry, and is a Hub setting", () => {
  assert.match(page, /api<CareRow\[\]>\("\/api\/setup\/species"\)/);
  assert.doesNotMatch(page, /\/api\/care\/species/);
  assert.ok(page.includes("care.error") && page.includes("care.reload"), "a failed species load shows an error and retry");
  assert.ok(page.includes("species_kept"), "chosen species are saved through settings");
  assert.doesNotMatch(page, /farmeez\.species/, "no browser-only species key");
  const settings = read("src/pages/Settings.tsx");
  assert.ok(settings.includes("/api/care/species") && settings.includes("species_kept"));
  assert.ok(settings.includes("firstRunWhat"), "Settings shows the What you farm choices");
});

test("a failed step after setup still reaches the ready screen; 409 already-set-up goes to sign-in", () => {
  const finish = page.slice(page.indexOf("const finish = async"));
  assert.ok(finish.includes("setDoneUser"), "the ready screen is set even with problems");
  assert.ok(finish.includes("found.push"), "people and settings failures are collected");
  assert.match(finish, /await api\("\/api\/settings"[^;]+;[\s\S]*?catch/);
  assert.ok(finish.includes("ApiError") && finish.includes("409"), "409 is treated separately");
  assert.ok(finish.includes("/api/auth/login"), "already set up signs in with the typed owner");
  assert.ok(finish.includes("setMustSignIn(true)"), "wrong owner credentials offer sign-in, not a stuck wizard");
  assert.ok(page.includes("setProblems(found)") && page.includes("firstRunFixLater"));
});

test("skips discard typed values, roles follow capabilities, and the draft keeps no secrets", () => {
  assert.ok(page.includes("clearStep") && page.includes("setSpeciesKeys([])") && page.includes("setPeople([])") && page.includes('setBackupPath("")'));
  assert.ok(page.includes("isSkipped("), "finish ignores skipped steps");
  assert.ok(page.includes("extUserRoles(capabilities)"), "manager is offered only when an extension adds it");
  assert.ok(page.includes('roleOptions: Role[] = ["worker", ...extraRoles]'));
  assert.ok(page.includes("farmeez.firstRunDraft") && page.includes("secret: \"\""), "draft drops PINs and passwords");
  assert.match(page, /pattern="\[a-zA-Z0-9_\.\\-\]\{2,64\}"/);
  assert.ok(page.includes("validateFarm") && page.includes("validateBackup"));
  assert.ok(page.includes('placeholder="farmeez"'), "backup placeholder is a valid subfolder, not an absolute path");
});

test("api errors turn 422 detail lists into plain sentences; signed-in refresh reads the new farm name", () => {
  const api = read("src/lib/api.ts");
  assert.ok(api.includes("detailText") && api.includes("Array.isArray(detail)"));
  const main = read("src/main.tsx");
  assert.match(main, /const signedIn =[\s\S]*?\/api\/setup[\s\S]*?setFarmName/);
});
