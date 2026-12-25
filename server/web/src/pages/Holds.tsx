// Treatment holds: documented withholding on an item, a holds page
// and an explicit safe-release flow. A hold blocks sale, slaughter and harvest
// until a manager releases it with a review note; the UI never invents a date.
import { useState } from "react";
import { Link } from "react-router";
import { api, fetchAllAssets, today } from "../lib/api";
import { fmtDate, fmtDateTime, isManager, newId, useLoad, useUser } from "../lib/app";
import {
  Card, CheckField, Chip, DataTable, DateField, KpiTile, PageHeader, SelectField, TextField, type DtColumn,
} from "../ui";
import { useT } from "../lib/i18n";
import { HelpButton } from "../ui/HelpButton";

interface TreatmentHold {
  id: string;
  asset_id: string;
  asset_name: string;
  asset_code: string;
  asset_removed?: boolean;
  product_name: string;
  reason: string;
  treated_on: string;
  output_type: string;
  release_date: string | null;
  release_source: string;
  note: string | null;
  released_at: string | null;
  released_by: string | null;
  release_review_note: string | null;
  status: "active" | "unknown" | "due_review" | "released";
  blocking: boolean;
  needs_review: boolean;
  days_left: number | null;
  days_over?: number | null;
  created_at?: string | null;
}

const OUTPUT_WORDS: Record<string, string> = {
  meat: "outputMeat", milk: "outputMilk", eggs: "outputEggs", egg: "outputEggs",
  fish: "outputFish", slaughter: "outputSlaughter", treatment: "outputTreatment",
};

/** A known output code in the reader's language; an unknown code never shows raw. */
function outputWord(code: string, dict: Record<string, string>): string {
  const key = OUTPUT_WORDS[(code || "").trim().toLowerCase()];
  return key ? dict[key] : dict.outputOther;
}

