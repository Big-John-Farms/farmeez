// Parts of the Money page: text size, the period picker, the in/out chart, money by group
// and the entries table. Earlier periods always stand beside the shown one.
import { useEffect, useRef, useState, type ReactNode } from "react";
import { api, download, today } from "../lib/api";
import { fmtDate, useLoad } from "../lib/app";
import { useT, type Strings } from "../lib/i18n";
import { formatMoney, formatMoneyShort } from "../lib/money";
import { groupLabel } from "../lib/values";
import { Card, Chip, DateField, SelectField, Skeleton, TextField } from "../ui";

export interface CashEntry {
  id: string; day: string; direction: string; amount: string; category: string; note: string | null;
  enterprise?: string | null;
}
interface Sums { in: string; out: string; net: string }
interface ChartPeriod extends Sums { start: string; end: string; so_far: boolean; has_data: boolean; previous_year: Sums | null }
interface Group { key: string; label: string; current: Sums | null; previous: Sums | null; last_year: Sums | null }
interface Span { start: string; end: string }
interface Groups { so_far: boolean; ranges: { current: Span; previous: Span | null; last_year: Span | null }; groups: Group[] }
type Side = "in" | "out" | "net";
export type GroupBy = "category" | "enterprise" | "asset";

function remember(key: string, value: string) {
  try { localStorage.setItem(key, value); } catch { /* private mode */ }
}
function recall(key: string): string | null {
  try { return localStorage.getItem(key); } catch { return null; }
}

/** A result (cash, net): below zero is always red, bold and keeps its minus sign. */
export function Amount({ value, plus = false }: { value: string | number; plus?: boolean }) {
  const n = Number(value);
  if (n < 0) return <span className="money-negative">−{formatMoney(Math.abs(n))}</span>;
  return <>{plus && n > 0 ? "+" : ""}{formatMoney(n)}</>;
}

/* ---- text size ---- */
const TEXT_STEPS = [100, 115, 130, 150];
const TEXT_KEY = "farmeez.moneyText";
export function useTextSize() {
  const [step, set] = useState(() => {
    const saved = Number(recall(TEXT_KEY));
    return Number.isInteger(saved) && saved >= 0 && saved < TEXT_STEPS.length ? saved : 0;
  });
  const setStep = (next: number) => {
    const ok = Math.max(0, Math.min(TEXT_STEPS.length - 1, next));
    set(ok);
    remember(TEXT_KEY, String(ok));
  };
  return { step, setStep, zoom: TEXT_STEPS[step] / 100 };
}
export function TextSizeButtons({ step, setStep }: { step: number; setStep: (n: number) => void }) {
  const { s } = useT();
  return (
    <div className="money-text-size" role="group" aria-label={s.textSize}>
      <button type="button" className="btn secondary" aria-label={`${s.textSize} −`} disabled={step === 0} onClick={() => setStep(step - 1)}>A−</button>
      <button type="button" className="btn secondary" aria-label={`${s.resetSize} (${TEXT_STEPS[step]}%)`} onClick={() => setStep(0)}>A</button>
      <button type="button" className="btn secondary big" aria-label={`${s.textSize} +`} disabled={step === TEXT_STEPS.length - 1} onClick={() => setStep(step + 1)}>A+</button>
    </div>
  );
}

/* ---- period, shared by the groups and the entries ---- */
export type Unit = "day" | "week" | "month" | "year" | "all" | "custom";
export interface PeriodState { unit: Unit; start: string; end: string }

const iso = (d: Date) => d.toISOString().slice(0, 10);
const utc = (day: string) => new Date(`${day}T00:00:00Z`);
export function addDays(day: string, n: number): string {
  const d = utc(day);
  d.setUTCDate(d.getUTCDate() + n);
  return iso(d);
}
/** The whole day, week (from Monday), month or year around a day. */
export function periodAround(unit: Unit, day: string): PeriodState {
  if (unit === "week") {
    const start = addDays(day, -((utc(day).getUTCDay() + 6) % 7));
    return { unit, start, end: addDays(start, 6) };
  }
  if (unit === "month") {
    const [y, m] = day.split("-").map(Number);
    return { unit, start: `${day.slice(0, 7)}-01`, end: iso(new Date(Date.UTC(y, m, 0))) };
  }
  if (unit === "year") return { unit, start: `${day.slice(0, 4)}-01-01`, end: `${day.slice(0, 4)}-12-31` };
  return { unit, start: day, end: day };
}
export function movePeriod(p: PeriodState, dir: 1 | -1): PeriodState {
  return periodAround(p.unit, dir === 1 ? addDays(p.end, 1) : addDays(p.start, -1));
}

