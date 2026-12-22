// Weighing samples (M4.3/I15): the weight trend for one item and a manager-only
// form to record a new sample. The server computes the average weight.
import { useState } from "react";
import { api, today } from "../lib/api";
import { fmtDate, isManager, newId, useLoad, useUser } from "../lib/app";
import {
  Card, DataTable, DateField, FormActions, NumberField, SidePanel, TextField, type DtColumn,
} from "../ui";
import { useT } from "../lib/i18n";

interface WeighSample {
  id: string;
  asset_id: string;
  day: string;
  sample_count: number;
  total_weight: string;
  avg_weight: string;
  unit: string;
  note: string | null;
}

const W: Record<"en" | "th", Record<string, string>> = {
  en: {
    weighTitle: "Weighing",
    weighHint: "Record the weight measured for this item to follow its trend over time.",
    addWeigh: "Add weighing",
    latest: "Latest",
    trend: "Trend",
    day: "Date",
    samples: "Samples",
    totalWeight: "Total weight",
    avgWeight: "Average",
    unit: "Unit",
    unitHint: "For example kg or g",
    note: "Note",
    noWeigh: "No weighing samples yet.",
    saved: "Weighing sample saved.",
    invalid: "Enter at least 1 sample and a weight above 0.",
  },
  th: {
    weighTitle: "ชั่งน้ำหนัก", // TH-REVIEW
    weighHint: "บันทึกน้ำหนักที่ชั่งได้ของรายการนี้ เพื่อดูแนวโน้มตามเวลา", // TH-REVIEW
    addWeigh: "เพิ่มการชั่งน้ำหนัก", // TH-REVIEW
    latest: "ล่าสุด", // TH-REVIEW
    trend: "แนวโน้ม", // TH-REVIEW
    day: "วันที่", // TH-REVIEW
    samples: "จำนวนที่ชั่ง", // TH-REVIEW
    totalWeight: "น้ำหนักรวม", // TH-REVIEW
    avgWeight: "เฉลี่ย", // TH-REVIEW
    unit: "หน่วย", // TH-REVIEW
    unitHint: "เช่น kg หรือ g", // TH-REVIEW
    note: "หมายเหตุ", // TH-REVIEW
    noWeigh: "ยังไม่มีการชั่งน้ำหนัก", // TH-REVIEW
    saved: "บันทึกการชั่งน้ำหนักแล้ว", // TH-REVIEW
    invalid: "กรอกจำนวนตัวอย่างอย่างน้อย 1 และน้ำหนักมากกว่า 0", // TH-REVIEW
  },
};

type WeighDraft = { day: string; sample_count: string; total_weight: string; unit: string; note: string };

const emptyDraft = (): WeighDraft => ({ day: today(), sample_count: "5", total_weight: "", unit: "kg", note: "" });

/** Weighing samples for one item, shown inside the item detail page (extension slot). */
export function ItemWeigh({ assetId }: { assetId: string }) {
  const { lang } = useT();
  const t = W[lang];
  const { user } = useUser();
  const manager = isManager(user);
  const trend = useLoad(() => api<WeighSample[]>(`/api/weigh-samples?asset_id=${assetId}`), [assetId], []);
  const [open, setOpen] = useState(false);
  const [sampleId, setSampleId] = useState(() => newId());
  const [f, setF] = useState<WeighDraft>(emptyDraft);
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState<string>();
  const [msg, setMsg] = useState<string>();

  const save = async () => {
    if (Number(f.sample_count) < 1 || !f.total_weight || Number(f.total_weight) <= 0 || !f.unit.trim()) {
      setErr(t.invalid);
      return;
    }
    setBusy(true); setErr(undefined); setMsg(undefined);
    try {
      await api("/api/weigh-samples", {
        method: "POST",
        body: {
          id: sampleId,
          asset_id: assetId,
          day: f.day,
          sample_count: Number(f.sample_count),
          total_weight: f.total_weight,
          unit: f.unit.trim(),
          note: f.note.trim() || null,
        },
      });
      setF((old) => ({ ...old, total_weight: "", note: "" }));
      setSampleId(newId());
      setOpen(false);
      trend.reload();
      setMsg(t.saved);
    } catch (x) { setErr((x as Error).message); }
    setBusy(false);
  };

  const rows = trend.data ?? [];
  const latest = rows.length > 0 ? rows[rows.length - 1] : null;

  const columns: DtColumn<WeighSample>[] = [
    { key: "day", label: t.day, render: (r) => fmtDate(r.day, lang), sortValue: (r) => r.day },
    {
      key: "samples", label: t.samples, align: "right",
      render: (r) => r.sample_count, sortValue: (r) => r.sample_count,
    },
    {
      key: "total", label: t.totalWeight, align: "right", sortValue: (r) => Number(r.total_weight),
      render: (r) => `${Number(r.total_weight)} ${r.unit}`,
    },
    {
      key: "avg", label: t.avgWeight, align: "right", sortValue: (r) => Number(r.avg_weight),
      render: (r) => `${Number(r.avg_weight)} ${r.unit}`,
    },
    { key: "note", label: t.note, render: (r) => r.note ?? "–" },
  ];

  return (
    <div>
      <h3>{t.weighTitle}</h3>
      <p className="muted small">{t.weighHint}</p>
      {trend.error && <p className="error">{trend.error}</p>}

      {latest && (
        <Card title={t.latest}>
          <p className="value">{Number(latest.avg_weight)} <small>{latest.unit}</small></p>
          <p className="muted small">
            {fmtDate(latest.day, lang)} · {t.samples}: {latest.sample_count} · {t.totalWeight}:{" "}
            {Number(latest.total_weight)} {latest.unit}
          </p>
        </Card>
      )}

      <div className="row" style={{ gap: 8, flexWrap: "wrap" }}>
        {manager && (
          <button type="button" className="btn small" onClick={() => { setErr(undefined); setMsg(undefined); setSampleId(newId()); setOpen(true); }}>
            + {t.addWeigh}
          </button>
        )}
      </div>

      {msg && <p className="muted small">{msg}</p>}

      <Card title={t.trend}>
        <DataTable
          columns={columns}
          rows={rows}
          rowKey={(r) => r.id}
          empty={<span className="muted small">{t.noWeigh}</span>}
          searchText={(r) => `${r.day} ${r.unit} ${r.note ?? ""}`}
        />
      </Card>

      {manager && open && (
        <SidePanel title={t.addWeigh} onClose={() => setOpen(false)}>
          <form className="ui-form" onSubmit={(e) => { e.preventDefault(); void save(); }}>
            <DateField label={t.day} value={f.day} onChange={(v) => setF({ ...f, day: v })} required />
            <NumberField label={t.samples} value={f.sample_count} step="1" min={1} required
              onChange={(v) => setF({ ...f, sample_count: v })} />
            <NumberField label={t.totalWeight} value={f.total_weight} step="0.001" min={0.001} required
              onChange={(v) => setF({ ...f, total_weight: v })} />
            <TextField label={t.unit} value={f.unit} onChange={(v) => setF({ ...f, unit: v })} hint={t.unitHint} required />
            <TextField label={t.note} value={f.note} onChange={(v) => setF({ ...f, note: v })} />
            {err && <p className="error">{err}</p>}
            <FormActions onCancel={() => setOpen(false)} busy={busy} />
          </form>
        </SidePanel>
      )}
    </div>
  );
}
