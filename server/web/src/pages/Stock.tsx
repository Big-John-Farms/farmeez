import { useMemo, useState } from "react";
import { api, today } from "../lib/api";
import { useT } from "../lib/i18n";
import { fmtDate, itemName, newId, Photo, PhotoInput, useLoad } from "../lib/app";
import { formatMoney } from "../lib/money";
import { fmtQty, unitLabel } from "../lib/values";
import { PeriodPicker, periodAround, addDays, type PeriodState } from "./moneyParts";
import { showUndoToast } from "../ui/TaskPanel";
import { HelpButton } from "../ui/HelpButton";
import {
  Card, Chip, DataTable, DateField, EmptyState, FormActions, KpiTile, NumberField, PageHeader,
  SelectField, SidePanel, TextField, type DtColumn,
} from "../ui";

// Stock page (B1.1/S3). Its own small dictionary so core never imports
// the extension's shared labels.
const S: Record<"en" | "th", Record<string, string>> = {
  en: {
    allItems: "All items", allReasons: "All reasons", inOut: "In and out", onlyIn: "Only in", onlyOut: "Only out", onlyLow: "Low or to count",
    left: "Left after", history: "Last 90 days", stockHistory: "Stock over time", came: "Came in", went: "Went out", noMoves: "No stock moves in this period",
    clear: "Clear filters", pickHint: "Tap an item to see its history",
    adjustment: "Correction", purchase: "Bought", use: "Used", harvest: "Harvest", sale: "Sold", loss: "Lost", opening: "Starting amount", feeding: "Feeding", count: "Counted",
    addMove: "Add stock move",
    addReceiptPhoto: "Add receipt photo",
    avgCost: "Avg cost",
    bagSize: "Bag size",
    cost: "Cost",
    day: "Day",
    excludedMoves: "{n} move(s) not counted (unit)",
    expiresInDays: "expires in {n} days",
    expiredDaysAgo: "{n} days out of date",
    item: "Item",
    itemName: "Item",
    low: "Low",
    lowStock: "Low stock",
    minimum: "Minimum",
    moveRemoved: "Stock move removed",
    moves: "Stock moves",
    needsCount: "Count this item",
    noData: "No data",
    overdrawConfirm: "You have {have} {unit}. Use {use}? The count will go below zero and be flagged for counting.",
    quantity: "Quantity",
    reason: "Reason",
    receipt: "Receipt",
    receiptPhoto: "Receipt photo",
    remove: "Remove",
    removeReceipt: "Remove receipt",
    stock: "Stock",
    stockLevels: "Stock levels",
    stockPlaces: "Stock places",
    stockValue: "Stock value",
    totalCost: "Total cost",
    moneyGroup: "Money group",
    alsoInMoney: "Also saved once in Money as money paid.",
    uncostedCost: "{n} move(s) without cost",
    unit: "Unit",
    value: "Value",
  },
  th: {
    allItems: "ทุกรายการ", allReasons: "ทุกเหตุผล", inOut: "เข้าและออก", onlyIn: "เข้าเท่านั้น", onlyOut: "ออกเท่านั้น", onlyLow: "ใกล้หมดหรือต้องนับ", // TH-REVIEW
    left: "เหลือหลังรายการ", history: "90 วันล่าสุด", stockHistory: "ยอดคงเหลือตามเวลา", came: "เข้า", went: "ออก", noMoves: "ไม่มีการเคลื่อนไหวในช่วงนี้", // TH-REVIEW
    clear: "ล้างตัวกรอง", pickHint: "แตะรายการเพื่อดูประวัติ", // TH-REVIEW
    adjustment: "ปรับยอด", purchase: "ซื้อเข้า", use: "ใช้ไป", harvest: "เก็บเกี่ยว", sale: "ขาย", loss: "สูญเสีย", opening: "ยอดเริ่มต้น", feeding: "ให้อาหาร", count: "นับยอด", // TH-REVIEW
    addMove: "เพิ่มการเคลื่อนไหววัสดุ", // TH-REVIEW
    addReceiptPhoto: "เพิ่มรูปใบเสร็จ", // TH-REVIEW
    avgCost: "ต้นทุนเฉลี่ย", // TH-REVIEW
    bagSize: "ขนาดกระสอบ", // TH-REVIEW
    cost: "ต้นทุน", // TH-REVIEW
    day: "วันที่", // TH-REVIEW
    excludedMoves: "{n} รายการเคลื่อนไหวไม่ได้นับ (หน่วย)", // TH-REVIEW
    expiresInDays: "เหลืออีก {n} วัน", // TH-REVIEW
    expiredDaysAgo: "หมดอายุแล้ว {n} วัน", // TH-REVIEW
    item: "รายการ", // TH-REVIEW
    itemName: "รายการ", // TH-REVIEW
    low: "ต่ำ", // TH-REVIEW
    lowStock: "ใกล้หมด", // TH-REVIEW
    minimum: "ขั้นต่ำ", // TH-REVIEW
    moveRemoved: "ลบการเคลื่อนไหววัสดุแล้ว", // TH-REVIEW
    moves: "การเคลื่อนไหววัสดุ", // TH-REVIEW
    needsCount: "นับรายการนี้ใหม่", // TH-REVIEW
    noData: "ไม่มีข้อมูล", // TH-REVIEW
    overdrawConfirm: "มีอยู่ {have} {unit} จะใช้ {use}? ยอดจะติดลบและถูกตั้งธงให้นับใหม่", // TH-REVIEW
    quantity: "ปริมาณ", // TH-REVIEW
    reason: "เหตุผล", // TH-REVIEW
    receipt: "ใบเสร็จ", // TH-REVIEW
    receiptPhoto: "รูปใบเสร็จ", // TH-REVIEW
    remove: "ลบ", // TH-REVIEW
    removeReceipt: "ลบรูปใบเสร็จ", // TH-REVIEW
    stock: "คลังวัสดุ", // TH-REVIEW
    stockLevels: "คงเหลือวัสดุ", // TH-REVIEW
    stockPlaces: "ที่เก็บวัสดุ", // TH-REVIEW
    stockValue: "มูลค่าวัสดุ", // TH-REVIEW
    totalCost: "ต้นทุนรวม", // TH-REVIEW
    moneyGroup: "หมวดเงิน", // TH-REVIEW
    alsoInMoney: "บันทึกเป็นเงินจ่ายในหน้าเงินให้ด้วย ครั้งเดียว", // TH-REVIEW
    uncostedCost: "{n} รายการยังไม่มีต้นทุน", // TH-REVIEW
    unit: "หน่วย", // TH-REVIEW
    value: "มูลค่า", // TH-REVIEW
  },
};
type AssetRow = { id: string; name: string; name_th?: string | null; code: string; type: string; details?: Record<string, unknown> };

