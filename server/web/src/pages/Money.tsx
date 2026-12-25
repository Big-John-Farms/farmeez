// Money: a page for a family farm cash book.
// Answers at a glance: cash on hand, this month, what the plan needs next
// (1 day / 1 week / 1 month / 3 months), then the chart, groups and entries (moneyParts.tsx).
import { useRef, useState } from "react";
import { Link } from "react-router";
import { ApiError, api, today } from "../lib/api";
import { fmtDate, fmtDateTime, newId, useLoad } from "../lib/app";
import { useT } from "../lib/i18n";
import { formatMoney } from "../lib/money";
import { groupLabel } from "../lib/values";
import { showUndoToast } from "../ui/TaskPanel";
import { HelpButton } from "../ui/HelpButton";
import {
  Card, Chip, DateField, FormActions, Icon, KpiTile, MoneyField, PageHeader, SelectField,
  SidePanel, Skeleton, TextField,
} from "../ui";
import {
  Amount, EntriesCard, GroupsCard, TextSizeButtons, TrendCard, addDays, periodAround, useTextSize, type CashEntry, type PeriodState,
} from "./moneyParts";

interface CashCategory { code: string; name_en: string; name_th: string }
export interface Overview {
  cash_on_hand: string; this_week: { in: string; out: string; net: string };
  next_week: { in: string; out: string; net: string }; forecast_eom: string;
  insight: { en: string; th: string };
}

interface Amounts { in: string; out: string; net: string }
interface ForecastItem {
  id: string; day: string; direction: string; amount: string; category: string;
  note: string | null; enterprise?: string | null;
}
interface ForecastWindow {
  key: "1d" | "7d" | "30d" | "90d"; days: number; start: string; end: string;
  opening_cash: string; planned_in: string; planned_out: string; needed: string;
  projected_balance: string; shortfall: string;
  first_short_date?: string | null; max_shortfall?: string;
  items: ForecastItem[];
}
interface Insight {
  kind: "spend_up" | "spend_down" | "income" | "shortfall" | "info";
  en: string; th: string; amount?: string | null; diff?: string | null; pct?: string | null;
  group?: string | null; window?: string | null;
}
interface Dashboard {
  summary: {
    today: string; cash_on_hand: string; opening_balance: string;
    this_week: Amounts; this_month: Amounts; last_month: Amounts;
    forecast_eom: string; month_key: string; last_month_key: string;
  };
  forecast: ForecastWindow[];
  insights: Insight[];
}

const WINDOWS = [
  { key: "1d", label: "forecast1d", window: "window1d" },
  { key: "7d", label: "forecast7d", window: "window7d" },
  { key: "30d", label: "forecast30d", window: "window30d" },
  { key: "90d", label: "forecast90d", window: "window90d" },
] as const;

function insightTone(ins: Insight): "bad" | "warn" | "ok" | "info" {
  if (ins.kind === "shortfall") return "bad";
  if (ins.kind === "spend_up") return "warn";
  if (ins.kind === "spend_down") return "ok";
  if (ins.kind === "income") return Number(ins.diff ?? 0) < 0 ? "warn" : "ok";
  return "info";
}

