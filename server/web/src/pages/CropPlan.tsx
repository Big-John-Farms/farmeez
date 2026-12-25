// Crop plan page (W21). Three steps: what and where, jobs with day numbers,
// look at the dates and confirm. The Hub dates the jobs; this page only shows
// what the preview answers, so the dates on screen and in the plan are one rule.
import { useMemo, useState } from "react";

import { api, ApiError, today } from "../lib/api";
import { fmtDate, isManager, newId, useLoad, useUser } from "../lib/app";
import {
  activePlans,
  countJobs,
  detailText,
  dueDate,
  lineReady,
  nextJob,
  planById,
  progress,
  rangeProblem,
  repeatProblem,
  type CropJob,
  type CropPlan,
} from "../lib/cropPlan";
import { useT } from "../lib/i18n";
import { Card, Chip, DateField, EmptyState, FormActions, NumberField, PageHeader, SelectField, TextField } from "../ui";
import { HelpButton } from "../ui/HelpButton";

type Area = { id: string; name: string };
type Item = { id: string; name: string };
type TaskRow = { id: string; status: string };
type Preview = { crop_name: string; job_count: number; jobs: CropJob[] };

type Line = { title: string; type: string; day: string; repeat_every: string; repeat_until: string };

const WORK_TYPES = ["activity", "observation", "input", "treatment", "harvest", "maintenance"];
const emptyLine = (): Line => ({ title: "", type: "activity", day: "0", repeat_every: "", repeat_until: "" });

