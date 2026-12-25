// C4 helpers: offline farm sketch geometry and the row/tree plot view.
import type { Asset } from "./api";

export type Ring = [number, number][]; // [lng, lat]
export interface GeoPoint {
  lat: number;
  lon: number;
}

/** A ring from a GeoJSON polygon, given as text or as the object a phone sync stores. */
function parseRing(value: unknown): Ring {
  let parsed: unknown = value;
  if (typeof value === "string") {
    if (!value) return [];
    try {
      parsed = JSON.parse(value);
    } catch {
      return [];
    }
  }
  if (!parsed || typeof parsed !== "object") return [];
  const geo = parsed as { coordinates?: unknown };
  const raw = Array.isArray(geo.coordinates) ? (geo.coordinates[0] ?? geo.coordinates) : parsed;
  if (!Array.isArray(raw)) return [];
  return raw
    .filter((p): p is number[] => Array.isArray(p) && p.length >= 2)
    .map((p) => [Number(p[0]), Number(p[1])] as [number, number])
    .filter(([x, y]) => Number.isFinite(x) && Number.isFinite(y));
}

function detailsOf(a: Asset): Record<string, unknown> {
  return (a.details ?? {}) as Record<string, unknown>;
}

function objectField(details: Record<string, unknown>, key: string): Record<string, unknown> {
  const v = details[key];
  return v && typeof v === "object" && !Array.isArray(v) ? (v as Record<string, unknown>) : {};
}

/** Saved field/pond polygon from details.field or details.water (GeoJSON lng,lat ring). */
export function polygonOf(a: Asset): Ring {
  const d = detailsOf(a);
  const field = objectField(d, "field");
  const water = objectField(d, "water");
  // The demo seed writes polygonJson text; a phone sync stores the same outline as
  // an object under field.polygon / water.polygon (api/app/services/sync_map.py).
  for (const raw of [field.polygonJson, field.polygon, water.polygonJson, water.polygon, d.polygonJson, d.polygon]) {
    const ring = parseRing(raw);
    if (ring.length >= 3) return ring;
  }
  return [];
}

export function centroidOfRing(ring: Ring): GeoPoint | null {
  if (ring.length < 3) return null;
  let area = 0;
  let cx = 0;
  let cy = 0;
  for (let i = 0; i < ring.length; i += 1) {
    const [x0, y0] = ring[i];
    const [x1, y1] = ring[(i + 1) % ring.length];
    const cross = x0 * y1 - x1 * y0;
    area += cross;
    cx += (x0 + x1) * cross;
    cy += (y0 + y1) * cross;
  }
  if (Math.abs(area) < 1e-12) {
    const n = ring.length;
    return { lon: ring.reduce((s, p) => s + p[0], 0) / n, lat: ring.reduce((s, p) => s + p[1], 0) / n };
  }
  return { lon: cx / (3 * area), lat: cy / (3 * area) };
}

/** A point saved on the item, or the middle of its field polygon. */
export function assetPoint(a: Asset): GeoPoint | null {
  if (a.lat != null && a.lon != null && Number.isFinite(a.lat) && Number.isFinite(a.lon)) {
    return { lat: a.lat, lon: a.lon };
  }
  const ring = polygonOf(a);
  return ring.length >= 3 ? centroidOfRing(ring) : null;
}

function ringCenter(ring: Ring): GeoPoint {
  const c = centroidOfRing(ring);
  if (c) return c;
  const n = Math.max(1, ring.length);
  return { lon: ring.reduce((s, p) => s + p[0], 0) / n, lat: ring.reduce((s, p) => s + p[1], 0) / n };
}