const H: Record<"en" | "th", Record<string, string>> = {
  en: {
    holdsTitle: "Treatment holds",
    holdsIntro: "A medicine keeps an item from being sold, butchered or harvested until the waiting time is over and a manager reviews it.",
    blockedWarning: "Treatment hold active — sale, slaughter and harvest are blocked until released.",
    noHolds: "No treatment holds.",
    addHold: "Add treatment hold",
    saveHold: "Save hold",
    savedMsg: "Treatment hold saved.",
    releasedMsg: "Treatment hold released.",
    editedMsg: "Treatment hold updated.",
    product: "Product or medicine",
    reasonField: "Reason or diagnosis",
    treatedOn: "Treated on",
    outputType: "Affected output",
    outputTypeHint: "For example: meat, milk, eggs, fish, slaughter, other",
    releaseDate: "Release date",
    releaseDateHint: "Leave empty when unknown: the hold stays blocking until a safe review.",
    changeReason: "Reason for making the hold shorter",
    changeReasonHint: "Why the release date is earlier or cleared (label, vet advice, document).",
    releaseSource: "Source of the release date",
    releaseSourceHint: "From the product label, vet instruction or document; do not guess.",
    note: "Note",
    showHistory: "Show released holds",
    release: "Release",
    reviewNote: "Review note",
    reviewNoteHint: "What you checked before releasing (label, vet advice, document).",
    overrideEarly: "Release before the release date (only after a safe review)",
    confirmRelease: "Confirm release",
    editHold: "Edit",
    saveEdit: "Save changes",
    cancel: "Cancel",
    statusActive: "Active",
    statusUnknown: "Unknown date",
    statusDueReview: "Due review",
    statusReleased: "Released",
    daysLeft: "{n} day(s) left",
    daysPast: "{n} day(s) past the date, please check",
    itemRemoved: "Item removed ({code})",
    itemRemovedNoCode: "Item removed",
    releaseReason: "Reason for releasing",
    reasonVet: "A vet said it is safe",
    reasonLabel: "The label gives a shorter time",
    reasonEmergency: "Emergency",
    reasonOwner: "The owner decided after reading the label",
    reasonOther: "Other (write it in the note)",
    saidBy: "Who said so",
    saidByHint: "Person, clinic or document you checked.",
    unknownRelease: "Unknown release date",
    dueReviewNeeded: "Release date reached — review needed",
    released: "Released",
    releasedAt: "Released at",
    releaseNote: "Release review",
    needsReview: "Needs review",
    source: "Source",
    status: "Status",
    item: "Item",
    assetField: "Item",
    output: "Output",
    outputMeat: "Meat", outputMilk: "Milk", outputEggs: "Eggs", outputFish: "Fish",
    outputSlaughter: "Slaughter", outputTreatment: "Treatment", outputOther: "Other",
    treated: "Treated",
    actions: "Actions",
    overviewLabel: "Treatment holds",
    overviewClear: "No active holds",
    overviewBlocking: "blocking",
    overviewSomeBlocking: "Some items are blocked",
  },
  th: {
    holdsTitle: "เว้นระยะยา", // TH-REVIEW
    holdsIntro: "ยาหรือการรักษาจะกันไม่ให้ขาย ฆ่า หรือเก็บเกี่ยวรายการนี้ จนกว่าระยะเวลาจะครบและผู้จัดการตรวจสอบแล้ว", // TH-REVIEW
    blockedWarning: "มีระยะเว้นยาอยู่ — ห้ามขาย ห้ามฆ่า และห้ามเก็บเกี่ยวจนกว่าจะปลด", // TH-REVIEW
    noHolds: "ไม่มีระยะเว้นยา", // TH-REVIEW
    addHold: "เพิ่มระยะเว้นยา", // TH-REVIEW
    saveHold: "บันทึกระยะเว้นยา", // TH-REVIEW
    savedMsg: "บันทึกระยะเว้นยาแล้ว", // TH-REVIEW
    releasedMsg: "ปลดระยะเว้นยาแล้ว", // TH-REVIEW
    editedMsg: "แก้ไขระยะเว้นยาแล้ว", // TH-REVIEW
    product: "ชื่อยา/ผลิตภัณฑ์", // TH-REVIEW
    reasonField: "เหตุผลหรือการวินิจฉัย", // TH-REVIEW
    treatedOn: "วันที่ให้ยา", // TH-REVIEW
    outputType: "ผลผลิตที่ได้รับผล", // TH-REVIEW
    outputTypeHint: "เช่น เนื้อ นม ไข่ ปลา ฆ่า อื่น ๆ", // TH-REVIEW
    releaseDate: "วันที่ปลดได้", // TH-REVIEW
    releaseDateHint: "เว้นว่างได้ถ้าไม่รู้: รายการจะยังถูกกั้นจนกว่าจะตรวจสอบอย่างปลอดภัย", // TH-REVIEW
    changeReason: "เหตุผลที่ทำให้ระยะเว้นยาสั้นลง", // TH-REVIEW
    changeReasonHint: "ทำไมวันที่ปลดจึงเร็วขึ้นหรือถูกล้าง (ฉลาก คำแนะนำสัตวแพทย์ เอกสาร)", // TH-REVIEW
    releaseSource: "แหล่งที่มาของวันที่ปลด", // TH-REVIEW
    releaseSourceHint: "จากฉลากยา คำแนะนำสัตวแพทย์ หรือเอกสาร; ห้ามเดา", // TH-REVIEW
    note: "หมายเหตุ", // TH-REVIEW
    showHistory: "แสดงรายการที่ปลดแล้ว", // TH-REVIEW
    release: "ปลด", // TH-REVIEW
    reviewNote: "บันทึกการตรวจสอบ", // TH-REVIEW
    reviewNoteHint: "สิ่งที่ตรวจก่อนปลด (ฉลาก คำแนะนำสัตวแพทย์ เอกสาร)", // TH-REVIEW
    overrideEarly: "ปลดก่อนวันที่กำหนด (หลังตรวจสอบอย่างปลอดภัยแล้วเท่านั้น)", // TH-REVIEW
    confirmRelease: "ยืนยันการปลด", // TH-REVIEW
    editHold: "แก้ไข", // TH-REVIEW
    saveEdit: "บันทึกการแก้ไข", // TH-REVIEW
    cancel: "ยกเลิก", // TH-REVIEW
    statusActive: "กำลังเว้นยา", // TH-REVIEW
    statusUnknown: "ไม่ทราบวันที่", // TH-REVIEW
    statusDueReview: "ครบกำหนดตรวจ", // TH-REVIEW
    statusReleased: "ปลดแล้ว", // TH-REVIEW
    daysLeft: "เหลือ {n} วัน", // TH-REVIEW
    daysPast: "เลยวันที่กำหนดมา {n} วัน โปรดตรวจสอบ", // TH-REVIEW
    itemRemoved: "รายการถูกลบแล้ว ({code})", // TH-REVIEW
    itemRemovedNoCode: "รายการถูกลบแล้ว", // TH-REVIEW
    releaseReason: "เหตุผลที่ปลด", // TH-REVIEW
    reasonVet: "สัตวแพทย์บอกว่าปลอดภัยแล้ว", // TH-REVIEW
    reasonLabel: "ฉลากระบุระยะเวลาสั้นกว่า", // TH-REVIEW
    reasonEmergency: "เหตุฉุกเฉิน", // TH-REVIEW
    reasonOwner: "เจ้าของตัดสินใจหลังอ่านฉลาก", // TH-REVIEW
    reasonOther: "อื่น ๆ (เขียนในหมายเหตุ)", // TH-REVIEW
    saidBy: "ใครบอก", // TH-REVIEW
    saidByHint: "คน คลินิก หรือเอกสารที่ตรวจสอบ", // TH-REVIEW
    unknownRelease: "ไม่ทราบวันที่ปลด", // TH-REVIEW
    dueReviewNeeded: "ถึงวันที่ปลดแล้ว — ต้องตรวจสอบ", // TH-REVIEW
    released: "ปลดแล้ว", // TH-REVIEW
    releasedAt: "ปลดเมื่อ", // TH-REVIEW
    releaseNote: "ผลการตรวจสอบการปลด", // TH-REVIEW
    needsReview: "ต้องตรวจสอบ", // TH-REVIEW
    source: "ที่มา", // TH-REVIEW
    status: "สถานะ", // TH-REVIEW
    item: "รายการ", // TH-REVIEW
    assetField: "รายการ", // TH-REVIEW
    output: "ผลผลิต", // TH-REVIEW
    outputMeat: "เนื้อ", outputMilk: "นม", outputEggs: "ไข่", outputFish: "ปลา",
    outputSlaughter: "ฆ่า", outputTreatment: "การรักษา", outputOther: "อื่น ๆ", // TH-REVIEW
    treated: "ให้ยาเมื่อ", // TH-REVIEW
    actions: "การกระทำ", // TH-REVIEW
    overviewLabel: "เว้นระยะยา", // TH-REVIEW
    overviewClear: "ไม่มีระยะเว้นยา", // TH-REVIEW
    overviewBlocking: "รายการถูกกั้น", // TH-REVIEW
    overviewSomeBlocking: "มีบางรายการถูกกั้น", // TH-REVIEW
  },
};

