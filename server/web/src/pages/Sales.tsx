// Harvest credits and simple sales (M5.1/I16): a manager-only page.
// A harvest credit is the produce a sale draws from. A sale is money received
// and shows on the money page. An extension may add columns and cards.
import { Fragment, useState } from "react";
import { api, openPdf, today } from "../lib/api";
import { fmtDate, isManager, itemName, newId, Photo, PhotoInput, useLoad, useUser } from "../lib/app";
import { formatMoney } from "../lib/money";
import { fmtQty, unitLabel } from "../lib/values";
import {
  Card, Chip, DataTable, DateField, EmptyState, FormActions, KpiTile, NumberField, PageHeader,
  SelectField, SidePanel, TextField, type DtColumn,
} from "../ui";
import EXT_MODULES, { type Sale, type SalesParts } from "../lib/extensions";
import { useT } from "../lib/i18n";
import { HelpButton } from "../ui/HelpButton";

const SHARED: Record<"en" | "th", Record<string, string>> = {
  en: { receipt: "Receipt", receiptPhoto: "Receipt photo", addReceiptPhoto: "Add receipt photo", removeReceipt: "Remove receipt" },
  th: { receipt: "ใบเสร็จ", receiptPhoto: "รูปใบเสร็จ", addReceiptPhoto: "เพิ่มรูปใบเสร็จ", removeReceipt: "ลบรูปใบเสร็จ" }, // TH-REVIEW
};

interface Harvest {
  id: string; asset_id: string | null; log_id: string | null;
  product_name: string; unit: string;
  quantity: string; sold_quantity: string; remaining_quantity: string;
  held?: boolean; hold_ids?: string[]; sellable?: boolean; sellable_quantity?: string;
  disposition?: "discarded" | "kept_apart" | null; disposition_note?: string | null;
  day: string; note: string | null; created_at?: string | null;
}

type AssetOpt = { id: string; name: string; name_th?: string | null; code: string; type: string };
interface Cat { code: string; name_en: string; name_th: string }

const S: Record<"en" | "th", Record<string, string>> = {
  en: {
    salesTitle: "Sales & harvest",
    harvests: "Harvest credits",
    harvestCredits: "Harvest credits",
    addHarvest: "Add harvest",
    addSale: "Add sale",
    details: "Details",
    product: "Product",
    item: "Item",
    remaining: "Remaining",
    soldOfQuantity: "Sold / total",
    customer: "Customer",
    quantity: "Quantity",
    unit: "Unit",
    unitPrice: "Unit price",
    total: "Total",
    salesTotal: "Total sales",
    actions: "Actions",
    day: "Day",
    note: "Note",
    category: "Cash category",
    receipt: "Receipt no.",
    receiptPdf: "Receipt PDF",
    harvestSource: "Harvest",
    held: "Treatment hold",
    notSellable: "not sellable",
    disposition: "What happened to it?",
    discard: "Thrown away",
    keepApart: "Kept apart",
    dispositionNote: "Note (where it went or why)",
    dispositionConfirm: "Record this decision? It cannot be changed later.",
    noPermission: "Only the owner or a manager can use this page.",
    noData: "No data",
    toolsTitle: "Offline tools",
    supportChecklist: "Support Finder checklist",
    shareCard: "Share card",
    toolsHint: "Both pages work on this device only. Nothing is uploaded or posted.",
  },
  th: {
    salesTitle: "ขายและเก็บเกี่ยว", // TH-REVIEW
    harvests: "ผลผลิตที่เก็บเกี่ยว", // TH-REVIEW
    harvestCredits: "รายการเก็บเกี่ยว", // TH-REVIEW
    addHarvest: "เพิ่มผลผลิตที่เก็บเกี่ยว", // TH-REVIEW
    addSale: "เพิ่มการขาย", // TH-REVIEW
    details: "รายละเอียด", // TH-REVIEW
    product: "สินค้า", // TH-REVIEW
    item: "รายการ", // TH-REVIEW
    remaining: "คงเหลือ", // TH-REVIEW
    soldOfQuantity: "ขายแล้ว / ทั้งหมด", // TH-REVIEW
    customer: "ลูกค้า", // TH-REVIEW
    quantity: "ปริมาณ", // TH-REVIEW
    unit: "หน่วย", // TH-REVIEW
    unitPrice: "ราคาต่อหน่วย", // TH-REVIEW
    total: "ยอดรวม", // TH-REVIEW
    salesTotal: "ยอดขายรวม", // TH-REVIEW
    actions: "การกระทำ", // TH-REVIEW
    day: "วันที่", // TH-REVIEW
    note: "หมายเหตุ", // TH-REVIEW
    category: "หมวดเงิน", // TH-REVIEW
    receipt: "เลขที่ใบเสร็จ", // TH-REVIEW
    receiptPdf: "ใบเสร็จ PDF", // TH-REVIEW
    harvestSource: "ผลผลิตที่ขาย", // TH-REVIEW
    held: "เว้นระยะยา", // TH-REVIEW
    notSellable: "ขายไม่ได้", // TH-REVIEW
    disposition: "ผลผลิตนี้เป็นอย่างไรต่อ?", // TH-REVIEW
    discard: "ทิ้ง", // TH-REVIEW
    keepApart: "แยกเก็บไว้", // TH-REVIEW
    dispositionNote: "หมายเหตุ (ไปที่ไหนหรือเพราะอะไร)", // TH-REVIEW
    dispositionConfirm: "ยืนยันการตัดสินใจนี้? จะแก้ไขภายหลังไม่ได้", // TH-REVIEW
    noPermission: "หน้านี้สำหรับเจ้าของหรือผู้จัดการเท่านั้น", // TH-REVIEW
    noData: "ไม่มีข้อมูล", // TH-REVIEW
    toolsTitle: "เครื่องมือออฟไลน์", // TH-REVIEW
    supportChecklist: "รายการตรวจสอบการขอทุน", // TH-REVIEW
    shareCard: "การ์ดแชร์", // TH-REVIEW
    toolsHint: "ทั้งสองหน้าทำงานบนเครื่องนี้เท่านั้น ไม่มีการอัปโหลดหรือโพสต์", // TH-REVIEW
  },
};

