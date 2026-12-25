// Sales & harvest UI (M5.1/I16): harvest credits and simple sales. Static
// checks only: endpoints, payloads, manager gating and the bilingual labels.
import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { join } from "node:path";

const ROOT = join(process.cwd(), "src");
const sales = readFileSync(join(ROOT, "pages", "Sales.tsx"), "utf8");
const shared = sales; // the page carries its own labels now
const consoleShell = readFileSync(join(ROOT, "Console.tsx"), "utf8");
const navShell = readFileSync(join(ROOT, "ui", "Shell.tsx"), "utf8");
const pkg = JSON.parse(readFileSync(join(process.cwd(), "package.json"), "utf8"));

const REQUIRED = [
  "salesTitle", "harvests", "addHarvest", "addSale", "total", "salesTotal", "noPermission",
];

function sliceBetween(src, startMarker, endMarker) {
  const start = src.indexOf(startMarker);
  assert.ok(start >= 0, `start marker not found: ${startMarker}`);
  const end = src.indexOf(endMarker, start);
  assert.ok(end > start, `end marker not found after: ${startMarker}`);
  return src.slice(start, end);
}

function dictKeys(block) {
  return new Set(
    block.split("\n").slice(1)
      .map((line) => line.match(/^\s*([A-Za-z0-9_]+):/)?.[1])
      .filter(Boolean),
  );
}

test("SalesPage is exported and only managers reach the admin page", () => {
  assert.ok(sales.includes("export function SalesPage("), "SalesPage is exported");
  assert.ok(sales.includes("isManager("), "sales.tsx gates on isManager");
  assert.ok(sales.includes("useUser()"), "sales.tsx reads the signed-in user");
  const gate = sliceBetween(sales, "export function SalesPage(", "function SalesAdmin(");
  assert.ok(gate.includes("if (!isManager(user)) return <NoSalesAccess />;"), "non-managers get the no-permission view before any data load");
  assert.ok(gate.includes("return <SalesAdmin />;"), "managers get the admin page");
});

test("harvest and sales endpoints and payloads are used", () => {
  for (const needle of [
    'api<Harvest[]>("/api/harvests")',
    'api<Sale[]>("/api/sales")',
    'api("/api/harvests"',
    'api("/api/sales"',
  ]) assert.ok(sales.includes(needle), `sales.tsx uses ${needle}`);
  for (const field of ["customer", "unit_price", "receipt", "total"]) {
    assert.ok(sales.includes(field), `sale data uses ${field}`);
  }
  const saleBody = sliceBetween(sales, 'api("/api/sales"', "});");
  for (const field of ["harvest_id", "customer", "unit_price", "receipt"]) {
    assert.ok(saleBody.includes(field), `sale request body includes ${field}`);
  }
  assert.ok(saleBody.includes("id: saleId"), "sale request body includes the sender id");
});

test("sale form attaches an optional receipt photo and the details show it", () => {
  assert.ok(readFileSync(join(ROOT, "lib", "extensions.ts"), "utf8").includes("receipt_photo_id?: string | null"), "the Sale type carries the optional photo id");
  const appImport = sales.split("\n").find((line) => line.includes('/lib/app"'));
  assert.ok(appImport, "sales.tsx imports from lib/app");
  for (const name of ["Photo", "PhotoInput"]) {
    assert.ok(new RegExp(`\\b${name}\\b`).test(appImport), `the lib/app import includes ${name}`);
  }
  assert.ok(sales.includes("<PhotoInput onPhoto={setReceiptPhoto}"), "the add-sale form offers a photo input");
  assert.ok(sales.includes("<Photo id={receiptPhoto}"), "the picked photo is previewed in the form");
  const saleBody = sliceBetween(sales, 'api("/api/sales"', "});");
  assert.ok(saleBody.includes("...(receiptPhoto ? { receipt_photo_id: receiptPhoto } : {})"), "the POST body sends the photo id only when set");
  assert.ok(sales.includes("<Photo id={detailSale.receipt_photo_id}"), "the sale details render the saved receipt photo");
  assert.ok(sales.includes("{detailSale.receipt &&"), "the existing receipt text stays in the details");
  for (const key of ["receiptPhoto", "addReceiptPhoto", "removeReceipt"]) {
    assert.ok(sales.includes(`l.${key}`), `sales.tsx reuses the shared ${key} label`);
    assert.ok(sales.includes(`${key}:`), `Sales.tsx defines ${key}`);
  }
});


test("core registers the sales page, nav item and icon", () => {
  assert.ok(consoleShell.includes("LazySales"), "SalesPage is lazy-loaded and routed");
  assert.ok(consoleShell.includes('path="/sales"'), "sales route exists");
  const nav = navShell.split("\n").find((line) => line.includes('to: "/sales"'));
  assert.ok(nav, "sales nav item exists");
  assert.ok(nav.includes('icon: "money"'), "sales nav uses the money icon");
});

