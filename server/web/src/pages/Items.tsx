import { useEffect, useMemo, useState } from "react";
import { Link, useNavigate, useParams } from "react-router";
import { api, ApiError, openPdf, today, type Asset, type Log } from "../lib/api";
import { areaName, fmtDate, itemName, Photo, PhotoInput, useAreas, useLoad, useUser, isManager } from "../lib/app";
import { DETAIL_FIELDS, useT } from "../lib/i18n";
import { DETAIL_LABEL_ALIAS, flattenDetails } from "./ItemDetail";

const KINDS = {
  animals: ["animal", "group"],
  crops: ["plant"],
  places: ["land", "water", "structure", "equipment"],
} as const;

const PLAN_KIND: Record<PlannedDate["key"], WorkKind> = {
  expected_harvest_date: "harvest", expected_birth_date: "birth", expected_butcher_date: "butchering", next_service_date: "maintenance",
};
type SortBy = "next" | "name" | "age";

import { EmptyState, ItemPicture, workKind } from "../ui";
import { addDays, type PlannedDate } from "../lib/calendar";
import { dayGap, flat, latePlans, nextUp, SECTIONS, sectionOf, span, type NextUp } from "../lib/itemFacts";
import { fmtQty, unitLabel, valueLabel } from "../lib/values";
import { pictureKey } from "../ui/ItemPicture";
import { WORK_FILL, WorkIcon, type WorkKind } from "../ui/workSymbols";

const TYPES = ["plant", "animal", "equipment", "structure", "land", "water", "group", "inventory"] as const;

// Hub stores synced details nested by type (plan 6.2); map UI fields to canonical keys.
const DETAIL_KEY_BY_TYPE: Record<string, string> = {
  plant: "plant",
  animal: "animal",
  equipment: "equipment",
  structure: "structure",
  land: "field",
  water: "water",
  group: "animal",
};
const DETAIL_KEY_ALIAS: Record<string, string> = {
  planted: "plant_date",
  born: "birth_date",
  make: "brand",
  hours: "running_hours",
  size: "area_value",
  unitCost: "unit_cost",
  minimumStock: "minimum_stock",
  bagSize: "bag_size",
  expiryDate: "expiry_date",
};
const NUMERIC_DETAIL_FIELDS = new Set(["count", "hours", "size", "quantity", "unitCost", "minimumStock", "bagSize"]);
const DETAIL_FIELD_BY_TYPE: Record<string, Record<string, string>> = {
  group: { count: "group_count" },
};

