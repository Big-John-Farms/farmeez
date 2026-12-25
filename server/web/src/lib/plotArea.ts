// Plot area from a drawn outline: the same spherical-excess formula as the Go app (A4).
import type { Ring } from "./locator";

const EARTH_RADIUS_M = 6371008.8;
const RAD = Math.PI / 180;

type Point = [number, number];

function orient(a: Point, b: Point, c: Point): number {
  return (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0]);
}

function onSegment(a: Point, b: Point, p: Point): boolean {
  return (
    Math.min(a[0], b[0]) <= p[0] && p[0] <= Math.max(a[0], b[0]) &&
    Math.min(a[1], b[1]) <= p[1] && p[1] <= Math.max(a[1], b[1])
  );
}

function segmentsCross(a: Point, b: Point, c: Point, d: Point): boolean {
  const d1 = orient(c, d, a);
  const d2 = orient(c, d, b);
  const d3 = orient(a, b, c);
  const d4 = orient(a, b, d);
  if (((d1 > 0 && d2 < 0) || (d1 < 0 && d2 > 0)) && ((d3 > 0 && d4 < 0) || (d3 < 0 && d4 > 0))) return true;
  if (d1 === 0 && onSegment(c, d, a)) return true;
  if (d2 === 0 && onSegment(c, d, b)) return true;
  if (d3 === 0 && onSegment(a, b, c)) return true;
  if (d4 === 0 && onSegment(a, b, d)) return true;
  return false;
}

/** True when two edges that are not neighbours cross (a bow-tie outline). */
function crosses(closed: Point[]): boolean {
  const edges = closed.length - 1;
  for (let i = 0; i < edges; i += 1) {
    for (let j = i + 1; j < edges; j += 1) {
      if (j === i + 1) continue; // neighbours share a point
      if (i === 0 && j === edges - 1) continue; // first and last share the closing point
      if (segmentsCross(closed[i], closed[i + 1], closed[j], closed[j + 1])) return true;
    }
  }
  return false;
}

/** Square meters of a [lng, lat] ring. The ring is closed if it is open; fewer than
 *  three different points or crossing lines give null (no honest number). */
export function ringAreaSquareMeters(ring: Ring): number | null {
  const points = ring.filter((p) => Array.isArray(p) && Number.isFinite(p[0]) && Number.isFinite(p[1])) as Point[];
  if (points.length < 3) return null;
  if (new Set(points.map(([x, y]) => `${x},${y}`)).size < 3) return null;
  const closed: Point[] = [...points];
  const [fx, fy] = closed[0];
  const [lx, ly] = closed[closed.length - 1];
  if (fx !== lx || fy !== ly) closed.push([fx, fy]);
  if (crosses(closed)) return null;
  // All points on one line have no area; the spherical sum would give a tiny
  // made-up number instead of nothing.
  let planar = 0;
  for (let i = 0; i < closed.length - 1; i += 1) {
    const [x1, y1] = closed[i];
    const [x2, y2] = closed[i + 1];
    planar += x1 * y2 - x2 * y1;
  }
  if (Math.abs(planar) < 1e-12) return null;
  let sum = 0;
  for (let i = 0; i < closed.length - 1; i += 1) {
    const [lon1, lat1] = closed[i];
    const [lon2, lat2] = closed[i + 1];
    sum += (lon2 - lon1) * RAD * (2 + Math.sin(lat1 * RAD) + Math.sin(lat2 * RAD));
  }
  return (Math.abs(sum) * EARTH_RADIUS_M * EARTH_RADIUS_M) / 2;
}