test("EN and TH dictionaries define the same labels and Thai drafts are marked", () => {
  assert.match(sales, /const S: Record<"en" \| "th", Record<string, string>> = \{/, "S is the local bilingual dictionary");
  const mainDict = sliceBetween(sales, 'const S: Record<"en" | "th"', "};");
  const en = sliceBetween(mainDict, "  en: {", "  th: {");
  const th = mainDict.slice(mainDict.indexOf("  th: {"));
  const enKeys = dictKeys(en);
  const thKeys = dictKeys(th);
  assert.deepEqual([...enKeys].sort(), [...thKeys].sort(), "EN and TH have the same key set");
  for (const key of REQUIRED) {
    const lines = sales.split("\n").filter((line) => new RegExp(`^\\s*${key}:`).test(line));
    assert.ok(lines.length >= 2, `${key} appears in both languages`);
    assert.ok(enKeys.has(key), `${key} is in EN`);
    assert.ok(thKeys.has(key), `${key} is in TH`);
  }
  assert.ok(th.includes("// TH-REVIEW"), "Thai drafts are marked TH-REVIEW");
});




test("package.json test script runs this file", () => {
  assert.ok(pkg.scripts.test.includes("tests/sales-ui.test.mjs"), "test script includes sales-ui.test.mjs");
});

test("a held harvest shows its state and a disposition, and is never offered for sale", () => {
  const harness = sales.slice(sales.indexOf("const harvestCols"), sales.indexOf("const saleCols"));
  for (const needle of ["h.held", "h.sellable === false", "h.sellable_quantity", "h.disposition", "notSellable"]) {
    assert.ok(harness.includes(needle), `harvest table shows ${needle}`);
  }
  for (const disposition of ["discarded", "kept_apart"]) {
    assert.ok(sales.includes(`markDisposition(h, "${disposition}")`), `${disposition} can be recorded`);
  }
  assert.ok(sales.includes("/api/harvests/${h.id}/disposition"), "the disposition endpoint is called");
  assert.ok(sales.includes("h.sellable !== false"), "the sale form only offers sellable harvests");
  for (const key of ["held", "notSellable", "discard", "keepApart", "dispositionConfirm"]) {
    const lines = sales.split("\n").filter((line) => new RegExp(`^\\s*${key}:`).test(line));
    assert.ok(lines.length >= 2, `${key} is defined in EN and TH`);
  }
});

test("a disposition cannot be saved on Cancel or sent twice, and form ids renew on open", () => {
  const handler = sales.slice(sales.indexOf("const markDisposition"), sales.indexOf("const harvestCols"));
  assert.ok(handler.includes("if (dispositionBusy) return;"), "a second press is blocked while sending");
  assert.ok(handler.includes("if (note === null) return;"), "Cancel on the note box saves nothing");
  assert.ok(handler.includes("setDispositionBusy(h.id)"), "the button is busy during the send");
  for (const marker of [
    "setHarvestId(newId());",
    "setSaleId(newId());",
  ]) {
    assert.ok(sales.includes(marker), `a fresh id is made for each opened form: ${marker}`);
  }
  assert.ok(sales.includes("setHarvestId(newId()); setHf("), "the harvest id renews when its item changes");
  assert.ok(sales.includes("setSaleId(newId()); setSf("), "the sale id renews when its harvest changes");
});

test("the offline tools open safely in a new tab", () => {
  for (const key of ["toolsTitle", "supportChecklist", "shareCard", "toolsHint"]) {
    const lines = sales.split("\n").filter((line) => new RegExp(`^\\s*${key}:`).test(line));
    assert.ok(lines.length >= 2, `${key} is defined in EN and TH`);
  }
  assert.ok(sales.includes('rel="noopener noreferrer"'), "sales links open safely in a new tab");
});

test("what extensions add to the page is drawn", () => {
  for (const part of ["x.tiles", "columnsAdded", "x.actions?.(s)", "x.detail?.(detailSale)", "x.cards"]) {
    assert.ok(sales.includes(part), `the page draws ${part}`);
  }
});

test("the sales table keeps numbers whole and the long lists are paged", () => {
  const css = readFileSync(join(ROOT, "style.css"), "utf8");
  assert.match(css, /\.sales-page \.ui-dt-table td[^}]*white-space:\s*nowrap/, "sales cells never split a number");
  assert.ok(sales.includes('className="sales-page"'), "Sales uses the scoped table styles");
  assert.equal((sales.match(/pageSize=\{10\}/g) || []).length, 2, "harvests and sales show ten rows per page");
  assert.match(css, /html\.large-font \.sales-page \.ui-dt-card\s*\{[^}]*display:\s*flex/, "large text uses cards, not a clipped table");
});

test("a simple sale offers its receipt PDF in the current language", () => {
  assert.ok(sales.includes('openPdf'), "sales.tsx uses the shared PDF opener");
  assert.ok(sales.includes("/api/sales/${s.id}/receipt.pdf?lang=${lang}"), "the receipt endpoint carries the language");
  for (const key of ["receiptPdf"]) {
    const lines = sales.split("\n").filter((line) => new RegExp(`^\\s*${key}:`).test(line));
    assert.ok(lines.length >= 2, `${key} is defined in EN and TH`);
  }
  assert.match(sales, /import \{[^}]*\bopenPdf\b[^}]*\} from "\.\.\/lib\/api";/, "the PDF opener is imported from lib/api");
  assert.ok(sales.includes("// TH-REVIEW"), "new Thai is marked TH-REVIEW");
  assert.ok(!sales.includes("/api/customers"), "the free sales page has no customer list");
});
