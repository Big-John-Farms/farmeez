import { useEffect, useState } from "react";
import { useNavigate, useSearchParams } from "react-router";
import { api, fetchAllAssets, today, type Asset, type Log, type Quantity } from "../lib/api";
import { fmtDate, fmtDateTime, itemName, personName, Photo, PhotoInput, useLoad, useUsers } from "../lib/app";
import { useT } from "../lib/i18n";
import { WorkSymbol, workKind, workWord } from "../ui/workSymbols";
import { Card, EmptyState, PageHeader } from "../ui";
import { CURRENCY_CODE, formatMoney } from "../lib/money";
import { fmtQty, unitLabel } from "../lib/values";

// Same physical units as the Go Record flow (B1): one unit per work type, no amount
// for check/fix/note/plant-style entries.
const UNIT_BY_TYPE: Record<string, string | null> = {
  feeding: "kg",
  harvest: "kg",
  input: "kg",
  treatment: "ml",
  activity: "L",
  observation: null,
  maintenance: null,
  movement: null,
  birth: null,
  death: null,
  slaughter: null,
  sale: CURRENCY_CODE,
};

const MONEY_TYPES = new Set(["sale"]);

export function Logs() {
  const { s, lang } = useT();
  const navigate = useNavigate();
  const [type, setType] = useState("");
  const [itemId, setItemId] = useState("");
  const [who, setWho] = useState("");
  const [from, setFrom] = useState("");
  const [to, setTo] = useState("");
  const [visible, setVisible] = useState(50);
  // "Record" in the top bar opens this page with the form ready.
  const [search, setSearch] = useSearchParams();
  const recording = search.get("record") === "1";
  const setRecording = (on: boolean) => setSearch(on ? { record: "1" } : {}, { replace: true });

  const params = new URLSearchParams({ limit: "500" });
  if (type) params.set("type", type);
  if (itemId) params.set("asset_id", itemId);
  if (who) params.set("created_by", who);
  if (from) params.set("since", `${from}T00:00:00`);
  if (to) params.set("until", `${to}T23:59:59`);

  const { data, error, reload } = useLoad(
    () => api<Log[]>(`/api/logs?${params.toString()}`),
    [type, itemId, who, from, to],
    ["log"],
  );
  const { data: assets } = useLoad(() => fetchAllAssets(), [], ["asset"]);
  const users = useUsers();
  const userName = (id: string | null) => personName(users.find((u) => u.id === id)?.display_name ?? "", lang, users.find((u) => u.id === id)?.nickname);
  useEffect(() => { setVisible(50); }, [type, itemId, who, from, to]);

  const rows = data ?? [];
  const shown = rows.slice(0, visible);
  const pad = (n: number) => String(n).padStart(2, "0");
  const dayKey = (iso: string) => {
    const d = new Date(iso);
    return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
  };
  const groups: { day: string; items: Log[] }[] = [];
  for (const row of shown) {
    const key = dayKey(row.timestamp);
    const last = groups[groups.length - 1];
    if (last && last.day === key) last.items.push(row);
    else groups.push({ day: key, items: [row] });
  }

  return (
    <section>
      <PageHeader
        title={s.history}
        actions={<button type="button" className="btn" onClick={() => setRecording(!recording)}>+ {s.recordWork}</button>}
      />
      {recording && (
        <RecordWork
          assets={assets ?? []}
          onClose={(changed) => {
            setRecording(false);
            if (changed) reload();
          }}
        />
      )}
      <div className="ui-filters" role="search">
        <select className="ui-input" value={type} onChange={(e) => setType(e.target.value)} aria-label={s.type}>
          <option value="">{s.type}</option>
          {Object.entries(s.logTypes).map(([k, v]) => <option key={k} value={k}>{v}</option>)}
        </select>
        <select className="ui-input" value={itemId} onChange={(e) => setItemId(e.target.value)} aria-label={s.item}>
          <option value="">{s.item}</option>
          {(assets ?? []).map((a) => <option key={a.id} value={a.id}>{itemName(a, lang)}</option>)}
        </select>
        <select className="ui-input" value={who} onChange={(e) => setWho(e.target.value)} aria-label={s.who}>
          <option value="">{s.who}</option>
          {users.map((u) => <option key={u.id} value={u.id}>{personName(u.display_name, lang, u.nickname)}</option>)}
        </select>
        <input className="ui-input" type="date" value={from} onChange={(e) => setFrom(e.target.value)} aria-label={s.fromDate} />
        <input className="ui-input" type="date" value={to} onChange={(e) => setTo(e.target.value)} aria-label={s.toDate} />
      </div>
      {error && <p className="error">{error}</p>}
      {data && rows.length === 0 && <EmptyState icon="logs" text={s.noLogs} />}
      {groups.map((g) => (
        <Card key={g.day} title={fmtDate(g.day, lang)}>
          {g.items.map((l) => (
            <article key={l.id} className="log-row">
              <div className="task-title">
                <WorkSymbol kind={workKind(l)} size={22} /> {l.title}
                {l.supersedes_id && <span className="pill">{s.edited}</span>}
              </div>
              <div className="muted small">
                {workWord(s, workKind(l))} · {fmtDateTime(l.timestamp, lang)}
                {l.created_by && userName(l.created_by) ? ` · ${userName(l.created_by)}` : ""}
              </div>
              {l.assets.length > 0 && (
                <div className="chips">
                  {l.assets.map((a) => (
                    <button key={a.id} className="chip" onClick={() => navigate(`/items/${a.id}`)}>
                      {itemName(a, lang)} · {a.code}
                    </button>
                  ))}
                </div>
              )}
              {l.quantities.length > 0 && (
                <div className="chips">
                  {l.quantities.map((q, i) => (
                    <span key={i} className="chip">
                      {MONEY_TYPES.has(l.type) && q.unit === CURRENCY_CODE ? formatMoney(q.value) : `${fmtQty(q.value, lang)} ${unitLabel(q.unit, lang)}`}
                      {q.label ? ` ${q.label}` : ""}
                    </span>
                  ))}
                </div>
              )}
              {l.photo_ids.length > 0 && (
                <div className="photo-row">{l.photo_ids.map((p) => <Photo key={p} id={p} />)}</div>
              )}
              {l.notes && <p className="small">{l.notes}</p>}
            </article>
          ))}
        </Card>
      ))}
      {rows.length > visible && (
        <div className="row" style={{ justifyContent: "space-between", alignItems: "center", marginTop: 10 }}>
          <span className="muted small">{s.showingCount.replace("{n}", String(shown.length)).replace("{total}", String(rows.length))}</span>
          <button type="button" className="btn secondary" onClick={() => setVisible((v) => v + 50)}>
            {s.showMore} (+{Math.min(50, rows.length - visible)})
          </button>
        </div>
      )}
    </section>
  );
}


