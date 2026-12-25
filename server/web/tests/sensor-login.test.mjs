// H41 sensor login UI: manager action on the Sensors page, one-time password
// display, API types and bilingual labels. Static checks only.
import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { join } from "node:path";

const ROOT = join(process.cwd(), "src");
const sensors = readFileSync(join(ROOT, "pages", "Sensors.tsx"), "utf8");
const apiTs = readFileSync(join(ROOT, "lib", "api.ts"), "utf8");
const i18n = readFileSync(join(ROOT, "lib", "i18n.tsx"), "utf8");

const KEYS = [
  "sensorLogin", "sensorLoginHint", "sensorLoginExisting", "sensorLoginReplaceNote",
  "sensorLoginMake", "sensorLoginDone", "sensorLoginUsername", "sensorLoginPassword",
  "sensorLoginTopic",
];

function sliceBetween(src, startMarker, endMarker) {
  const start = src.indexOf(startMarker);
  assert.ok(start >= 0, `start marker not found: ${startMarker}`);
  const end = src.indexOf(endMarker, start);
  assert.ok(end > start, `end marker not found after: ${startMarker}`);
  return src.slice(start, end);
}

test("Sensors page has the manager-only Make a login action posting to the login endpoint", () => {
  assert.ok(sensors.includes("function SensorLoginForm("), "SensorLoginForm exists");
  assert.ok(sensors.includes("{manager && <SensorLoginForm"), "only managers see the login form");
  const form = sliceBetween(sensors, "function SensorLoginForm(", "function BigChart");
  assert.ok(form.includes("/api/devices/${encodeURIComponent(serial)}/login"), "posts to the device login endpoint");
  assert.ok(form.includes('method: "POST"'), "uses POST");
  assert.ok(form.includes("body: {}"), "posts an empty body");
  assert.ok(form.includes("s.sensorLoginMake"), "button uses the action label");
  assert.ok(form.includes("setResult(r)"), "shows the response once");
  assert.ok(form.includes("{result.password}"), "renders the one-time password");
  assert.ok(form.includes("onChanged()"), "refreshes the device after making a login");
});

test("the password is only kept in component state, never written to storage", () => {
  assert.ok(!sensors.includes("localStorage"), "Sensors page does not save anything to localStorage");
  assert.ok(!sensors.includes("sessionStorage"), "Sensors page does not save anything to sessionStorage");
  const form = sliceBetween(sensors, "function SensorLoginForm(", "function BigChart");
  assert.ok(form.includes("useState<SensorLogin | null>(null)"), "result starts empty and lives in state");
  assert.ok(form.includes("setResult(null)"), "a new attempt clears the old password from the screen");
  for (const key of ["sensorLoginUsername", "sensorLoginPassword", "sensorLoginTopic"]) {
    assert.ok(form.includes(`s.${key}`), `form renders ${key}`);
  }
});

test("API types expose the one-time login response and whether a sensor has a login", () => {
  assert.ok(apiTs.includes("export interface SensorLogin"), "SensorLogin type exists");
  assert.ok(apiTs.includes("password: string;"), "SensorLogin carries the one-time password");
  assert.ok(apiTs.includes("login_username?: string | null;"), "Device carries login_username");
  assert.ok(apiTs.includes("login_created_at?: string | null;"), "Device carries login_created_at");
});

test("EN and TH labels exist for every new sensor login string; Thai drafts are marked", () => {
  const en = sliceBetween(i18n, "const en = {", "const th: Dict = {");
  const th = i18n.slice(i18n.indexOf("const th: Dict = {"));
  for (const key of KEYS) {
    const enLine = en.split("\n").find((line) => new RegExp(`^\\s*${key}:`).test(line));
    const thLine = th.split("\n").find((line) => new RegExp(`^\\s*${key}:`).test(line));
    assert.ok(enLine, `EN has ${key}`);
    assert.ok(thLine, `TH has ${key}`);
    assert.ok(thLine.includes("// TH-REVIEW"), `Thai ${key} is marked TH-REVIEW`);
    assert.ok(!thLine.includes("เซ็นเซอร์"), `Thai ${key} uses the approved word เซนเซอร์`);
  }
  assert.ok(en.includes('sensorLoginMake: "Make a login for this sensor"'), "EN action text matches the packet");
});