/** Where an item sits on the farm sketch: its point, its place polygon, or its parent place. */
export function itemTarget(a: Asset, all: Asset[]): GeoPoint | null {
  const own = assetPoint(a);
  if (own) return own;
  if (a.area_id) {
    const peers = all.filter((x) => x.id !== a.id && x.area_id === a.area_id);
    const rings = peers.map(polygonOf).filter((r) => r.length >= 3);
    if (rings.length) {
      const centers = rings.map(ringCenter);
      return {
        lat: centers.reduce((s, p) => s + p.lat, 0) / centers.length,
        lon: centers.reduce((s, p) => s + p.lon, 0) / centers.length,
      };
    }
    const pts = peers.map(assetPoint).filter((p): p is GeoPoint => Boolean(p));
    if (pts.length) {
      return {
        lat: pts.reduce((s, p) => s + p.lat, 0) / pts.length,
        lon: pts.reduce((s, p) => s + p.lon, 0) / pts.length,
      };
    }
  }
  if (a.parent_id) {
    const parent = all.find((x) => x.id === a.parent_id);
    if (parent) return itemTarget(parent, all);
  }
  return null;
}

export interface Projector {
  x: (lon: number) => number;
  y: (lat: number) => number;
}

/** Fit farm points into a friendly fixed viewBox without stretching the farm. */
export function makeProjector(points: GeoPoint[], width = 600, height = 360, pad = 34): Projector {
  if (!points.length) {
    return { x: () => width / 2, y: () => height / 2 };
  }
  const lats = points.map((p) => p.lat);
  const lons = points.map((p) => p.lon);
  const minLat = Math.min(...lats);
  const maxLat = Math.max(...lats);
  const minLon = Math.min(...lons);
  const maxLon = Math.max(...lons);
  const midLat = (minLat + maxLat) / 2;
  const kx = Math.max(0.2, Math.cos((midLat * Math.PI) / 180));
  const hasX = maxLon - minLon > 1e-9;
  const hasY = maxLat - minLat > 1e-9;
  if (!hasX && !hasY) return { x: () => width / 2, y: () => height / 2 };
  const rangeX = Math.max(1e-9, (maxLon - minLon) * kx);
  const rangeY = Math.max(1e-9, maxLat - minLat);
  const scale = Math.min(
    hasX ? (width - pad * 2) / rangeX : Number.POSITIVE_INFINITY,
    hasY ? (height - pad * 2) / rangeY : Number.POSITIVE_INFINITY,
  );
  const drawW = hasX ? rangeX * scale : 0;
  const drawH = hasY ? rangeY * scale : 0;
  const offX = (width - drawW) / 2;
  const offY = (height - drawH) / 2;
  return {
    x: (lon) => (hasX ? offX + (lon - minLon) * kx * scale : width / 2),
    y: (lat) => (hasY ? offY + (maxLat - lat) * scale : height / 2),
  };
}

function firstNumber(v: unknown): number | null {
  if (typeof v === "number" && Number.isFinite(v)) return v;
  if (typeof v === "string") {
    const m = v.match(/-?\d+(?:\.\d+)?/);
    if (m) {
      const n = Number(m[0]);
      if (Number.isFinite(n)) return n;
    }
  }
  return null;
}

