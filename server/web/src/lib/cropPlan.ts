// Pure rules for the crop plan page (W21): progress, the next job and dates.
// No React and no fetch here, so the rules can be tested on their own.

export type CropJob = {
  title: string;
  type: string;
  day: number;
  due_date: string;
  task_id: string | null;
};

export type CropPlan = {
  id: string;
  crop_name: string;
  asset_id?: string | null;
  area_id?: string | null;
  start_date: string;
  end_date: string | null;
  status: string;
  jobs: CropJob[];
  task_ids: string[];
  created_at?: string | null;
  closed_at?: string | null;
  open_jobs?: number | null;
};

export type TaskStatus = Record<string, string>;

export type JobState = "open" | "done" | "removed" | "unknown";

// A task is open only while its Hub status is pending; done and any other final
// status are closed, and a task that is in neither list (deleted) is removed.
// The status words are never written here: the web word check wants American
// English and the Hub's spelling is its own.
export function jobState(job: CropJob, status: TaskStatus, loaded = true): JobState {
  const st = job.task_id ? status[job.task_id] : undefined;
  if (st === "pending") return "open";
  if (st === "done") return "done";
  if (st === undefined) return loaded ? "removed" : "unknown";
  return "removed";
}

/** A job still worth showing as work: open, or not known yet (never guessed done). */
export function isOpen(job: CropJob, status: TaskStatus, loaded = true): boolean {
  const state = jobState(job, status, loaded);
  return state === "open" || state === "unknown";
}

/** Every plan the farm is working on now (a farm may run more than one). */
export function activePlans(plans: CropPlan[]): CropPlan[] {
  return plans.filter((p) => p.status === "active");
}

/** The running plan a Finish or Stop click belongs to, found by its own id. */
export function planById(plans: CropPlan[], id: string): CropPlan | null {
  return plans.find((p) => p.id === id) ?? null;
}

/** The first running plan, for a single-plan build. */
export function activePlan(plans: CropPlan[]): CropPlan | null {
  return activePlans(plans)[0] ?? null;
}

/** Jobs still on the Hub that are done, out of the jobs still on the Hub.
 *  Removed or canceled jobs are left out of the total so done can reach it. */
export function progress(plan: CropPlan, status: TaskStatus, loaded = true): { done: number; total: number } {
  let done = 0;
  let total = 0;
  for (const job of plan.jobs) {
    const state = jobState(job, status, loaded);
    if (state === "removed") continue;
    total += 1;
    if (state === "done") done += 1;
  }
  return { done, total };
}

/** The open job that is due first; a tie goes to the lower day number. */
export function nextJob(plan: CropPlan, status: TaskStatus, loaded = true): CropJob | null {
  const open = plan.jobs.filter((j) => isOpen(j, status, loaded));
  if (open.length === 0) return null;
  return [...open].sort((a, b) =>
    a.due_date === b.due_date ? a.day - b.day : a.due_date.localeCompare(b.due_date),
  )[0];
}

/** The farm's own date rule: day 0 is the start day, so day N is N days after it. */
export function dueDate(startDate: string, day: number): string {
  const [y, m, d] = startDate.slice(0, 10).split("-").map(Number);
  const base = new Date(Date.UTC(y, m - 1, d));
  base.setUTCDate(base.getUTCDate() + Math.max(0, Math.trunc(day)));
  return base.toISOString().slice(0, 10);
}

/** How many dated jobs the typed lines make, repeats included (same rule as the Hub). */
export function countJobs(lines: { day: number; repeat_every?: number | null; repeat_until?: number | null }[]): number {
  let total = 0;
  for (const line of lines) {
    if (line.repeat_every && line.repeat_until != null && line.repeat_until >= line.day) {
      total += Math.floor((line.repeat_until - line.day) / line.repeat_every) + 1;
    } else {
      total += 1;
    }
  }
  return total;
}

/** A line is ready when it has words, a work type and a day number. */
export function lineReady(line: { title: string; type: string; day: number | string }): boolean {
  return line.title.trim().length > 0 && line.type.length > 0 && String(line.day).trim().length > 0 && !Number.isNaN(Number(line.day));
}

/** Why the repeat fields of a line cannot be sent, or null when they are fine.
 *  A repeat of one day would copy the same job, so the least is two. */
export function repeatProblem(line: { day: string; repeat_every: string; repeat_until: string }): "half" | "low" | "order" | null {
  const hasEvery = line.repeat_every.trim() !== "";
  const hasUntil = line.repeat_until.trim() !== "";
  if (!hasEvery && !hasUntil) return null;
  if (!hasEvery || !hasUntil) return "half";
  if (Number(line.repeat_every) < 2) return "low";
  if (Number(line.repeat_until) < Number(line.day)) return "order";
  return null;
}

/** Why the day or repeat numbers are outside the Hub's range, or null when they fit.
 *  Day numbers are whole numbers from 0 to 365; repeat values from 0 to 365. */
export function rangeProblem(line: { day: string; repeat_every: string; repeat_until: string }): "day" | "repeat" | null {
  const day = Number(line.day);
  if (!Number.isInteger(day) || day < 0 || day > 365) return "day";
  for (const value of [line.repeat_every, line.repeat_until]) {
    if (value.trim() === "") continue;
    const n = Number(value);
    if (!Number.isInteger(n) || n < 0 || n > 365) return "repeat";
  }
  return null;
}

/** The Hub's 422 body is a JSON list of {loc, msg}; show its sentences, not the JSON. */
export function detailText(message: string): string {
  try {
    const parsed = JSON.parse(message);
    if (Array.isArray(parsed)) {
      const parts = parsed
        .map((d) => (d && typeof d.msg === "string" ? d.msg : ""))
        .filter(Boolean);
      if (parts.length) return parts.join("; ");
    }
    if (typeof parsed === "string") return parsed;
  } catch {
    // plain text stays as it is
  }
  return message;
}
