// W21 crop plan: the pure rules (dates, progress, next job) and the page wiring.
import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { join } from "node:path";

import {
  activePlans,
  countJobs,
  detailText,
  dueDate,
  jobState,
  lineReady,
  nextJob,
  planById,
  progress,
  rangeProblem,
  repeatProblem,
} from "../src/lib/cropPlan.ts";

const plan = (jobs, status = "active") => ({
  id: "p1",
  crop_name: "Rice",
  start_date: "2026-12-23",
  end_date: null,
  status,
  jobs,
  task_ids: jobs.map((j) => j.task_id).filter(Boolean),
});

const job = (day, due_date, task_id = `t${day}`) => ({ title: `Job ${day}`, type: "activity", day, due_date, task_id });

test("dueDate: day 0 is the start day and days add across month and year ends", () => {
  assert.equal(dueDate("2026-12-23", 0), "2026-12-23");
  assert.equal(dueDate("2026-12-23", 9), "2027-01-01");
  assert.equal(dueDate("2026-02-27", 2), "2026-03-01"); // 2026 is not a leap year
  assert.equal(dueDate("2028-02-27", 2), "2028-02-29"); // 2028 is
  assert.equal(dueDate("2026-12-23", -5), "2026-12-23"); // never before the start
  assert.equal(dueDate("2026-12-23", 2.9), "2026-12-25"); // whole days only
});

test("countJobs counts repeats the same way the Hub expands them", () => {
  assert.equal(countJobs([{ day: 0 }]), 1);
  assert.equal(countJobs([{ day: 3, repeat_every: 7, repeat_until: 24 }]), 4); // 3, 10, 17, 24
  assert.equal(countJobs([{ day: 3, repeat_every: 7, repeat_until: 3 }]), 1);
  assert.equal(countJobs([{ day: 0 }, { day: 5, repeat_every: 2, repeat_until: 5 }]), 2);
  // A half pair is one job; the page refuses to send it.
  assert.equal(countJobs([{ day: 2, repeat_every: 3 }]), 1);
  assert.equal(countJobs([{ day: 2, repeat_until: 9 }]), 1);
});

test("repeatProblem refuses half pairs, a one-day repeat and a last day before the job", () => {
  assert.equal(repeatProblem({ day: "0", repeat_every: "", repeat_until: "" }), null);
  assert.equal(repeatProblem({ day: "0", repeat_every: "7", repeat_until: "21" }), null);
  assert.equal(repeatProblem({ day: "0", repeat_every: "7", repeat_until: "" }), "half");
  assert.equal(repeatProblem({ day: "0", repeat_every: "", repeat_until: "7" }), "half");
  assert.equal(repeatProblem({ day: "0", repeat_every: "1", repeat_until: "7" }), "low");
  assert.equal(repeatProblem({ day: "9", repeat_every: "2", repeat_until: "8" }), "order");
});

test("jobState: pending is open, done is done, a task in neither list is removed, unknown is not done", () => {
  const j = job(1, "2026-12-24", "a");
  assert.equal(jobState(j, { a: "pending" }), "open");
  assert.equal(jobState(j, { a: "done" }), "done");
  assert.equal(jobState(j, { a: "cancelled" }), "removed");
  assert.equal(jobState(j, {}, true), "removed"); // deleted on the Hub
  assert.equal(jobState(j, {}, false), "unknown"); // lists not loaded yet
});

test("nextJob picks the earliest open job, ties by day, and skips done and removed jobs", () => {
  const p = plan([job(10, "2027-01-02", "a"), job(2, "2026-12-25", "b"), job(5, "2026-12-28", "c")]);
  assert.equal(nextJob(p, {}, false).task_id, "b");
  assert.equal(nextJob(p, { a: "pending", b: "done", c: "pending" }).task_id, "c");
  // Same date: the lower day number goes first.
  const tie = plan([job(4, "2026-12-27", "x"), job(2, "2026-12-27", "y")]);
  assert.equal(nextJob(tie, {}, false).task_id, "y");
  // A deleted job (in neither list) is not next.
  assert.equal(nextJob(tie, { x: "done", y: "done" }), null);
  // Nothing open gives null.
  assert.equal(nextJob(p, { a: "done", b: "cancelled", c: "done" }), null);
});

test("progress counts done jobs out of the jobs still on the Hub, leaving removed ones out", () => {
  const p = plan([job(0, "2026-12-23", "a"), job(1, "2026-12-24", "b"), job(2, "2026-12-25", "c")]);
  // Before the lists load, nothing is known removed, so all jobs count.
  assert.deepEqual(progress(p, {}, false), { done: 0, total: 3 });
  assert.deepEqual(progress(p, { a: "pending", b: "pending", c: "pending" }), { done: 0, total: 3 });
  assert.deepEqual(progress(p, { a: "done", b: "pending", c: "pending" }), { done: 1, total: 3 });
  // c is deleted or canceled on the Hub: done can still reach total.
  assert.deepEqual(progress(p, { a: "done", b: "pending" }), { done: 1, total: 2 });
  assert.deepEqual(progress(p, { a: "done", b: "done" }), { done: 2, total: 2 });
});

test("rangeProblem keeps day and repeat numbers inside the Hub's range", () => {
  assert.equal(rangeProblem({ day: "0", repeat_every: "", repeat_until: "" }), null);
  assert.equal(rangeProblem({ day: "365", repeat_every: "7", repeat_until: "365" }), null);
  assert.equal(rangeProblem({ day: "3", repeat_every: "", repeat_until: "" }), null);
  assert.equal(rangeProblem({ day: "-1", repeat_every: "", repeat_until: "" }), "day");
  assert.equal(rangeProblem({ day: "366", repeat_every: "", repeat_until: "" }), "day");
  assert.equal(rangeProblem({ day: "1.5", repeat_every: "", repeat_until: "" }), "day");
  assert.equal(rangeProblem({ day: "3", repeat_every: "7", repeat_until: "366" }), "repeat");
  assert.equal(rangeProblem({ day: "3", repeat_every: "366", repeat_until: "365" }), "repeat");
  assert.equal(rangeProblem({ day: "3", repeat_every: "2.5", repeat_until: "9" }), "repeat");
});