// Show both canonical nested details and older flat/custom Hub entries.
export function Items({ kind }: { kind?: keyof typeof KINDS }) {
  const { s, lang } = useT();
  const { user } = useUser();
  const manager = isManager(user);
  const areas = useAreas();
  const now = today();
  const [type, setType] = useState("");
  const [section, setSection] = useState("");
  const [sort, setSort] = useState<SortBy>("next");
  const [q, setQ] = useState("");
  const [picked, setPicked] = useState<Set<string>>(new Set());
  const { data } = useLoad(
    () => api<Asset[]>(`/api/assets?${new URLSearchParams({ limit: "1000", ...((type || kind) && { type: type || KINDS[kind!].join(",") }), ...(q && { q }) })}`),
    [type, q],
    ["asset"],
  );
  // The tasks route returns pending (open) jobs by default and orders them by due date; ask for
  // that explicitly so a default change cannot fill the list with finished work.
  const tasks = useLoad(() => api<Log[]>(`/api/tasks?status=pending&due_to=${addDays(now, 366)}&limit=1000`), [], ["tasks", "log"]);
  const toggle = (id: string) => {
    const n = new Set(picked);
    if (n.has(id)) n.delete(id);
    else n.add(id);
    setPicked(n);
  };
  const cards = useMemo(() => (data ?? []).map((a) => {
    const facts = flat(a.details);
    const start = String(facts.birth_date ?? facts.plant_date ?? "").slice(0, 10);
    const covers = (t: Log, p: PlannedDate) => workKind(t) === PLAN_KIND[p.key];
    return { a, facts, start: /^\d{4}-\d{2}-\d{2}$/.test(start) ? start : "", section: sectionOf(a, pictureKey(a)), next: nextUp(a, tasks.data ?? [], now, covers), late: latePlans(a, tasks.data ?? [], now, covers), tasksState: tasks.error ? "failed" as const : tasks.data ? "loaded" as const : "loading" as const };
  }), [data, tasks.data, tasks.error, now]); // a failed load changes the card text too
  const order = (x: (typeof cards)[number], y: (typeof cards)[number]) => {
    const names = itemName(x.a, lang).localeCompare(itemName(y.a, lang), lang, { numeric: true });
    if (sort === "next") return (x.next[0]?.day ?? "9999").localeCompare(y.next[0]?.day ?? "9999") || names;
    if (sort === "age") return (x.start || "9999").localeCompare(y.start || "9999") || names;
    return names;
  };
  const sections = SECTIONS
    .map((key) => ({ key, rows: cards.filter((c) => c.section === key).sort(order) }))
    .filter((x) => x.rows.length > 0);
  const shown = sections.filter((x) => !section || x.key === section);

  return (
    <section>
      <header className="page-head">
        <h1>
          {kind === "animals" ? s.animals : kind === "crops" ? s.crops : kind === "places" ? s.placesEquipment : s.items} <span className="muted count">{data ? data.length : "…"} {s.itemCount}</span>
        </h1>
        {manager && (
          <Link className="btn" to="/items/new">
            + {s.newItem}
          </Link>
        )}
      </header>
      <div className="row asset-tools">
        <input type="search" placeholder={s.search} aria-label={s.search} value={q} onChange={(e) => setQ(e.target.value)} />
        {!kind && (
          <select value={type} aria-label={s.type} onChange={(e) => { setType(e.target.value); setSection(""); }}>
            <option value="">{s.type}</option>
            {TYPES.map((t) => (
              <option key={t} value={t}>
                {s.assetTypes[t]}
              </option>
            ))}
          </select>
        )}
        <select value={sort} aria-label={s.sortBy} onChange={(e) => setSort(e.target.value as SortBy)}>
          <option value="next">{s.sortBy}: {s.sortNext}</option>
          <option value="name">{s.sortBy}: {s.name}</option>
          <option value="age">{s.sortBy}: {s.sortOldest}</option>
        </select>
      </div>
      {sections.length > 1 && (
        <div className="asset-filter" role="group" aria-label={s.type}>
          <button type="button" className={section ? "" : "on"} aria-pressed={!section} onClick={() => setSection("")}>{s.allTypes}</button>
          {sections.map((x) => (
            <button key={x.key} type="button" className={section === x.key ? "on" : ""} aria-pressed={section === x.key} onClick={() => setSection(section === x.key ? "" : x.key)}>
              {s.kindSections[x.key]} {x.rows.length}
            </button>
          ))}
        </div>
      )}
      {picked.size > 0 && (
        <button className="btn secondary wide" onClick={() => openPdf(`/api/labels.pdf?${[...picked].map((i) => `ids=${i}`).join("&")}`)}>
          {s.printLabels} ({picked.size})
        </button>
      )}
      {data?.length === 0 && <EmptyState icon={kind === "crops" ? "plant" : kind === "places" ? "land" : "animal"} text={q || type ? s.nothingFound : s.noItemsYet} action={manager ? <Link className="btn" to="/items/new">+ {s.newItem}</Link> : undefined} />}
      {shown.map((x) => (
        <div key={x.key} className="asset-section">
          <h2>{s.kindSections[x.key]} <span className="muted count">{x.rows.length}</span></h2>
          <ul className="asset-grid">
            {x.rows.map((c) => (
              <AssetCard key={c.a.id} {...c} place={c.a.area_id ? areaName(areas, c.a.area_id, lang) : ""} now={now}
                picked={picked.has(c.a.id)} onPick={() => toggle(c.a.id)} />
            ))}
          </ul>
        </div>
      ))}
    </section>
  );
}

