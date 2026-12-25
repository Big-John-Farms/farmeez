// D23 worker item permissions (web UI): non-managers cannot create or edit
// items, add an item photo, or archive; they get a limited condition+notes
// panel whose PATCH body carries only those two keys.
import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { join } from "node:path";

const ROOT = join(process.cwd(), "src");
const items = readFileSync(join(ROOT, "pages", "Items.tsx"), "utf8") + readFileSync(join(ROOT, "pages", "ItemDetail.tsx"), "utf8");
const i18n = readFileSync(join(ROOT, "lib", "i18n.tsx"), "utf8");

function sliceBetween(src, startMarker, endMarker) {
  const start = src.indexOf(startMarker);
  assert.ok(start >= 0, `start marker not found: ${startMarker}`);
  const end = src.indexOf(endMarker, start);
  assert.ok(end > start, `end marker not found after: ${startMarker}`);
  return src.slice(start, end);
}

test("items list hides New item for non-managers but keeps search/select/print", () => {
  const list = sliceBetween(items, "export function Items(", "export function CodeRedirect()");
  assert.match(list, /const manager = isManager\(user\)/, "Items gates on isManager(user)");
  assert.match(list, /\{manager && \(\s*<Link className="btn" to="\/items\/new">/, "header New item link is manager-gated");
  assert.match(list, /action=\{manager \? <Link className="btn" to="\/items\/new">/, "empty-state add action is manager-gated");
  assert.ok(list.includes("type=\"search\"") && list.includes("openPdf(`/api/labels.pdf?"), "search and label printing stay visible");
});

test("ItemNew is manager-only and does not render the form for non-managers", () => {
  const form = sliceBetween(items, "export function ItemNew()", "// C2 helpers:");
  assert.match(form, /if \(!manager\) \{[\s\S]*?s\.noPermission[\s\S]*?s\.itemManagerOnly/, "non-managers get a no-permission state");
  assert.ok(form.indexOf("if (!manager)") < form.indexOf("<form"), "gate renders before the form element");
  assert.match(form, /if \(!id \|\| !manager\) return;/, "edit load is skipped for non-managers");
});

test("item detail hides asset photo, edit link and archive for workers; managers keep them", () => {
  const detail = sliceBetween(items, "export function ItemDetail()", "// workers may update");
  assert.match(detail, /\{manager && \(\s*<PhotoInput[\s\S]*?label=\{s\.addPhoto\}/, "asset Add photo is manager-gated");
  assert.match(detail, /\{manager && \(\s*<Link className="btn secondary" to=\{`\/items\/\$\{a\.id\}\/edit`\}>/, "Edit link is manager-gated");
  assert.match(detail, /\{isManager\(user\) && a\.status === "active"/, "archive stays manager-gated");
  assert.match(detail, /\{!manager && <WorkerUpdatePanel/, "worker limited panel renders for non-managers");
});

test("worker panel sends only condition and notes, preserving the current condition", () => {
  const panel = sliceBetween(items, "function WorkerUpdatePanel(", "const LOG_CHOICES = {");
  assert.match(panel, /method: "PATCH"/, "worker panel PATCHes the item");
  assert.match(panel, /body: \{ condition, notes: notes \|\| null \}/, "body carries only condition and notes");
  assert.doesNotMatch(panel, /name_th|area_id|parent_id|photo_id|details|status/, "panel never sends identity, place, photo or archive fields");
  assert.match(panel, /useState\(\(\) => defaultCondition\(asset\.condition\)\)/, "condition starts at the current value");
  assert.match(panel, /useState\(asset\.notes \?\? ""\)/, "notes start at the current notes");
  assert.ok(panel.includes("onSaved()") && panel.includes("s.saved"), "save reloads the item and shows success");
  assert.ok(panel.includes("setErr("), "save failures surface an error");
  const consts = sliceBetween(items, "const ASSET_CONDITIONS", "function defaultCondition");
  for (const v of ["HEALTHY", "ATTENTION", "MAINTENANCE_DUE"]) {
    assert.ok(consts.includes(`"${v}"`), `condition value ${v} is offered`);
  }
});

test("new worker strings exist in EN and TH, with Thai lines marked TH-REVIEW", () => {
  for (const key of ["noPermission", "itemManagerOnly", "condition", "conditionHealthy", "conditionAttention", "conditionMaintenanceDue", "workerUpdateTitle"]) {
    const enLine = i18n.match(new RegExp(`^  ${key}: ".+",?$`, "m"));
    const thLine = i18n.match(new RegExp(`^  ${key}: ".+",? // TH-REVIEW$`, "m"));
    assert.ok(enLine, `en has ${key}`);
    assert.ok(thLine, `th has ${key} marked TH-REVIEW`);
  }
});

test("item QR image uses authenticated fetch, not a token URL", () => {
  assert.ok(items.includes("useAssetQr("), "ItemDetail uses the QR blob hook");
  assert.ok(items.includes("Authorization: `Bearer ${getToken() ?? \"\"}`"), "QR fetch sends auth header");
  assert.ok(items.includes("URL.createObjectURL(blob)") && items.includes("URL.revokeObjectURL"), "object URL is created and revoked");
  assert.doesNotMatch(items, /qr\.svg\?t=/);
});
