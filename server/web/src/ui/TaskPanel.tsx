// One job, all its fields, in a side panel: managers edit or delete (with Undo), workers read and finish.
import { useState, type ReactNode } from "react";
import { createRoot } from "react-dom/client";
import { api, type Asset, type Log, type Schedule } from "../lib/api";
import { areaName, emitLive, fmtDate, fmtDateTime, isManager, itemName, personName, Photo, useAreas, useLoad, useUser, useUsers } from "../lib/app";
import { useT, type Strings } from "../lib/i18n";
import { Icon, SidePanel } from ".";
import { jobWords, speak } from "../lib/speak";

const TYPES = ["activity", "observation", "feeding", "input", "treatment", "harvest", "birth", "death", "slaughter", "sale", "maintenance", "movement"];

/** A small message with Undo that lives outside any page, so it survives the list reloading. */
export function showUndoToast(text: string, undoLabel: string, onUndo: () => Promise<void> | void, ms = 10000) {
  const host = document.createElement("div");
  document.body.appendChild(host);
  const root = createRoot(host);
  const close = () => { root.unmount(); host.remove(); };
  root.render(
    <div className="undo-toast" role="status">
      <span>{text}</span>
      <button type="button" className="btn small" onClick={async () => { close(); await onUndo(); }}>{undoLabel}</button>
    </div>,
  );
  window.setTimeout(close, ms);
}

export function useTaskPanel(onFinish?: (t: Log) => void) {
  const [task, setTask] = useState<Log | null>(null);
  return {
    open: setTask,
    panel: task ? <TaskPanel task={task} onClose={() => setTask(null)} onFinish={onFinish} /> : null,
  };
}

const field = (label: string, input: ReactNode) => <label className="tp-field"><span>{label}</span>{input}</label>;