function periodWords(p: PeriodState, lang: string, s: Strings): string {
  if (p.unit === "all") return s.allPeriod;
  const locale = lang === "th" ? "th-TH-u-ca-gregory" : "en-GB";
  if (p.unit === "month") return utc(p.start).toLocaleDateString(locale, { month: "long", year: "numeric", timeZone: "UTC" });
  if (p.unit === "year") return p.start.slice(0, 4);
  return p.start === p.end ? fmtDate(p.start, lang) : `${fmtDate(p.start, lang)} – ${fmtDate(p.end, lang)}`;
}

export function PeriodPicker({ value, onChange }: { value: PeriodState; onChange: (p: PeriodState) => void }) {
  const { s, lang } = useT();
  const units: [Unit, string][] = [
    ["day", s.unitDay], ["week", s.unitWeek], ["month", s.unitMonth], ["year", s.unitYear], ["all", s.allPeriod], ["custom", s.ownDates],
  ];
  const choose = (unit: Unit) => {
    if (unit === "all" || unit === "custom") return onChange({ ...value, unit });
    // Keep the place in time when it is a past period; otherwise use today.
    const now = today();
    const inside = value.unit !== "all" && !(value.start <= now && now <= value.end);
    onChange(periodAround(unit, inside ? value.start : now));
  };
  return (
    <div className="money-period">
      <div className="segmented wrap" role="group" aria-label={s.period}>
        {units.map(([key, label]) => (
          <button key={key} type="button" className={value.unit === key ? "on" : ""} aria-pressed={value.unit === key} onClick={() => choose(key)}>{label}</button>
        ))}
      </div>
      {value.unit === "custom" ? (
        <div className="money-period-dates">
          <DateField label={s.from} value={value.start} onChange={(v) => v && onChange({ ...value, start: v, end: v > value.end ? v : value.end })} />
          <DateField label={s.to} value={value.end} onChange={(v) => v && onChange({ ...value, end: v, start: v < value.start ? v : value.start })} />
        </div>
      ) : value.unit !== "all" && (
        <div className="money-period-nav">
          <button type="button" className="btn secondary" aria-label={s.previousPeriod} onClick={() => onChange(movePeriod(value, -1))}>◀</button>
          <strong aria-live="polite">{periodWords(value, lang, s)}</strong>
          <button type="button" className="btn secondary" aria-label={s.nextPeriod} onClick={() => onChange(movePeriod(value, 1))}>▶</button>
        </div>
      )}
    </div>
  );
}