const SALES_HOOKS = Object.values(EXT_MODULES).flatMap((m) => m.useSalesParts ?? []);

function NoSalesAccess() {
  const { lang } = useT();
  const t = S[lang];
  return (
    <section>
      <PageHeader title={t.salesTitle} actions={<HelpButton job="harvest-sell" />} />
      <p className="error">{t.noPermission}</p>
    </section>
  );
}

export function SalesPage() {
  const { user } = useUser();
  if (!isManager(user)) return <NoSalesAccess />;
  return <SalesAdmin />;
}

function SalesAdmin() {
  const { lang } = useT();
  const l = SHARED[lang];
  const t = S[lang];
  const harvests = useLoad(() => api<Harvest[]>("/api/harvests"), [], []);
  const sales = useLoad(() => api<Sale[]>("/api/sales"), [], []);
  const assets = useLoad(() => api<AssetOpt[]>("/api/assets?limit=1000"), [], ["asset"]);
  const categories = useLoad(() => api<Cat[]>("/api/cash-categories"), [], []);

  const [harvestOpen, setHarvestOpen] = useState(false);
  const [harvestId, setHarvestId] = useState(() => newId());
  const [hf, setHf] = useState({ asset_id: "", product_name: "", unit: "kg", quantity: "", day: today(), note: "" });
  const [saleOpen, setSaleOpen] = useState(false);
  const [saleId, setSaleId] = useState(() => newId());
  const [receiptPhoto, setReceiptPhoto] = useState("");
  const clearReceipt = () => setReceiptPhoto("");
  const [sf, setSf] = useState({
    harvest_id: "", customer: "", day: today(), quantity: "", unit_price: "",
    cash_category: "crop_sales", receipt: "", note: "",
  });
  const [detail, setDetail] = useState<string | null>(null);
  const [err, setErr] = useState<string>();
  const [busy, setBusy] = useState(false);
  const harvestRows = harvests.data ?? [];
  const saleRows = sales.data ?? [];
  const harvestAssets = (assets.data ?? []).filter((a) => ["animal", "group", "plant"].includes(a.type));

  const assetLabel = (id: string | null) => {
    const a = id ? (assets.data ?? []).find((x) => x.id === id) : undefined;
    return a ? itemName({ name: a.name, name_th: a.name_th ?? null }, lang) : "–";
  };

  const salesTotal = saleRows.reduce((sum, s) => sum + (Number(s.total) || 0), 0);
  const detailSale = detail ? saleRows.find((s) => s.id === detail) ?? null : null;
  // The list of extensions is fixed when the page is built, so these hooks always run in the same order.
  const reload = () => { sales.reload(); harvests.reload(); };
  const extra: SalesParts[] = SALES_HOOKS.map((useParts) => useParts({ sales: saleRows, reload }));
  const columnsAdded = extra.flatMap((x) => x.columns ?? []);

  const openHarvest = () => {
    setErr(undefined);
    setHarvestId(newId());
    setHf({ asset_id: "", product_name: "", unit: "kg", quantity: "", day: today(), note: "" });
    setHarvestOpen(true);
  };

  const openSale = () => {
    const cats = categories.data ?? [];
    const def = cats.some((c) => c.code === "crop_sales") ? "crop_sales" : (cats[0]?.code ?? "crop_sales");
    setErr(undefined);
    setReceiptPhoto("");
    setSaleId(newId());
    setSf({ harvest_id: "", customer: "", day: today(), quantity: "", unit_price: "", cash_category: def, receipt: "", note: "" });
    setSaleOpen(true);
  };

  const saveHarvest = async () => {
    setBusy(true); setErr(undefined);
    try {
      await api("/api/harvests", {
        method: "POST",
        body: {
          id: harvestId,
          asset_id: hf.asset_id || null,
          product_name: hf.product_name.trim(),
          unit: hf.unit.trim(),
          quantity: hf.quantity,
          day: hf.day,
          note: hf.note.trim() || null,
        },
      });
      harvests.reload();
      setHarvestOpen(false);
      setHf({ asset_id: "", product_name: "", unit: "kg", quantity: "", day: today(), note: "" });
      setHarvestId(newId());
    } catch (x) { setErr((x as Error).message); }
    setBusy(false);
  };

  const saveSale = async () => {
    setBusy(true); setErr(undefined);
    try {
      await api("/api/sales", {
        method: "POST",
        body: {
          id: saleId,
          harvest_id: sf.harvest_id,
          customer: sf.customer.trim(),
          day: sf.day,
          quantity: sf.quantity,
          unit_price: sf.unit_price,
          cash_category: sf.cash_category,
          receipt: sf.receipt.trim() || null,
          ...(receiptPhoto ? { receipt_photo_id: receiptPhoto } : {}),
          note: sf.note.trim() || null,
        },
      });
      sales.reload();
      harvests.reload();
      setReceiptPhoto("");
      setSaleOpen(false);
      setSaleId(newId());
    } catch (x) { setErr((x as Error).message); }
    setBusy(false);
  };

  const [dispositionBusy, setDispositionBusy] = useState<string>();
  const markDisposition = async (h: Harvest, disposition: "discarded" | "kept_apart") => {
    if (dispositionBusy) return; // one decision at a time; a second press is ignored
    if (!window.confirm(t.dispositionConfirm)) return;
    const note = window.prompt(t.dispositionNote, "");
    if (note === null) return; // Cancel on the note box saves nothing
    setDispositionBusy(h.id);
    setErr(undefined);
    try {
      await api(`/api/harvests/${h.id}/disposition`, {
        method: "POST", body: { disposition, note: note.trim() || null },
      });
      harvests.reload();
    } catch (x) { setErr((x as Error).message); }
    setDispositionBusy(undefined);
  };

  const harvestCols: DtColumn<Harvest>[] = [
    { key: "product", label: t.product, render: (h) => h.product_name, sortValue: (h) => h.product_name },
    { key: "item", label: t.item, render: (h) => assetLabel(h.asset_id), sortValue: (h) => assetLabel(h.asset_id) },
    {
      key: "remaining", label: t.remaining, align: "right", sortValue: (h) => Number(h.remaining_quantity),
      render: (h) => (
        <>
          {fmtQty(h.sellable === false ? (h.sellable_quantity ?? "0") : h.remaining_quantity, lang)} {unitLabel(h.unit, lang)}
          {h.sellable === false && <span className="small muted"> · {t.notSellable}</span>}
        </>
      ),
    },
    {
      key: "hold", label: t.held,
      render: (h) => (
        h.held || h.sellable === false
          ? (
            <div className="row" style={{ gap: 6, flexWrap: "wrap" }}>
              <Chip tone="warn">{h.disposition ? (h.disposition === "discarded" ? t.discard : t.keepApart) : t.held}</Chip>
              {!h.disposition && (
                <>
                  <button type="button" className="btn small secondary" onClick={() => void markDisposition(h, "discarded")}>{t.discard}</button>
                  <button type="button" className="btn small secondary" onClick={() => void markDisposition(h, "kept_apart")}>{t.keepApart}</button>
                </>
              )}
            </div>
          )
          : "–"
      ),
    },
    {
      key: "sold", label: t.soldOfQuantity, align: "right", sortValue: (h) => Number(h.sold_quantity),
      render: (h) => `${fmtQty(h.sold_quantity, lang)} / ${fmtQty(h.quantity, lang)}`,
    },
    { key: "day", label: t.day, render: (h) => fmtDate(h.day, lang), sortValue: (h) => h.day },
  ];

  const saleCols: DtColumn<Sale>[] = [
    { key: "customer", label: t.customer, render: (s) => s.customer, sortValue: (s) => s.customer },
    { key: "product", label: t.product, render: (s) => s.product_name, sortValue: (s) => s.product_name },
    { key: "day", label: t.day, render: (s) => fmtDate(s.day, lang), sortValue: (s) => s.day },
    {
      key: "quantity", label: t.quantity, align: "right", sortValue: (s) => Number(s.quantity),
      render: (s) => <>{fmtQty(s.quantity, lang)} {unitLabel(s.unit, lang)}</>,
    },
    { key: "unitPrice", label: t.unitPrice, align: "right", sortValue: (s) => Number(s.unit_price), render: (s) => formatMoney(s.unit_price) },
    { key: "total", label: t.total, align: "right", sortValue: (s) => Number(s.total), render: (s) => formatMoney(s.total) },
    ...columnsAdded,
    {
      key: "actions", label: t.actions,
      render: (s) => (
        <div className="row" style={{ gap: 6, flexWrap: "wrap" }}>
          {extra.map((x, i) => <Fragment key={i}>{x.actions?.(s)}</Fragment>)}
          <button type="button" className="btn small secondary" onClick={() => openPdf(`/api/sales/${s.id}/receipt.pdf?lang=${lang}`)}>
            {t.receiptPdf}
          </button>
          <button type="button" className="btn small secondary" onClick={() => setDetail(detail === s.id ? null : s.id)}>
            {t.details}
          </button>
        </div>
      ),
    },
  ];

  return (
    <section className="sales-page">
      <PageHeader title={t.salesTitle} actions={<HelpButton job="harvest-sell" />} />
      <div className="ui-kpis">
        <KpiTile label={t.salesTotal} value={formatMoney(salesTotal)} />
        {extra.map((x, i) => <Fragment key={i}>{x.tiles}</Fragment>)}
        <KpiTile label={t.harvestCredits} value={harvestRows.length} />
      </div>

      <Card title={t.harvests} action={<button type="button" className="btn small" onClick={openHarvest}>+ {t.addHarvest}</button>}>
        {harvests.error && <p className="error">{harvests.error}</p>}
        {harvests.data !== null && harvestRows.length === 0
          ? <EmptyState icon="plant" text={t.noData} />
          : <DataTable columns={harvestCols} rows={harvestRows} rowKey={(h) => h.id} empty={t.noData} pageSize={10} />}
      </Card>

      <Card title={t.salesTitle} action={<button type="button" className="btn small" onClick={openSale}>+ {t.addSale}</button>}>
        {sales.error && <p className="error">{sales.error}</p>}
        <DataTable columns={saleCols} rows={saleRows} rowKey={(s) => s.id} empty={t.noData} pageSize={10}
          searchText={(s) => `${s.customer} ${s.product_name} ${s.receipt ?? ""}`} />
      </Card>

      {detailSale && (
        <Card title={`${t.details}: ${detailSale.customer}`}>
          <h3>{t.receipt}</h3>
          {detailSale.receipt_photo_id
            ? <Photo id={detailSale.receipt_photo_id} alt={l.receipt} />
            : <p className="muted small">{t.noData}</p>}
          {detailSale.receipt && <p className="small">{t.receipt}: {detailSale.receipt}</p>}
          {extra.map((x, i) => <Fragment key={i}>{x.detail?.(detailSale)}</Fragment>)}
        </Card>
      )}

      {extra.map((x, i) => <Fragment key={i}>{x.cards}</Fragment>)}

      <Card title={t.toolsTitle}>
        <div className="row" style={{ gap: 8, flexWrap: "wrap" }}>
          <a href="/support-checklist.html" target="_blank" rel="noopener noreferrer" className="btn secondary">{t.supportChecklist}</a>
          <a href="/share-card.html" target="_blank" rel="noopener noreferrer" className="btn secondary">{t.shareCard}</a>
        </div>
        <p className="muted small">{t.toolsHint}</p>
      </Card>

      {harvestOpen && (
        <SidePanel title={t.addHarvest} onClose={() => setHarvestOpen(false)}>
          <form className="ui-form" onSubmit={(e) => { e.preventDefault(); void saveHarvest(); }}>
            <SelectField label={t.item} value={hf.asset_id} required onChange={(v) => { setHarvestId(newId()); setHf({ ...hf, asset_id: v }); }}
              options={[
                { value: "", label: "–" },
                ...harvestAssets.map((a) => ({
                  value: a.id,
                  label: `${itemName({ name: a.name, name_th: a.name_th ?? null }, lang)} · ${a.code}`,
                })),
              ]} />
            <TextField label={t.product} value={hf.product_name} required onChange={(v) => setHf({ ...hf, product_name: v })} />
            <TextField label={t.unit} value={hf.unit} required onChange={(v) => setHf({ ...hf, unit: v })} />
            <NumberField label={t.quantity} value={hf.quantity} step="0.001" required onChange={(v) => setHf({ ...hf, quantity: v })} />
            <DateField label={t.day} value={hf.day} required onChange={(v) => setHf({ ...hf, day: v })} />
            <TextField label={t.note} value={hf.note} onChange={(v) => setHf({ ...hf, note: v })} />
            {err && <p className="error">{err}</p>}
            <FormActions onCancel={() => setHarvestOpen(false)} busy={busy} />
          </form>
        </SidePanel>
      )}

      {saleOpen && (
        <SidePanel title={t.addSale} onClose={() => setSaleOpen(false)}>
          <form className="ui-form" onSubmit={(e) => { e.preventDefault(); void saveSale(); }}>
            <SelectField label={t.harvestSource} value={sf.harvest_id} required onChange={(v) => { setSaleId(newId()); setSf({ ...sf, harvest_id: v }); }}
              options={[
                { value: "", label: "–" },
                ...harvestRows.filter((h) => Number(h.remaining_quantity) > 0 && h.sellable !== false).map((h) => ({
                  value: h.id,
                  label: `${h.product_name} · ${fmtQty(h.remaining_quantity, lang)} ${unitLabel(h.unit, lang)}`,
                })),
              ]} />
            <TextField label={t.customer} value={sf.customer} required onChange={(v) => setSf({ ...sf, customer: v })} />
            <DateField label={t.day} value={sf.day} required onChange={(v) => setSf({ ...sf, day: v })} />
            <NumberField label={t.quantity} value={sf.quantity} step="0.001" required onChange={(v) => setSf({ ...sf, quantity: v })} />
            <NumberField label={t.unitPrice} value={sf.unit_price} step="0.01" min={0} required onChange={(v) => setSf({ ...sf, unit_price: v })} />
            <SelectField label={t.category} value={sf.cash_category} onChange={(v) => setSf({ ...sf, cash_category: v })}
              options={(categories.data ?? []).map((c) => ({ value: c.code, label: lang === "th" ? c.name_th : c.name_en }))} />
            <TextField label={t.receipt} value={sf.receipt} onChange={(v) => setSf({ ...sf, receipt: v })} />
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
            <TextField label={t.note} value={sf.note} onChange={(v) => setSf({ ...sf, note: v })} />
            {err && <p className="error">{err}</p>}
            <FormActions onCancel={() => setSaleOpen(false)} busy={busy} />
          </form>
        </SidePanel>
      )}

    </section>
  );
}
