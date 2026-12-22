// Shared console parts. Pages use these instead of their own markup, so every page looks and behaves the same.
import { useEffect, useMemo, useState, type ReactNode } from "react";
import { Link } from "react-router";
import { Icon } from "./icons";
import { useT } from "../lib/i18n";
import { fmtDate } from "../lib/app";
import { formatMoney } from "../lib/money";

export { Icon, typeIcon } from "./icons";
export { ItemPicture, pictureKey, PICTURE_KEYS, type PictureItem } from "./ItemPicture";
export { WORK_KINDS, WorkLegend, WorkSymbol, WorkTag, workKind, workWord, type WorkKind } from "./workSymbols";

export function PageHeader({ title, sub, actions }: { title: ReactNode; sub?: ReactNode; actions?: ReactNode }) {
  return (
    <header className="ui-head">
      <div>
        <h1>{title}</h1>
        {sub && <p className="ui-sub">{sub}</p>}
      </div>
      {actions && <div className="ui-head-actions">{actions}</div>}
    </header>
  );
}

export type Tone = "ok" | "warn" | "bad" | "info";

/** One number that answers a question. With `to`, the whole tile opens the records behind it. */
export function KpiTile({ label, value, note, tone, to }: { label: string; value: ReactNode; note?: ReactNode; tone?: Tone; to?: string }) {
  const body = (
    <>
      <span className="ui-kpi-label">{label}</span>
      <strong className="ui-kpi-value">{value}</strong>
      {note && <span className={`ui-kpi-note ${tone ?? ""}`}>{note}</span>}
    </>
  );
  return to ? <Link to={to} className="ui-card ui-kpi">{body}</Link> : <div className="ui-card ui-kpi">{body}</div>;
}

export function Card({ title, action, children, className = "" }: { title?: ReactNode; action?: ReactNode; children: ReactNode; className?: string }) {
  return (
    <section className={`ui-card ${className}`}>
      {(title || action) && (
        <div className="ui-card-head">
          {title && <h2>{title}</h2>}
          {action}
        </div>
      )}
      {children}
    </section>
  );
}

export function Chip({ tone = "info", children }: { tone?: Tone; children: ReactNode }) {
  return <span className={`ui-chip ${tone}`}>{children}</span>;
}

export function Row({ icon, title, sub, end, to }: { icon?: ReactNode; title: ReactNode; sub?: ReactNode; end?: ReactNode; to?: string }) {
  return (
    <div className="ui-row">
      {icon && <span className="ui-row-icon">{icon}</span>}
      <div className="ui-row-main">
        {to ? <Link to={to} className="ui-row-title">{title}</Link> : <span className="ui-row-title">{title}</span>}
        {sub && <span className="ui-row-sub">{sub}</span>}
      </div>
      {end}
    </div>
  );
}

/** Empty pages teach: an icon, one line, one button. */
export function EmptyState({ icon, text, action }: { icon: string; text: string; action?: ReactNode }) {
  return (
    <div className="ui-empty">
      <Icon name={icon} size={36} />
      <p>{text}</p>
      {action}
    </div>
  );
}

export function Skeleton({ lines = 3 }: { lines?: number }) {
  return <div className="ui-skeleton" aria-hidden>{Array.from({ length: lines }, (_, i) => <i key={i} />)}</div>;
}

/** Form or detail panel: from the side on a PC, full page on a phone. */
export function SidePanel({ title, onClose, children }: { title: string; onClose: () => void; children: ReactNode }) {
  const { s } = useT();
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => e.key === "Escape" && onClose();
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [onClose]);
  return (
    <div className="ui-panel-back" onClick={onClose}>
      <div className="ui-panel" role="dialog" aria-modal="true" aria-label={title} onClick={(e) => e.stopPropagation()}>
        <div className="ui-card-head">
          <h2>{title}</h2>
          <button type="button" className="ui-icon-btn" onClick={onClose} aria-label={s.cancel}><Icon name="close" /></button>
        </div>
        {children}
      </div>
    </div>
  );
}


export function Field({ label, hint, children }: { label: ReactNode; hint?: ReactNode; children: ReactNode }) {
  return (
    <label className="ui-field">
      <span className="ui-field-label">{label}</span>
      {children}
      {hint && <small className="ui-field-hint">{hint}</small>}
    </label>
  );
}

export function TextField({ label, value, onChange, required, placeholder, type = "text", hint, minLength, pattern, inputMode, maxLength, autoComplete, autoCapitalize }: {
  label: ReactNode; value: string; onChange: (v: string) => void; required?: boolean; placeholder?: string;
  type?: "text" | "password" | "search"; hint?: ReactNode; minLength?: number; pattern?: string;
  inputMode?: "text" | "numeric" | "decimal" | "tel"; maxLength?: number; autoComplete?: string; autoCapitalize?: string;
}) {
  return (
    <Field label={label} hint={hint}>
      <input className="ui-input" type={type} value={value} required={required} placeholder={placeholder}
        minLength={minLength} pattern={pattern} inputMode={inputMode} maxLength={maxLength}
        autoComplete={autoComplete} autoCapitalize={autoCapitalize} onChange={(e) => onChange(e.target.value)} />
    </Field>
  );
}

