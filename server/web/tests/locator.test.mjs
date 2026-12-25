// C4: farm sketch geometry and the plant row/tree plot finder (run with node --experimental-strip-types --test).
import { test } from "node:test";
import assert from "node:assert/strict";
import {
  assetPoint,
  centroidOfRing,
  filterPlants,
  itemTarget,
  makeProjector,
  plotLayout,
  polygonOf,
  rowOf,
  treeNoOf,
} from "../src/lib/locator.ts";

const square = JSON.stringify({ type: "Polygon", coordinates: [[[99.0, 14.0], [99.01, 14.0], [99.01, 14.01], [99.0, 14.01], [99.0, 14.0]]] });

function asset(extra = {}) {
  return {
    id: "a1",
    code: "PL-0001",
    type: "plant",
    name: "Mango tree",
    name_th: "มะม่วง",
    area_id: null,
    parent_id: null,
    photo_id: null,
    details: {},
    status: "active",
    ...extra,
  };
}

test("polygon, point and item target read saved farm geometry", () => {
  const field = asset({ id: "f1", type: "land", name: "North Field", area_id: "area_x", details: { field: { polygonJson: square } } });
  assert.equal(polygonOf(field).length, 5);
  const c = centroidOfRing(polygonOf(field));
  assert.ok(Math.abs(c.lon - 99.005) < 1e-6 && Math.abs(c.lat - 14.005) < 1e-6);
  assert.ok(assetPoint(field));

  const planted = asset({ id: "t1", details: { if: {}, plant: { row: 4, tree_no: 12 } }, lat: 14.002, lon: 99.002 });
  assert.deepEqual(itemTarget(planted, [planted]), { lat: 14.002, lon: 99.002 });

  const inPlace = asset({ id: "t2", area_id: "area_x", details: { plant: { row: "4", tree_no: "12", position: "Row 4, tree 12" } } });
  const target = itemTarget(inPlace, [inPlace, field]);
  assert.ok(target && Math.abs(target.lon - 99.005) < 1e-6);
  assert.equal(rowOf(inPlace), 4);
  assert.equal(treeNoOf(inPlace), 12);

  const child = asset({ id: "kid", type: "animal", parent_id: "f1", name: "Kid" });
  assert.ok(itemTarget(child, [child, field]));
  const nowhere = asset({ id: "nowhere", name: "Unknown" });
  assert.equal(itemTarget(nowhere, [nowhere]), null);
});

test("projector fits farm points inside the sketch without stretching", () => {
  const pts = [
    { lat: 14.0, lon: 99.0 },
    { lat: 14.01, lon: 99.0 },
    { lat: 14.0, lon: 99.01 },
  ];
  const p = makeProjector(pts, 600, 360, 34);
  for (const pt of pts) {
    const x = p.x(pt.lon);
    const y = p.y(pt.lat);
    assert.ok(x >= 33 && x <= 567, `x ${x}`);
    assert.ok(y >= 33 && y <= 327, `y ${y}`);
  }
  const one = makeProjector([{ lat: 14, lon: 99 }], 600, 360, 34);
  assert.ok(Math.abs(one.x(99) - 300) < 0.01 && Math.abs(one.y(14) - 180) < 0.01);
});

test("plot view lays out 1,000 trees by row and tree number", () => {
  const trees = [];
  for (let r = 1; r <= 25; r += 1) {
    for (let t = 1; t <= 40; t += 1) {
      trees.push(
        asset({
          id: `tree-${r}-${t}`,
          code: `PL-${String((r - 1) * 40 + t).padStart(4, "0")}`,
          name: `Mango tree ${r}-${t}`,
          details: { plant: { row: r, tree_no: t } },
        }),
      );
    }
  }
  const t0 = Date.now();
  const dots = plotLayout(trees, 600, 320, 28);
  const ms = Date.now() - t0;
  assert.equal(dots.length, 1000);
  assert.ok(ms < 500, `layout took ${ms}ms`);
  for (const d of dots) {
    assert.ok(d.x >= 27 && d.x <= 573 && d.y >= 27 && d.y <= 293, `dot out of bounds ${d.x},${d.y}`);
  }
  assert.ok(new Set(dots.map((d) => `${Math.round(d.x)},${Math.round(d.y)}`)).size > 900);
  const firstRow = dots.filter((d) => d.row === 1);
  assert.equal(firstRow.length, 40);
  assert.ok(firstRow.every((d) => Math.abs(d.y - firstRow[0].y) < 0.01));
});

test("plant finder matches name, code, row and tree number", () => {
  const trees = [
    asset({ id: "t1", code: "PL-0012", name: "Mango tree", name_th: "มะม่วง", details: { plant: { row: 4, tree_no: 12 } } }),
    asset({ id: "t2", code: "PL-0099", name: "Longan tree", name_th: "ลำไย", details: { plant: { row: 8, tree_no: 3 } } }),
  ];
  assert.deepEqual(filterPlants(trees, "mango", "en").map((a) => a.id), ["t1"]);
  assert.deepEqual(filterPlants(trees, "PL-0099", "en").map((a) => a.id), ["t2"]);
  assert.deepEqual(filterPlants(trees, "tree 12", "en").map((a) => a.id), ["t1"]);
  assert.deepEqual(filterPlants(trees, "row 8", "en").map((a) => a.id), ["t2"]);
  assert.deepEqual(filterPlants(trees, "มะม่วง", "th").map((a) => a.id), ["t1"]);
  assert.deepEqual(filterPlants(trees, "  ", "en"), []);
});

test("a phone outline is read as an object or as text, for field, water and top level", () => {
  const ring = [[99.0, 14.0], [99.01, 14.0], [99.01, 14.01], [99.0, 14.01], [99.0, 14.0]];
  const obj = { type: "Polygon", coordinates: [ring] };
  for (const details of [
    { field: { polygon: obj } },
    { field: { polygon: JSON.stringify(obj) } },
    { water: { polygon: obj } },
    { water: { polygon: JSON.stringify(obj) } },
    { polygon: obj },
    { polygon: JSON.stringify(obj) },
  ]) {
    assert.equal(polygonOf(asset({ details })).length, 5, JSON.stringify(details).slice(0, 70));
  }
});