interface StockLevel {
  item_asset_id: string; unit: string; quantity: number; field_quantity: number | null;
  field_unit: string | null; minimum_stock: number | null; low: boolean; needs_count?: boolean; excluded_moves?: number;
  avg_unit_cost?: string | null; stock_value?: string | null; uncosted_moves?: number;
}
interface StockMove { id: string; item_asset_id: string; delta: string; unit: string; reason: string; day: string; unit_cost?: string | null; total_cost?: string | null; receipt_photo_id?: string | null; balance?: string | null; balance_unit?: string | null; seq?: number | null }

/** Amount left at the end of a day, from the moves of one item, oldest first. */
type Step = { day: string; left: number };
function stepsOf(moves: StockMove[]): Step[] {
  const out: Step[] = [];
  for (const m of moves) {
    if (m.balance == null) continue;
    const left = Number(m.balance);
    if (out.length && out[out.length - 1].day === m.day) out[out.length - 1].left = left;
    else out.push({ day: m.day, left });
  }
  return out;
}

/** A stock line that holds its level until the next move. Below zero and the minimum are drawn, never hidden. */
function StockLine({ steps, from, to, minimum, unit, big = false }: { steps: Step[]; from: string; to: string; minimum: number | null; unit: string; big?: boolean }) {
  const { lang } = useT();
  const before = [...steps].reverse().find((x) => x.day < from);
  const inside = steps.filter((x) => x.day >= from && x.day <= to);
  const points = [...(before ? [{ day: from, left: before.left }] : []), ...inside];
  if (points.length === 0) return <span className="muted">–</span>;
  const W = big ? 800 : 150, H = big ? 220 : 40, L = big ? 64 : 2, B = big ? 28 : 2, T = big ? 14 : 3;
  const span = Math.max(1, Date.parse(to) - Date.parse(from));
  const x = (d: string) => L + ((Date.parse(d) - Date.parse(from)) / span) * (W - L - 4);
  const high = Math.max(...points.map((p) => p.left), minimum ?? 0, 1);
  const low = Math.min(...points.map((p) => p.left), 0);
  const y = (v: number) => T + ((high - v) / (high - low || 1)) * (H - T - B);
  let path = `M${x(points[0].day)} ${y(points[0].left)}`;
  for (const p of points.slice(1)) path += ` H${x(p.day)} V${y(p.left)}`;
  path += ` H${x(to)}`;
  const last = points[points.length - 1].left;
  const bad = last < 0 || (minimum != null && last <= minimum);
  const words = `${fmtQty(points[0].left, lang)} → ${fmtQty(last, lang)} ${unitLabel(unit, lang)}`;
  return (
    <svg className={`stock-line${big ? " big" : ""}${bad ? " bad" : ""}`} viewBox={`0 0 ${W} ${H}`} role="img" aria-label={words}>
      <title>{words}</title>
      <path className="area" d={`${path} V${y(0)} H${x(points[0].day)} Z`} />
      {minimum != null && minimum > 0 && <line className="min" x1={L} x2={W - 4} y1={y(minimum)} y2={y(minimum)} />}
      <path className="line" d={path} />
      {big && (
        <>
          {[...new Set([high, minimum ?? 0, 0, low])].map((v) => <text key={v} x={L - 8} y={y(v) + 5} textAnchor="end">{fmtQty(Math.round(v), lang)}</text>)}
          <text x={L} y={H - 6}>{fmtDate(from, lang)}</text>
          <text x={W - 4} y={H - 6} textAnchor="end">{fmtDate(to, lang)}</text>
          {inside.map((p) => <circle key={p.day} cx={x(p.day)} cy={y(p.left)} r="4"><title>{fmtDate(p.day, lang)}: {fmtQty(p.left, lang)} {unitLabel(unit, lang)}</title></circle>)}
        </>
      )}
    </svg>
  );
}