/* ---- money in and out, with last year beside it ---- */
type ChartUnit = "day" | "month" | "year";
export function TrendCard({ version, onPick }: { version: number; onPick: (p: PeriodState) => void }) {
  const { s, lang } = useT();
  const [unit, setUnit] = useState<ChartUnit>(() => {
    const saved = recall("farmeez.moneyUnit");
    return saved === "day" || saved === "year" ? saved : "month";
  });
  const [compare, setCompare] = useState(() => recall("farmeez.moneyCompare") !== "0");
  const [picked, setPicked] = useState<string | null>(null);
  const { data, error } = useLoad(() => api<{ unit: ChartUnit; periods: ChartPeriod[] }>(`/api/money/series?unit=${unit}`), [unit, version], []);
  const box = useRef<HTMLDivElement>(null);
  const shown = data && data.unit === unit ? data.periods : null;
  useEffect(() => { if (box.current) box.current.scrollLeft = box.current.scrollWidth; }, [shown, compare]);

  const locale = lang === "th" ? "th-TH-u-ca-gregory" : "en-GB";
  const name = (p: ChartPeriod, long = false) => {
    if (unit === "year") return p.start.slice(0, 4);
    if (unit === "day") return long ? fmtDate(p.start, lang) : utc(p.start).toLocaleDateString(locale, { day: "numeric", month: "short", timeZone: "UTC" });
    return utc(p.start).toLocaleDateString(locale, { month: long ? "long" : "short", year: long ? "numeric" : "2-digit", timeZone: "UTC" });
  };
  const max = Math.max(1, ...(shown ?? []).flatMap((p) => [p.in, p.out, ...(compare && p.previous_year ? [p.previous_year.in, p.previous_year.out] : [])].map(Number)));
  const height = (v: string) => ({ height: `${(Number(v) / max) * 100}%` });
  const focus = shown?.find((p) => p.start === picked) ?? shown?.[shown.length - 1];
  const words = (p: ChartPeriod) =>
    `${name(p, true)}: ${s.in} ${formatMoney(p.in)}, ${s.out} ${formatMoney(p.out)}, ${s.net} ${formatMoney(p.net)}. ${s.lastYearShort}: ${
      p.previous_year ? `${s.in} ${formatMoney(p.previous_year.in)}, ${s.out} ${formatMoney(p.previous_year.out)}` : s.noRecords}`;
  const title = unit === "day" ? s.chartDay : unit === "year" ? s.chartYear : s.chartMonth;

  return (
    <Card title={`${s.moneyInOut}: ${title}`} className="money-trend-card" action={
      <div className="segmented" role="group" aria-label={s.period}>
        {([["day", s.unitDay], ["month", s.unitMonth], ["year", s.unitYear]] as const).map(([key, label]) => (
          <button key={key} type="button" className={unit === key ? "on" : ""} aria-pressed={unit === key}
            onClick={() => { setUnit(key); setPicked(null); remember("farmeez.moneyUnit", key); }}>{label}</button>
        ))}
      </div>
    }>
      <div className="money-legend">
        <span><i className="mb in" />{s.in}</span>
        <span><i className="mb out" />{s.out}</span>
        <label>
          <input type="checkbox" checked={compare} onChange={(e) => { setCompare(e.target.checked); remember("farmeez.moneyCompare", e.target.checked ? "1" : "0"); }} />
          <i className="mb in old" /><i className="mb out old" /><span>{s.compareLastYear}</span>
        </label>
      </div>
      {error ? <p className="error">{error}</p> : !shown ? <Skeleton lines={5} /> : (
        <>
          <div className={`money-chart ${unit}${compare ? " two" : ""}`} ref={box}>
            {shown.map((p) => (
              <button key={p.start} type="button" className={`money-col${focus?.start === p.start ? " picked" : ""}`} aria-label={words(p)} title={words(p)}
                aria-pressed={focus?.start === p.start} onClick={() => setPicked(p.start)}>
                <span className="money-col-plot" aria-hidden>
                  {(["in", "out"] as const).map((side) => (
                    <span key={side} className="money-col-side">
                      {compare && (p.previous_year ? <i className={`mb ${side} old`} style={height(p.previous_year[side])} /> : <i className="mb none" />)}
                      <span className="money-col-now" style={height(p[side])}>
                        {Number(p[side]) > 0 && <b className={side}>{formatMoneyShort(p[side])}</b>}
                        <i className={`mb ${side}`} />
                      </span>
                    </span>
                  ))}
                </span>
                <span className="money-col-name">{name(p)}</span>
                <span className={`money-col-net${Number(p.net) < 0 ? " bad" : ""}`}>{p.has_data ? `${Number(p.net) > 0 ? "+" : ""}${formatMoneyShort(p.net)}` : "–"}</span>
              </button>
            ))}
          </div>
          {focus && (
            <div className="money-focus" aria-live="polite">
              <div className="money-focus-head">
                <strong>{name(focus, true)}{focus.so_far ? ` (${s.soFar})` : ""}</strong>
                <button type="button" className="btn secondary small" onClick={() => onPick(periodAround(unit, focus.start))}>{s.showAllEntries}</button>
              </div>
              <dl>
                {(["in", "out", "net"] as const).map((side) => (
                  <div key={side} className={side}>
                    <dt>{side === "in" ? s.in : side === "out" ? s.out : s.net}</dt>
                    <dd><Amount value={focus[side]} plus={side === "net"} /></dd>
                    <dd className="old">{s.lastYearShort}: {focus.previous_year ? <Amount value={focus.previous_year[side]} plus={side === "net"} /> : s.noRecords}</dd>
                  </div>
                ))}
              </dl>
              {focus.so_far && <p className="muted money-hint">{s.sameDays}</p>}
            </div>
          )}
        </>
      )}
    </Card>
  );
}

