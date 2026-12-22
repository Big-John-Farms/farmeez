import { useState } from "react";
import { Link } from "react-router";
import { api, today, type Asset, type Log, type Quantity } from "../lib/api";
import { fmtDate, itemName, Photo, PhotoInput } from "../lib/app";
import { useEffect } from "react";
import { useT } from "../lib/i18n";
import { WorkSymbol, workKind, workWord } from "../ui/workSymbols";
import { useTaskPanel } from "../ui/TaskPanel";
import { unitLabel } from "../lib/values";

export function innerDetails(a: Asset): Record<string, unknown> {
  const d = (a.details ?? {}) as Record<string, unknown>;
  return (d.inventory as Record<string, unknown>) ?? d;
}

export function lowStock(assets: Asset[]): Asset[] {
  return assets.filter((a) => {
    if (a.type !== "inventory") return false;
    const d = innerDetails(a);
    const qty = Number(d.quantity);
    const min = Number(d.minimum_stock ?? d.minimumStock);
    return Number.isFinite(qty) && Number.isFinite(min) && min > 0 && qty <= min;
  });
}

/** Weather from Open-Meteo, cached 30 minutes; silently absent without permission or network. */
export function WeatherNow() {
  const [wx, setWx] = useState<{ temp: number; at: number } | null>(null);
  useEffect(() => {
    const KEY = "farmeez.weather";
    try {
      const cached = JSON.parse(localStorage.getItem(KEY) ?? "null");
      if (cached && Date.now() - cached.at < 30 * 60 * 1000) {
        setWx(cached);
        return;
      }
    } catch {
      /* ignore a broken cache */
    }
    if (!navigator.geolocation) return;
    navigator.geolocation.getCurrentPosition(
      async (pos) => {
        try {
          const r = await fetch(
            `https://api.open-meteo.com/v1/forecast?latitude=${pos.coords.latitude}&longitude=${pos.coords.longitude}&current=temperature_2m&timezone=auto`,
          );
          const j = await r.json();
          const value = { temp: Number(j.current?.temperature_2m), at: Date.now() };
          if (Number.isFinite(value.temp)) {
            setWx(value);
            localStorage.setItem(KEY, JSON.stringify(value));
          }
        } catch {
          /* offline: the page works without weather */
        }
      },
      () => {},
      { timeout: 8000, maximumAge: 10 * 60 * 1000 },
    );
  }, []);
  return wx ? <> · {Math.round(wx.temp)}°C</> : null;
}

export function TaskCard({ task, areaLabel, onDone }: { task: Log; areaLabel: string; onDone?: () => void }) {
  const { s, lang } = useT();
  const tp = useTaskPanel(onDone ? () => onDone() : undefined);
  return (
    <article className="card task">
      {tp.panel}
      <div className="task-main">
        <div className="task-title">
          <WorkSymbol kind={workKind(task)} size={22} />{" "}
          {task.due_time && <span className="time">{task.due_time.slice(0, 5)}</span>}
          <button type="button" className="linklike" onClick={() => tp.open(task)}>{task.title}</button>
        </div>
        <div className="muted small">
          {workWord(s, workKind(task))}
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

export function CompleteDialog({ task, onClose }: { task: Log; onClose: (changed: boolean) => void }) {
  const { s, lang } = useT();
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
                  <option key={u} value={u}>{unitLabel(u, lang)}</option>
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
