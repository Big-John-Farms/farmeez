import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const root = join(dirname(fileURLToPath(import.meta.url)), "..");
const read = (p) => readFileSync(join(root, p), "utf8");
const api = read("src/lib/api.ts");
const main = read("src/main.tsx");
const board = read("src/pages/Board.tsx");
const settings = read("src/pages/Settings.tsx");

test("live events use authenticated fetch instead of EventSource token URLs", () => {
  assert.ok(api.includes("export function subscribeEvents("), "helper exported");
  assert.ok(api.includes('Authorization: `Bearer ${getToken() ?? ""}`'), "SSE fetch sends auth header");
  assert.ok(api.includes("getReader()") && api.includes("TextDecoder"), "SSE stream is parsed");
  assert.ok(main.includes("subscribeEvents("), "main uses helper");
  assert.ok(board.includes("subscribeEvents("), "board uses helper");
  assert.doesNotMatch(main, /EventSource/);
  assert.doesNotMatch(board, /EventSource/);
  assert.doesNotMatch(main + board, /\/api\/events\?t=/);
});

test("board TV links carry the code in the fragment, not the query", () => {
  assert.ok(settings.includes("/board#t="), "Settings builds a fragment link");
  assert.doesNotMatch(settings, /\/board\?t=/);
  assert.ok(board.includes("window.location.hash"), "Board reads the fragment code");
});