export function TextAreaField({ label, value, onChange, rows = 3, required }: {
  label: ReactNode; value: string; onChange: (v: string) => void; rows?: number; required?: boolean;
}) {
  return (
    <Field label={label}>
      <textarea className="ui-input" rows={rows} value={value} required={required} onChange={(e) => onChange(e.target.value)} />
    </Field>
  );
}

export function NumberField({ label, value, onChange, min, max, step = "any", required, inputMode = "decimal", hint }: {
  label: ReactNode; value: string | number; onChange: (v: string) => void; min?: number; max?: number;
  step?: string; required?: boolean; inputMode?: "numeric" | "decimal"; hint?: ReactNode;
}) {
  return (
    <Field label={label} hint={hint}>
      <input className="ui-input" type="number" inputMode={inputMode} step={step} min={min} max={max}
        value={value} required={required} onChange={(e) => onChange(e.target.value)} />
    </Field>
  );
}

export function MoneyField({ label, value, onChange, required }: {
  label: ReactNode; value: string | number; onChange: (v: string) => void; required?: boolean;
}) {
  const n = Number(value);
  return (
    <Field label={label} hint={Number.isFinite(n) && String(value) !== "" ? formatMoney(String(n)) : undefined}>
      <input className="ui-input" type="number" inputMode="decimal" step="0.01" min="0"
        value={value} required={required} onChange={(e) => onChange(e.target.value)} />
    </Field>
  );
}

export function SelectField<T extends string>({ label, value, onChange, options, required }: {
  label: ReactNode; value: T; onChange: (v: T) => void; options: { value: T; label: string }[]; required?: boolean;
}) {
  return (
    <Field label={label}>
      <select className="ui-input" value={value} required={required} onChange={(e) => onChange(e.target.value as T)}>
        {options.map((o) => <option key={o.value} value={o.value}>{o.label}</option>)}
      </select>
    </Field>
  );
}

export function DateField({ label, value, onChange, required, hint }: {
  label: ReactNode; value: string; onChange: (v: string) => void; required?: boolean; hint?: ReactNode;
}) {
  const { lang } = useT();
  return (
    <Field label={label} hint={hint ?? (value ? fmtDate(value, lang) : undefined)}>
      <input className="ui-input" type="date" value={value} required={required} onChange={(e) => onChange(e.target.value)} />
    </Field>
  );
}

export function TimeField({ label, value, onChange, required, hint }: {
  label: ReactNode; value: string; onChange: (v: string) => void; required?: boolean; hint?: ReactNode;
}) {
  return (
    <Field label={label} hint={hint}>
      <input className="ui-input" type="time" value={value} required={required} onChange={(e) => onChange(e.target.value)} />
    </Field>
  );
}

export function CheckField({ label, checked, onChange }: { label: ReactNode; checked: boolean; onChange: (v: boolean) => void }) {
  return (
    <label className="ui-checkfield">
      <input type="checkbox" checked={checked} onChange={(e) => onChange(e.target.checked)} />
      <span>{label}</span>
    </label>
  );
}

export function FormActions({ onCancel, saveLabel, busy, onSave, cancelLabel }: {
  onCancel?: () => void; saveLabel?: ReactNode; busy?: boolean; onSave?: () => void; cancelLabel?: ReactNode;
}) {
  const { s } = useT();
  return (
    <div className="ui-form-actions">
      {onCancel && <button type="button" className="btn secondary" onClick={onCancel}>{cancelLabel ?? s.cancel}</button>}
      {onSave
        ? <button type="button" className="btn" disabled={busy} onClick={onSave}>{saveLabel ?? s.save}</button>
        : <button type="submit" className="btn" disabled={busy}>{saveLabel ?? s.save}</button>}
    </div>
  );
}

export function FormGrid({ children, cols = 2 }: { children: ReactNode; cols?: 1 | 2 }) {
  return <div className={`ui-form-grid${cols === 1 ? " one" : ""}`}>{children}</div>;
}

export type DtColumn<T> = {
  key: string;
  label: ReactNode;
  render: (row: T) => ReactNode;
  sortValue?: (row: T) => string | number;
  align?: "left" | "right";
};

