import { useState } from "react";
import { personName } from "../lib/app";
import { api, today, type Log, type Schedule } from "../lib/api";
import { groupByPerson, groupCount } from "../lib/workByPerson";
import { areaName, isManager, useAreas, useLoad, useUser, useUsers } from "../lib/app";
import { useT } from "../lib/i18n";
import { CompleteDialog, TaskCard } from "./Today";
import { SchedulePanel } from "../ui/TaskPanel";
import { HelpButton } from "../ui/HelpButton";
import { groupTasks } from "../lib/calendar";
import { WorkLegend } from "../ui/workSymbols";

const LOG_TYPES = ["activity", "observation", "feeding", "input", "treatment", "harvest", "birth", "death", "slaughter", "sale", "maintenance", "movement"];

export function Tasks() {
  const { s, lang } = useT();
  const { user } = useUser();
  const areas = useAreas();
  const users = useUsers();
  const [view, setView] = useState<"pending" | "done" | "repeat" | "byPerson">("pending");
  const [open, setOpen] = useState<Log | null>(null);
  const [repeat, setRepeat] = useState<Schedule | null>(null);
  const [form, setForm] = useState<"task" | "schedule" | null>(null);
  const [personPick, setPersonPick] = useState("all");
  const [err, setErr] = useState<string>();
  const settings = useLoad(() => api<{ work_by_person?: boolean }>("/api/settings"), [], []);
  const showByPerson = settings.data?.work_by_person !== false;
  const tasks = useLoad(
    () =>
      view === "repeat"
        ? Promise.resolve([] as Log[])
        : view === "byPerson"
          ? api<Log[]>("/api/tasks?due_to=2099-12-31")
          : api<Log[]>(view === "pending" ? "/api/tasks?due_to=2099-12-31" : `/api/tasks?status=done&limit=100`),
    [view],
    ["tasks"],
  );
  const doneToday = useLoad(
    () => (view === "byPerson" && showByPerson ? api<Log[]>(`/api/tasks?status=done&done_from=${today()}&done_to=${today()}&limit=500`) : Promise.resolve([] as Log[])),
    [view, showByPerson],
    ["tasks"],
  );
  const schedules = useLoad(() => api<Schedule[]>("/api/schedules"), [view], []);
  const manager = isManager(user);
  const who = (id: string | null) => {
    const u = users.find((x) => x.id === id);
    return u ? personName(u.display_name, lang, u.nickname) : s.anyone;
  };

  return (
    <section>
      <header className="page-head">
        <h1>{s.tasks}</h1>
        <div className="actions">
          <HelpButton job="feed-pond" />
          {manager && (
            <>
              <button className="btn" onClick={() => setForm("task")}>
                + {s.newTask}
              </button>
              <button className="btn secondary" onClick={() => setForm("schedule")}>
                ↻ {s.newSchedule}
              </button>
            </>
          )}
        </div>
      </header>
      <div className="segmented">
        <button className={view === "pending" ? "on" : ""} onClick={() => setView("pending")}>
          {s.allTasks}
        </button>
        <button className={view === "done" ? "on" : ""} onClick={() => setView("done")}>
          {s.done}
        </button>
        <button className={view === "repeat" ? "on" : ""} onClick={() => setView("repeat")}>
          {s.repeat}
        </button>
        {showByPerson && (
          <button className={view === "byPerson" ? "on" : ""} onClick={() => setView("byPerson")}>
            {s.byPerson}
          </button>
        )}
      </div>
      {err && <p className="error" role="alert">{err}</p>}
      {view === "byPerson" && showByPerson && (() => {
        const groups = groupByPerson(tasks.data ?? [], doneToday.data ?? [], users, today());
        const totals = groups.reduce((acc, g) => {
          const c = groupCount(g);
          acc.total += c.total; acc.late += c.late; acc.today += c.today; acc.coming += c.coming; acc.doneToday += c.doneToday;
          return acc;
        }, { total: 0, late: 0, today: 0, coming: 0, doneToday: 0 });
        const shown = personPick === "all" ? groups : groups.filter((g) => g.key === personPick);
        const handoff = async (task: Log, value: string) => {
          setErr(undefined);
          try {
            await api(`/api/tasks/${task.id}`, { method: "PATCH", body: { assignee_id: value || null } });
            tasks.reload(); doneToday.reload();
          } catch (x) { setErr((x as Error).message); }
        };
        return (
          <div className="byperson">
            <div className="byperson-tools">
              <label>{s.assignee}
                <select value={personPick} onChange={(e) => setPersonPick(e.target.value)}>
                  <option value="all">{s.allPeople}</option>
                  {users.filter((u) => u.active || groups.some((g) => g.key === u.id)).map((u) => (
                    <option key={u.id} value={u.id}>{personName(u.display_name, lang, u.nickname)}</option>
                  ))}
                  <option value="anyone">{s.anyone}</option>
                </select>
              </label>
              <p className="muted small" role="status">
                {totals.total} {s.jobsInList} · {s.late} {totals.late} · {s.dueToday} {totals.today} · {s.upcoming} {totals.coming} · {s.doneToday} {totals.doneToday}
              </p>
            </div>
            {shown.length === 0 && <p className="muted">{s.noJobsForPerson}</p>}
            {shown.map((g) => {
              const c = groupCount(g);
              const rows: [string, Log[], boolean][] = [[s.late, g.late, false], [s.dueToday, g.today, false], [s.upcoming, g.coming, false], [s.doneToday, g.doneToday, true]];
              return (
                <section className="card byperson-group" key={g.key}>
                  <header className="byperson-head">
                    <h2>{g.userId ? who(g.userId) : s.anyone} <span className="muted count">{c.total}</span></h2>
                    <a className="btn secondary small" href={`/tasks/day-sheet?person=${encodeURIComponent(g.key)}&date=${today()}`} target="_blank" rel="noreferrer">{s.printDaySheet}</a>
                  </header>
                  {rows.map(([label, list, done]) => list.length === 0 ? null : (
                    <div key={label} className="byperson-section">
                      <h3>{label} <span className="muted count">{list.length}</span></h3>
                      {list.map((t) => (
                        <div key={t.id} className="byperson-job">
                          <TaskCard task={t} areaLabel={areaName(areas, t.area_id, lang)} onDone={done ? undefined : () => setOpen(t)} />
                          {manager && !done && (
                            <label className="byperson-hand">{s.handTo}
                              <select value={t.assignee_id ?? ""} onChange={(e) => void handoff(t, e.target.value)}>
                                <option value="">{s.anyone}</option>
                                {users.filter((u) => u.active || u.id === t.assignee_id).map((u) => (
                                  <option key={u.id} value={u.id}>{personName(u.display_name, lang, u.nickname)}</option>
                                ))}
                              </select>
                            </label>
                          )}
                        </div>
                      ))}
                    </div>
                  ))}
                </section>
              );
            })}
          </div>
        );
      })()}
      {view === "pending" &&
        (() => {
          const g = groupTasks(tasks.data ?? [], today());
          const groups: [string, Log[]][] = [[s.late, g.late], [s.dueToday, g.today], [s.upcoming, g.upcoming]];
          return groups.map(([label, rows]) =>
            rows.length === 0 ? null : (
              <div key={label}>
                <h2>{label} <span className="muted count">{rows.length}</span></h2>
                {rows.map((t) => (
                  <div key={t.id}>
                    <TaskCard task={t} areaLabel={areaName(areas, t.area_id, lang)} onDone={() => setOpen(t)} />
                    <div className="muted small assignee">
                      {s.assignee}: {who(t.assignee_id)}
                    </div>
                  </div>
                ))}
              </div>
            ),
          );
        })()}
      {view === "done" &&
        (tasks.data ?? []).map((t) => (
          <div key={t.id}>
            <TaskCard task={t} areaLabel={areaName(areas, t.area_id, lang)} />
            <div className="muted small assignee">
              {s.assignee}: {who(t.assignee_id)}
              {t.completed_by && ` · ✓ ${who(t.completed_by)}`}
            </div>
          </div>
        ))}
      {view === "repeat" &&
        (schedules.data ?? []).map((sc) => (
          <article key={sc.id} className="card">
            <div className="task-title">
              {sc.due_time && <span className="time">{sc.due_time.slice(0, 5)}</span>}
              {manager ? (
                <button type="button" className="linklike" onClick={() => setRepeat(sc)}>{sc.title}</button>
              ) : sc.title}
            </div>
            <div className="muted small">
              {sc.interval > 1 ? `${s.every} ${sc.interval} ` : ""}
              {s[sc.repeat]} · {who(sc.assignee_id)} {sc.active ? "" : `· ${s.repeatStopped}`}
            </div>
            {manager && (
              <div className="actions">
                <button type="button" className="btn secondary small" onClick={() => setRepeat(sc)}>{s.repeatEdit}</button>
              </div>
            )}
          </article>
        ))}
      <WorkLegend />
      {repeat && <SchedulePanel schedule={repeat} onClose={() => { setRepeat(null); schedules.reload(); }} />}
      {open && (
        <CompleteDialog
          task={open}
          onClose={(changed) => {
            setOpen(null);
            if (changed) tasks.reload();
          }}
        />
      )}
      {form && (
        <TaskForm
          kind={form}
          onClose={() => {
            setForm(null);
            tasks.reload();
            schedules.reload();
          }}
        />
      )}
    </section>
  );
}