type HoldStatus = TreatmentHold["status"];

function statusLabel(status: HoldStatus, t: Record<string, string>): string {
  switch (status) {
    case "active": return t.statusActive;
    case "unknown": return t.statusUnknown;
    case "due_review": return t.statusDueReview;
    case "released": return t.statusReleased;
    default: return status;
  }
}

function statusTone(status: HoldStatus): "ok" | "warn" | "bad" | "info" {
  switch (status) {
    case "released": return "ok";
    case "active": return "warn";
    case "unknown": return "bad";
    case "due_review": return "bad";
    default: return "info";
  }
}

function flagText(hold: TreatmentHold, t: Record<string, string>): string {
  switch (hold.status) {
    case "active": return t.daysLeft.replace("{n}", String(hold.days_left ?? 0));
    case "unknown": return t.unknownRelease;
    case "due_review":
      return (hold.days_over ?? 0) > 0
        ? t.daysPast.replace("{n}", String(hold.days_over))
        : t.dueReviewNeeded;
    case "released": return t.released;
    default: return "";
  }
}

/** The item name, or plain words when the item was removed; never empty. */
function itemText(hold: TreatmentHold, t: Record<string, string>): string {
  if (!hold.asset_removed) return hold.asset_name;
  return hold.asset_code ? t.itemRemoved.replace("{code}", hold.asset_code) : t.itemRemovedNoCode;
}