/* ---- money by group ---- */
function Bars({ rows, side, name }: { rows: Group[]; side: Side; name: (g: Group) => string }) {
  const { s } = useT();
  const val = (x: Sums | null) => Number(x?.[side] ?? 0);
  const list = rows
    .filter((g) => val(g.current) || val(g.previous) || val(g.last_year))
    .sort((a, b) => (side === "net" ? val(a.current) - val(b.current) : val(b.current) - val(a.current)) || name(a).localeCompare(name(b)));
  if (!list.length) return <p className="muted">{s.noneInPeriod}</p>;
  const max = Math.max(1, ...list.flatMap((g) => [g.current, g.previous, g.last_year].map((x) => Math.abs(val(x)))));
  return (
    <ul className="money-groups">
      {list.map((g) => {
        const diff = val(g.current) - val(g.previous);
        const worse = side === "out" ? diff > 0 : diff < 0;
        const line = (label: string, x: Sums | null, kind: string) => (
          <div className={`money-line ${kind}`}>
            <span className="money-line-name">{label}</span>
            <span className="money-line-track">
              {x && <i className={`mb ${side === "net" ? (val(x) < 0 ? "bad" : "net") : side}${kind === "now" ? "" : " old"}`} style={{ width: `${(Math.abs(val(x)) / max) * 100}%` }} />}
            </span>
            <span className="money-line-amount">{x ? <Amount value={x[side]} plus={side === "net"} /> : s.noRecords}</span>
          </div>
        );
        return (
          <li key={g.key}>
            <div className="money-groups-head">
              <h4>{name(g)}</h4>
              {g.previous && g.current && (
                <span className={`money-change ${Math.abs(diff) < 0.005 ? "" : worse ? "bad" : "ok"}`}>
                  {Math.abs(diff) < 0.005 ? s.sameAsBefore : `${diff > 0 ? "▲" : "▼"} ${(diff > 0 ? s.moreThanBefore : s.lessThanBefore).replace("{amount}", formatMoney(Math.abs(diff)))}`}
                </span>
              )}
            </div>
            {line(s.thisPeriod, g.current, "now")}
            {g.previous && line(s.periodBefore, g.previous, "before")}
            {g.last_year && line(s.sameLastYear, g.last_year, "year")}
          </li>
        );
      })}
    </ul>
  );
}

export function GroupsCard({ version, period, setPeriod, labelOf }: {
  version: number; period: PeriodState; setPeriod: (p: PeriodState) => void; labelOf: (code: string) => string;
}) {
  const { s, lang } = useT();
  const [groupBy, setGroupBy] = useState<GroupBy>("category");
  const query = new URLSearchParams({ unit: period.unit, group_by: groupBy });
  if (period.unit !== "all") { query.set("start", period.start); query.set("end", period.end); }
  const { data, error } = useLoad(() => api<Groups & { group_by: GroupBy }>(`/api/money/groups?${query}`), [query.toString(), version], []);
  const by = data?.group_by ?? groupBy;
  const name = (g: Group) => (g.key === "unassigned" ? s.notInGroup : by === "category" ? labelOf(g.key) : groupLabel(g.label, lang));
  const part = (title: string, side: Side, body: ReactNode) => <section className={`money-side ${side}`}><h3>{title}</h3>{body}</section>;
  return (
    <Card title={s.moneyByGroup} className="money-group-card" action={
      <div className="segmented" role="group" aria-label={s.moneyByGroup}>
        {([["category", s.groupByCategory], ["enterprise", s.groupByEnterprise], ["asset", s.groupByAsset]] as const).map(([key, label]) => (
          <button key={key} type="button" className={groupBy === key ? "on" : ""} aria-pressed={groupBy === key} onClick={() => setGroupBy(key)}>{label}</button>
        ))}
      </div>
    }>
      <PeriodPicker value={period} onChange={setPeriod} />
      {error ? <p className="error">{error}</p> : !data ? <Skeleton lines={5} /> : (
        <>
          {data.so_far && data.ranges.previous && <p className="muted money-hint">{s.sameDays}</p>}
          <div className="money-sides">
            {by !== "category" && part(s.netByGroup, "net", <Bars rows={data.groups} side="net" name={name} />)}
            {part(s.outByGroup, "out", <Bars rows={data.groups} side="out" name={name} />)}
            {part(s.inByGroup, "in", <Bars rows={data.groups} side="in" name={name} />)}
          </div>
        </>
      )}
    </Card>
  );
}