export function TaskForm({ kind, onClose, date }: { kind: "task" | "schedule"; onClose: () => void; date?: string }) {
  const { s, lang } = useT();
  const areas = useAreas();
  const users = useUsers();
  const [f, setF] = useState({
    title: "",
    type: "activity",
    date: date ?? today(),
    time: "",
    assignee_id: "",
    area_id: "",
    notes: "",
    repeat: "daily",
    interval: 1,
  });
  const [err, setErr] = useState<string>();
  const set = (k: keyof typeof f) => (e: React.ChangeEvent<HTMLInputElement | HTMLSelectElement | HTMLTextAreaElement>) =>
    setF({ ...f, [k]: k === "interval" ? Number(e.target.value) : e.target.value });

  return (
    <div className="dialog-backdrop" onClick={onClose}>
      <form
        className="dialog"
        onClick={(e) => e.stopPropagation()}
        onSubmit={async (e) => {
          e.preventDefault();
          const common = {
            title: f.title,
            notes: f.notes || null,
            assignee_id: f.assignee_id || null,
            area_id: f.area_id || null,
            due_time: f.time || null,
          };
          try {
            if (kind === "task") await api("/api/tasks", { body: { ...common, type: f.type, due_date: f.date } });
            else
              await api("/api/schedules", {
                body: { ...common, log_type: f.type, repeat: f.repeat, interval: f.interval, start_date: f.date },
              });
            onClose();
          } catch (x) {
            setErr((x as Error).message);
          }
        }}
      >
        <h2>{kind === "task" ? s.newTask : s.newSchedule}</h2>
        <label>
          {s.title}
          <input required value={f.title} onChange={set("title")} />
        </label>
        <label>
          {s.type}
          <select value={f.type} onChange={set("type")}>
            {LOG_TYPES.map((t) => (
              <option key={t} value={t}>
                {s.logTypes[t as keyof typeof s.logTypes]}
              </option>
            ))}
          </select>
        </label>
        {kind === "schedule" && (
          <div className="row">
            <label>
              {s.repeat}
              <select value={f.repeat} onChange={set("repeat")}>
                <option value="daily">{s.daily}</option>
                <option value="weekly">{s.weekly}</option>
                <option value="monthly">{s.monthly}</option>
              </select>
            </label>
            <label>
              {s.every}
              <input type="number" min={1} max={365} value={f.interval} onChange={set("interval")} />
            </label>
          </div>
        )}
        <div className="row">
          <label>
            {kind === "task" ? s.dueDate : s.startDate}
            <input type="date" required value={f.date} onChange={set("date")} />
          </label>
          <label>
            {s.dueTime}
            <input type="time" value={f.time} onChange={set("time")} />
          </label>
        </div>
        <label>
          {s.assignee}
          <select value={f.assignee_id} onChange={set("assignee_id")}>
            <option value="">{s.anyone}</option>
            {users
              .filter((u) => u.active)
              .map((u) => (
                <option key={u.id} value={u.id}>
                  {personName(u.display_name, lang, u.nickname)}
                </option>
              ))}
          </select>
        </label>
        <label>
          {s.area}
          <select value={f.area_id} onChange={set("area_id")}>
            <option value="">{s.none}</option>
            {areas.map((a) => (
              <option key={a.id} value={a.id}>
                {areaName(areas, a.id, lang)}
              </option>
            ))}
          </select>
        </label>
        <label>
          {s.notes}
          <textarea rows={2} value={f.notes} onChange={set("notes")} />
        </label>
        {err && <p className="error">{err}</p>}
        <div className="actions">
          <button type="button" className="btn secondary" onClick={onClose}>
            {s.cancel}
          </button>
          <button className="btn">{s.save}</button>
        </div>
      </form>
    </div>
  );
}