function formatSource(source: string): string {
  return source.trim() || "–";
}

type HoldDraft = {
  product_name: string;
  reason: string;
  treated_on: string;
  output_type: string;
  release_date: string;
  release_source: string;
  note: string;
};

const emptyDraft = (): HoldDraft => ({
  product_name: "", reason: "", treated_on: today(), output_type: "meat",
  release_date: "", release_source: "", note: "",
});

const draftFrom = (hold: TreatmentHold): HoldDraft => ({
  product_name: hold.product_name,
  reason: hold.reason,
  treated_on: hold.treated_on,
  output_type: hold.output_type,
  release_date: hold.release_date ?? "",
  release_source: hold.release_source,
  note: hold.note ?? "",
});

/** editing a hold needs a reason only when release_date gets earlier or is cleared. */
function draftShortensRelease(original: string, draftDate: string): boolean {
  if (!original) return false;
  if (!draftDate) return true;
  return draftDate < original;
}

type EditState = { holdId: string; originalReleaseDate: string; draft: HoldDraft; changeReason: string };

type ReleaseState = { holdId: string; review_note: string; override_early: boolean; reason: string; said_by: string };

/** Early or undated releases need a chosen reason and who said so. */
function releaseNeedsReason(hold: TreatmentHold): boolean {
  return hold.release_date === null || hold.release_date > today();
}

function releaseIsEarly(hold: TreatmentHold): boolean {
  return hold.release_date !== null && hold.release_date > today();
}

const REASON_OPTIONS = ["vet", "label", "emergency", "owner", "other"];

function HoldFields({ t, draft, onChange }: {
  t: Record<string, string>; draft: HoldDraft; onChange: (d: HoldDraft) => void;
}) {
  return (
    <>
      <TextField label={t.product} value={draft.product_name} onChange={(v) => onChange({ ...draft, product_name: v })} required />
      <TextField label={t.reasonField} value={draft.reason} onChange={(v) => onChange({ ...draft, reason: v })} required />
      <DateField label={t.treatedOn} value={draft.treated_on} onChange={(v) => onChange({ ...draft, treated_on: v })} required />
      <TextField label={t.outputType} value={draft.output_type} onChange={(v) => onChange({ ...draft, output_type: v })}
        placeholder="meat, milk, eggs, fish, slaughter" hint={t.outputTypeHint} required />
      <DateField label={t.releaseDate} value={draft.release_date} onChange={(v) => onChange({ ...draft, release_date: v })}
        hint={draft.release_date ? undefined : t.releaseDateHint} />
      <TextField label={t.releaseSource} value={draft.release_source} onChange={(v) => onChange({ ...draft, release_source: v })}
        hint={t.releaseSourceHint} required />
      <TextField label={t.note} value={draft.note} onChange={(v) => onChange({ ...draft, note: v })} />
    </>
  );
}

const REASON_WORDS: Record<string, string> = {
  vet: "reasonVet", label: "reasonLabel", emergency: "reasonEmergency", owner: "reasonOwner", other: "reasonOther",
};