/** Sortable, searchable table of 50 rows per page; cards on phones. */
export function DataTable<T>({ columns, rows, rowKey, empty, searchText, card, pageSize = 50 }: {
  columns: DtColumn<T>[]; rows: T[]; rowKey: (row: T) => string; empty?: ReactNode;
  searchText?: (row: T) => string; card?: (row: T) => ReactNode; pageSize?: number;
}) {
  const { s } = useT();
  const [q, setQ] = useState("");
  const [sort, setSort] = useState<{ key: string; dir: 1 | -1 } | null>(null);
  const [page, setPage] = useState(0);
  const filtered = useMemo(() => {
    const needle = q.trim().toLowerCase();
    const base = searchText && needle ? rows.filter((r) => searchText(r).toLowerCase().includes(needle)) : rows;
    if (!sort) return base;
    const col = columns.find((c) => c.key === sort.key);
    if (!col?.sortValue) return base;
    return [...base].sort((a, b) => {
      const va = col.sortValue!(a);
      const vb = col.sortValue!(b);
      const cmp = typeof va === "number" && typeof vb === "number" ? va - vb : String(va).localeCompare(String(vb));
      return cmp * sort.dir;
    });
  }, [rows, q, sort, columns, searchText]);
  const pages = Math.max(1, Math.ceil(filtered.length / pageSize));
  const safePage = Math.min(page, pages - 1);
  const shown = filtered.slice(safePage * pageSize, safePage * pageSize + pageSize);
  useEffect(() => { setPage(0); }, [rows, q, sort]);
  const toggleSort = (col: DtColumn<T>) => {
    if (!col.sortValue) return;
    setPage(0);
    setSort((old) => (old?.key === col.key ? { key: col.key, dir: old.dir === 1 ? -1 : 1 } : { key: col.key, dir: 1 }));
  };
  if (rows.length === 0) return <div className="ui-dt-empty">{empty ?? <span className="muted small">{s.c2NothingHere}</span>}</div>;
  return (
    <div className="ui-dt">
      {(searchText || columns.some((c) => c.sortValue)) && (
        <div className="ui-dt-tools">
          {searchText && <input className="ui-input" type="search" value={q} placeholder={s.search} aria-label={s.search}
            onChange={(e) => { setQ(e.target.value); setPage(0); }} />}
          {/* A phone shows cards without column heads, so the sorting is here. */}
          <span className="ui-dt-sorter">
            <select className="ui-input" aria-label={s.sortBy} value={sort?.key ?? ""} onChange={(e) => setSort(e.target.value ? { key: e.target.value, dir: sort?.dir ?? 1 } : null)}>
              <option value="">{s.sortBy}</option>
              {columns.filter((c) => c.sortValue).map((c) => <option key={c.key} value={c.key}>{c.label}</option>)}
            </select>
            <button type="button" className="btn secondary" disabled={!sort} aria-label={s.sortFlip} onClick={() => sort && setSort({ ...sort, dir: sort.dir === 1 ? -1 : 1 })}>{sort?.dir === -1 ? "▾" : "▴"}</button>
          </span>
        </div>
      )}
      {filtered.length === 0 ? (
        <div className="ui-dt-empty">{empty ?? <span className="muted small">{s.c2NothingHere}</span>}</div>
      ) : (
        <>
          <div className="ui-dt-table-wrap">
            <table className="ui-dt-table">
              <thead>
                <tr>
                  {columns.map((c) => (
                    <th key={c.key} style={{ textAlign: c.align ?? "left" }} aria-sort={sort?.key === c.key ? (sort.dir === 1 ? "ascending" : "descending") : undefined}>
                      {c.sortValue ? (
                        <button type="button" className="ui-dt-sort" onClick={() => toggleSort(c)}>
                          {c.label}{sort?.key === c.key ? (sort.dir === 1 ? " ▴" : " ▾") : ""}
                        </button>
                      ) : c.label}
                    </th>
                  ))}
                </tr>
              </thead>
              <tbody>
                {shown.map((row) => (
                  <tr key={rowKey(row)}>
                    {columns.map((c) => <td key={c.key} style={{ textAlign: c.align ?? "left" }}>{c.render(row)}</td>)}
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          <div className="ui-dt-cards">
            {shown.map((row) => (
              <article key={rowKey(row)} className="ui-card ui-dt-card">
                {card ? card(row) : columns.map((c) => (
                  <div key={c.key} className="ui-dt-cardrow">
                    <span>{c.label}</span>
                    <strong>{c.render(row)}</strong>
                  </div>
                ))}
              </article>
            ))}
          </div>
          {pages > 1 && (
            <div className="ui-dt-pages">
              <button type="button" className="btn small secondary" disabled={safePage === 0} onClick={() => setPage(safePage - 1)}>
                ‹ {s.calPrev}
              </button>
              <span className="muted small">{s.dtPage} {safePage + 1} / {pages}</span>
              <button type="button" className="btn small secondary" disabled={safePage >= pages - 1} onClick={() => setPage(safePage + 1)}>
                {s.calNext} ›
              </button>
            </div>
          )}
        </>
      )}
    </div>
  );
}