test("activePlans finds every running plan, not finished or stopped ones", () => {
  assert.deepEqual(activePlans([plan([], "finished"), plan([], "stopped")]), []);
  const one = plan([], "active");
  const two = { ...plan([], "active"), id: "p2" };
  assert.deepEqual(activePlans([plan([], "finished"), one, two]).map((p) => p.id), ["p1", "p2"]);
});

test("each running plan's Finish and Stop act on that card's own plan", () => {
  const alpha = { ...plan([], "active"), id: "alpha", crop_name: "Plan Alpha" };
  const beta = { ...plan([], "active"), id: "beta", crop_name: "Plan Beta" };
  const running = activePlans([alpha, beta]);
  assert.equal(planById(running, "alpha")?.id, "alpha");
  assert.equal(planById(running, "beta")?.id, "beta");
  assert.equal(planById(running, "other"), null);
  // The page hands each card's own id in, and close finds that plan by id.
  const page = readFileSync(join(process.cwd(), "src/pages/CropPlan.tsx"), "utf8");
  assert.match(page, /const close = async \(planId: string, what: "finish" \| "stop"\)/);
  assert.match(page, /const plan = planById\(running, planId\)/);
  assert.match(page, /onClick=\{\(\) => onClose\(plan\.id, "finish"\)\}/);
  assert.match(page, /onClick=\{\(\) => onClose\(plan\.id, "stop"\)\}/);
  assert.doesNotMatch(page, /running\[0\]/);
});

test("lineReady needs words, a work type and a whole day number", () => {
  assert.equal(lineReady({ title: "Water", type: "activity", day: 0 }), true);
  assert.equal(lineReady({ title: "Water", type: "activity", day: "7" }), true);
  assert.equal(lineReady({ title: "  ", type: "activity", day: 0 }), false);
  assert.equal(lineReady({ title: "Water", type: "", day: 0 }), false);
  assert.equal(lineReady({ title: "Water", type: "activity", day: "" }), false);
  assert.equal(lineReady({ title: "Water", type: "activity", day: "x" }), false);
});

test("detailText turns the Hub's 422 JSON into sentences", () => {
  const raw = JSON.stringify([{ loc: ["body", "jobs", 0, "title"], msg: "title is required", type: "value_error" }]);
  assert.equal(detailText(raw), "title is required");
  const two = JSON.stringify([{ msg: "one" }, { msg: "two" }]);
  assert.equal(detailText(two), "one; two");
  assert.equal(detailText("Finish or stop the current plan first."), "Finish or stop the current plan first.");
  assert.equal(detailText("not json at all"), "not json at all");
});

test("the page shows the Hub's dates, renews the request id and is reachable from the Work menu", () => {
  const root = process.cwd();
  const page = readFileSync(join(root, "src/pages/CropPlan.tsx"), "utf8");
  // The confirm list prints the API's due_date; the page never dates a job itself.
  assert.match(page, /fmtDate\(job\.due_date/);
  assert.doesNotMatch(page, /new Date\(/);
  // The request id is renewed for every new attempt, after every saved plan, and on a 409.
  assert.match(page, /const \[requestId, setRequestId\] = useState\(newId\)/);
  assert.ok(page.split("setRequestId(newId())").length > 2, "renewed at start and after save");
  assert.match(page, /if \(x instanceof ApiError && x\.status === 409\) \{\s*(?:\/\/[^\n]*\n\s*)?setRequestId\(newId\(\)\);/);
  assert.match(page, /request_id: requestId/);
  // A 422 shows a translated sentence with the detail, a 409 only the Hub's words.
  assert.match(page, /x\.status === 422 \? `\$\{s\.cropPlanCheckFailed\} \$\{detailText\(x\.message\)\}`/);
  assert.match(page, /x\.status === 409/);
  // Long names are capped at the Hub's 120 characters; day and repeat ranges are checked first.
  assert.equal(page.match(/maxLength=\{120\}/g)?.length, 2);
  assert.match(page, /rangeProblem\(l\) === "day"/);
  assert.match(page, /rangeProblem\(l\) === "repeat"/);
  // A new attempt and Back clear old messages and the wizard starts with a clean draft.
  assert.match(page, /const startNew = \(\) => \{[\s\S]*?setErr\(undefined\)[\s\S]*?setMsg\(undefined\)[\s\S]*?clearDraft\(\)/);
  assert.match(page, /const backToStart = \(\) => \{[\s\S]*?setErr\(undefined\)[\s\S]*?setMsg\(undefined\)/);
  // One open job reads "1 job", not "1 job(s)".
  assert.match(page, /s\.cropPlanFinishedOne/);
  // The "One plan runs at a time." sub is hidden when several running plans are shown.
  assert.match(page, /sub=\{running\.length > 1 \? undefined : s\.cropPlanSecond\}/);
  assert.match(readFileSync(join(root, "src/lazyPages.ts"), "utf8"), /LazyCropPlan/);
  assert.match(readFileSync(join(root, "src/Console.tsx"), "utf8"), /path="\/crop-plan"/);
  assert.match(readFileSync(join(root, "src/ui/Shell.tsx"), "utf8"), /"\/crop-plan"/);
  assert.match(readFileSync(join(root, "tests/i18n-walk.test.mjs"), "utf8"), /"\/crop-plan"/);
});