function ReleaseBox({ t, state, onChange, onSubmit, busy, needsReason, early }: {
  t: Record<string, string>; state: ReleaseState; onChange: (s: ReleaseState) => void;
  onSubmit: () => void; busy: boolean; needsReason: boolean; early: boolean;
}) {
  return (
    <div className="ui-form">
      <TextField label={t.reviewNote} value={state.review_note} onChange={(v) => onChange({ ...state, review_note: v })}
        hint={t.reviewNoteHint} required />
      {needsReason && (
        <>
          <SelectField label={t.releaseReason} value={state.reason} required
            options={[{ value: "", label: "–" }, ...REASON_OPTIONS.map((code) => ({ value: code, label: t[REASON_WORDS[code]] }))]}
            onChange={(v) => onChange({ ...state, reason: v })} />
          <TextField label={t.saidBy} value={state.said_by} onChange={(v) => onChange({ ...state, said_by: v })}
            hint={t.saidByHint} required />
        </>
      )}
      {early && (
        <CheckField label={t.overrideEarly} checked={state.override_early} onChange={(v) => onChange({ ...state, override_early: v })} />
      )}
      <button type="button" className="btn small" disabled={busy} onClick={onSubmit}>{t.confirmRelease}</button>
    </div>
  );
}

/** Treatment holds for one item, shown inside the item detail page (extension slot). */
export function ItemHolds({ assetId }: { assetId: string }) {
  const { lang } = useT();
  const t = H[lang];
  const { user } = useUser();
  const manager = isManager(user);
  const [showHistory, setShowHistory] = useState(false);
  const holds = useLoad(
    () => api<TreatmentHold[]>(`/api/treatment-holds?asset_id=${assetId}&active_only=${showHistory ? "false" : "true"}`),
    [assetId, showHistory],
    [],
  );
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState<string>();
  const [msg, setMsg] = useState<string>();
  const [addOpen, setAddOpen] = useState(false);
  const [holdId, setHoldId] = useState(() => newId());
  const [form, setForm] = useState<HoldDraft>(emptyDraft);
  const [release, setRelease] = useState<ReleaseState | null>(null);
  const [editing, setEditing] = useState<EditState | null>(null);

  const saveHold = async () => {
    setBusy(true); setErr(undefined); setMsg(undefined);
    try {
      await api("/api/treatment-holds", {
        method: "POST",
        body: {
          id: holdId,
          asset_id: assetId,
          product_name: form.product_name.trim(),
          reason: form.reason.trim(),
          treated_on: form.treated_on,
          output_type: form.output_type.trim(),
          release_date: form.release_date || null,
          release_source: form.release_source.trim(),
          note: form.note.trim() || null,
        },
      });
      setForm(emptyDraft());
      setHoldId(newId());
      setAddOpen(false);
      holds.reload();
      setMsg(t.savedMsg);
    } catch (x) { setErr((x as Error).message); }
    setBusy(false);
  };

  const submitRelease = async (holdId: string) => {
    if (!release || release.holdId !== holdId) return;
    setBusy(true); setErr(undefined); setMsg(undefined);
    try {
      await api(`/api/treatment-holds/${holdId}/release`, {
        method: "POST",
        body: {
          review_note: release.review_note,
          override_early: release.override_early,
          reason: release.reason || null,
          said_by: release.said_by.trim() || null,
        },
      });
      setRelease(null);
      holds.reload();
      setMsg(t.releasedMsg);
    } catch (x) { setErr((x as Error).message); }
    setBusy(false);
  };

  const saveEdit = async (state: EditState) => {
    const { holdId, draft } = state;
    const shortens = draftShortensRelease(state.originalReleaseDate, draft.release_date);
    setBusy(true); setErr(undefined); setMsg(undefined);
    try {
      await api(`/api/treatment-holds/${holdId}`, {
        method: "PATCH",
        body: {
          product_name: draft.product_name.trim(),
          reason: draft.reason.trim(),
          treated_on: draft.treated_on,
          output_type: draft.output_type.trim(),
          release_date: draft.release_date || null,
          release_source: draft.release_source.trim(),
          note: draft.note.trim() || null,
          ...(shortens ? { release_change_reason: state.changeReason.trim() } : {}),
        },
      });
      setEditing(null);
      holds.reload();
      setMsg(t.editedMsg);
    } catch (x) { setErr((x as Error).message); }
    setBusy(false);
  };

  const rows = holds.data ?? [];
  const anyBlocking = rows.some((h) => h.blocking);

  return (
    <div>
      {holds.error && <p className="error">{holds.error}</p>}
      {anyBlocking && <p className="error" role="alert">{t.blockedWarning}</p>}
      <div className="row" style={{ gap: 8, flexWrap: "wrap" }}>
        {manager && (
          <button type="button" className="btn small" onClick={() => { setErr(undefined); setMsg(undefined); setAddOpen(!addOpen); }}>
            + {t.addHold}
          </button>
        )}
        <label className="ui-checkfield">
          <input type="checkbox" checked={showHistory} onChange={(e) => setShowHistory(e.target.checked)} />
          <span>{t.showHistory}</span>
        </label>
      </div>

      {manager && addOpen && (
        <form className="ui-form" onSubmit={(e) => { e.preventDefault(); void saveHold(); }}>
          <HoldFields t={t} draft={form} onChange={setForm} />
          <div className="row" style={{ gap: 8 }}>
            <button type="submit" className="btn small" disabled={busy}>{t.saveHold}</button>
            <button type="button" className="btn small secondary" onClick={() => setAddOpen(false)}>{t.cancel}</button>
          </div>
        </form>
      )}

      {err && <p className="error">{err}</p>}
      {msg && <p className="muted small">{msg}</p>}

      {rows.length === 0
        ? <p className="muted small">{t.noHolds}</p>
        : (
          <ul className="hold-list">
            {rows.map((hold) => (
              <li key={hold.id} className="ui-card hold-card">
                <strong>{hold.product_name}</strong>{" "}
                <span className="muted small">{outputWord(hold.output_type, t)}</span>
                <div>
                  <Chip tone={statusTone(hold.status)}>{statusLabel(hold.status, t)}</Chip>{" "}
                  <span className="muted small">{flagText(hold, t)}</span>{" "}
                  {hold.needs_review && <Chip tone="warn">{t.needsReview}</Chip>}
                </div>
                <p className="small">
                  {t.treated}: {fmtDate(hold.treated_on, lang)} · {t.releaseDate}:{" "}
                  {hold.release_date ? fmtDate(hold.release_date, lang) : t.unknownRelease}
                </p>
                <p className="small">{t.source}: {formatSource(hold.release_source)}</p>
                {hold.reason && <p className="small">{hold.reason}</p>}
                {hold.note && <p className="muted small">{hold.note}</p>}
                {hold.released_at && (
                  <p className="small">
                    {t.releasedAt}: {fmtDateTime(hold.released_at, lang)}
                    {hold.release_review_note ? ` · ${t.releaseNote}: ${hold.release_review_note}` : ""}
                  </p>
                )}
                {manager && hold.blocking && (
                  <div className="row" style={{ gap: 6, flexWrap: "wrap" }}>
                    <button type="button" className="btn small"
                      onClick={() => { setRelease({ holdId: hold.id, review_note: "", override_early: false, reason: "", said_by: "" }); setEditing(null); }}>
                      {t.release}
                    </button>
                    <button type="button" className="btn small secondary"
                      onClick={() => {
                        setEditing({
                          holdId: hold.id,
                          originalReleaseDate: hold.release_date ?? "",
                          draft: draftFrom(hold),
                          changeReason: "",
                        });
                        setRelease(null);
                      }}>
                      {t.editHold}
                    </button>
                  </div>
                )}
                {release && release.holdId === hold.id && (
                  <ReleaseBox t={t} state={release} onChange={setRelease} onSubmit={() => void submitRelease(hold.id)} busy={busy}
                    needsReason={releaseNeedsReason(hold)} early={releaseIsEarly(hold)} />
                )}
                {editing && editing.holdId === hold.id && (
                  <form className="ui-form" onSubmit={(e) => { e.preventDefault(); void saveEdit(editing); }}>
                    <HoldFields t={t} draft={editing.draft}
                      onChange={(draft) => setEditing({ ...editing, draft })} />
                    {draftShortensRelease(editing.originalReleaseDate, editing.draft.release_date) && (
                      <TextField label={t.changeReason} value={editing.changeReason}
                        onChange={(v) => setEditing({ ...editing, changeReason: v })}
                        hint={t.changeReasonHint} required />
                    )}
                    <div className="row" style={{ gap: 8 }}>
                      <button type="submit" className="btn small" disabled={busy}>{t.saveEdit}</button>
                      <button type="button" className="btn small secondary" onClick={() => setEditing(null)}>{t.cancel}</button>
                    </div>
                  </form>
                )}
              </li>
            ))}
          </ul>
        )}
    </div>
  );
}

