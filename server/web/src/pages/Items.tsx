import { useEffect, useMemo, useState, type FormEvent } from "react";
import { Link, useNavigate, useParams } from "react-router";
import { api, ApiError, getToken, openPdf, today, type Area, type Asset, type Log, type Quantity } from "../lib/api";
import { areaName, fmtDate, fmtDateTime, itemName, Photo, PhotoInput, useAreas, useCapabilities, useLoad, useUser, isManager } from "../lib/app";
import EXT_MODULES from "../lib/extensions";
import { ItemHolds } from "./Holds";
import { ItemWeigh } from "./Weigh";
import { DETAIL_FIELDS, useT, type Lang, type Strings } from "../lib/i18n";
import { CareCard } from "../ui/CareCard";
import { ItemLocator } from "../ui/ItemLocator";
import { EmptyState, Icon, ItemPicture, WorkSymbol, workKind, workWord } from "../ui";
import { careLines, matchSpecies, type SpeciesCare } from "../lib/care";
import { addDays, type PlannedDate } from "../lib/calendar";
import { dayGap, flat, nextUp, SECTIONS, sectionOf, span, type NextUp } from "../lib/itemFacts";
import { pictureKey } from "../ui/ItemPicture";
import { WORK_FILL, WorkIcon, type WorkKind } from "../ui/workSymbols";
import { areaToSqm, sqmToThaiLandText } from "../lib/thaiUnits";
import { fmtQty, unitLabel, valueLabel } from "../lib/values";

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
const DETAIL_LABEL_ALIAS: Record<string, string> = {
  group_count: "count",
  plant_date: "planted",
  birth_date: "born",
  brand: "make",
  running_hours: "hours",
  area_value: "size",
  tree_no: "treeNo",
  ear_tag: "tag",
  health: "health",
  start_date: "startDate",
  is_group: "isGroup",
  latest_sample_g: "latestSample",
  yield_total: "yieldTotal",
  yield_unit: "yieldUnit",
  expected_birth_date: "expectedBirth",
  expected_harvest_date: "expectedHarvest",
  last_harvest_date: "lastHarvest",
  next_service_date: "nextService",
  service_interval_hours: "serviceInterval",
  service_interval_days: "serviceInterval",
  weight_kg: "weight",
  equipment_type: "equipmentType",
  fuel_type: "fuelType",
  purchase_date: "purchaseDate",
  soil: "soil",
  water_source: "waterSource",
  fish_species: "fishSpecies",
  category: "category",
  quantity: "quantity",
  unit: "unit",
  supplier: "supplier",
  unit_cost: "unitCost",
  minimum_stock: "minimumStock",
  bag_size: "bagSize",
  expiry_date: "expiryDate",
  notes: "notes",
  note: "note",
};

// Show both canonical nested details and older flat/custom Hub entries.
function flattenDetails(details: Record<string, unknown>): [string, unknown][] {
  const out: [string, unknown][] = [];
  for (const [k, v] of Object.entries(details ?? {})) {
    if (k === "go_type" || k === "polygonJson") continue;  // internal / drawn on the map
    if (v && typeof v === "object" && !Array.isArray(v)) {
      for (const [k2, v2] of Object.entries(v as Record<string, unknown>)) out.push([k2, v2]);
    } else if (v !== null && v !== undefined) {
      out.push([k, v]);
    }
  }
  return out.filter(([k, v]) => typeof v !== "object" && k !== "polygonJson" && k !== "area_unit");
}

const KINDS = {
  animals: ["animal", "group"],
  crops: ["plant"],
  places: ["land", "water", "structure", "equipment"],
} as const;

