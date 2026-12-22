// Finish an alert like a task: a few big choices, notes, photo. Same dialog look as finishing a job.
import { CircleCheck, Droplets, Pencil, ShoppingCart, Sparkles, Wrench, BellOff, PowerOff, ClipboardCheck, type LucideIcon } from "lucide-react";
import { useRef, useState } from "react";
import { api, type Alert } from "../lib/api";
import { isManager, Photo, PhotoInput, useUser } from "../lib/app";
import { useT } from "../lib/i18n";

const CHOICE_ICONS: Record<string, LucideIcon> = {
  checked: ClipboardCheck, fixed: Wrench, changed_water: Droplets, cleaned_sensor: Sparkles, ordered: ShoppingCart, false_alarm: BellOff, not_in_use: PowerOff, other: Pencil,
};

export function AlertDialog({ alert, title, sub, stock, onClose }: { alert: Alert; title: string; sub?: string; stock?: boolean; onClose: (changed: boolean) => void }) {
  const { s } = useT();
  const { user } = useUser();
  const silent = alert.point === "offline" || alert.point === "do_lost";
  const choices = silent ? ["checked", "fixed", "cleaned_sensor", ...(isManager(user) ? ["not_in_use"] : []), "other"]
    : stock ? ["checked", "ordered", "false_alarm", "other"] : ["checked", "fixed", "changed_water", "cleaned_sensor", "false_alarm", "other"];
  const [action, setAction] = useState<string>();
  const [notes, setNotes] = useState("");
  const [photos, setPhotos] = useState<string[]>([]);
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState<string>();
  const [result, setResult] = useState<Alert>();
  // One id per opening of the dialog: sending twice still makes one work record.
  const requestId = useRef(globalThis.crypto?.randomUUID?.() ?? `${Date.now().toString(16)}-0000-4000-8000-${Math.random().toString(16).slice(2, 14).padEnd(12, "0")}`);

  const save = async () => {
    if (!action) return;
    setBusy(true);
    setErr(undefined);
    try {
      const r = await api<Alert>(`/api/alerts/${alert.id}/handle`, {
        body: { action, notes: notes.trim() || null, photo_ids: photos.filter((p) => !p.startsWith("local:")), request_id: requestId.current },
      });
      setResult(r);
    } catch (x) {
      setErr((x as Error).message);
    }
    setBusy(false);
  };

  return (
    <div className="dialog-backdrop" onClick={() => onClose(!!result)}>
      <div className="dialog alert-dialog" role="dialog" aria-modal="true" onClick={(e) => e.stopPropagation()}>
        <h2>{title}</h2>
        {sub && <p className="muted">{sub}</p>}
        {result ? (
          <>
            <p className="alert-result" role="status">
              <CircleCheck size={28} aria-hidden /> <span>{result.state === "resolved" ? s.alertSavedClosed : s.alertSavedStillBad}</span>
            </p>
            <div className="actions"><button className="btn" onClick={() => onClose(true)}>{s.done}</button></div>
          </>
        ) : (
          <>
            <p className="alert-q">{s.alertWhatDid}</p>
            <div className="alert-choices" role="radiogroup" aria-label={s.alertWhatDid}>
              {choices.map((c) => {
                const I = CHOICE_ICONS[c];
                const on = action === c;
                return (
                  <button key={c} type="button" role="radio" aria-checked={on} className={`alert-choice ${on ? "on" : ""}`} onClick={() => setAction(c)}>
                    <I size={26} aria-hidden />
                    <span>{s.alertActions[c]}</span>
                    {on && <CircleCheck className="alert-tick" size={22} aria-hidden />}
                  </button>
                );
              })}
            </div>
            <label>
              {s.alertNotes}
              <textarea rows={3} value={notes} onChange={(e) => setNotes(e.target.value)} />
            </label>
            <div className="photo-row">
              {photos.map((p) => <Photo key={p} id={p} />)}
              <PhotoInput onPhoto={(id) => setPhotos([...photos, id])} kind="log" refId={undefined} />
            </div>
            {err && <p className="error">{err}</p>}
            {!action && <p className="muted small">{s.alertPickOne}</p>}
            <div className="actions">
              <button className="btn secondary" onClick={() => onClose(false)}>{s.cancel}</button>
              <button className="btn" disabled={busy || !action} onClick={save}>{s.save}</button>
            </div>
          </>
        )}
      </div>
    </div>
  );
}
