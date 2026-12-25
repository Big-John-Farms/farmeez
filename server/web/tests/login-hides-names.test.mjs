// The sign-in screen must not list people's names before sign-in.
import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const here = dirname(fileURLToPath(import.meta.url));
const web = join(here, "..");
const root = join(web, "..");
const readWeb = (p) => readFileSync(join(web, p), "utf8");
const readRoot = (p) => readFileSync(join(root, p), "utf8");

test("Login asks for username and PIN/password, never lists names", () => {
  const src = readWeb("src/pages/Login.tsx");
  assert.ok(!src.includes("/api/auth/users"), "Login must not fetch the user list before sign-in");
  assert.ok(!src.includes("pinUsers"), "no people picker before sign-in");
  assert.match(src, /s\.username/);
  assert.match(src, /s\.pinOrPassword/);
  assert.match(src, /\/api\/auth\/login/);
  assert.match(src, /pin: form\.secret/);
});

test("ROLE-MATRIX declares /api/auth/users as signed-in only", () => {
  const roles = readRoot("api/app/route_roles.py");
  assert.match(roles, /"GET", "\/api\/auth\/users", ANY_USER/);
});
