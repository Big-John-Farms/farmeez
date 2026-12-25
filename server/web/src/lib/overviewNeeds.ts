// The Overview page's rules, kept out of the screen so the node test runner can
// check them (it strips types but cannot load .tsx).
//
// "Needs you now" is ranked in the owner's order: a safety alarm first, then an
// overdue hold, records to check, expired or low stock, late jobs, unsent phones and backup
// trouble. A number that is not known yet is null and the screen says so; it is
// never shown as 0.

export type NeedKind = "alarm" | "hold" | "review" | "expiry" | "lowStock" | "lateJob" | "phone" | "backup";

/** The owner's order, most urgent first. */
export const NEED_ORDER: NeedKind[] = ["alarm", "hold", "review", "expiry", "lowStock", "lateJob", "phone", "backup"];

export function needRank(kind: NeedKind): number {
  const i = NEED_ORDER.indexOf(kind);
  return i < 0 ? NEED_ORDER.length : i;
}

/** Sort by the order above; rows of one kind keep the order they came in. */
export function sortNeeds<T extends { kind: NeedKind }>(rows: T[]): T[] {
  return rows
    .map((row, i) => ({ row, i }))
    .sort((a, b) => needRank(a.row.kind) - needRank(b.row.kind) || a.i - b.i)
    .map((x) => x.row);
}

/** Days from one YYYY-MM-DD day to another, counted in whole days, no time zone. */
export function daysBetween(from: string, to: string): number {
  const day = (iso: string) => {
    const [y, m, d] = iso.slice(0, 10).split("-").map(Number);
    return Date.UTC(y, m - 1, d);
  };
  return Math.round((day(to) - day(from)) / 86_400_000);
}

export interface HoldRow {
  id: string;
  asset_id: string;
  asset_name: string;
  asset_code?: string;
  product_name: string;
  release_date: string | null;
  status: "active" | "unknown" | "due_review" | "released";
  blocking: boolean;
  days_left: number | null;
}

export interface OverdueHold extends HoldRow {
  /** Days past the release date; null when the hold has no date. */
  days_over: number | null;
}

/** Holds that still block and are at or past their date, or have no date: a person must look. */
export function overdueHolds(holds: HoldRow[], today: string): OverdueHold[] {
  return holds
    .filter((h) => h.blocking && h.status !== "released")
    .map((h) => ({ ...h, days_over: h.release_date ? daysBetween(h.release_date, today) : null }))
    .filter((h) => h.days_over === null || h.days_over >= 0)
    .sort((a, b) => (b.days_over ?? 9999) - (a.days_over ?? 9999));
}

export interface PhoneRow {
  id?: string;
  user_id?: string;
  name: string | null;
  platform: string | null;
  last_seen_at: string | null;
  revoked_at: string | null;
  paired_at?: string;
}

/** Phones (not TVs, not revoked) not heard from for `days` days: their records may be stuck on them. */
export function stalePhones<T extends PhoneRow>(phones: T[], now: Date, days = 3): T[] {
  return phones
    .filter((p) => !p.revoked_at && p.platform !== "tv")
    .filter((p) => {
      const last = p.last_seen_at ?? p.paired_at ?? null;
      if (!last) return false;
      return now.getTime() - Date.parse(last) >= days * 86_400_000;
    })
    .sort((a, b) => Date.parse(a.last_seen_at ?? a.paired_at ?? "") - Date.parse(b.last_seen_at ?? b.paired_at ?? ""));
}

export interface HarvestItem {
  id: string;
  name: string;
  type: string;
  status?: string;
  deleted_at?: string | null;
  details?: Record<string, unknown> | null;
}

/** The type block of an item's details, merged over the flat keys (same rule as the Hub). */
export function itemDetails(details?: Record<string, unknown> | null): Record<string, unknown> {
  const raw = details ?? {};
  for (const key of ["animal", "plant", "water", "equipment", "inventory", "field"]) {
    const block = raw[key];
    if (block && typeof block === "object" && !Array.isArray(block)) {
      return { ...raw, ...(block as Record<string, unknown>) };
    }
  }
  return raw;
}

export interface NextHarvest<T> {
  item: T;
  date: string;
  days: number;
}

/** The next expected harvest: the earliest expected date that is not already past. */
export function nextHarvest<T extends HarvestItem>(items: T[], today: string): NextHarvest<T> | null {
  let best: NextHarvest<T> | null = null;
  for (const item of items) {
    if (item.deleted_at || (item.status && item.status !== "active")) continue;
    const raw = itemDetails(item.details).expected_harvest_date;
    if (typeof raw !== "string" || !/^\d{4}-\d{2}-\d{2}/.test(raw)) continue;
    const date = raw.slice(0, 10);
    const days = daysBetween(today, date);
    if (days < 0) continue;
    if (!best || date < best.date || (date === best.date && item.name < best.item.name)) best = { item, date, days };
  }
  return best;
}