function AssetCard({ a, facts, start, next, late, tasksState, place, now, picked, onPick }: {
  a: Asset; facts: Record<string, unknown>; start: string; next: NextUp<Log>[]; late: PlannedDate[]; tasksState: "loading" | "failed" | "loaded"; place: string; now: string; picked: boolean; onPick: () => void;
}) {
  const { s, lang } = useT();
  const text = (k: string) => (typeof facts[k] === "string" || typeof facts[k] === "number" ? String(facts[k]).trim() : "");
  const count = Number(facts.group_count ?? facts.count ?? 0);
  const age = start && start <= now ? span(dayGap(start, now)) : null;
  const ageText = age && (a.type === "plant"
    ? s.plantedAgo.replace("{age}", (age.unit === "years" ? s.spanYears : age.unit === "months" ? s.spanMonths : s.spanDays).replace("{n}", String(age.n)))
    : (age.unit === "years" ? s.ageYears : age.unit === "months" ? s.ageMonths : s.ageDays).replace("{n}", String(age.n)));
  const health = text("health");
  const line = [
    count > 1 ? `× ${count}` : "", text("breed") || text("variety"),
    text("sex") ? valueLabel("sex", text("sex"), lang) : "", ageText || "",
    Number(facts.weight_kg) > 0 ? `${fmtQty(Number(facts.weight_kg), lang)} ${unitLabel("kg", lang)}` : "",
    Number(facts.yield_total) > 0 ? `${s.fields.yieldTotal} ${fmtQty(Number(facts.yield_total), lang)} ${unitLabel(text("yield_unit") || "kg", lang)}` : "",
  ].filter(Boolean);
  const when = (day: string) => {
    const gap = dayGap(now, day);
    if (gap === 0) return s.today;
    if (gap === 1) return s.tomorrow;
    if (gap < 0) return s.daysLate.replace("{n}", String(-gap));
    return gap <= 60 ? s.inDays.replace("{n}", String(gap)) : fmtDate(day, lang);
  };
  const planWord = (p: PlannedDate) =>
    p.key === "expected_harvest_date" ? s.expectedHarvest : p.key === "expected_birth_date" ? s.expectedBirth : p.key === "expected_butcher_date" ? s.expectedButcher : s.serviceDue;
  return (
    <li className="card asset-card">
      <Link to={`/items/${a.id}`} className="asset-link">
        <span className="asset-photo"><ItemPicture item={a} size={148} /></span>
        <span className="asset-main">
          <span className="asset-name">{itemName(a, lang)}</span>
          <span className="asset-place">{[place, a.code].filter(Boolean).join(" · ")}</span>
          {line.length > 0 && <span className="asset-facts">{line.join(" · ")}</span>}
          {health && <span className={`asset-health${/^(healthy|good|ok)$/i.test(health) ? "" : " bad"}`}>{valueLabel("health", health, lang)}</span>}
        </span>
        {a.notes && <span className="asset-notes">{a.notes}</span>}
        <span className="asset-next">
          {next.length === 0 && (
            <span className="muted">
              {tasksState === "failed" ? s.tasksUnavailable : tasksState === "loading" ? "…" : s.nothingNext}
            </span>
          )}
          {next.map((n) => {
            const kind = n.task ? workKind(n.task) : PLAN_KIND[n.plan!.key];
            return (
              <span key={n.task?.id ?? n.plan!.key} className={`asset-step${n.day < now ? " late" : ""}`}>
                <i style={{ background: WORK_FILL[kind] }}><WorkIcon kind={kind} size={20} /></i>
                <span>{n.task ? n.task.title : planWord(n.plan!)}</span>
                <b>{when(n.day)}</b>
              </span>
            );
          })}
          {late.map((p) => (
            <span key={`late-${p.key}`} className="asset-step"><span className="muted small">{s.plannedNotDone.replace("{date}", fmtDate(p.day, lang))}</span></span>
          ))}
        </span>
      </Link>
      <label className="asset-pick"><input type="checkbox" checked={picked} onChange={onPick} aria-label={`${s.printLabel}: ${itemName(a, lang)}`} /></label>
    </li>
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
  const { user } = useUser();
  const manager = isManager(user);
  const areas = useAreas();
  const navigate = useNavigate();
  const { id } = useParams();
  const editing = Boolean(id);
  const [f, setF] = useState({ type: "plant", name: "", name_th: "", area_id: "", notes: "" });
  const [details, setDetails] = useState<Record<string, string>>({});
  const [photo, setPhoto] = useState<string | null>(null);
  const [err, setErr] = useState<string>();
  const [loadErr, setLoadErr] = useState<{ message: string; status: number | null } | null>(null);

  // HC4: the same form edits an existing item (PATCH) and creates a new one (POST).
  // create/edit is manager-only in the UI; workers never see this form.
  useEffect(() => {
    if (!id || !manager) return;
    setLoadErr(null);
    api<Asset>(`/api/assets/${id}`)
      .then((a) => {
        setF({
          type: a.type,
          name: a.name,
          name_th: a.name_th ?? "",
          area_id: a.area_id ?? "",
          notes: a.notes ?? "",
        });
        setPhoto(a.photo_id);
        setDetails(
          Object.fromEntries(
            flattenDetails(a.details as Record<string, unknown>).map(([k, v]) => [
              DETAIL_LABEL_ALIAS[k] ?? k,
              String(v),
            ]),
          ),
        );
      })
      .catch((e) =>
        setLoadErr({
          message: String((e as Error).message ?? e),
          status: e instanceof ApiError ? e.status : null,
        }),
      );
  }, [id, manager]);

  if (!manager) {
    return (
      <section>
        <h1>{s.noPermission}</h1>
        <p className="muted">{s.itemManagerOnly}</p>
        <Link className="btn" to="/items">
          {s.backToItems}
        </Link>
      </section>
    );
  }

  if (loadErr) {
    const missing = loadErr.status === 404;
    return (
      <section>
        <h1>{missing ? s.itemNotFound : s.error}</h1>
        {!missing && <p className="error">{loadErr.message}</p>}
        <Link className="btn" to="/items">
          {s.backToItems}
        </Link>
      </section>
    );
  }

  return (
    <section>
      <h1>{editing ? s.edit : s.newItem}</h1>
      <form
        onSubmit={async (e) => {
          e.preventDefault();
          try {
            const typeKey = DETAIL_KEY_BY_TYPE[f.type] ?? f.type;
            const typeFieldAlias = DETAIL_FIELD_BY_TYPE[f.type] ?? {};
            const nestedDetails = Object.fromEntries(
              Object.entries(details)
                .filter(([, v]) => v)
                .map(([k, v]) => {
                  const value: string | number =
                    NUMERIC_DETAIL_FIELDS.has(k) && Number.isFinite(Number(v)) ? Number(v) : v;
                  return [typeFieldAlias[k] ?? DETAIL_KEY_ALIAS[k] ?? k, value];
                }),
            );
            const body = {
              ...f,
              name_th: f.name_th || null,
              area_id: f.area_id || null,
              notes: f.notes || null,
              photo_id: photo,
              details: Object.keys(nestedDetails).length ? { [typeKey]: nestedDetails } : {},
            };
            const a = editing
              ? await api<Asset>(`/api/assets/${id}`, { method: "PATCH", body })
              : await api<Asset>("/api/assets", { body });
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
              type={
                k === "born" || k === "planted"
                  ? "date"
                  : NUMERIC_DETAIL_FIELDS.has(k)
                    ? "number"
                    : "text"
              }
              step={NUMERIC_DETAIL_FIELDS.has(k) ? "any" : undefined}
              min={NUMERIC_DETAIL_FIELDS.has(k) ? 0 : undefined}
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