export function HoldsPage() {
  const { lang } = useT();
  const t = H[lang];
  const { user } = useUser();
  const manager = isManager(user);
  const [showHistory, setShowHistory] = useState(false);
  const holds = useLoad(
    () => api<TreatmentHold[]>(`/api/treatment-holds?active_only=${showHistory ? "false" : "true"}`),
    [showHistory],
    [],
  );
  const assets = useLoad(() => fetchAllAssets(), [], []);
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState<string>();
  const [msg, setMsg] = useState<string>();
  const [addOpen, setAddOpen] = useState(false);
  const [holdId, setHoldId] = useState(() => newId());
  const [assetId, setAssetId] = useState("");
  const [form, setForm] = useState<HoldDraft>(emptyDraft);
  const [release, setRelease] = useState<ReleaseState | null>(null);

  const saveHold = async () => {
    setBusy(true); setErr(undefined); setMsg(undefined);
    try {
      await api("/api/treatment-holds", {
        method: "POST",
        body: {
          id: holdId,
          asset_id: assetId,
          product_name: form.product_name.trim(),
          reason: form.reason.trim(),
          treated_on: form.treated_on,
          output_type: form.output_type.trim(),
          release_date: form.release_date || null,
          release_source: form.release_source.trim(),
          note: form.note.trim() || null,
        },
      });
      setForm(emptyDraft());
      setHoldId(newId());
      setAssetId("");
      setAddOpen(false);
      holds.reload();
      setMsg(t.savedMsg);
    } catch (x) { setErr((x as Error).message); }
    setBusy(false);
  };

  const submitRelease = async (holdId: string) => {
    if (!release || release.holdId !== holdId) return;
    setBusy(true); setErr(undefined); setMsg(undefined);
    try {
      await api(`/api/treatment-holds/${holdId}/release`, {
        method: "POST",
        body: {
          review_note: release.review_note,
          override_early: release.override_early,
          reason: release.reason || null,
          said_by: release.said_by.trim() || null,
        },
      });
      setRelease(null);
      holds.reload();
      setMsg(t.releasedMsg);
    } catch (x) { setErr((x as Error).message); }
    setBusy(false);
  };

  const rows = holds.data ?? [];
  const anyBlocking = rows.some((h) => h.blocking);
  const releaseHold = release ? rows.find((h) => h.id === release.holdId) : undefined;

  const columns: DtColumn<TreatmentHold>[] = [
    {
      key: "item", label: t.item, sortValue: (h) => h.asset_name,
      render: (h) => (h.asset_removed
        ? <span className="muted">{itemText(h, t)}</span>
        : (
          <>
            <Link to={`/items/${h.asset_id}`}>{h.asset_name}</Link>{" "}
            <span className="muted small">{h.asset_code}</span>
          </>
        )),
    },
    { key: "product", label: t.product, render: (h) => h.product_name, sortValue: (h) => h.product_name },
    { key: "output", label: t.output, render: (h) => outputWord(h.output_type, t), sortValue: (h) => h.output_type },
    { key: "treated", label: t.treated, render: (h) => fmtDate(h.treated_on, lang), sortValue: (h) => h.treated_on },
    {
      key: "release", label: t.releaseDate, sortValue: (h) => h.release_date ?? "",
      render: (h) => (h.release_date ? fmtDate(h.release_date, lang) : t.unknownRelease),
    },
    {
      key: "status", label: t.status,
      render: (h) => (
        <>
          <Chip tone={statusTone(h.status)}>{statusLabel(h.status, t)}</Chip>{" "}
          <span className="muted small">{flagText(h, t)}</span>
        </>
      ),
    },
    { key: "source", label: t.source, render: (h) => formatSource(h.release_source) },
    {
      key: "actions", label: t.actions,
      render: (h) => (manager && h.blocking
        ? (
          <button type="button" className="btn small"
            onClick={() => setRelease({ holdId: h.id, review_note: "", override_early: false, reason: "", said_by: "" })}>
            {t.release}
          </button>
        )
        : null),
    },
  ];

  return (
    <section>
      <PageHeader title={t.holdsTitle} sub={t.holdsIntro} actions={<HelpButton job="treat-goat" />} />
      {holds.error && <p className="error">{holds.error}</p>}
      {anyBlocking && <p className="error" role="alert">{t.blockedWarning}</p>}
      <div className="row" style={{ gap: 8, flexWrap: "wrap" }}>
        {manager && (
          <button type="button" className="btn small" onClick={() => { setErr(undefined); setMsg(undefined); setAddOpen(!addOpen); }}>
            + {t.addHold}
          </button>
        )}
        <label className="ui-checkfield">
          <input type="checkbox" checked={showHistory} onChange={(e) => setShowHistory(e.target.checked)} />
          <span>{t.showHistory}</span>
        </label>
      </div>

      {manager && addOpen && (
        <form className="ui-form" onSubmit={(e) => { e.preventDefault(); void saveHold(); }}>
          <SelectField label={t.assetField} value={assetId} required onChange={setAssetId}
            options={[{ value: "", label: "–" }, ...(assets.data ?? []).map((a) => ({ value: a.id, label: `${a.name} — ${a.code}` }))]} />
          <HoldFields t={t} draft={form} onChange={setForm} />
          <div className="row" style={{ gap: 8 }}>
            <button type="submit" className="btn small" disabled={busy}>{t.saveHold}</button>
            <button type="button" className="btn small secondary" onClick={() => setAddOpen(false)}>{t.cancel}</button>
          </div>
        </form>
      )}

      {err && <p className="error">{err}</p>}
      {msg && <p className="muted small">{msg}</p>}

      <Card>
        <DataTable columns={columns} rows={rows} rowKey={(h) => h.id} empty={t.noHolds}
          searchText={(h) => `${h.asset_name} ${h.asset_code} ${h.product_name} ${h.output_type} ${h.release_source}`} />
      </Card>

      {releaseHold && release && (
        <Card title={`${t.release}: ${releaseHold.product_name}`}>
          <ReleaseBox t={t} state={release} onChange={setRelease} onSubmit={() => void submitRelease(releaseHold.id)} busy={busy}
            needsReason={releaseNeedsReason(releaseHold)} early={releaseIsEarly(releaseHold)} />
        </Card>
      )}
    </section>
  );
}

/** Overview tile: how many treatment holds block sale, slaughter or harvest now. */
export function HoldsTile() {
  const { lang } = useT();
  const t = H[lang];
  const holds = useLoad(() => api<TreatmentHold[]>("/api/treatment-holds?active_only=true"), [], []);
  const blocking = (holds.data ?? []).filter((h) => h.blocking);
  const first = blocking[0];
  const note = holds.error
    ? undefined
    : !holds.data
      ? undefined
      : blocking.length === 0
        ? t.overviewClear
        : `${blocking.length} ${t.overviewBlocking}${first ? ` · ${first.asset_name}: ${first.product_name}` : ""}`;
  return (
    <KpiTile
      label={t.overviewLabel}
      value={holds.data ? blocking.length : "?"}
      note={note}
      tone={blocking.length > 0 ? "bad" : undefined}
      to="/holds"
    />
  );
}
