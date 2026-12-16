import { useState } from "react";
import { Link } from "react-router";
import { api, queuedTaskIds, today, type Log, type Quantity } from "../lib/api";
import { areaName, fmtDate, itemName, Photo, PhotoInput, useAreas, useLoad, useUser } from "../lib/app";
import { useT } from "../lib/i18n";

export function Today() {
  const { s, lang } = useT();
  const { user } = useUser();
  const areas = useAreas();
  const { data: tasks, error, reload } = useLoad(() => api<Log[]>("/api/tasks?mine=true"), [], ["tasks"]);
  const [open, setOpen] = useState<Log | null>(null);
  const t = today();
  const queued = queuedTaskIds();
  const open_ = (tasks ?? []).filter((x) => !queued.has(x.id));
  const overdue = open_.filter((x) => x.due_date! < t);
  const due = open_.filter((x) => x.due_date! >= t);

  return (
    <section>
      <header className="page-head">
        <h1>
          {s.today} <small>{fmtDate(t, lang)}</small>
        </h1>
        <span className="muted">{user?.display_name}</span>
      </header>
      {error && <p className="error">{error}</p>}
      {tasks && open_.length === 0 && <p className="empty">{s.noTasks}</p>}
      {overdue.length > 0 && <h2 className="warn">{s.overdue}</h2>}
      {overdue.map((x) => (
        <TaskCard key={x.id} task={x} areaLabel={areaName(areas, x.area_id, lang)} onDone={() => setOpen(x)} />
      ))}
      {due.length > 0 && <h2>{s.dueToday}</h2>}
      {due.map((x) => (
        <TaskCard key={x.id} task={x} areaLabel={areaName(areas, x.area_id, lang)} onDone={() => setOpen(x)} />
      ))}
      {open && (
        <CompleteDialog
          task={open}
          onClose={(changed) => {
            setOpen(null);
            if (changed) reload();
          }}
        />
      )}
    </section>
  );
}

export function TaskCard({ task, areaLabel, onDone }: { task: Log; areaLabel: string; onDone?: () => void }) {
  const { s, lang } = useT();
  return (
    <article className="card task">
      <div className="task-main">
        <div className="task-title">
          {task.due_time && <span className="time">{task.due_time.slice(0, 5)}</span>}
          {task.title}
        </div>
        <div className="muted small">
          {s.logTypes[task.type as keyof typeof s.logTypes] ?? task.type}
          {areaLabel && ` · ${areaLabel}`}
          {task.status === "pending" && task.due_date !== today() && ` · ${fmtDate(task.due_date, lang)}`}
        </div>
        {task.assets.length > 0 && (
          <div className="chips">
            {task.assets.map((a) => (
              <Link key={a.id} to={`/items/${a.id}`} className="chip">
                {itemName(a, lang)} · {a.code}
              </Link>
            ))}
          </div>
        )}
        {task.notes && <p className="small">{task.notes}</p>}
      </div>
      {onDone && task.status === "pending" && (
        <button className="btn done-btn" onClick={onDone}>
          ✓
        </button>
      )}
      {task.status === "done" && task.photo_ids[0] && <Photo id={task.photo_ids[0]} />}
    </article>
  );
}

function CompleteDialog({ task, onClose }: { task: Log; onClose: (changed: boolean) => void }) {
  const { s } = useT();
  const [notes, setNotes] = useState("");
  const [photos, setPhotos] = useState<string[]>([]);
  const [qty, setQty] = useState<Quantity>({ value: 0, unit: "kg" });
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState<string>();
  const showQty = ["feeding", "harvest", "input", "sale"].includes(task.type);

  return (
    <div className="dialog-backdrop" onClick={() => onClose(false)}>
      <div className="dialog" onClick={(e) => e.stopPropagation()}>
        <h2>{task.title}</h2>
        <div className="photo-row">
          {photos.map((p) => (
            <Photo key={p} id={p} />
          ))}
          <PhotoInput onPhoto={(id) => setPhotos([...photos, id])} kind="log" refId={undefined} />
        </div>
        {showQty && (
          <div className="row">
            <label>
              {s.quantity}
              <input type="number" inputMode="decimal" step="any" min="0" value={qty.value || ""} onChange={(e) => setQty({ ...qty, value: Number(e.target.value) })} />
            </label>
            <label>
              {s.unit}
              <select value={qty.unit} onChange={(e) => setQty({ ...qty, unit: e.target.value })}>
                {["kg", "g", "l", "pcs", "bags", "trays"].map((u) => (
                  <option key={u}>{u}</option>
                ))}
              </select>
            </label>
          </div>
        )}
        <label>
          {s.notes}
          <textarea rows={2} value={notes} onChange={(e) => setNotes(e.target.value)} />
        </label>
        {err && <p className="error">{err}</p>}
        <div className="actions">
          <button className="btn secondary" onClick={() => onClose(false)}>
            {s.cancel}
          </button>
          <button
            className="btn"
            disabled={busy}
            onClick={async () => {
              setBusy(true);
              try {
                await api(`/api/tasks/${task.id}/complete`, {
                  body: { notes: notes || null, photo_ids: photos, quantities: showQty && qty.value ? [qty] : [] },
                });
                onClose(true);
              } catch (x) {
                setErr((x as Error).message);
                setBusy(false);
              }
            }}
          >
            {s.markDone}
          </button>
        </div>
      </div>
    </div>
  );
}
