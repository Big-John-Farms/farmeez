// Item edit form: every item type in the type picker must have a detail-field
// list, especially inventory (stock items). Regression for the blank /items/<id>/edit page
// and for inventory fields saving under the snake_case keys the stock service reads.
import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { join } from "node:path";

const ROOT = join(process.cwd(), "src");
const items = readFileSync(join(ROOT, "pages", "Items.tsx"), "utf8") + readFileSync(join(ROOT, "pages", "ItemDetail.tsx"), "utf8");
const i18n = readFileSync(join(ROOT, "lib", "i18n.tsx"), "utf8");

function objectBody(src, name) {
  const m = src.match(new RegExp(`const\\s+${name}\\b[^=]*=\\s*\\{([\\s\\S]*?)\\n\\};`));
  assert.ok(m, `${name} not found`);
  return m[1];
}

test("every item type in the form has a DETAIL_FIELDS list, including inventory", () => {
  const tm = items.match(/const TYPES = \[([^\]]+)\]/);
  assert.ok(tm, "TYPES list not found in Items.tsx");
  const types = [...tm[1].matchAll(/"([^"]+)"/g)].map((m) => m[1]);
  assert.ok(types.includes("inventory"), "inventory is missing from the item type picker");
  const df = i18n.match(/export const DETAIL_FIELDS:[^=]+=\s*\{([\s\S]*?)\n\};/);
  assert.ok(df, "DETAIL_FIELDS not found in i18n.tsx");
  const keys = [...df[1].matchAll(/^\s*(\w+):\s*\[/gm)].map((m) => m[1]);
  const missing = types.filter((t) => !keys.includes(t));
  assert.deepEqual(missing, [], `types with no detail form fields: ${missing.join(", ")}`);
  assert.ok(keys.includes("inventory"), "inventory needs its detail form fields");
});

test("inventory form labels save as the snake_case keys the stock service reads", () => {
  const keyBody = objectBody(items, "DETAIL_KEY_ALIAS");
  const labelBody = objectBody(items, "DETAIL_LABEL_ALIAS");
  for (const [form, stored] of [
    ["unitCost", "unit_cost"],
    ["minimumStock", "minimum_stock"],
    ["bagSize", "bag_size"],
    ["expiryDate", "expiry_date"],
  ]) {
    assert.match(keyBody, new RegExp(`^\\s*${form}:\\s*"${stored}"`, "m"), `DETAIL_KEY_ALIAS missing ${form} -> ${stored}`);
    assert.doesNotMatch(labelBody, new RegExp(`^\\s*${form}:`, "m"), `${form} must not be in the load-side label alias`);
  }
});
