import { useEffect, useState } from "react";
import { Link, useNavigate, useParams } from "react-router";
import { api, ApiError, openPdf, type Asset, type Log, type Quantity } from "../lib/api";
import { areaName, fmtDateTime, itemName, Photo, PhotoInput, useAreas, useLoad, useUser, isManager } from "../lib/app";
import { DETAIL_FIELDS, useT } from "../lib/i18n";

const TYPES = ["plant", "animal", "equipment", "structure", "land", "water", "group"] as const;

export function Items() {
  const { s, lang } = useT();
  const areas = useAreas();
  const [type, setType] = useState("");
  const [q, setQ] = useState("");
  const [picked, setPicked] = useState<Set<string>>(new Set());
  const { data } = useLoad(
    () => api<Asset[]>(`/api/assets?${new URLSearchParams({ ...(type && { type }), ...(q && { q }) })}`),
    [type, q],
    ["asset"],
  );
  const toggle = (id: string) => {
    const n = new Set(picked);
    if (n.has(id)) n.delete(id);
    else n.add(id);
    setPicked(n);
  };

  return (
    <section>
      <header className="page-head">
        <h1>{s.items}</h1>
        <Link className="btn" to="/items/new">
          + {s.newItem}
        </Link>
      </header>
      <div className="row">
        <input type="search" placeholder={s.search} value={q} onChange={(e) => setQ(e.target.value)} />
        <select value={type} onChange={(e) => setType(e.target.value)}>
          <option value="">{s.type}</option>
          {TYPES.map((t) => (
            <option key={t} value={t}>
              {s.assetTypes[t]}
            </option>
          ))}
        </select>
      </div>
      {picked.size > 0 && (
        <button className="btn secondary wide" onClick={() => openPdf(`/api/labels.pdf?${[...picked].map((i) => `ids=${i}`).join("&")}`)}>
          {s.printLabels} ({picked.size})
        </button>
      )}
      <ul className="list">
        {(data ?? []).map((a) => (
          <li key={a.id} className="card item-row">
            <input type="checkbox" checked={picked.has(a.id)} onChange={() => toggle(a.id)} aria-label={s.printLabel} />
            <Link to={`/items/${a.id}`} className="item-link">
              {a.photo_id ? <Photo id={a.photo_id} /> : <div className="photo placeholder" />}
              <div>
                <div className="item-name">{itemName(a, lang)}</div>
                <div className="muted small">
                  {s.assetTypes[a.type as keyof typeof s.assetTypes]} · {a.code}
                  {a.area_id && ` · ${areaName(areas, a.area_id, lang)}`}
                </div>
              </div>
            </Link>
          </li>
        ))}
      </ul>
    </section>
  );
}

export function CodeRedirect() {
  const { code } = useParams();
  const navigate = useNavigate();
  const { s } = useT();
  const [missing, setMissing] = useState(false);
  useEffect(() => {
    api<Asset>(`/api/assets/by-code/${code}`)
      .then((a) => navigate(`/items/${a.id}`, { replace: true }))
      .catch((e) => (e instanceof ApiError && e.status === 404 ? setMissing(true) : null));
  }, [code, navigate]);
  return missing ? (
    <section>
      <p className="error">
        {s.notFound}: {code}
      </p>
      <Link to="/scan">{s.scan}</Link>
    </section>
  ) : (
    <p className="loading">…</p>
  );
}