export function rowOf(a: Asset): number | null {
  const d = detailsOf(a);
  const plant = objectField(d, "plant");
  for (const v of [plant.row, d.row]) {
    const n = firstNumber(v);
    if (n != null) return n;
  }
  const pos = [plant.position, d.position].map((v) => (typeof v === "string" ? v : "")).join(" ");
  const m = pos.match(/(?:row|แถว)\s*#?\s*(\d+)/i);
  return m ? Number(m[1]) : null;
}

export function treeNoOf(a: Asset): number | null {
  const d = detailsOf(a);
  const plant = objectField(d, "plant");
  for (const v of [plant.tree_no, plant.treeNo, d.tree_no, d.treeNo, plant.tree, d.tree]) {
    const n = firstNumber(v);
    if (n != null) return n;
  }
  const pos = [plant.position, d.position].map((v) => (typeof v === "string" ? v : "")).join(" ");
  const m = pos.match(/(?:tree|no\.?|ต้นที่|ต้น)\s*#?\s*(\d+)/i);
  return m ? Number(m[1]) : null;
}

export interface PlotDot {
  id: string;
  x: number;
  y: number;
  row: number | null;
  tree: number | null;
}

/** Rows and trees as dots; falls back to a compact grid when rows are not filled in. */
export function plotLayout(plants: Asset[], width = 600, height = 320, pad = 28): PlotDot[] {
  const n = plants.length;
  if (!n) return [];
  const withRows = plants.some((p) => rowOf(p) != null);
  interface Cell {
    asset: Asset;
    row: number;
    tree: number;
    col: number;
  }
  const rows: Cell[][] = [];
  if (withRows) {
    const byRow = new Map<number, Asset[]>();
    let fallbackRow = 1;
    for (const p of plants) {
      let r = rowOf(p);
      if (r == null) r = fallbackRow++;
      const list = byRow.get(r) ?? [];
      list.push(p);
      byRow.set(r, list);
    }
    const rowKeys = [...byRow.keys()].sort((a, b) => a - b);
    rowKeys.forEach((r, ri) => {
      const list = [...(byRow.get(r) ?? [])];
      list.sort((a, b) => (treeNoOf(a) ?? 1e9) - (treeNoOf(b) ?? 1e9));
      rows[ri] = list.map((asset, ci) => ({
        asset,
        row: r,
        tree: treeNoOf(asset) ?? ci + 1,
        col: ci,
      }));
    });
  } else {
    const cols = Math.min(25, Math.max(1, Math.ceil(Math.sqrt(n * 1.8))));
    for (let i = 0; i < n; i += 1) {
      const ri = Math.floor(i / cols);
      if (!rows[ri]) rows[ri] = [];
      rows[ri].push({ asset: plants[i], row: ri + 1, tree: i + 1, col: i % cols });
    }
  }
  const rowCount = rows.length;
  const maxCols = Math.max(1, ...rows.map((r) => r.length));
  const innerW = width - pad * 2;
  const innerH = height - pad * 2;
  const dots: PlotDot[] = [];
  rows.forEach((cells, ri) => {
    const y = rowCount === 1 ? height / 2 : pad + (ri / (rowCount - 1)) * innerH;
    cells.forEach((cell) => {
      const x = maxCols === 1 ? width / 2 : pad + (cell.col / (maxCols - 1)) * innerW;
      dots.push({
        id: cell.asset.id,
        x,
        y,
        row: rowOf(cell.asset),
        tree: treeNoOf(cell.asset),
      });
    });
  });
  return dots;
}

/** Find a plant by name, code, row or tree number. */
export function filterPlants(plants: Asset[], query: string, lang: "en" | "th"): Asset[] {
  const q = query.trim().toLowerCase();
  if (!q) return [];
  const hay = (a: Asset) => {
    const row = rowOf(a);
    const tree = treeNoOf(a);
    const d = detailsOf(a);
    const plant = objectField(d, "plant");
    const pos = [plant.position, d.position, d.notes].filter((v) => typeof v === "string").join(" ");
    return [
      a.name,
      a.name_th ?? "",
      a.code,
      row != null ? `row ${row} แถว ${row}` : "",
      tree != null ? `tree ${tree} tree no ${tree} ต้นที่ ${tree}` : "",
      pos,
    ]
      .join(" ")
      .toLowerCase();
  };
  return plants
    .filter((a) => hay(a).includes(q))
    .sort((a, b) => {
      const ar = rowOf(a) ?? 1e9;
      const br = rowOf(b) ?? 1e9;
      if (ar !== br) return ar - br;
      const at = treeNoOf(a) ?? 1e9;
      const bt = treeNoOf(b) ?? 1e9;
      if (at !== bt) return at - bt;
      return (lang === "th" ? a.name_th || a.name : a.name).localeCompare(lang === "th" ? b.name_th || b.name : b.name);
    });
}
