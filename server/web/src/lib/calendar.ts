// HC7 calendar helpers: a Monday-first month grid, task grouping and the
// planned dates that Go stores in item details.

export function isoDay(d: Date): string {
  const pad = (n: number) => String(n).padStart(2, "0");
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
}

export function parseDay(day: string): Date {
  const [y, m, d] = day.split("-").map(Number);
  return new Date(y, m - 1, d);
}

/** Six weeks of days for the month, starting on Monday (weeks may spill over). */
export function monthGrid(year: number, month: number): string[] {
  const first = new Date(year, month, 1);
  const start = new Date(first);
  start.setDate(first.getDate() - ((first.getDay() + 6) % 7));
  return Array.from({ length: 42 }, (_, i) => {
    const d = new Date(start);
    d.setDate(start.getDate() + i);
    return isoDay(d);
  });
}

export function addDays(day: string, n: number): string {
  const d = parseDay(day);
  d.setDate(d.getDate() + n);
  return isoDay(d);
}

/** The Monday-first week that holds `day`. */
export function weekDays(day: string): string[] {
  const d = parseDay(day);
  const monday = addDays(day, -((d.getDay() + 6) % 7));
  return Array.from({ length: 7 }, (_, i) => addDays(monday, i));
}

export function groupTasks<T extends { due_date: string | null; status: string }>(
  tasks: T[],
  today: string,
): { late: T[]; today: T[]; upcoming: T[]; done: T[] } {
  const out = { late: [] as T[], today: [] as T[], upcoming: [] as T[], done: [] as T[] };
  for (const t of tasks) {
    if (t.status === "done") out.done.push(t);
    else if (!t.due_date || t.due_date > today) out.upcoming.push(t);
    else if (t.due_date === today) out.today.push(t);
    else out.late.push(t);
  }
  return out;
}

// Go syncs these detail keys (sync_map.py assetDetails); each is a date string.
export const PLANNED_KEYS = ["expected_harvest_date", "expected_birth_date", "expected_butcher_date", "next_service_date"] as const;

export interface PlannedDate {
  day: string;
  key: (typeof PLANNED_KEYS)[number];
  assetId: string;
  assetName: string;
  assetNameTh: string | null;
}

/** Flatten details (they are nested by item type) and keep the planned dates. */
export function plannedDates(
  assets: { id: string; name: string; name_th?: string | null; details: Record<string, unknown> }[],
): PlannedDate[] {
  const out: PlannedDate[] = [];
  for (const a of assets) {
    const flat: [string, unknown][] = [];
    for (const [k, v] of Object.entries(a.details ?? {})) {
      if (v && typeof v === "object" && !Array.isArray(v)) flat.push(...Object.entries(v as Record<string, unknown>));
      else flat.push([k, v]);
    }
    for (const [k, v] of flat) {
      if (!PLANNED_KEYS.includes(k as (typeof PLANNED_KEYS)[number]) || typeof v !== "string") continue;
      if (!/^\d{4}-\d{2}-\d{2}/.test(v)) continue;
      out.push({ day: v.slice(0, 10), key: k as PlannedDate["key"], assetId: a.id, assetName: a.name, assetNameTh: a.name_th ?? null });
    }
  }
  return out.sort((x, y) => x.day.localeCompare(y.day));
}