export function ItemNew() {
  const { s, lang } = useT();
  const areas = useAreas();
  const navigate = useNavigate();
  const [f, setF] = useState({ type: "plant", name: "", name_th: "", area_id: "", notes: "" });
  const [details, setDetails] = useState<Record<string, string>>({});
  const [photo, setPhoto] = useState<string | null>(null);
  const [err, setErr] = useState<string>();

  return (
    <section>
      <h1>{s.newItem}</h1>
      <form
        onSubmit={async (e) => {
          e.preventDefault();
          try {
            const a = await api<Asset>("/api/assets", {
              body: {
                ...f,
                name_th: f.name_th || null,
                area_id: f.area_id || null,
                notes: f.notes || null,
                photo_id: photo,
                details: Object.fromEntries(Object.entries(details).filter(([, v]) => v)),
              },
            });
            navigate(`/items/${a.id}`, { replace: true });
          } catch (x) {
            setErr((x as Error).message);
          }
        }}
      >
        <div className="photo-row">
          {photo && <Photo id={photo} />}
          <PhotoInput onPhoto={setPhoto} label={photo ? s.takePhoto : s.addPhoto} kind="asset" refId={undefined} />
        </div>
        <div className="segmented wrap">
          {TYPES.map((t) => (
            <button type="button" key={t} className={f.type === t ? "on" : ""} onClick={() => setF({ ...f, type: t })}>
              {s.assetTypes[t]}
            </button>
          ))}
        </div>
        <label>
          {s.name}
          <input required value={f.name} onChange={(e) => setF({ ...f, name: e.target.value })} />
        </label>
        <label>
          {s.nameTh}
          <input value={f.name_th} onChange={(e) => setF({ ...f, name_th: e.target.value })} />
        </label>
        <label>
          {s.area}
          <select value={f.area_id} onChange={(e) => setF({ ...f, area_id: e.target.value })}>
            <option value="">{s.none}</option>
            {areas.map((a) => (
              <option key={a.id} value={a.id}>
                {areaName(areas, a.id, lang)}
              </option>
            ))}
          </select>
        </label>
        {DETAIL_FIELDS[f.type].map((k) => (
          <label key={k}>
            {s.fields[k]}
            <input
              type={k === "born" || k === "planted" ? "date" : "text"}
              value={details[k] ?? ""}
              onChange={(e) => setDetails({ ...details, [k]: e.target.value })}
            />
          </label>
        ))}
        <label>
          {s.notes}
          <textarea rows={3} value={f.notes} onChange={(e) => setF({ ...f, notes: e.target.value })} />
        </label>
        {err && <p className="error">{err}</p>}
        <button className="btn wide">{s.save}</button>
      </form>
    </section>
  );
}

export function ItemDetail() {
  const { id } = useParams();
  const { s, lang } = useT();
  const { user } = useUser();
  const areas = useAreas();
  const { data: a, reload } = useLoad(() => api<Asset>(`/api/assets/${id}`), [id], ["asset"]);
  const { data: logs, reload: reloadLogs } = useLoad(() => api<Log[]>(`/api/assets/${id}/logs`), [id], ["log", "tasks"]);
  const [logging, setLogging] = useState(false);
  if (!a) return <p className="loading">…</p>;

  return (
    <section>
      <header className="page-head">
        <h1>{itemName(a, lang)}</h1>
        <span className="code">{a.code}</span>
      </header>
      <div className="hero">
        {a.photo_id ? <Photo id={a.photo_id} thumb={false} /> : <div className="photo placeholder" />}
        <PhotoInput
          label={s.takePhoto}
          onPhoto={async (pid) => {
            await api(`/api/assets/${a.id}`, { method: "PATCH", body: { photo_id: pid } });
            reload();
          }}
          kind="asset"
          refId={a.id}
        />
      </div>
      <dl className="facts">
        <dt>{s.type}</dt>
        <dd>{s.assetTypes[a.type as keyof typeof s.assetTypes]}</dd>
        {a.area_id && (
          <>
            <dt>{s.area}</dt>
            <dd>{areaName(areas, a.area_id, lang)}</dd>
          </>
        )}
        {Object.entries(a.details).map(([k, v]) => (
          <div key={k} className="fact">
            <dt>{s.fields[k as keyof typeof s.fields] ?? k}</dt>
            <dd>{v}</dd>
          </div>
        ))}
      </dl>
      {a.notes && <p>{a.notes}</p>}
      <div className="actions">
        <button className="btn" onClick={() => setLogging(true)}>
          + {s.addLog}
        </button>
        <button className="btn secondary" onClick={() => openPdf(`/api/labels.pdf?ids=${a.id}`)}>
          {s.printLabel}
        </button>
        {isManager(user) && a.status === "active" && (
          <button
            className="btn secondary"
            onClick={async () => {
              await api(`/api/assets/${a.id}`, { method: "PATCH", body: { status: "archived" } });
              reload();
            }}
          >
            {s.archive}
          </button>
        )}
      </div>
      <h2>{s.history}</h2>
      <ul className="timeline">
        {(logs ?? []).map((l) => (
          <li key={l.id}>
            <div className="muted small">
              {fmtDateTime(l.timestamp, lang)} · {s.logTypes[l.type as keyof typeof s.logTypes] ?? l.type}
            </div>
            <div>{l.title}</div>
            {l.quantities.map((q, i) => (
              <span key={i} className="chip">
                {q.value} {q.unit} {q.label ?? ""}
              </span>
            ))}
            {l.notes && <p className="small">{l.notes}</p>}
            <div className="photo-row">
              {l.photo_ids.map((p) => (
                <Photo key={p} id={p} />
              ))}
            </div>
          </li>
        ))}
      </ul>
      {logging && (
        <LogDialog
          asset={a}
          onClose={(changed) => {
            setLogging(false);
            if (changed) reloadLogs();
          }}
        />
      )}
    </section>
  );
}

