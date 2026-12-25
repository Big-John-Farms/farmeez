// W29-BF: big farms have more than the API's 1000-row page. Asset pickers and
// lookups walk every page, and the server orders pages by a stable key.
import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { join } from "node:path";
import { fetchAllPages } from "../src/lib/paging.ts";

test("paging follows offsets past 1000 and returns every row in order", async () => {
  const rows = Array.from({ length: 1006 }, (_, i) => ({ id: `a${i}` }));
  const calls = [];
  const got = await fetchAllPages(async (offset, limit) => {
    calls.push([offset, limit]);
    return rows.slice(offset, offset + limit);
  });
  assert.deepEqual(got, rows);
  assert.deepEqual(calls, [[0, 1000], [1000, 1000]]);
});

test("a full last page is followed by an empty page so 1000 rows is not mistaken for the end", async () => {
  const rows = Array.from({ length: 1000 }, (_, i) => i);
  const calls = [];
  const got = await fetchAllPages(async (offset, limit) => {
    calls.push(offset);
    return rows.slice(offset, offset + limit);
  });
  assert.equal(got.length, 1000);
  assert.deepEqual(calls, [0, 1000]);
});

test("a failed later page rejects instead of returning a truncated list", async () => {
  await assert.rejects(
    fetchAllPages(async (offset) => {
      if (offset > 0) throw new Error("page two failed");
      return Array.from({ length: 1000 }, (_, i) => i);
    }),
    /page two failed/,
  );
});

test("every core asset picker and lookup uses the paged asset helper", () => {
  const root = join(process.cwd(), "src");
  const files = [
    "pages/Calendar.tsx",
    "pages/CropPlan.tsx",
    "pages/Holds.tsx",
    "pages/Items.tsx",
    "pages/Logs.tsx",
    "pages/Map.tsx",
    "pages/Overview.tsx",
    "pages/Sales.tsx",
    "pages/Sensors.tsx",
    "pages/Stock.tsx",
    "ui/ItemLocator.tsx",
    "ui/TaskPanel.tsx",
  ];
  for (const file of files) {
    const src = readFileSync(join(root, file), "utf8");
    assert.ok(src.includes("fetchAllAssets("), `${file} loads all asset pages`);
    const direct = [...src.matchAll(/api<[^>]*>\(\s*["'`]\/api\/assets(?:\?[^"'`]*)?["'`]\s*\)/g)];
    assert.deepEqual(direct.map((m) => m[0]), [], `${file} has no capped direct asset list call`);
  }
  const api = readFileSync(join(root, "lib", "api.ts"), "utf8");
  assert.ok(api.includes('q.set("limit", String(limit))') && api.includes('q.set("offset", String(offset))'), "apiAll sends limit and offset");
  assert.ok(api.includes('return apiAll<Asset>("/api/assets", params)'), "fetchAllAssets pages the asset endpoint");
});
