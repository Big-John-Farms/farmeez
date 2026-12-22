// B2b: Work by person grouping helper.
import { test } from "node:test";
import assert from "node:assert/strict";
import { groupByPerson, groupCount } from "../src/lib/workByPerson.ts";

const users = [
  { id: "u1", display_name: "Malee" },
  { id: "u2", display_name: "Somchai" },
];
const pending = [
  { id: "t1", title: "Late feeding", assignee_id: "u1", due_date: "2026-12-18", due_time: "07:00" },
  { id: "t2", title: "Today pond", assignee_id: "u1", due_date: "2026-12-19", due_time: "08:00" },
  { id: "t3", title: "Coming fence", assignee_id: "u2", due_date: "2026-12-21", due_time: "09:00" },
  { id: "t4", title: "Anyone job", assignee_id: null, due_date: "2026-12-19", due_time: "10:00" },
];
const doneToday = [
  { id: "t5", title: "Done repair", assignee_id: "u1", due_date: "2026-12-19", due_time: "06:00" },
  { id: "t6", title: "Anyone done", assignee_id: null, due_date: "2026-12-19", due_time: "11:00" },
];

test("every job is under exactly one person or Anyone and counts equal the full list", () => {
  const groups = groupByPerson(pending, doneToday, users, "2026-12-19");
  assert.deepEqual(groups.map((g) => g.key), ["u1", "u2", "anyone"]);
  const counts = groups.map(groupCount);
  assert.deepEqual(counts[0], { total: 3, late: 1, today: 1, coming: 0, doneToday: 1 });
  assert.deepEqual(counts[1], { total: 1, late: 0, today: 0, coming: 1, doneToday: 0 });
  assert.deepEqual(counts[2], { total: 2, late: 0, today: 1, coming: 0, doneToday: 1 });
  assert.equal(counts.reduce((n, c) => n + c.total, 0), pending.length + doneToday.length);
  const ids = groups.flatMap((g) => [...g.late, ...g.today, ...g.coming, ...g.doneToday].map((t) => t.id));
  assert.equal(new Set(ids).size, ids.length);
  assert.equal(ids.length, pending.length + doneToday.length);
});
