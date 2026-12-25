// H46 rough conditions: a power cut during a save must show one clear sentence
// (never "Failed to fetch") and a server crash page must not leak a raw status.
import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const root = join(dirname(fileURLToPath(import.meta.url)), "..");
const read = (p) => readFileSync(join(root, p), "utf8");
const api = read("src/lib/api.ts");
const app = read("src/lib/app.tsx");
const i18n = read("src/lib/i18n.tsx");
const storage = read("../api/app/storage_errors.py");

test("network failure in api() becomes a clear bilingual sentence", () => {
  assert.ok(api.includes('import { dictionaries } from "./i18n"'), "api reads the shared dictionary");
  assert.ok(api.includes("let res: Response;"), "api wraps fetch");
  assert.ok(api.includes('throw new ApiError(0, hubMessage("noContactHub"), true)'), "network error is clear and marked network");
  assert.ok(api.includes('hubMessage("hubProblem")'), "non-JSON 5xx has a clear fallback");
  assert.ok(api.includes("res.status === 502 || res.status === 503 || res.status === 504"), "proxy errors count as no contact");
  assert.ok(app.includes("x instanceof ApiError && x.network"), "photo queue still queues offline uploads");
  assert.ok(!app.includes('msg.includes("Failed to fetch")'), "raw browser network words are no longer required");
});

test("both languages carry the new sentences, Thai draft marked TH-REVIEW", () => {
  assert.ok(i18n.includes('noContactHub: "No connection to the Hub. Check that it has power and Wi-Fi, then try again."'));
  assert.ok(i18n.includes('hubProblem: "The Hub could not finish that. Try again."'));
  assert.ok(i18n.includes('noContactHub: "ติดต่อ Hub ไม่ได้ ตรวจว่าไฟและ Wi-Fi ทำงานอยู่ แล้วลองอีกครั้ง", // TH-REVIEW'));
  assert.ok(i18n.includes('hubProblem: "Hub ทำงานนั้นไม่สำเร็จ ลองอีกครั้ง", // TH-REVIEW'));
});

test("storage errors have one clear sentence each", () => {
  for (const key of [
    "HUB_DISK_FULL", "HUB_STORAGE_READ_ONLY", "HUB_GENERIC",
    "BACKUP_DISK_FULL", "BACKUP_READ_ONLY", "BACKUP_NOT_CONNECTED",
  ]) {
    assert.ok(storage.includes(`${key} = `), `${key} sentence exists`);
  }
  assert.ok(storage.includes('HUB_DISK_FULL = "The Hub\'s disk is full. Free space on the Hub and try again."'));
  assert.ok(storage.includes('BACKUP_NOT_CONNECTED = "The backup location is not connected. Check the backup disk or network share and try again."'));
});