export function TaskPanel({ task, onClose, onFinish }: { task: Log; onClose: () => void; onFinish?: (t: Log) => void }) {
  const { s, lang } = useT();
  const { user } = useUser();
  const manager = isManager(user);
  const pending = task.status === "pending";
  const areas = useAreas();
  const users = useUsers();
  const shared = users.length > 1; // choosing a person needs more than one
  const assets = useLoad(() => (manager && pending ? api<Asset[]>("/api/assets?limit=1000") : Promise.resolve([] as Asset[])), [], []);
  const [f, setF] = useState({
    title: task.title, type: task.type, date: task.due_date ?? "", time: task.due_time?.slice(0, 5) ?? "",
    assignee: task.assignee_id ?? "", area: task.area_id ?? "", notes: task.notes ?? "",
  });
  const [items, setItems] = useState(task.assets.map((a) => ({ id: a.id, name: itemName(a, lang) })));
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState<string>();
  const set = (k: keyof typeof f) => (e: React.ChangeEvent<HTMLInputElement | HTMLSelectElement | HTMLTextAreaElement>) => setF({ ...f, [k]: e.target.value });
  const types = TYPES.includes(task.type) ? TYPES : [task.type, ...TYPES];
  const typeWord = (t: string) => s.logTypes[t as keyof typeof s.logTypes] ?? t;
  const who = (id: string | null) => (id ? personName(users.find((u) => u.id === id)?.display_name ?? "", lang, users.find((u) => u.id === id)?.nickname) : "");
  const canEdit = manager && pending;

  const save = async (e: React.FormEvent) => {
    e.preventDefault();
    setBusy(true);
    setErr(undefined);
    try {
      await api(`/api/tasks/${task.id}`, {
        method: "PATCH",
        body: {
          title: f.title.trim(), type: f.type, due_date: f.date, due_time: f.time || null, area_id: f.area || null,
          asset_ids: items.map((i) => i.id), notes: f.notes.trim() || null,
          ...(shared ? { assignee_id: f.assignee || null } : {}),
        },
      });
      emitLive("tasks");
      onClose();
    } catch (x) {
      setErr((x as Error).message);
      setBusy(false);
    }
  };

  const remove = async () => {
    setBusy(true);
    try {
      await api(`/api/tasks/${task.id}`, { method: "DELETE" });
      emitLive("tasks");
      onClose();
      showUndoToast(`${s.taskDeleted}: ${task.title}`, s.undo, async () => {
        await api(`/api/tasks/${task.id}/restore`, { method: "POST", body: {} });
        emitLive("tasks");
      });
    } catch (x) {
      setErr((x as Error).message);
      setBusy(false);
    }
  };

  return (
    <SidePanel title={s.taskDetails} onClose={onClose}>
      {canEdit ? (
        <form className="tp" onSubmit={save}>
          {field(s.title, <input required value={f.title} onChange={set("title")} maxLength={255} />)}
          {field(s.type, <select value={f.type} onChange={set("type")}>{types.map((t) => <option key={t} value={t}>{typeWord(t)}</option>)}</select>)}
          <div className="tp-two">
            {field(s.dueDate, <input type="date" required value={f.date} onChange={set("date")} />)}
            {field(s.dueTime, <input type="time" value={f.time} onChange={set("time")} />)}
          </div>
          {shared && field(s.assignee, (
            <select value={f.assignee} onChange={set("assignee")}>
              <option value="">{s.anyone}</option>
              {users.filter((u) => u.active || u.id === f.assignee).map((u) => <option key={u.id} value={u.id}>{personName(u.display_name, lang, u.nickname)}</option>)}
            </select>
          ))}
          {field(s.area, (
            <select value={f.area} onChange={set("area")}>
              <option value="">{s.none}</option>
              {areas.map((a) => <option key={a.id} value={a.id}>{areaName(areas, a.id, lang)}</option>)}
            </select>
          ))}
          <div className="tp-field">
            <span>{s.items}</span>
            {items.length === 0 && <span className="muted">{s.taskItemsNone}</span>}
            <div className="tp-chips">
              {items.map((i) => (
                <span key={i.id} className="tp-chip">
                  {i.name}
                  <button type="button" aria-label={`${s.cancel}: ${i.name}`} onClick={() => setItems(items.filter((x) => x.id !== i.id))}>×</button>
                </span>
              ))}
            </div>
            <select value="" onChange={(e) => {
              const a = (assets.data ?? []).find((x) => x.id === e.target.value);
              if (a && !items.some((i) => i.id === a.id)) setItems([...items, { id: a.id, name: itemName(a, lang) }]);
            }}>
              <option value="">+ {s.taskAddItem}</option>
              {(assets.data ?? []).filter((a) => !items.some((i) => i.id === a.id)).map((a) => <option key={a.id} value={a.id}>{itemName(a, lang)}</option>)}
            </select>
          </div>
          {field(s.notes, <textarea rows={3} value={f.notes} onChange={set("notes")} />)}
          {err && <p className="error">{err}</p>}
          <div className="actions">
            <button className="btn" disabled={busy}>{s.save}</button>
            {onFinish && <button type="button" className="btn secondary" disabled={busy} onClick={() => { onClose(); onFinish(task); }}>✓ {s.markDone}</button>}
          </div>
          <div className="actions tp-danger">
            <button type="button" className="btn danger" disabled={busy} onClick={remove}>{s.taskDelete}</button>
          </div>
        </form>
      ) : (
        <ReadOnly task={task} s={s} lang={lang} who={who} area={areaName(areas, task.area_id, lang)} typeWord={typeWord}
          note={pending ? (manager ? "" : s.taskManagerOnly) : s.taskDoneView}
          onFinish={pending && onFinish ? () => { onClose(); onFinish(task); } : undefined} />
      )}
    </SidePanel>
  );
}

