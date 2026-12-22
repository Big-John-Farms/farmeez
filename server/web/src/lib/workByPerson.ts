// Group the Work page by person: every job sits under exactly one person or Anyone.
import type { Log, User } from "./api";

export interface PersonGroup {
  key: string;
  userId: string | null;
  name: string;
  late: Log[];
  today: Log[];
  coming: Log[];
  doneToday: Log[];
}

const byTimeThenTitle = (a: Log, b: Log) =>
  (a.due_time ?? "99:99").localeCompare(b.due_time ?? "99:99") || a.title.localeCompare(b.title);

export function groupByPerson(pending: Log[], doneToday: Log[], users: User[], day: string): PersonGroup[] {
  const map = new Map<string, PersonGroup>();
  const get = (id: string | null): PersonGroup => {
    const key = id ?? "anyone";
    let g = map.get(key);
    if (!g) {
      const u = id ? users.find((x) => x.id === id) : undefined;
      g = { key, userId: id, name: u?.display_name ?? "", late: [], today: [], coming: [], doneToday: [] };
      map.set(key, g);
    }
    return g;
  };
  for (const t of pending) {
    const g = get(t.assignee_id ?? null);
    const d = t.due_date ?? "";
    if (d && d < day) g.late.push(t);
    else if (!d || d === day) g.today.push(t);
    else g.coming.push(t);
  }
  for (const t of doneToday) get(t.assignee_id ?? null).doneToday.push(t);
  const order = new Map(users.map((u, i) => [u.id, i] as const));
  order.set("anyone", 100000);
  return [...map.values()]
    .map((g) => ({
      ...g,
      late: [...g.late].sort(byTimeThenTitle),
      today: [...g.today].sort(byTimeThenTitle),
      coming: [...g.coming].sort((a, b) => (a.due_date ?? "").localeCompare(b.due_date ?? "") || byTimeThenTitle(a, b)),
      doneToday: [...g.doneToday].sort(byTimeThenTitle),
    }))
    .sort((a, b) => (order.get(a.key) ?? 50000) - (order.get(b.key) ?? 50000) || a.name.localeCompare(b.name));
}

export function groupCount(g: PersonGroup): { total: number; late: number; today: number; coming: number; doneToday: number } {
  const late = g.late.length, today = g.today.length, coming = g.coming.length, doneToday = g.doneToday.length;
  return { total: late + today + coming + doneToday, late, today, coming, doneToday };
}