/* ---- entries ---- */
const PAGE = 50;
type SortKey = "day" | "direction" | "amount" | "category" | "enterprise" | "note";
export function EntriesCard({ version, period, setPeriod, categories, labelOf, noteText, onEdit, onRemove }: {
  version: number; period: PeriodState; setPeriod: (p: PeriodState) => void;
  categories: { value: string; label: string }[]; labelOf: (code: string) => string; noteText: (note: string | null) => string;
  onEdit: (c: CashEntry) => void; onRemove: (c: CashEntry) => void;
}) {
  const { s, lang } = useT();
  const [filters, setFilters] = useState({ direction: "", category: "", enterprise: "", q: "" });
  const [sort, setSort] = useState<{ by: SortKey; order: "asc" | "desc" }>({ by: "day", order: "desc" });
  const query = new URLSearchParams();
  if (period.unit !== "all") { query.set("start", period.start); query.set("end", period.end); }
  for (const [key, value] of Object.entries(filters)) if (value.trim()) query.set(key, value.trim());
  const shown = query.toString();
  // The page number belongs to one selection: a new filter or sort starts at the first page.
  const selection = `${shown}|${sort.by}|${sort.order}`;
  const [at, setAt] = useState({ selection, page: 0 });
  const page = at.selection === selection ? at.page : 0;
  const goTo = (n: number) => setAt({ selection, page: n });
  const list = useLoad(() => api<CashEntry[]>(`/api/cash-entries?${shown}&sort=${sort.by}&order=${sort.order}&limit=${PAGE}&offset=${page * PAGE}`), [selection, page, version], []);
  const totals = useLoad(() => api<Sums & { planned_in: string; planned_out: string; count: number }>(`/api/money/cash-totals?${shown}`), [shown, version], []);
  const names = useLoad(() => api<string[]>("/api/money/enterprises"), [version], []);
  const cols: [SortKey, string][] = [["day", s.day], ["direction", s.direction], ["amount", s.amount], ["category", s.category], ["enterprise", s.enterprise], ["note", s.note]];
  const sortBy = (by: SortKey) => setSort((old) => (old.by === by ? { by, order: old.order === "asc" ? "desc" : "asc" } : { by, order: by === "day" || by === "amount" ? "desc" : "asc" }));
  const t = totals.data;
  const pages = Math.max(1, Math.ceil((t?.count ?? 0) / PAGE));
  // The last entry of the last page was removed: go to the page that is now the last.
  const beyond = t != null && page > pages - 1;
  useEffect(() => { if (beyond) goTo(pages - 1); });
  const now = today();
  const every = { value: "", label: s.allEntities };
  return (
    <Card title={s.moneyEntries} className="money-entries" action={
      <button type="button" className="btn secondary small" onClick={() => void download(`/api/money/export.csv?${shown}`, "farmeez-money.csv")}>{s.csv}</button>
    }>
      <PeriodPicker value={period} onChange={setPeriod} />
      <div className="money-filters">
        <SelectField label={s.direction} value={filters.direction} onChange={(v) => setFilters({ ...filters, direction: v })}
          options={[every, { value: "in", label: s.in }, { value: "out", label: s.out }]} />
        <SelectField label={s.category} value={filters.category} onChange={(v) => setFilters({ ...filters, category: v })} options={[every, ...categories]} />
        <SelectField label={s.enterprise} value={filters.enterprise} onChange={(v) => setFilters({ ...filters, enterprise: v })}
          options={[every, ...(names.data ?? []).map((n) => ({ value: n, label: groupLabel(n, lang) }))]} />
        <TextField label={s.searchNote} value={filters.q} onChange={(v) => setFilters({ ...filters, q: v })} />
        {Object.values(filters).some(Boolean) && (
          <button type="button" className="btn secondary" onClick={() => setFilters({ direction: "", category: "", enterprise: "", q: "" })}>{s.clearFilters}</button>
        )}
      </div>
      {t && (
        <div className="money-totals" aria-live="polite">
          <div className="in"><span>{s.in}</span><strong>{formatMoney(t.in)}</strong></div>
          <div className="out"><span>{s.out}</span><strong>{formatMoney(t.out)}</strong></div>
          <div className={Number(t.net) < 0 ? "bad" : "net"}><span>{s.net}</span><strong><Amount value={t.net} plus /></strong></div>
          <p className="muted">
            {s.entryCount.replace("{n}", String(t.count))}
            {(Number(t.planned_in) > 0 || Number(t.planned_out) > 0) && ` · ${s.plannedToo.replace("{in}", formatMoney(t.planned_in)).replace("{out}", formatMoney(t.planned_out))}`}
          </p>
        </div>
      )}
      <div className="money-sort-narrow">
        <SelectField label={s.sortBy} value={sort.by} onChange={(v) => setSort({ by: v as SortKey, order: sort.order })} options={cols.map(([value, label]) => ({ value, label }))} />
        <button type="button" className="btn secondary" aria-label={s.turnOrder} onClick={() => setSort({ ...sort, order: sort.order === "asc" ? "desc" : "asc" })}>{sort.order === "asc" ? "▲" : "▼"}</button>
      </div>
      {list.error ? <p className="error">{list.error}</p> : !list.data ? <Skeleton lines={5} /> : list.data.length === 0 ? <p className="muted">{s.noneInPeriod}</p> : (
        <table className="table money-table">
          <thead>
            <tr>
              {cols.map(([key, label]) => (
                <th key={key} scope="col" className={key} aria-sort={sort.by === key ? (sort.order === "asc" ? "ascending" : "descending") : "none"}>
                  <button type="button" onClick={() => sortBy(key)}>{label} <span aria-hidden className={sort.by === key ? "on" : ""}>{sort.by === key ? (sort.order === "asc" ? "▲" : "▼") : "↕"}</span></button>
                </th>
              ))}
              <th />
            </tr>
          </thead>
          <tbody>
            {list.data.map((c) => (
              <tr key={c.id} className={c.direction}>
                <td className="day">{fmtDate(c.day, lang)}{c.day > now && <> <Chip tone="info">{s.planned}</Chip></>}</td>
                <td className="direction">{c.direction === "in" ? s.in : s.out}</td>
                <td className="amount"><strong>{c.direction === "in" ? "+" : "−"}{formatMoney(c.amount)}</strong></td>
                <td className="category">{labelOf(c.category)}</td>
                <td className="enterprise">{c.enterprise ? groupLabel(c.enterprise, lang) : "–"}</td>
                <td className="note">{noteText(c.note)}</td>
                <td className="actions">
                  <button type="button" className="btn secondary small" onClick={() => onEdit(c)}>{s.edit}</button>
                  <button type="button" className="btn secondary small" onClick={() => onRemove(c)}>{s.remove}</button>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
      {pages > 1 && (
        <div className="money-period-nav">
          <button type="button" className="btn secondary" aria-label={s.previousPeriod} disabled={page === 0} onClick={() => goTo(page - 1)}>◀</button>
          <strong>{s.pageWord.replace("{n}", `${page + 1} / ${pages}`)}</strong>
          <button type="button" className="btn secondary" aria-label={s.nextPeriod} disabled={page + 1 >= pages} onClick={() => goTo(page + 1)}>▶</button>
        </div>
      )}
    </Card>
  );
}