function ReadOnly({ task, s, lang, who, area, typeWord, note, onFinish }: {
  task: Log; s: Strings; lang: "en" | "th"; who: (id: string | null) => string; area: string; typeWord: (t: string) => string; note: string; onFinish?: () => void;
}) {
  const rows: [string, ReactNode][] = [
    [s.title, task.title], [s.type, typeWord(task.type)],
    [s.dueDate, [fmtDate(task.due_date, lang), task.due_time?.slice(0, 5)].filter(Boolean).join(" · ")],
    [s.assignee, who(task.assignee_id) || s.anyone], [s.area, area || s.none],
    [s.items, task.assets.length ? task.assets.map((a) => itemName(a, lang)).join(", ") : s.taskItemsNone],
    [s.notes, task.notes ?? ""],
  ];
  if (task.status === "done" && task.completed_at) rows.push([s.done, [who(task.completed_by), fmtDateTime(task.completed_at, lang)].filter(Boolean).join(" · ")]);
  return (
    <div className="tp">
      {note && <p className="muted">{note}</p>}
      <div className="actions">
        <button type="button" className="btn secondary" onClick={() => speak(jobWords(task, lang, fmtDate(task.due_date, lang)), lang)}>
          <Icon name="sound" size={18} /> {s.listen}
        </button>
      </div>
      <dl className="tp-dl">{rows.filter(([, v]) => v).map(([k, v]) => <div key={k}><dt>{k}</dt><dd>{v}</dd></div>)}</dl>
      {task.photo_ids.length > 0 && <div className="photo-row">{task.photo_ids.map((p) => <Photo key={p} id={p} />)}</div>}
      {onFinish && <div className="actions"><button className="btn" onClick={onFinish}>✓ {s.markDone}</button></div>}
    </div>
  );
}


/** A repeating job: edit it, stop it or start it again. Changes apply to jobs
 *  made from now on; jobs already on the list stay as they are. */