export function MoneyPage() {
  const { s, lang } = useT();
  const [win, setWin] = useState<"1d" | "7d" | "30d" | "90d">("7d");
  const dash = useLoad(() => api<Dashboard>("/api/money/dashboard"), [], []);
  const categories = useLoad(() => api<CashCategory[]>("/api/cash-categories"), [], []);
  const [period, setPeriod] = useState<PeriodState>(() => periodAround("month", today()));
  const [version, setVersion] = useState(0);
  const text = useTextSize();
  const lists = useRef<HTMLDivElement>(null);
  const [panel, setPanel] = useState<"entry" | "plan" | "count" | "edit" | null>(null);
  const [f, setF] = useState({ day: today(), direction: "out", amount: "", category: "other", note: "", enterprise: "" });
  const [editId, setEditId] = useState("");
  const [ef, setEf] = useState({ day: today(), direction: "out", amount: "", category: "other", note: "", enterprise: "" });
  const [counted, setCounted] = useState("");
  const [err, setErr] = useState<string>();
  const [problem, setProblem] = useState<string>();
  // One id for each new entry, made before sending: a double tap or a retry on weak Wi-Fi saves it once.
  const entryId = useRef("");
  const countIds = useRef<Record<string, string>>({}); // one for each counted amount
  const sending = useRef(false);
  const [busy, setBusy] = useState(false);
  const saving = (work: () => Promise<void>) => async (e: React.FormEvent) => {
    e.preventDefault();
    if (sending.current) return;
    sending.current = true;
    setBusy(true); setErr(undefined);
    try { await work(); reloadMoney(); setPanel(null); } catch (x) { setErr((x as Error).message); }
    sending.current = false;
    setBusy(false);
  };
  const reloadMoney = () => { dash.reload(); setVersion((v) => v + 1); };

  const openAdd = () => {
    entryId.current = newId();
    setF({ day: today(), direction: "out", amount: "", category: "other", note: "", enterprise: "" });
    setErr(undefined);
    setPanel("entry");
  };
  const openPlan = () => {
    entryId.current = newId();
    const base = dash.data?.summary.today ?? today();
    setF({ day: addDays(base, 1), direction: "out", amount: "", category: "other", note: "", enterprise: "" });
    setErr(undefined);
    setPanel("plan");
  };
  const openEdit = (c: {
    id: string; day: string; direction: string; amount: string; category: string;
    note: string | null; enterprise?: string | null;
  }) => {
    setEditId(c.id);
    setEf({
      day: c.day, direction: c.direction, amount: c.amount, category: c.category,
      note: c.note ?? "", enterprise: c.enterprise ?? "",
    });
    setErr(undefined);
    setPanel("edit");
  };
  const removeEntry = async (c: CashEntry) => {
    setProblem(undefined);
    try {
      await api(`/api/cash-entries/${c.id}`, { method: "DELETE" });
    } catch (x) {
      // Already gone (double tap, or somebody else removed it): just show the list as it is now.
      if (!(x instanceof ApiError && x.status === 404)) setProblem((x as Error).message);
      reloadMoney();
      return;
    }
    reloadMoney();
    showUndoToast(s.entryRemoved, s.undo, async () => {
      try {
        await api(`/api/cash-entries/${c.id}/restore`, { method: "POST" });
      } catch (x) {
        if (!(x instanceof ApiError && x.status === 404)) setProblem((x as Error).message);
      }
      reloadMoney();
    });
  };
  const labelOf = (code: string) => {
    const row = (categories.data ?? []).find((c) => c.code === code);
    if (row) return lang === "th" ? row.name_th : row.name_en;
    // Still loading: show nothing rather than a guessed English word on a Thai page.
    if (categories.data === null) return "–";
    // A code the list does not know: keep the farm's own spelling, never capitalize it.
    return code.replace(/_/g, " ").trim() || "–";
  };
  const dirWord = (d: string) => (d === "in" ? s.in : s.out);
  const noteText = (note: string | null) => {
    if (!note) return "–";
    return note
      .replace(/\d{4}-\d{2}-\d{2}T\d{2}:\d{2}(?::\d{2})?(?:\.\d+)?(?:Z|[+-]\d{2}:?\d{2})?/g, (m) => fmtDateTime(m, lang))
      .replace(/\b\d{4}-\d{2}-\d{2}\b/g, (m) => fmtDate(m, lang))
      .replace(/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/gi, "–");
  };
  const catOptions = (categories.data ?? []).map((c) => ({ value: c.code, label: lang === "th" ? c.name_th : c.name_en }));

  const entryBody = (form: typeof f) => ({
    day: form.day,
    direction: form.direction,
    amount: form.amount,
    category: form.category,
    note: form.note,
    enterprise: form.enterprise.trim() || null,
  });


  const d = dash.data;
  const errText = dash.error ?? categories.error;

  const cash = Number(d?.summary.cash_on_hand ?? 0);
  const eom = Number(d?.summary.forecast_eom ?? 0);
  const netMonth = Number(d?.summary.this_month.net ?? 0);
  const netWeek = Number(d?.summary.this_week.net ?? 0);
  const warnings = [
    cash < 0 ? s.cashBelowZero : "",
    netWeek < 0 ? s.netWeekBad.replace("{amount}", formatMoney(-netWeek)) : "",
    netMonth < 0 ? s.netMonthBad.replace("{amount}", formatMoney(-netMonth)) : "",
  ].filter(Boolean);

  return (
    <section className="money-page" style={{ zoom: text.zoom }}>
      <PageHeader title={s.money} sub={s.moneySub} actions={
        <>
          <TextSizeButtons step={text.step} setStep={text.setStep} />
          <button type="button" className="btn secondary" onClick={() => { setErr(undefined); setCounted(""); setPanel("count"); }}>{s.countCash}</button>
          <button type="button" className="btn" onClick={openAdd}>+ {s.addEntry}</button>
          <HelpButton job="made-money" />
        </>
      } />
      {errText && <p className="error" role="alert">{errText}</p>}

      {d ? (
        <>
          <div className="ui-kpis money-tiles">
            <div className={`money-tile ${cash < 0 ? "bad" : "cash"}`}><KpiTile label={s.cashOnHand} value={<Amount value={cash} />} note={s.moneyNowNote} /></div>
            <div className="money-tile in"><KpiTile label={s.thisMonthIn} value={`+${formatMoney(d.summary.this_month.in)}`} /></div>
            <div className="money-tile out"><KpiTile label={s.thisMonthOut} value={`−${formatMoney(d.summary.this_month.out)}`} /></div>
            <div className={`money-tile ${netMonth < 0 ? "bad" : "net"}`}><KpiTile label={s.netTile} value={<Amount value={netMonth} plus />} /></div>
            <div className={`money-tile ${eom < 0 ? "bad" : "cash"}`}><KpiTile label={s.forecast} value={<Amount value={eom} />} note={s.forecastNote} /></div>
          </div>

          {(warnings.length > 0 || d.insights.length > 0) && (
            <section className="money-insights" aria-label={s.insights}>
              <h2 className="money-insights-title">{s.insights}</h2>
              {warnings.map((w) => (
                <div key={w} className="money-insight bad strong" role="note"><Icon name="alert" size={24} /><p>{w}</p></div>
              ))}
              {d.insights.map((ins, i) => {
                const tone = insightTone(ins);
                const icon = ins.kind === "income" ? "money" : ins.kind === "spend_down" ? "check" : "alert";
                return (
                  <div key={`${ins.kind}-${i}`} className={`money-insight ${tone}`} role="note">
                    <Icon name={icon} size={22} />
                    <p>{lang === "th" ? ins.th : ins.en}</p>
                  </div>
                );
              })}
            </section>
          )}

          {(() => {
            const fw = d.forecast.find((w) => w.key === win) ?? d.forecast[0];
            if (!fw) return null;
            const wdef = WINDOWS.find((w) => w.key === fw.key) ?? WINDOWS[1];
            const windowWord = s[wdef.window];
            const shortfall = Number(fw.shortfall);
            const maxShortfall = Number(fw.max_shortfall ?? 0);
            const firstShort = fw.first_short_date ?? null;
            const needed = Number(fw.needed);
            const plannedIn = Number(fw.planned_in);
            const plannedOut = Number(fw.planned_out);
            const projected = Number(fw.projected_balance);
            const hasPlan = plannedIn > 0 || plannedOut > 0;
            const range = fw.start === fw.end ? fmtDate(fw.start, lang) : `${fmtDate(fw.start, lang)} – ${fmtDate(fw.end, lang)}`;
            return (
              <Card title={s.cashFlowForecast} className="money-forecast" action={
                <button type="button" className="btn small" onClick={openPlan}>+ {s.planExpense}</button>
              }>
                <p className="money-note">{s.planHint}</p>
                <div className="segmented money-forecast-seg" role="group" aria-label={s.cashFlowForecast}>
                  {WINDOWS.map((w) => (
                    <button
                      key={w.key}
                      type="button"
                      className={win === w.key ? "on" : ""}
                      aria-pressed={win === w.key}
                      onClick={() => setWin(w.key)}
                    >
                      {s[w.label]}
                    </button>
                  ))}
                </div>
                <p className="money-range muted small">{range}</p>
                {firstShort && maxShortfall > 0 ? (
                  <p className="money-answer bad" role="status">
                    <Icon name="alert" size={22} />
                    <span>{s.forecastFirstShort.replace("{amount}", formatMoney(maxShortfall)).replace("{date}", fmtDate(firstShort, lang))}</span>
                  </p>
                ) : shortfall > 0 ? (
                  <p className="money-answer bad" role="status">
                    <Icon name="alert" size={22} />
                    <span>{s.forecastShort.replace("{amount}", formatMoney(shortfall)).replace("{window}", windowWord)}</span>
                  </p>
                ) : needed > 0 ? (
                  <p className="money-answer" role="status">
                    <Icon name="money" size={22} />
                    <span>{s.forecastNeed.replace("{amount}", formatMoney(needed)).replace("{window}", windowWord)}</span>
                  </p>
                ) : hasPlan ? (
                  <p className="money-answer" role="status">
                    <Icon name="money" size={22} />
                    <span>{s.forecastNoCosts.replace("{window}", windowWord)}</span>
                  </p>
                ) : (
                  <p className="money-answer muted" role="status">
                    <Icon name="money" size={22} />
                    <span>{s.forecastNoPlans.replace("{window}", windowWord)}</span>
                  </p>
                )}
                {hasPlan && (
                  <p className={`money-answer-sub${projected < 0 ? " bad" : ""}`}>
                    {s.forecastAfter.replace("{amount}", formatMoney(fw.projected_balance))}
                  </p>
                )}
                <div className="money-forecast-stats">
                  <div className="money-stat">
                    <span className="money-stat-label">{s.cashOnHand}</span>
                    <strong><Amount value={fw.opening_cash} /></strong>
                  </div>
                  <div className="money-stat in">
                    <span className="money-stat-label">{s.expectedIn}</span>
                    <strong>+{formatMoney(fw.planned_in)}</strong>
                  </div>
                  <div className="money-stat out">
                    <span className="money-stat-label">{s.plannedOut}</span>
                    <strong>−{formatMoney(fw.planned_out)}</strong>
                  </div>
                  <div className={`money-stat${projected < 0 ? " bad" : ""}`}>
                    <span className="money-stat-label">{s.projectedBalance}</span>
                    <strong><Amount value={fw.projected_balance} /></strong>
                  </div>
                </div>
                <h3 className="money-subhead">{s.plannedItems} <span className="muted">({fw.items.length})</span></h3>
                {fw.items.length === 0 ? (
                  <p className="muted small">{s.forecastListEmpty}</p>
                ) : (
                  <ul className="money-plan-list">
                    {fw.items.map((it) => (
                      <li key={it.id}>
                        <span className="money-plan-date">{fmtDate(it.day, lang)}</span>
                        <Chip tone={it.direction === "in" ? "ok" : "warn"}>{dirWord(it.direction)}</Chip>
                        <strong className={it.direction === "in" ? "money-in-text" : "money-out-text"}>
                          {it.direction === "in" ? "+" : "−"}{formatMoney(it.amount)}
                        </strong>
                        <span className="money-plan-desc">
                          {labelOf(it.category)}
                          {it.enterprise ? ` · ${groupLabel(it.enterprise, lang)}` : ""}
                          {it.note ? ` · ${noteText(it.note)}` : ""}
                        </span>
                        <button type="button" className="btn secondary small" onClick={() => openEdit(it)}>{s.edit}</button>
                      </li>
                    ))}
                  </ul>
                )}
              </Card>
            );
          })()}

        </>
      ) : !dash.error ? (
        <Card><Skeleton lines={4} /></Card>
      ) : null}

      <TrendCard version={version} onPick={(p) => { setPeriod(p); lists.current?.scrollIntoView({ behavior: "smooth" }); }} />
      <div ref={lists} className="money-anchor" />
      <GroupsCard version={version} period={period} setPeriod={setPeriod} labelOf={labelOf} />
      {problem && <p className="error" role="alert">{problem}</p>}
      <EntriesCard version={version} period={period} setPeriod={setPeriod} categories={catOptions} labelOf={labelOf} noteText={noteText}
        onEdit={openEdit} onRemove={(c) => void removeEntry(c)} />

      {(panel === "entry" || panel === "plan") && (
        <SidePanel title={panel === "plan" ? s.planEntryTitle : s.addEntry} onClose={() => setPanel(null)}>
          <form className="ui-form" onSubmit={saving(async () => {
            await api("/api/cash-entries", { body: { id: entryId.current, ...entryBody(f) } });
            setF((old) => ({ ...old, amount: "", note: "" }));
          })}>
            {panel === "plan" && <p className="muted small">{s.planHelp}</p>}
            <SelectField label={s.direction} value={f.direction} onChange={(v) => setF({ ...f, direction: v })}
              options={[{ value: "in", label: s.in }, { value: "out", label: s.out }]} />
            <MoneyField label={s.amount} value={f.amount} required onChange={(v) => setF({ ...f, amount: v })} />
            <SelectField label={s.category} value={f.category} onChange={(v) => setF({ ...f, category: v })}
              options={catOptions.length ? catOptions : [{ value: "other", label: labelOf("other") }]} />
            <DateField label={s.day} value={f.day} onChange={(v) => setF({ ...f, day: v })} />
            <TextField label={s.groupName} value={f.enterprise} placeholder={s.groupNamePlaceholder}
              onChange={(v) => setF({ ...f, enterprise: v })} />
            <TextField label={s.note} value={f.note} onChange={(v) => setF({ ...f, note: v })} />
            {err && <p className="error">{err}</p>}
            <FormActions busy={busy} onCancel={() => setPanel(null)} />
          </form>
        </SidePanel>
      )}

      {panel === "edit" && editId && (
        <SidePanel title={s.edit} onClose={() => setPanel(null)}>
          <form className="ui-form" onSubmit={saving(async () => {
            await api(`/api/cash-entries/${editId}`, { method: "PATCH", body: entryBody(ef) });
          })}>
            <SelectField label={s.direction} value={ef.direction} onChange={(v) => setEf({ ...ef, direction: v })}
              options={[{ value: "in", label: s.in }, { value: "out", label: s.out }]} />
            <MoneyField label={s.amount} value={ef.amount} required onChange={(v) => setEf({ ...ef, amount: v })} />
            <SelectField label={s.category} value={ef.category} onChange={(v) => setEf({ ...ef, category: v })}
              options={catOptions.length ? catOptions : [{ value: "other", label: labelOf("other") }]} />
            <DateField label={s.day} value={ef.day} onChange={(v) => setEf({ ...ef, day: v })} />
            <TextField label={s.groupName} value={ef.enterprise} placeholder={s.groupNamePlaceholder}
              onChange={(v) => setEf({ ...ef, enterprise: v })} />
            <TextField label={s.note} value={ef.note} onChange={(v) => setEf({ ...ef, note: v })} />
            {err && <p className="error">{err}</p>}
            <FormActions busy={busy} onCancel={() => setPanel(null)} saveLabel={s.save} />
          </form>
        </SidePanel>
      )}

      {panel === "count" && (
        <SidePanel title={s.countNow} onClose={() => setPanel(null)}>
          <form className="ui-form" onSubmit={saving(async () => {
            const id = (countIds.current[counted] ??= newId());
            await api("/api/money/cash-count", { body: { id, counted_amount: counted } });
            countIds.current = {};
            setCounted("");
          })}>
            <p className="muted small">{s.cashOnHand}: {d ? formatMoney(d.summary.cash_on_hand) : "–"}</p>
            <MoneyField label={s.countedCash} value={counted} required onChange={setCounted} />
            {err && <p className="error">{err}</p>}
            <FormActions busy={busy} onCancel={() => setPanel(null)} saveLabel={s.save} />
          </form>
        </SidePanel>
      )}
    </section>
  );
}

