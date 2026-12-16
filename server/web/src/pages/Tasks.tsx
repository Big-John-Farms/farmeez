import { useState } from "react";
import { api, today, type Log, type Schedule } from "../lib/api";
import { areaName, isManager, useAreas, useLoad, useUser, useUsers } from "../lib/app";
import { useT } from "../lib/i18n";
import { TaskCard } from "./Today";

const LOG_TYPES = ["activity", "feeding", "input", "treatment", "harvest", "maintenance", "observation"];

export function Tasks() {
  const { s, lang } = useT();
  const { user } = useUser();
  const areas = useAreas();
  const users = useUsers();
  const [view, setView] = useState<"pending" | "done" | "repeat">("pending");
  const [form, setForm] = useState<"task" | "schedule" | null>(null);
  const tasks = useLoad(
    () =>
      view === "repeat"
        ? Promise.resolve([] as Log[])
        : api<Log[]>(view === "pending" ? "/api/tasks" : `/api/tasks?status=done&limit=100`),
    [view],
    ["tasks"],
  );
  const schedules = useLoad(() => api<Schedule[]>("/api/schedules"), [view], []);
  const manager = isManager(user);
  const who = (id: string | null) => users.find((u) => u.id === id)?.display_name ?? s.anyone;

  return (
    <section>
      <header className="page-head">
        <h1>{s.tasks}</h1>
        {manager && (
          <div className="actions">
            <button className="btn" onClick={() => setForm("task")}>
              + {s.newTask}
            </button>
            <button className="btn secondary" onClick={() => setForm("schedule")}>
              ↻ {s.newSchedule}
            </button>
          </div>
        )}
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
      </div>
      {view !== "repeat" &&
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
              {sc.title}
            </div>
            <div className="muted small">
              {sc.interval > 1 ? `${s.every} ${sc.interval} ` : ""}
              {s[sc.repeat]} · {who(sc.assignee_id)} {sc.active ? "" : "· (off)"}
            </div>
          </article>
        ))}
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

function TaskForm({ kind, onClose }: { kind: "task" | "schedule"; onClose: () => void }) {
  const { s, lang } = useT();
  const areas = useAreas();
  const users = useUsers();
  const [f, setF] = useState({
    title: "",
    type: "activity",
    date: today(),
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
                  {u.display_name}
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