const LOG_CHOICES = {
  plant: ["observation", "input", "treatment", "harvest", "activity"],
  animal: ["feeding", "observation", "treatment", "birth", "movement", "slaughter", "sale", "death"],
  equipment: ["maintenance", "observation", "activity"],
  structure: ["maintenance", "observation", "activity"],
  land: ["input", "observation", "activity"],
  water: ["observation", "input", "activity"],
  group: ["feeding", "observation", "treatment", "harvest", "movement", "sale"],
} as Record<string, string[]>;

function LogDialog({ asset, onClose }: { asset: Asset; onClose: (changed: boolean) => void }) {
  const { s } = useT();
  const choices = LOG_CHOICES[asset.type] ?? ["activity"];
  const [type, setType] = useState(choices[0]);
  const [title, setTitle] = useState("");
  const [notes, setNotes] = useState("");
  const [photos, setPhotos] = useState<string[]>([]);
  const [qty, setQty] = useState<Quantity>({ value: 0, unit: "kg" });
  const [err, setErr] = useState<string>();
  const typeLabel = s.logTypes[type as keyof typeof s.logTypes];

  return (
    <div className="dialog-backdrop" onClick={() => onClose(false)}>
      <div className="dialog" onClick={(e) => e.stopPropagation()}>
        <h2>{s.addLog}</h2>
        <div className="segmented wrap">
          {choices.map((c) => (
            <button key={c} type="button" className={c === type ? "on" : ""} onClick={() => setType(c)}>
              {s.logTypes[c as keyof typeof s.logTypes]}
            </button>
          ))}
        </div>
        <label>
          {s.title}
          <input placeholder={typeLabel} value={title} onChange={(e) => setTitle(e.target.value)} />
        </label>
        <div className="row">
          <label>
            {s.quantity}
            <input type="number" inputMode="decimal" step="any" min="0" value={qty.value || ""} onChange={(e) => setQty({ ...qty, value: Number(e.target.value) })} />
          </label>
          <label>
            {s.unit}
            <select value={qty.unit} onChange={(e) => setQty({ ...qty, unit: e.target.value })}>
              {["kg", "g", "l", "ml", "pcs", "bags", "h", "km"].map((u) => (
                <option key={u}>{u}</option>
              ))}
            </select>
          </label>
        </div>
        <label>
          {s.notes}
          <textarea rows={2} value={notes} onChange={(e) => setNotes(e.target.value)} />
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
            onClick={async () => {
              try {
                await api("/api/logs", {
                  body: {
                    type,
                    title: title || typeLabel,
                    notes: notes || null,
                    asset_ids: [asset.id],
                    photo_ids: photos,
                    quantities: qty.value ? [qty] : [],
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
    </div>
  );
}