export function SchedulePanel({ schedule, onClose }: { schedule: Schedule; onClose: () => void }) {
  const { s, lang } = useT();
  const { user } = useUser();
  const manager = isManager(user);
  const areas = useAreas();
  const users = useUsers();
  const shared = users.length > 1; // choosing a person needs more than one
  const assets = useLoad(() => api<Asset[]>("/api/assets?limit=1000"), [], []);
  const [f, setF] = useState({
    title: schedule.title, log_type: schedule.log_type, repeat: schedule.repeat,
    interval: String(schedule.interval), start_date: schedule.start_date,
    end_date: schedule.end_date ?? "", due_time: schedule.due_time?.slice(0, 5) ?? "",
    assignee_id: schedule.assignee_id ?? "", area_id: schedule.area_id ?? "",
    notes: schedule.notes ?? "",
  });
  const [itemIds, setItemIds] = useState<string[]>(schedule.asset_ids);
  const [active, setActive] = useState(schedule.active);
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState<string>();
  const [msg, setMsg] = useState<string>();
  const set = (k: keyof typeof f) => (e: React.ChangeEvent<HTMLInputElement | HTMLSelectElement | HTMLTextAreaElement>) =>
    setF({ ...f, [k]: e.target.value });
  const types = TYPES.includes(schedule.log_type) ? TYPES : [schedule.log_type, ...TYPES];
  const typeWord = (t: string) => s.logTypes[t as keyof typeof s.logTypes] ?? t;
  const who = (id: string | null) => (id ? personName(users.find((u) => u.id === id)?.display_name ?? "", lang, users.find((u) => u.id === id)?.nickname) : "");
  const assetName = (id: string) => {
    const a = (assets.data ?? []).find((x) => x.id === id);
    return a ? itemName(a, lang) : id;
  };

  async function put(nextActive: boolean) {
    setBusy(true);
    setErr(undefined);
    setMsg(undefined);
    try {
      await api(`/api/schedules/${schedule.id}`, {
        method: "PUT",
        body: {
          title: f.title.trim(), notes: f.notes.trim() || null, log_type: f.log_type,
          repeat: f.repeat, interval: Number(f.interval) || 1, start_date: f.start_date,
          end_date: f.end_date || null, due_time: f.due_time || null,
          assignee_id: f.assignee_id || null, area_id: f.area_id || null,
          asset_ids: itemIds, active: nextActive,
        },
      });
      setActive(nextActive);
      emitLive("tasks");
      if (nextActive) {
        setMsg(s.repeatDone);
      } else {
        setMsg(s.repeatStoppedNote);
      }
    } catch (x) {
      setErr((x as Error).message);
    }
    setBusy(false);
  }

  return (
    <SidePanel title={s.repeatTitle} onClose={onClose}>
      <form className="tp" onSubmit={(e) => { e.preventDefault(); void put(active); }}>
        {!manager ? (
          <>
            <p className="muted">{s.taskManagerOnly}</p>
            <dl className="tp-dl">
              <div><dt>{s.title}</dt><dd>{schedule.title}</dd></div>
              <div><dt>{s.type}</dt><dd>{typeWord(schedule.log_type)}</dd></div>
              <div><dt>{s.repeat}</dt><dd>{s[schedule.repeat as "daily" | "weekly" | "monthly"]} · {schedule.interval}</dd></div>
              <div><dt>{s.startDate}</dt><dd>{fmtDate(schedule.start_date, lang)}</dd></div>
              <div><dt>{s.assignee}</dt><dd>{who(schedule.assignee_id) || s.anyone}</dd></div>
            </dl>
          </>
        ) : (
          <>
            <p className="muted">{active ? s.repeatNote : s.repeatNote + " " + s.repeatStopNote}</p>
            {field(s.title, <input required value={f.title} onChange={set("title")} maxLength={255} />)}
            {field(s.type, <select value={f.log_type} onChange={set("log_type")}>{types.map((t) => <option key={t} value={t}>{typeWord(t)}</option>)}</select>)}
            <div className="tp-two">
              {field(s.repeat, (
                <select value={f.repeat} onChange={set("repeat")}>
                  <option value="daily">{s.daily}</option>
                  <option value="weekly">{s.weekly}</option>
                  <option value="monthly">{s.monthly}</option>
                </select>
              ))}
              {field(s.every, <input type="number" min={1} max={365} value={f.interval} onChange={set("interval")} />)}
            </div>
            <div className="tp-two">
              {field(s.startDate, <input type="date" required value={f.start_date} onChange={set("start_date")} />)}
              {field(s.dueTime, <input type="time" value={f.due_time} onChange={set("due_time")} />)}
            </div>
            <div className="tp-two">
              {field(s.repeatEnds, <input type="date" value={f.end_date} onChange={set("end_date")} />)}
              {shared && field(s.assignee, (
                <select value={f.assignee_id} onChange={set("assignee_id")}>
                  <option value="">{s.anyone}</option>
                  {users.filter((u) => u.active || u.id === f.assignee_id).map((u) => <option key={u.id} value={u.id}>{personName(u.display_name, lang, u.nickname)}</option>)}
                </select>
              ))}
            </div>
            {field(s.area, (
              <select value={f.area_id} onChange={set("area_id")}>
                <option value="">{s.none}</option>
                {areas.map((a) => <option key={a.id} value={a.id}>{areaName(areas, a.id, lang)}</option>)}
              </select>
            ))}
            <div className="tp-field">
              <span>{s.items}</span>
              {itemIds.length === 0 && <span className="muted">{s.taskItemsNone}</span>}
              <div className="tp-chips">
                {itemIds.map((id) => (
                  <span key={id} className="tp-chip">{assetName(id)}
                    <button type="button" aria-label={`${s.cancel}: ${assetName(id)}`} onClick={() => setItemIds(itemIds.filter((x) => x !== id))}>×</button>
                  </span>
                ))}
              </div>
              <select value="" onChange={(e) => {
                const id = e.target.value;
                if (id && !itemIds.includes(id)) setItemIds([...itemIds, id]);
              }}>
                <option value="">+ {s.taskAddItem}</option>
                {(assets.data ?? []).filter((a) => !itemIds.includes(a.id)).map((a) => <option key={a.id} value={a.id}>{itemName(a, lang)}</option>)}
              </select>
            </div>
            {field(s.notes, <textarea rows={2} value={f.notes} onChange={set("notes")} />)}
            {err && <p className="error">{err}</p>}
            {msg && <p className="muted" role="status">{msg}</p>}
            <div className="actions">
              <button className="btn" disabled={busy} type="submit">{s.save}</button>
              <button className="btn secondary" type="button" disabled={busy} onClick={() => void put(!active)}>
                {active ? s.repeatStop : s.repeatStart}
              </button>
              <button className="btn secondary" type="button" disabled={busy} onClick={onClose}>{s.cancel}</button>
            </div>
          </>
        )}
        {!manager && (
          <div className="actions"><button className="btn secondary" type="button" onClick={onClose}>{s.cancel}</button></div>
        )}
      </form>
    </SidePanel>
  );
}
