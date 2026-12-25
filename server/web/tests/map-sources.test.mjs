import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const root = join(dirname(fileURLToPath(import.meta.url)), "..");
const read = (p) => readFileSync(join(root, p), "utf8");

test("the map pages use no external tile provider", () => {
  const sources = read("src/pages/Map.tsx") + read("src/pages/Board.tsx");
  // docs/DATA_SOURCES.md: no OSM or Esri tiles; the farm's own drawing works offline.
  assert.doesNotMatch(sources, /tileLayer\s*\(/);
  assert.doesNotMatch(sources, /tile\.openstreetmap\.org/);
  assert.doesNotMatch(sources, /arcgisonline\.com/);
  assert.doesNotMatch(sources, /https?:\/\/[^"'`\s]*\{[^}]*\}[^"'`\s]*\.png/);
});

test("the map page keeps its offline grid background", () => {
  assert.match(read("src/pages/Map.tsx"), /className="map-canvas"/);
  assert.match(read("src/style.css"), /\.map-canvas[^}]*background-image/);
});

test("the map waits for fields and settings before fitting, and names its pin", () => {
  const map = read("src/pages/Map.tsx");
  assert.match(map, /assets\.data !== null && settings\.data !== null/, "fits only after fields and settings are both loaded");
  assert.match(map, /title: s\.farmPin/, "the farm pin has an accessible name");
});