/** Overview KPI: cash on hand with the month-end forecast underneath. */
export function CashTile() {
  const { s } = useT();
  const { data } = useLoad(() => api<Overview>("/api/money/overview"), [], []);
  return <KpiTile label={s.cashOnHand} value={data ? formatMoney(data.cash_on_hand) : "…"} note={data ? `${s.forecast} ${formatMoney(data.forecast_eom)}` : ""} to="/money" />;
}

interface Entry { day: string; direction: string; amount: string }

/** Overview card: money in and out for six months. The same numbers are in the table under the bars. */
export function MoneyCard() {
  const { s, lang } = useT();
  const now = new Date();
  const months = Array.from({ length: 6 }, (_, i) => new Date(now.getFullYear(), now.getMonth() - 5 + i, 1));
  const key = (d: Date) => `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}`;
  const { data } = useLoad(() => api<Entry[]>(`/api/cash-entries?start=${key(months[0])}-01&end=${today()}`), [], []);
  const rows = months.map((m) => {
    const mine = (data ?? []).filter((e) => e.day.startsWith(key(m)));
    const sum = (dir: string) => mine.filter((e) => e.direction === dir).reduce((n, e) => n + Number(e.amount), 0);
    return { name: m.toLocaleDateString(lang === "th" ? "th-TH" : "en-GB", { month: "short" }), in: sum("in"), out: sum("out") };
  });
  const max = Math.max(...rows.flatMap((r) => [r.in, r.out]), 1);
  const cur = rows[rows.length - 1];
  return (
    <Card title={s.moneySix} action={<Link to="/money">{s.money}</Link>}>
      {/* A month with no records yet is unknown, not zero: wait for the answer. */}
      {data && <p className="muted small">{s.moneyThisMonth}: {s.moneyMonthLine.replace("{in}", formatMoney(cur.in)).replace("{out}", formatMoney(cur.out)).replace("{net}", formatMoney(cur.in - cur.out))}</p>}
      <div className="ui-legend"><span><i className="in" />{s.in}</span><span><i className="out" />{s.out}</span></div>
      <div className="ui-bars" aria-hidden>
        {rows.map((r, i) => (
          <div key={i} title={`${r.name}\n${s.in} ${formatMoney(r.in)}\n${s.out} ${formatMoney(r.out)}`}>
            <span className="pair">
              <i className="in" style={{ height: `${(r.in / max) * 100}%` }} />
              <i className="out" style={{ height: `${(r.out / max) * 100}%` }} />
            </span>
            <small>{r.name}</small>
          </div>
        ))}
      </div>
      <details className="ui-table-toggle">
        <summary>{s.showNumbers}</summary>
        <table className="table"><thead><tr><th /><th>{s.in}</th><th>{s.out}</th></tr></thead>
          <tbody>{rows.map((r, i) => <tr key={i}><td>{r.name}</td><td>{formatMoney(r.in)}</td><td>{formatMoney(r.out)}</td></tr>)}</tbody></table>
      </details>
    </Card>
  );
}