const PLAN_KIND: Record<PlannedDate["key"], WorkKind> = {
  expected_harvest_date: "harvest", expected_birth_date: "birth", expected_butcher_date: "butchering", next_service_date: "maintenance",
};
type SortBy = "next" | "name" | "age";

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
  const tasks = useLoad(() => api<Log[]>(`/api/tasks?due_to=${addDays(now, 366)}&limit=1000`), [], ["tasks", "log"]);
  const toggle = (id: string) => {
    const n = new Set(picked);
    if (n.has(id)) n.delete(id);
    else n.add(id);
    setPicked(n);
  };
  const cards = useMemo(() => (data ?? []).map((a) => {
    const facts = flat(a.details);
    const start = String(facts.birth_date ?? facts.plant_date ?? "").slice(0, 10);
    return { a, facts, start: /^\d{4}-\d{2}-\d{2}$/.test(start) ? start : "", section: sectionOf(a, pictureKey(a)), next: nextUp(a, tasks.data ?? [], now, (t, p) => workKind(t) === PLAN_KIND[p.key]) };
  }), [data, tasks.data, now]);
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

function AssetCard({ a, facts, start, next, place, now, picked, onPick }: {
  a: Asset; facts: Record<string, unknown>; start: string; next: NextUp<Log>[]; place: string; now: string; picked: boolean; onPick: () => void;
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
          {next.length === 0 && <span className="muted">{s.nothingNext}</span>}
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

// C2 helpers: words, units and human dates for the two-column facts list and key numbers.
function humanKey(k: string) {
  return k.replace(/_/g, " ").replace(/\b\w/g, (c) => c.toUpperCase());
}

function detailLabel(key: string, s: Strings): string {
  const k = (DETAIL_LABEL_ALIAS[key] ?? key) as keyof typeof s.fields;
  return s.fields[k] ?? humanKey(key);
}

const DETAIL_UNITS: Record<string, string> = {
  weight_kg: "kg", birth_weight_kg: "kg", latest_sample_g: "g",
  running_hours: "h", yield_total: "", area_value: "", area_rai: "rai",
};

function detailText(key: string, value: unknown, lang: Lang): string {
  if (value == null || value === "") return "";
  const text = String(value);
  if (text === "true") return lang === "th" ? "ใช่" : "Yes";
  if (text === "false") return lang === "th" ? "ไม่ใช่" : "No";
  if (/^\d{4}-\d{2}-\d{2}T/.test(text)) return fmtDateTime(text, lang);
  if (/^\d{4}-\d{2}-\d{2}$/.test(text)) return fmtDate(text, lang);
  if (key === "area_value") {
    const n = Number(text);
    if (Number.isFinite(n)) return sqmToThaiLandText(areaToSqm(n, "rai"), lang);
  }
  if (key === "service_interval_days" || key === "service_interval_hours") {
    return `${text} ${key.endsWith("days") ? (lang === "th" ? "วัน" : "days") : lang === "th" ? "ชม." : "h"}`;
  }
  const translated = valueLabel(key, text, lang);
  if (translated !== text) return translated;
  const unit = DETAIL_UNITS[key];
  const human =
    text.length > 3 && /^[a-z][a-z0-9_ -]*$/.test(text) && !(lang === "th" && key === "breed")
      ? text.replace(/_/g, " ").replace(/^./, (c) => c.toUpperCase())
      : text;
  return unit ? `${human} ${unitLabel(unit, lang)}` : human;
}

const KEY_FIELDS: Record<string, string[]> = {
  plant: ["plant_date", "expected_harvest_date", "last_harvest_date", "yield_total", "count"],
  animal: ["birth_date", "weight_kg", "group_count", "expected_birth_date", "health"],
  group: ["group_count", "birth_date", "weight_kg", "health"],
  equipment: ["running_hours", "next_service_date", "service_interval_hours", "service_interval_days"],
  structure: ["area_value"],
  land: ["area_value"],
  water: ["area_value"],
};

function itemFacts(a: Asset, s: Strings, lang: Lang, areas: Area[]) {
  const out: { key: string; label: string; value: string }[] = [];
  out.push({ key: "type", label: s.type, value: s.assetTypes[a.type as keyof typeof s.assetTypes] ?? a.type });
  out.push({ key: "area", label: s.area, value: a.area_id ? areaName(areas, a.area_id, lang) : s.noPlace });
  const raw = a.details as Record<string, unknown>;
  const flat = flattenDetails(raw);
  const seen = new Set<string>();
  for (const [k, v] of flat) {
    if (seen.has(k)) continue;
    seen.add(k);
    if (k === "area_unit" || k === "area_rai" || k === "health") continue;
    const value = detailText(k, v, lang);
    if (!value) continue;
    out.push({ key: k, label: detailLabel(k, s), value });
  }
  const yieldTotal = flat.find(([k]) => k === "yield_total")?.[1];
  const yieldUnit = flat.find(([k]) => k === "yield_unit")?.[1];
  if (yieldTotal != null && yieldUnit) {
    const hit = out.find((x) => x.key === "yield_total");
    const unitText = unitLabel(String(yieldUnit), lang);
    if (hit && !hit.value.includes(unitText)) hit.value = `${hit.value} ${unitText}`;
  }
  return out.filter((x) => x.value);
}

function keyNumbers(a: Asset, s: Strings, lang: Lang) {
  const flat = new Map<string, unknown>();
  for (const [k, v] of flattenDetails(a.details as Record<string, unknown>)) if (!flat.has(k)) flat.set(k, v);
  const wanted = KEY_FIELDS[a.type] ?? KEY_FIELDS.group;
  return wanted
    .map((k) => ({ key: k, label: detailLabel(k, s), value: detailText(k, flat.get(k), lang) }))
    .filter((x) => x.value)
    .slice(0, 4);
}

function useAssetQr(assetId: string | undefined, enabled: boolean) {
  const [url, setUrl] = useState<string | null>(null);
  const [failed, setFailed] = useState(false);
  useEffect(() => {
    setFailed(false);
    if (!assetId || !enabled) { setUrl(null); return; }
    let alive = true;
    let objectUrl: string | null = null;
    fetch(`/api/assets/${assetId}/qr.svg`, {
      headers: { Authorization: `Bearer ${getToken() ?? ""}` },
    })
      .then(async (res) => {
        if (!res.ok) throw new Error(`qr ${res.status}`);
        const blob = await res.blob();
        if (!alive) return;
        objectUrl = URL.createObjectURL(blob);
        setUrl(objectUrl);
      })
      .catch(() => { if (alive) { setUrl(null); setFailed(true); } });
    return () => {
      alive = false;
      if (objectUrl) URL.revokeObjectURL(objectUrl);
    };
  }, [assetId, enabled]);
  return { url, failed };
}

export function ItemDetail() {
  const { id } = useParams();
  const { s, lang } = useT();
  const { user } = useUser();
  const capabilities = useCapabilities();
  const areas = useAreas();
  const { data: a, error, status, reload } = useLoad(() => api<Asset>(`/api/assets/${id}`), [id], ["asset"]);
  const { data: logs, reload: reloadLogs } = useLoad(() => api<Log[]>(`/api/assets/${id}/logs`), [id], ["log", "tasks"]);
  const { data: allTasks, reload: reloadTasks } = useLoad(() => api<Log[]>("/api/tasks"), [id], ["tasks"]);
  const prefs = useLoad(() => api<{ care_card_enabled?: boolean; tree_finder_enabled?: boolean }>("/api/settings"), [], []);
  const careRows = useLoad(() => api<SpeciesCare[]>("/api/care/species"), [], []);
  const [logging, setLogging] = useState(false);
  const [archived, setArchived] = useState(false);
  const [showLabel, setShowLabel] = useState(false);
  const qr = useAssetQr(a?.id, showLabel);
  const [tab, setTab] = useState("summary");
  const [doneBusy, setDoneBusy] = useState(false);
  const [doneErr, setDoneErr] = useState<string>();
  if (error) {
    const missing = status === 404;
    return (
      <section>
        <h1>{missing ? s.itemNotFound : s.error}</h1>
        {!missing && <p className="error">{error}</p>}
        <Link className="btn" to="/items">
          {s.backToItems}
        </Link>
      </section>
    );
  }
  if (!a) return <p className="loading">…</p>;
  const manager = isManager(user);
  const tasks = (allTasks ?? [])
    .filter((t) => (t.primary_asset_id === a.id || t.assets.some((x) => x.id === a.id)) && t.status !== "done")
    .sort((x, y) => `${x.due_date ?? "9999-99-99"} ${x.due_time ?? "99:99"}`.localeCompare(`${y.due_date ?? "9999-99-99"} ${y.due_time ?? "99:99"}`));
  const next = tasks[0];
  const gallery = [...new Set([a.photo_id, ...(logs ?? []).flatMap((l) => l.photo_ids)])].filter(
    (pid): pid is string => Boolean(pid),
  );
  const facts = itemFacts(a, s, lang, areas);
  const numbers = keyNumbers(a, s, lang);
  const healthLogs = (logs ?? []).filter((l) => ["treatment", "observation", "birth"].includes(l.type));
  const extSections = Object.values(EXT_MODULES)
    .flatMap((m) => m.itemSections ?? [])
    .filter((x) => !x.capability || capabilities.includes(x.capability));
  // Holds and weighing (B1.1/S1).
  const coreSections = [
    { key: "holds", label: { en: "Treatment holds", th: "เว้นระยะยา" }, render: (id: string) => <ItemHolds assetId={id} /> },
    { key: "weigh", label: { en: "Weighing", th: "ชั่งน้ำหนัก" }, render: (id: string) => <ItemWeigh assetId={id} /> },
  ];
  const allSections = [...coreSections, ...extSections];
  type TabDef = { key: string; label: string };
  const tabs: TabDef[] = [
    { key: "summary", label: s.c2Summary },
    { key: "history", label: s.history },
    { key: "health", label: s.c2Health },
    { key: "photos", label: s.photoGallery },
    ...allSections.map((x) => ({
      key: `ext:${x.key}`,
      label: x.key === "documents" ? s.c2Documents : x.key === "money" ? s.c2Money : lang === "th" ? x.label.th : x.label.en,
    })),
  ];
  const activeTab = tabs.some((t) => t.key === tab) ? tab : "summary";
  const showCare = prefs.data?.care_card_enabled !== false;
  const showTreeFinder = prefs.data?.tree_finder_enabled !== false;
  const care =
    showCare && ["plant", "animal", "group"].includes(a.type) ? matchSpecies(a, careRows.data ?? []) : null;
  const dueText = (t: Log) =>
    [t.due_date ? fmtDate(t.due_date, lang) : "", t.due_time ? t.due_time.slice(0, 5) : ""].filter(Boolean).join(" ");
  const completeNext = async () => {
    if (!next) return;
    setDoneBusy(true);
    setDoneErr(undefined);
    try {
      await api(`/api/tasks/${next.id}/complete`, { body: { notes: null, photo_ids: [], quantities: [] } });
      reloadTasks();
      reloadLogs();
    } catch (x) {
      setDoneErr((x as Error).message);
    } finally {
      setDoneBusy(false);
    }
  };

  return (
    <section className="c2-page">
      <div className="c2-hero">
        <div className="c2-pic">
          <ItemPicture item={a} size="100%" rounded={false} />
        </div>
        <div className="c2-info">
          <div className="c2-titleline">
            <h1>{itemName(a, lang)}</h1>
            <span className="code">{a.code}</span>
          </div>
          <div className="c2-meta">
            <span className={`chip c2-state ${a.status === "archived" ? "off" : ""}`}>
              {a.status === "archived" ? s.c2Archived : s.c2Active}
            </span>
            <span className="muted">{s.assetTypes[a.type as keyof typeof s.assetTypes]}</span>
            <span className="c2-place">
              {s.area}: {a.area_id ? areaName(areas, a.area_id, lang) : s.noPlace}
            </span>
          </div>
          <div className="c2-next">
            <span className="c2-next-label">{s.c2NextJob}</span>
            {next ? (
              <>
                <div className="c2-next-main">
                  <WorkSymbol kind={workKind(next)} size={20} />
                  <b>{next.title}</b>
                  {dueText(next) && <span className="muted small">{dueText(next)}</span>}
                </div>
                <button type="button" className="btn small" onClick={completeNext} disabled={doneBusy}>
                  ✓ {s.markDone}
                </button>
              </>
            ) : (
              <span className="muted">{s.c2NoNextJob}</span>
            )}
          </div>
          {doneErr && <p className="error">{doneErr}</p>}
          <div className="actions c2-actions">
            <button className="btn" onClick={() => setLogging(true)}>
              <Icon name="plus" /> {s.record}
            </button>
            {manager && (
              <PhotoInput
                label={s.addPhoto}
                onPhoto={async (pid) => {
                  await api(`/api/assets/${a.id}`, { method: "PATCH", body: { photo_id: pid } });
                  reload();
                }}
                kind="asset"
                refId={a.id}
              />
            )}
            {manager && (
              <Link className="btn secondary" to={`/items/${a.id}/edit`}>
                {s.edit}
              </Link>
            )}
            <button type="button" className="btn secondary" onClick={() => setShowLabel((v) => !v)} aria-expanded={showLabel}>
              {s.c2Label}
            </button>
          </div>
          {showLabel && (
            <div className="c2-labelbox">
              {qr.url ? (
                <img className="qr c2-qr" src={qr.url} alt={a.code} width={88} height={88} />
              ) : qr.failed ? (
                <p className="muted small">{s.retry}</p>
              ) : (
                <p className="muted small">…</p>
              )}
              <button type="button" className="btn small secondary" onClick={() => openPdf(`/api/labels.pdf?ids=${a.id}`)}>
                {s.printLabel}
              </button>
            </div>
          )}
          {numbers.length > 0 && (
            <div className="c2-kpis">
              {numbers.map((n) => (
                <div key={n.key} className="c2-kpi">
                  <span>{n.label}</span>
                  <b>{n.value}</b>
                </div>
              ))}
            </div>
          )}
        </div>
      </div>

      <div className="segmented wrap c2-tabs" role="tablist" aria-label={s.details}>
        {tabs.map((t) => (
          <button
            key={t.key}
            type="button"
            role="tab"
            aria-selected={activeTab === t.key}
            className={activeTab === t.key ? "on" : ""}
            onClick={() => setTab(t.key)}
          >
            {t.label}
          </button>
        ))}
      </div>

      {activeTab === "summary" && (
        <div className="c2-panel c2-summary-grid">
          <div className="c2-summary-main">
            <dl className="c2-facts">
              {facts.map((f) => (
                <div key={f.key} className="c2-fact">
                  <dt>{f.label}</dt>
                  <dd>{f.value}</dd>
                </div>
              ))}
            </dl>
            {a.notes && <p className="c2-notes">{a.notes}</p>}
            {!manager && <WorkerUpdatePanel key={a.id} asset={a} onSaved={reload} />}
            {isManager(user) && a.status === "active" && (
              <div className="actions">
                <button
                  className="btn secondary"
                  onClick={async () => {
                    await api(`/api/assets/${a.id}`, { method: "PATCH", body: { status: "archived" } });
                    setArchived(true);
                    window.setTimeout(() => setArchived(false), 8000);
                    reload();
                  }}
                >
                  {s.archive}
                </button>
              </div>
            )}
            {archived && (
              <div className="toast">
                {s.archivedToast}
                <button
                  className="btn small"
                  onClick={async () => {
                    await api(`/api/assets/${a.id}`, { method: "PATCH", body: { status: "active" } });
                    setArchived(false);
                    reload();
                  }}
                >
                  {s.undo}
                </button>
              </div>
            )}
          </div>
          <div className="c2-summary-side">
            {care && <CareCard care={care} lines={careLines(care, lang)} />}
            <ItemLocator asset={a} areas={areas} treeFinderEnabled={showTreeFinder} />
          </div>
        </div>
      )}

      {activeTab === "history" && (
        <div className="c2-panel">
          {(logs ?? []).length === 0 ? (
            <p className="muted">{s.c2NoHistory}</p>
          ) : (
            <ul className="timeline">
              {(logs ?? []).map((l) => (
                <li key={l.id}>
                  <div className="muted small">
                    {fmtDateTime(l.timestamp, lang)} · {workWord(s, workKind(l))}
                  </div>
                  <div>
                    <WorkSymbol kind={workKind(l)} /> {l.title}
                  </div>
                  {l.quantities.map((q, i) => (
                    <span key={i} className="chip">
                      {fmtQty(q.value, lang)} {unitLabel(q.unit, lang)} {q.label ?? ""}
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
          )}
        </div>
      )}

      {activeTab === "health" && (
        <div className="c2-panel">
          {healthLogs.length === 0 ? (
            <p className="muted">{s.c2NothingHere}</p>
          ) : (
            <ul className="timeline">
              {healthLogs.map((l) => (
                <li key={l.id}>
                  <div className="muted small">
                    {fmtDateTime(l.timestamp, lang)} · {workWord(s, workKind(l))}
                  </div>
                  <div>
                    <WorkSymbol kind={workKind(l)} /> {l.title}
                  </div>
                  {l.notes && <p className="small">{l.notes}</p>}
                </li>
              ))}
            </ul>
          )}
        </div>
      )}

      {activeTab === "photos" && (
        <div className="c2-panel">
          {gallery.length === 0 ? (
            <p className="muted">{s.c2NoPhotos}</p>
          ) : (
            <div className="photo-grid">
              {gallery.map((pid) => (
                <Photo key={pid} id={pid} />
              ))}
            </div>
          )}
        </div>
      )}

      {activeTab.startsWith("ext:") && (() => {
        const key = activeTab.slice(4);
        const sec = allSections.find((x) => x.key === key);
        return <div className="c2-panel">{sec ? sec.render(a.id) : <p className="muted">{s.c2NothingHere}</p>}</div>;
      })()}

      {logging && (
        <LogDialog
          asset={a}
          onClose={(changed) => {
            setLogging(false);
            if (changed) {
              reloadLogs();
              reloadTasks();
            }
          }}
        />
      )}
    </section>
  );
}

// workers may update only condition and notes on an existing item.
// Values match the sync ACTIVE_STATUSES the API stores in asset.condition.
const ASSET_CONDITIONS = ["HEALTHY", "ATTENTION", "MAINTENANCE_DUE"] as const;

function defaultCondition(current: string | null | undefined): string {
  return current && current.trim() ? current : "HEALTHY";
}

function conditionOptions(current: string | null | undefined): string[] {
  const value = defaultCondition(current);
  return (ASSET_CONDITIONS as readonly string[]).includes(value) ? [...ASSET_CONDITIONS] : [value, ...ASSET_CONDITIONS];
}

function conditionLabel(value: string, s: Strings): string {
  if (value === "HEALTHY") return s.conditionHealthy;
  if (value === "ATTENTION") return s.conditionAttention;
  if (value === "MAINTENANCE_DUE") return s.conditionMaintenanceDue;
  return value;
}

function WorkerUpdatePanel({ asset, onSaved }: { asset: Asset; onSaved: () => void }) {
  const { s } = useT();
  const [condition, setCondition] = useState(() => defaultCondition(asset.condition));
  const [notes, setNotes] = useState(asset.notes ?? "");
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState<string>();
  const [saved, setSaved] = useState(false);

  const save = async (e: FormEvent) => {
    e.preventDefault();
    setBusy(true);
    setErr(undefined);
    setSaved(false);
    try {
      const updated = await api<Asset>(`/api/assets/${asset.id}`, {
        method: "PATCH",
        body: { condition, notes: notes || null },
      });
      setCondition(defaultCondition(updated.condition || condition));
      setNotes(updated.notes ?? notes);
      setSaved(true);
      onSaved();
    } catch (x) {
      setErr((x as Error).message);
    } finally {
      setBusy(false);
    }
  };

  return (
    <form className="card" onSubmit={save}>
      <h2>{s.workerUpdateTitle}</h2>
      <label>
        {s.condition}
        <select
          value={condition}
          onChange={(e) => {
            setCondition(e.target.value);
            setSaved(false);
          }}
        >
          {conditionOptions(asset.condition).map((v) => (
            <option key={v} value={v}>
              {conditionLabel(v, s)}
            </option>
          ))}
        </select>
      </label>
      <label>
        {s.notes}
        <textarea
          rows={3}
          value={notes}
          onChange={(e) => {
            setNotes(e.target.value);
            setSaved(false);
          }}
        />
      </label>
      {err && <p className="error">{err}</p>}
      <button type="submit" className="btn wide" disabled={busy}>
        {s.save}
      </button>
      {saved && <div className="toast">{s.saved}</div>}
    </form>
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