export function CropPlanPage() {
  const { s, lang } = useT();
  const { user } = useUser();
  const manager = isManager(user);
  const plans = useLoad(() => api<CropPlan[]>("/api/crop-plans"), [], []);
  const pending = useLoad(() => api<TaskRow[]>("/api/tasks?status=pending&due_to=2100-01-01&limit=1000"), [], []);
  const done = useLoad(() => api<TaskRow[]>("/api/tasks?status=done&limit=1000"), [], []);
  const areas = useLoad(() => api<Area[]>("/api/areas"), [], []);
  const items = useLoad(() => api<Item[]>("/api/assets"), [], []);

  const [step, setStep] = useState(0);
  const [requestId, setRequestId] = useState(newId);
  const [cropName, setCropName] = useState("");
  const [areaId, setAreaId] = useState("");
  const [assetId, setAssetId] = useState("");
  const [startDate, setStartDate] = useState(today());
  const [lines, setLines] = useState<Line[]>([emptyLine()]);
  const [preview, setPreview] = useState<Preview | null>(null);
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState<string>();
  const [msg, setMsg] = useState<string>();

  const status = useMemo(() => {
    const map: Record<string, string> = {};
    for (const t of [...(pending.data ?? []), ...(done.data ?? [])]) map[t.id] = t.status;
    return map;
  }, [pending.data, done.data]);
  const statusLoaded = pending.data !== null && done.data !== null;

  const running = activePlans(plans.data ?? []);
  const reload = () => {
    plans.reload();
    pending.reload();
    done.reload();
  };

  if (!manager) {
    return (
      <>
        <PageHeader title={s.cropPlan} actions={<HelpButton job="start-plan" />} />
        <p className="muted">{s.cropPlanManagers}</p>
      </>
    );
  }

  const body = {
    request_id: requestId,
    crop_name: cropName.trim(),
    area_id: areaId || null,
    asset_id: assetId || null,
    start_date: startDate,
    jobs: lines.map((l) => ({
      title: l.title.trim(),
      type: l.type,
      day: Number(l.day),
      ...(l.repeat_every && l.repeat_until
        ? { repeat_every: Number(l.repeat_every), repeat_until: Number(l.repeat_until) }
        : {}),
    })),
  };

  // Every check before a send; the first problem is the one shown.
  const problem = (): string | null => {
    if (!cropName.trim()) return s.cropPlanNoName;
    if (!lines.every(lineReady)) return s.cropPlanNoJobs;
    if (lines.some((l) => rangeProblem(l) === "day")) return s.cropPlanDayRange;
    if (lines.some((l) => repeatProblem(l) === "half")) return s.cropPlanRepeatHalf;
    if (lines.some((l) => repeatProblem(l) === "low")) return s.cropPlanRepeatLow;
    if (lines.some((l) => repeatProblem(l) === "order")) return s.cropPlanRepeatOrder;
    if (lines.some((l) => rangeProblem(l) === "repeat")) return s.cropPlanRepeatRange;
    return null;
  };

  const clearDraft = () => {
    setCropName("");
    setAreaId("");
    setAssetId("");
    setStartDate(today());
    setLines([emptyLine()]);
    setPreview(null);
  };

  const startNew = () => {
    // A new attempt starts clean: fresh id, fresh draft, no old message.
    setRequestId(newId());
    setErr(undefined);
    setMsg(undefined);
    clearDraft();
    setStep(1);
  };

  const backToStart = () => {
    setErr(undefined);
    setMsg(undefined);
    setPreview(null);
    setStep(0);
  };

  const loadPreview = async () => {
    setErr(undefined);
    const bad = problem();
    if (bad) {
      setErr(bad);
      return;
    }
    setBusy(true);
    try {
      setPreview(await api<Preview>("/api/crop-plans/preview", { method: "POST", body }));
      setStep(2);
    } catch (x) {
      setErr(errorText(x));
    } finally {
      setBusy(false);
    }
  };

  const errorText = (x: unknown): string => {
    if (x instanceof ApiError) return x.status === 422 ? `${s.cropPlanCheckFailed} ${detailText(x.message)}` : x.message;
    return (x as Error).message;
  };

  const confirm = async () => {
    setBusy(true);
    setErr(undefined);
    try {
      await api<CropPlan>("/api/crop-plans", { method: "POST", body });
      // The next plan starts clean, with a fresh id and a fresh day.
      setRequestId(newId());
      clearDraft();
      setStep(0);
      setMsg(undefined);
      reload();
    } catch (x) {
      // A second plan: only the Hub's own sentence, then the list is read again
      // in case the other plan was finished meanwhile.
      if (x instanceof ApiError && x.status === 409) {
        // A retry gets a fresh id in case the old one belongs to another plan.
        setRequestId(newId());
        setErr(x.message);
        reload();
      } else {
        setErr(errorText(x));
      }
    } finally {
      setBusy(false);
    }
  };

  const close = async (planId: string, what: "finish" | "stop") => {
    const plan = planById(running, planId);
    if (!plan) return;
    if (!window.confirm(what === "finish" ? s.cropPlanFinishAsk : s.cropPlanStopAsk)) return;
    setErr(undefined);
    setMsg(undefined);
    try {
      const out = await api<CropPlan>(`/api/crop-plans/${plan.id}/${what}`, { method: "POST", body: {} });
      if (what === "finish") {
        const open = out.open_jobs ?? 0;
        setMsg(open === 1 ? s.cropPlanFinishedOne : s.cropPlanFinished.replace("{n}", String(open)));
      } else {
        setMsg(s.cropPlanStopped);
      }
      reload();
    } catch (x) {
      setErr(errorText(x));
    }
  };

  const areaOptions = [{ value: "", label: "–" }, ...(areas.data ?? []).map((a) => ({ value: a.id, label: a.name }))];
  const itemOptions = [{ value: "", label: "–" }, ...(items.data ?? []).map((a) => ({ value: a.id, label: a.name }))];
  const jobs = (n: number) => (n === 1 ? s.cropPlanOneJob : s.cropPlanJobCount.replace("{n}", String(n)));

  if (step === 0) {
    return (
      <>
        <PageHeader title={s.cropPlan} sub={running.length > 1 ? undefined : s.cropPlanSecond} actions={<HelpButton job="start-plan" />} />
        {err && <p className="error">{err}</p>}
        {msg && <p className="muted">{msg}</p>}
        {running.length > 0 ? (
          <>
            {running.map((plan) => (
              <ActivePlan key={plan.id} plan={plan} status={status} loaded={statusLoaded} onClose={close} />
            ))}
            {running.length > 1 && <p className="muted small">{s.cropPlanManyActive}</p>}
          </>
        ) : (
          <EmptyState icon="plant" text={s.cropPlanEmpty} action={<button type="button" className="btn" onClick={startNew}>{s.cropPlanStartNew}</button>} />
        )}
      </>
    );
  }

  if (step === 1) {
    return (
      <>
        <PageHeader title={s.cropPlan} sub={s.cropPlanStep.replace("{n}", "1")} actions={<HelpButton job="start-plan" />} />
        <Card title={s.cropPlanWhat}>
          <TextField label={s.cropPlanCropName} value={cropName} onChange={setCropName} required maxLength={120} />
          <SelectField label={s.cropPlanArea} value={areaId} onChange={setAreaId} options={areaOptions} />
          <SelectField label={s.cropPlanItem} value={assetId} onChange={setAssetId} options={itemOptions} />
          <DateField label={s.cropPlanStart} value={startDate} onChange={setStartDate} required />
        </Card>
        <Card title={s.cropPlanJobs}>
          {lines.map((line, i) => (
            <div key={i} className="ui-form">
              <TextField label={s.cropPlanJobTitle} value={line.title} onChange={(v) => setLines((old) => old.map((l, j) => (j === i ? { ...l, title: v } : l)))} maxLength={120} />
              <SelectField
                label={s.cropPlanJobType}
                value={line.type}
                onChange={(v) => setLines((old) => old.map((l, j) => (j === i ? { ...l, type: v } : l)))}
                options={WORK_TYPES.map((t) => ({ value: t, label: s.logTypes[t as keyof typeof s.logTypes] ?? t }))}
              />
              <NumberField label={s.cropPlanDay} value={line.day} onChange={(v) => setLines((old) => old.map((l, j) => (j === i ? { ...l, day: v } : l)))} min={0} max={365} inputMode="numeric" />
              <NumberField label={s.cropPlanRepeatEvery} value={line.repeat_every} onChange={(v) => setLines((old) => old.map((l, j) => (j === i ? { ...l, repeat_every: v } : l)))} min={2} max={365} inputMode="numeric" />
              <NumberField label={s.cropPlanRepeatUntil} value={line.repeat_until} onChange={(v) => setLines((old) => old.map((l, j) => (j === i ? { ...l, repeat_until: v } : l)))} min={0} max={365} inputMode="numeric" />
              <p className="muted small">
                {s.cropPlanDateHint
                  .replace("{n}", String(Number(line.day) || 0))
                  .replace("{date}", fmtDate(dueDate(startDate, Number(line.day) || 0), lang))}
              </p>
            </div>
          ))}
          <p className="muted small">{jobs(countJobs(lines.map((l) => ({ day: Number(l.day) || 0, repeat_every: Number(l.repeat_every) || null, repeat_until: l.repeat_until ? Number(l.repeat_until) : null }))))}</p>
          <div className="actions">
            <button type="button" className="btn secondary" onClick={() => setLines((old) => [...old, emptyLine()])}>+ {s.cropPlanAddLine}</button>
          </div>
        </Card>
        {err && <p className="error">{err}</p>}
        <FormActions
          onCancel={backToStart}
          cancelLabel={s.cropPlanBack}
          saveLabel={s.cropPlanNext}
          busy={busy}
          onSave={loadPreview}
        />
      </>
    );
  }

  return (
    <>
      <PageHeader title={s.cropPlan} sub={s.cropPlanStep.replace("{n}", "2")} actions={<HelpButton job="start-plan" />} />
      <Card title={s.cropPlanDates}>
        <p><b>{preview?.crop_name}</b> · {jobs(preview?.job_count ?? 0)}</p>
        <table className="table">
          <thead>
            <tr><th>{s.cropPlanDay}</th><th>{s.cropPlanJobTitle}</th><th>{s.cropPlanJobType}</th><th>{s.cropPlanDue}</th></tr>
          </thead>
          <tbody>
            {(preview?.jobs ?? []).map((job, i) => (
              <tr key={i}>
                <td>{job.day}</td>
                <td>{job.title}</td>
                <td>{s.logTypes[job.type as keyof typeof s.logTypes] ?? job.type}</td>
                <td>{fmtDate(job.due_date, lang)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </Card>
      {err && <p className="error">{err}</p>}
      <FormActions
        onCancel={() => setStep(1)}
        cancelLabel={s.cropPlanBack}
        saveLabel={s.cropPlanConfirm}
        busy={busy}
        onSave={confirm}
      />
    </>
  );
}

function ActivePlan({ plan, status, loaded, onClose }: { plan: CropPlan; status: Record<string, string>; loaded: boolean; onClose: (planId: string, what: "finish" | "stop") => void }) {
  const { s, lang } = useT();
  const next = nextJob(plan, status, loaded);
  const { done, total } = progress(plan, status, loaded);
  return (
    <Card title={plan.crop_name} action={<Chip tone="info">{s.cropPlanActive}</Chip>}>
      <p>
        <b>{s.cropPlanNextJob}:</b>{" "}
        {next ? `${next.title} · ${s.cropPlanDay} ${next.day} · ${fmtDate(next.due_date, lang)}` : s.cropPlanNoOpenJobs}
      </p>
      <p><b>{s.cropPlanJobsDone.replace("{done}", String(done)).replace("{total}", String(total))}</b></p>
      <div className="actions">
        <button type="button" className="btn secondary" onClick={() => onClose(plan.id, "finish")}>{s.cropPlanFinish}</button>
        <button type="button" className="btn secondary" onClick={() => onClose(plan.id, "stop")}>{s.cropPlanStop}</button>
      </div>
    </Card>
  );
}