const REASONS = ["adjustment", "purchase", "use", "harvest", "sale", "loss"] as const;

export function StockPage() {
  const { lang } = useT();
  const l = S[lang];
  const { s } = useT();
  const levels = useLoad(() => api<StockLevel[]>("/api/stock/levels"), [], []);
  const moves = useLoad(() => api<StockMove[]>("/api/stock/moves"), [], []);
  const assets = useLoad(() => api<AssetRow[]>("/api/assets?limit=1000&type=inventory"), [], ["asset"]);
  const allAssets = useLoad(() => api<AssetRow[]>("/api/assets?limit=1000"), [], ["asset"]);
  const cats = useLoad(() => api<{ code: string; name_en: string; name_th: string }[]>("/api/cash-categories"), [], []);
  const placesLoad = useLoad(() => api<AssetRow[]>("/api/assets?limit=1000&type=structure,land,water"), [], ["asset"]);
  const [open, setOpen] = useState(false);
  const [moveId, setMoveId] = useState(() => newId());
  const [f, setF] = useState({ item_asset_id: "", delta: "", unit: "kg", reason: "adjustment", day: today(), bag_size: "", total_cost: "", cash_category: "other" });
  const [receiptPhoto, setReceiptPhoto] = useState<string>("");
  const clearReceipt = () => setReceiptPhoto("");
  const [err, setErr] = useState<string>();
  const [sending, setSending] = useState(false);
  const asset = (id: string) => (assets.data ?? []).find((a) => a.id === id) ?? (allAssets.data ?? []).find((a) => a.id === id);
  const name = (id: string) => {
    const a = asset(id);
    return a ? itemName({ name: a.name, name_th: a.name_th ?? null }, lang) : l.noData;
  };
  const invBlock = (id: string) => {
    const d = (asset(id)?.details ?? {}) as Record<string, unknown>;
    return (d.inventory && typeof d.inventory === "object" ? d.inventory : d) as Record<string, unknown>;
  };
  const unitCost = (id: string) => {
    const n = Number(invBlock(id).unit_cost ?? 0);
    return Number.isFinite(n) ? n : 0;
  };
  const itemUnit = (id: string) => String(invBlock(id).unit ?? "");
  const reasonWord = (code: string) => (l as Record<string, string>)[code] ?? code.replace(/_/g, " ");
  const low = (levels.data ?? []).filter((r) => r.low);
  const levelValue = (r: StockLevel): number | null => {
    if (r.stock_value != null) return Number(r.stock_value);
    const cost = unitCost(r.item_asset_id);
    return cost > 0 ? r.quantity * cost : null;
  };
  const value = (levels.data ?? []).reduce((sum, r) => sum + (levelValue(r) ?? 0), 0);
  const withoutPrice = (levels.data ?? []).filter((r) => levelValue(r) == null).length;
  const places = placesLoad.data ?? [];
  const unitIsBag = /^bags?$/i.test(f.unit.trim());

  const removeMove = async (m: StockMove) => {
    await api(`/api/stock/moves/${m.id}`, { method: "DELETE" });
    levels.reload(); moves.reload();
    showUndoToast(l.moveRemoved, s.undo, async () => {
      await api(`/api/stock/moves/${m.id}/restore`, { method: "POST" });
      levels.reload(); moves.reload();
    });
  };

  // Filters and the period belong to the moves; the levels always show the stock as it is now.
  const [period, setPeriod] = useState<PeriodState>(() => periodAround("month", today()));
  const [item, setItem] = useState("");
  const [reason, setReason] = useState("");
  const [side, setSide] = useState<"" | "in" | "out">("");
  const [onlyLow, setOnlyLow] = useState(false);
  const byItem = useMemo(() => {
    const m = new Map<string, StockMove[]>();
    for (const x of [...(moves.data ?? [])].sort((a, b) => (a.seq ?? 0) - (b.seq ?? 0))) m.set(x.item_asset_id, [...(m.get(x.item_asset_id) ?? []), x]);
    return m;
  }, [moves.data]);
  const newestFirst = (a: StockMove, b: StockMove) => b.day.localeCompare(a.day) || (b.seq ?? 0) - (a.seq ?? 0);
  const shownMoves = useMemo(() => (moves.data ?? []).filter((m) =>
    (period.unit === "all" || (m.day >= period.start && m.day <= period.end)) && (!item || m.item_asset_id === item) && (!reason || m.reason === reason)
    && (!side || (side === "in" ? Number(m.delta) > 0 : Number(m.delta) < 0))).sort(newestFirst), [moves.data, period, item, reason, side]);
  const shownLevels = useMemo(() => (levels.data ?? []).filter((r) => !onlyLow || r.low || r.needs_count), [levels.data, onlyLow]);
  const usedReasons = [...new Set((moves.data ?? []).map((m) => m.reason))].sort((a, b) => reasonWord(a).localeCompare(reasonWord(b)));
  const itemsWithMoves = [...byItem.keys()].sort((a, b) => name(a).localeCompare(name(b)));
  const levelOf = (id: string) => (levels.data ?? []).find((r) => r.item_asset_id === id);
  const highOf = (id: string) => Math.max(1, levelOf(id)?.minimum_stock ?? 0, ...(byItem.get(id) ?? []).map((m) => Number(m.balance ?? 0)));
  const sum = (dir: 1 | -1) => shownMoves.reduce((n, m) => {
    const v = Number(m.delta);
    return m.unit && item && m.balance != null && Math.sign(v) === dir ? n + Math.abs(v) : n;
  }, 0);
  const sameUnit = !!item && shownMoves.every((m) => m.unit.toLowerCase() === (levelOf(item)?.unit ?? "").toLowerCase());
  const filtered = !!(item || reason || side || period.unit !== "month");
  const chartFrom = period.unit === "all" ? (byItem.get(item)?.reduce((d, m) => (m.day < d ? m.day : d), today()) ?? today()) : period.start;
  const chartTo = period.unit === "all" || period.end > today() ? today() : period.end;

  const leftOf = (m: StockMove) => {
        if (m.balance == null) return "–";
        const left = Number(m.balance);
        const min = levelOf(m.item_asset_id)?.minimum_stock ?? null;
        const bad = left < 0 || (min != null && left <= min);
        return (
          <span className={`stock-left${bad ? " bad" : ""}`}>
            <b>{fmtQty(left, lang)} {unitLabel(m.balance_unit ?? m.unit, lang)}</b>
            <i><u style={{ width: `${Math.max(0, Math.min(100, (left / highOf(m.item_asset_id)) * 100))}%` }} /></i>
          </span>
        );
  };
  const deltaOf = (m: StockMove) => <span className={Number(m.delta) < 0 ? "stock-out" : "stock-in"}>{Number(m.delta) > 0 ? "+" : ""}{fmtQty(m.delta, lang)} {unitLabel(m.unit, lang)}</span>;
  const removeOf = (m: StockMove) => (
    <button type="button" className="btn secondary small" onClick={(e) => { e.stopPropagation(); void removeMove(m); }}>{l.remove}</button>
  );
  const expiryOf = (id: string): string | null => {
    const d = ((assets.data ?? []).find((a) => a.id === id)?.details ?? {}) as Record<string, unknown>;
    const inv = (d.inventory ?? {}) as Record<string, unknown>;
    const raw = inv.expiry_date ?? d.expiry_date;
    return typeof raw === "string" && raw ? raw : null;
  };
  const expiryChip = (id: string) => {
    const day = expiryOf(id);
    if (!day) return null;
    const days = Math.round((Date.parse(day) - Date.parse(today())) / 86400000);
    if (days > 7) return <span className="hint">{day}</span>;
    return <Chip tone={days < 0 ? "bad" : "warn"}>{days < 0 ? l.expiredDaysAgo.replace("{n}", String(-days)) : l.expiresInDays.replace("{n}", String(days))}</Chip>;
  };

  const levelCols: DtColumn<StockLevel>[] = [
    { key: "item", label: l.itemName, render: (r) => <button type="button" className="link-btn stock-pick" onClick={() => setItem(r.item_asset_id)}>{name(r.item_asset_id)}</button>, sortValue: (r) => name(r.item_asset_id) },
    {
      key: "amount", label: l.quantity, sortValue: (r) => r.quantity,
      render: (r) => <>{fmtQty(r.quantity, lang)} {unitLabel(r.unit, lang)} {r.low && <> <Chip tone="bad">{l.low}</Chip></>} {r.needs_count && <> <Chip tone="warn">{l.needsCount}</Chip></>} {(r.excluded_moves ?? 0) > 0 && <> <Chip tone="warn">{l.excludedMoves.replace("{n}", String(r.excluded_moves))}</Chip></>} {expiryChip(r.item_asset_id)}</>,
    },
    { key: "history", label: l.history, render: (r) => <StockLine steps={stepsOf(byItem.get(r.item_asset_id) ?? [])} from={addDays(today(), -90)} to={today()} minimum={r.minimum_stock} unit={r.unit} /> },
    { key: "min", label: l.minimum, render: (r) => (r.minimum_stock == null ? <span className="hint">{l.noMinimumSet}</span> : fmtQty(r.minimum_stock, lang)), sortValue: (r) => r.minimum_stock ?? -1, align: "right" },
    {
      key: "avg", label: l.avgCost, align: "right", sortValue: (r) => Number(r.avg_unit_cost ?? 0),
      render: (r) => <>{r.avg_unit_cost != null ? `${formatMoney(r.avg_unit_cost)}/${unitLabel(r.unit, lang)}` : "–"} {(r.uncosted_moves ?? 0) > 0 && <> <Chip tone="warn">{l.uncostedCost.replace("{n}", String(r.uncosted_moves))}</Chip></>}</>,
    },
    { key: "value", label: l.value, render: (r) => (levelValue(r) == null ? "–" : formatMoney(levelValue(r) as number)), sortValue: (r) => levelValue(r) ?? -1, align: "right" },
  ];
  const moveCols: DtColumn<StockMove>[] = [
    { key: "day", label: l.day, render: (m) => fmtDate(m.day, lang), sortValue: (m) => m.day },
    { key: "item", label: l.itemName, render: (m) => name(m.item_asset_id), sortValue: (m) => name(m.item_asset_id) },
    {
      key: "delta", label: l.quantity, sortValue: (m) => Number(m.delta), align: "right",
      render: deltaOf,
    },
    { key: "left", label: l.left, align: "right", sortValue: (m) => Number(m.balance ?? -1e12), render: (m) => leftOf(m) },
    { key: "reason", label: l.reason, render: (m) => reasonWord(m.reason), sortValue: (m) => reasonWord(m.reason) },
    { key: "cost", label: l.cost, align: "right", sortValue: (m) => Number(m.total_cost ?? 0), render: (m) => (m.total_cost != null ? formatMoney(m.total_cost) : "–") },
    { key: "receipt", label: l.receipt, render: (m) => (m.receipt_photo_id ? <Photo id={m.receipt_photo_id} alt={l.receipt} /> : "–") },
    {
      key: "remove", label: "",
      render: removeOf,
    },
  ];

  return (
    <section>
      <PageHeader
        title={l.stock}
        actions={<>
          <HelpButton job="buy-feed" />
          <button type="button" className="btn" onClick={() => { setMoveId(newId()); setOpen(true); }}>+ {l.addMove}</button>
        </>}
      />
      <div className="ui-kpis">
        <KpiTile label={l.stockValue} value={formatMoney(value)} note={withoutPrice ? l.itemsWithoutPrice.replace("{n}", String(withoutPrice)) : undefined} />
        <KpiTile label={l.lowStock} value={low.length} tone={low.length ? "bad" : undefined} note={low.length ? low.map((r) => name(r.item_asset_id)).join(", ") : undefined} />
      </div>

      <Card
        title={l.stockLevels}
        action={(levels.data ?? []).some((r) => r.low || r.needs_count)
          ? <button type="button" className={`btn small${onlyLow ? "" : " secondary"}`} aria-pressed={onlyLow} onClick={() => setOnlyLow(!onlyLow)}>{l.onlyLow}: {(levels.data ?? []).filter((r) => r.low || r.needs_count).length}</button> : undefined}
      >
        {(levels.data ?? []).length === 0 && assets.data
          ? <EmptyState icon="stock" text={l.noData} />
          : <><p className="muted small">{l.pickHint}</p><DataTable columns={levelCols} rows={shownLevels} rowKey={(r) => r.item_asset_id} empty={l.noData} searchText={(r) => name(r.item_asset_id)}
              card={(r) => (
                <div className="stock-card" onClick={() => setItem(r.item_asset_id)}>
                  <b>{name(r.item_asset_id)}</b><strong className={r.low ? "stock-out" : ""}>{fmtQty(r.quantity, lang)} {unitLabel(r.unit, lang)}{r.low ? ` · ${l.low}` : ""}</strong>
                  <StockLine steps={stepsOf(byItem.get(r.item_asset_id) ?? [])} from={addDays(today(), -90)} to={today()} minimum={r.minimum_stock} unit={r.unit} />
                  <span>{r.needs_count ? l.needsCount : levelValue(r) == null ? "–" : formatMoney(levelValue(r) as number)}</span>
                </div>
              )} /></>}
      </Card>

      <Card title={l.moves}>
        <PeriodPicker value={period} onChange={setPeriod} />
        <div className="stock-filters">
          <select className="ui-input" aria-label={l.item} value={item} onChange={(e) => setItem(e.target.value)}>
            <option value="">{l.allItems}</option>
            {itemsWithMoves.map((id) => <option key={id} value={id}>{name(id)}</option>)}
          </select>
          <select className="ui-input" aria-label={l.reason} value={reason} onChange={(e) => setReason(e.target.value)}>
            <option value="">{l.allReasons}</option>
            {usedReasons.map((x) => <option key={x} value={x}>{reasonWord(x)}</option>)}
          </select>
          <select className="ui-input" aria-label={l.inOut} value={side} onChange={(e) => setSide(e.target.value as "" | "in" | "out")}>
            <option value="">{l.inOut}</option><option value="in">{l.onlyIn}</option><option value="out">{l.onlyOut}</option>
          </select>
          {filtered && <button type="button" className="btn secondary small" onClick={() => { setItem(""); setReason(""); setSide(""); setPeriod(periodAround("month", today())); }}>{l.clear}</button>}
        </div>
        {item && (
          <div className="stock-story">
            <h3>{name(item)}: {l.stockHistory}</h3>
            <StockLine big steps={stepsOf(byItem.get(item) ?? [])} from={chartFrom} to={chartTo} minimum={levelOf(item)?.minimum_stock ?? null} unit={levelOf(item)?.unit ?? ""} />
            {sameUnit && <p><b className="stock-in">{l.came} +{fmtQty(sum(1), lang)}</b> · <b className="stock-out">{l.went} −{fmtQty(sum(-1), lang)}</b> {unitLabel(levelOf(item)?.unit ?? "", lang)}</p>}
          </div>
        )}
        <DataTable columns={moveCols} rows={shownMoves} rowKey={(m) => m.id} empty={<span className="muted">{l.noMoves}</span>}
          searchText={(m) => `${name(m.item_asset_id)} ${reasonWord(m.reason)}`}
          card={(m) => (
            <div className="stock-card">
              <b>{name(m.item_asset_id)}</b><strong>{deltaOf(m)}</strong>
              <span>{fmtDate(m.day, lang)} · {reasonWord(m.reason)}{m.total_cost != null ? ` · ${formatMoney(m.total_cost)}` : ""}</span>{leftOf(m)}
              {m.receipt_photo_id && <Photo id={m.receipt_photo_id} alt={l.receipt} />}{removeOf(m)}
            </div>
          )} />
      </Card>

      <Card title={l.stockPlaces}>
        {places.length === 0 && <p className="muted small">{l.noData}</p>}
        {places.map((p) => (
          <div key={p.id} className="ui-row">
            <span className="ui-row-main"><strong className="ui-row-title">{itemName({ name: p.name, name_th: p.name_th ?? null }, lang)}</strong><span className="ui-row-sub">{p.code}</span></span>
          </div>
        ))}
      </Card>

      {open && (
        <SidePanel title={l.addMove} onClose={() => setOpen(false)}>
          <form className="ui-form" onSubmit={async (e) => {
            e.preventDefault();
            if (sending) return;
            setSending(true);
            setErr(undefined);
            try {
              const level = (levels.data ?? []).find((r) => r.item_asset_id === f.item_asset_id);
              if (Number(f.delta) < 0 && level && Math.abs(Number(f.delta)) > Number(level.quantity)) {
                // Only the typed web form asks first; phone and feeding records are kept.
                const ok = window.confirm(
                  l.overdrawConfirm
                    .replace("{have}", fmtQty(level.quantity, lang))
                    .replace("{use}", fmtQty(Math.abs(Number(f.delta)), lang))
                    .replace("{unit}", unitLabel(level.unit, lang))
                );
                if (!ok) return;
              }
              await api("/api/stock/moves", { body: {
                id: moveId,
                item_asset_id: f.item_asset_id, delta: f.delta, unit: f.unit, reason: f.reason, day: f.day,
                ...(f.bag_size ? { bag_size: f.bag_size } : {}),
                ...(Number(f.delta) > 0 && f.total_cost ? { total_cost: f.total_cost, cash_category: f.cash_category } : {}),
                ...(Number(f.delta) > 0 && receiptPhoto ? { receipt_photo_id: receiptPhoto } : {}),
              } });
              setF({ ...f, delta: "", total_cost: "" });
              setReceiptPhoto("");
              levels.reload(); moves.reload(); setOpen(false);
              setMoveId(newId());
            } catch (x) { setErr((x as Error).message); } finally { setSending(false); }
          }}>
            <SelectField label={l.item} value={f.item_asset_id} required onChange={(v) => {
              const u = itemUnit(v);
              setMoveId(newId());
              const remembered = (assets.data ?? []).find((a) => a.id === v)?.details?.cash_category;
              setF({ ...f, item_asset_id: v, ...(u ? { unit: u } : {}), cash_category: typeof remembered === "string" ? remembered : "other" });
            }}
              options={[{ value: "", label: "–" }, ...(assets.data ?? []).map((a) => ({ value: a.id, label: `${itemName({ name: a.name, name_th: a.name_th ?? null }, lang)} · ${a.code}` }))]} />
            <NumberField label={l.quantity} value={f.delta} step="0.001" required onChange={(v) => setF({ ...f, delta: v })} />
            <TextField label={l.unit} value={f.unit} onChange={(v) => setF({ ...f, unit: v })} />
            {unitIsBag && (
              <NumberField label={l.bagSize} value={f.bag_size} step="any" onChange={(v) => setF({ ...f, bag_size: v })} />
            )}
            {Number(f.delta) > 0 && (
              <NumberField label={l.totalCost} value={f.total_cost} step="0.01" min={0} onChange={(v) => setF({ ...f, total_cost: v })} />
            )}
            {Number(f.delta) > 0 && Number(f.total_cost) > 0 && (
              <>
                <SelectField label={l.moneyGroup} value={f.cash_category} onChange={(v) => setF({ ...f, cash_category: v })}
                  options={(cats.data ?? []).filter((c) => !["wages", "cash_count", "crop_sales", "animal_sales"].includes(c.code))
                    .map((c) => ({ value: c.code, label: lang === "th" ? c.name_th : c.name_en }))} />
                <p className="small muted">{l.alsoInMoney}</p>
              </>
            )}
            {Number(f.delta) > 0 && (
              <div className="ui-field">
                <span className="small muted">{l.receiptPhoto}</span>
                {receiptPhoto
                  ? (
                    <div className="ui-row">
                      <Photo id={receiptPhoto} alt={l.receiptPhoto} />
                      <button type="button" className="btn secondary small" onClick={clearReceipt}>{l.removeReceipt}</button>
                    </div>
                  )
                  : <PhotoInput onPhoto={setReceiptPhoto} label={l.addReceiptPhoto} kind="log" refId={undefined} />}
              </div>
            )}
            <SelectField label={l.reason} value={f.reason} onChange={(v) => setF({ ...f, reason: v })}
              options={REASONS.map((r) => ({ value: r, label: reasonWord(r) }))} />
            <DateField label={l.day} value={f.day} onChange={(v) => setF({ ...f, day: v })} />
            {err && <p className="error">{err}</p>}
            <FormActions busy={sending} onCancel={() => setOpen(false)} />
          </form>
        </SidePanel>
      )}
    </section>
  );
}