function RecordWork({ assets, onClose }: { assets: Asset[]; onClose: (changed: boolean) => void }) {
  const { s, lang } = useT();
  const [type, setType] = useState("activity");
  const [assetId, setAssetId] = useState("");
  const [amount, setAmount] = useState("");
  const [date, setDate] = useState(today());
  const [note, setNote] = useState("");
  const [photos, setPhotos] = useState<string[]>([]);
  const [err, setErr] = useState<string>();
  const unit = UNIT_BY_TYPE[type] ?? null;
  const typeLabel = s.logTypes[type as keyof typeof s.logTypes] ?? type;

  return (
    <div className="card">
      <h2>{s.recordWork}</h2>
      <div className="segmented wrap">
        {Object.entries(s.logTypes).map(([k, v]) => (
          <button key={k} type="button" className={k === type ? "on" : ""} onClick={() => setType(k)}>
            {v}
          </button>
        ))}
      </div>
      <label>
        {s.item}
        <select value={assetId} onChange={(e) => setAssetId(e.target.value)} required>
          <option value="">—</option>
          {assets.map((a) => (
            <option key={a.id} value={a.id}>
              {itemName(a, lang)} · {a.code}
            </option>
          ))}
        </select>
      </label>
      <div className="row">
        {unit && (
          <label>
            {MONEY_TYPES.has(type) ? s.amount : s.quantity}
            <input
              type="number"
              inputMode="decimal"
              step="any"
              min="0"
              value={amount}
              onChange={(e) => setAmount(e.target.value)}
            />
          </label>
        )}
        {unit && (
          <label>
            {s.unit}
            <input value={unitLabel(unit, lang)} readOnly />
          </label>
        )}
        <label>
          {s.startDate}
          <input type="date" value={date} onChange={(e) => setDate(e.target.value)} />
        </label>
      </div>
      <label>
        {s.notes}
        <textarea rows={2} value={note} onChange={(e) => setNote(e.target.value)} />
      </label>
      <div className="photo-row">
        {photos.map((p) => (
          <Photo key={p} id={p} />
        ))}
        <PhotoInput onPhoto={(id) => setPhotos([...photos, id])} kind="log" refId={undefined} />
      </div>
      {err && <p className="error">{err}</p>}
      <div className="actions">
        <button className="btn secondary" onClick={() => onClose(false)}>
          {s.cancel}
        </button>
        <button
          className="btn"
          disabled={!assetId || !date}
          onClick={async () => {
            try {
              const qty: Quantity[] = []
              const value = Number(amount)
              if (unit && Number.isFinite(value) && value > 0) qty.push({ value, unit })
              await api("/api/logs", {
                body: {
                  type,
                  title: typeLabel,
                  notes: note || null,
                  asset_ids: [assetId],
                  photo_ids: photos,
                  quantities: qty,
                  timestamp: new Date(`${date}T12:00:00`).toISOString(),
                },
              });
              onClose(true);
            } catch (x) {
              setErr((x as Error).message);
            }
          }}
        >
          {s.save}
        </button>
      </div>
    </div>
  );
}
