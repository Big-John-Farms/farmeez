// Overview: in one screen, what needs doing, what is wrong and how the farm is doing.
import { useState } from "react";
import { Link } from "react-router";
import { api, today, type Alert, type Asset, type Device, type Log } from "../lib/api";
import { alertView } from "../lib/alerts";
import { areaName, fmtDate, fmtDateTime, isManager, itemName, personName, Photo, useAreas, useCapabilities, useLoad, useUser, useUsers } from "../lib/app";
import EXT_MODULES from "../lib/extensions";
import { HoldsTile } from "./Holds";
import { useT } from "../lib/i18n";
import { Card, Chip, EmptyState, Icon, KpiTile, PageHeader, Row, Skeleton, WorkSymbol, workKind, workWord, type Tone, type WorkKind } from "../ui";
import { AlertDialog } from "../ui/AlertDialog";
import { useTaskPanel } from "../ui/TaskPanel";
import { CompleteDialog, innerDetails, lowStock, WeatherNow } from "./Today";
import { unitLabel } from "../lib/values";
import { CashTile, MoneyCard } from "./Money";

interface Need { kind?: WorkKind; key: string; rank: number; tone: Tone; icon: string; title: string; sub: string; to: string; action: string; alert?: Alert; stock?: boolean }

type OverviewSummary = {
  today: string;
  tasks: { late: number; due_today: number; done_today: number; pending_due_through_today: number; total_today: number };
  assets: { total: number; alive: number; by_type: Record<string, number>; low_stock: number; low_stock_first: { id: string; name: string } | null };
  alerts: { open: number; critical: number };
};

export function Overview() {
  const { s, lang } = useT();
  const { user } = useUser();
  const caps = useCapabilities();
  const areas = useAreas();
  const users = useUsers();
  const manager = isManager(user);
  const t = today();
  const tasks = useLoad(() => api<Log[]>("/api/tasks"), [], ["tasks"]);
  const done = useLoad(() => api<Log[]>(`/api/tasks?status=done&done_from=${t}&done_to=${t}`), [], ["tasks"]);
  const summary = useLoad(() => api<OverviewSummary>("/api/overview/summary"), [], ["tasks", "asset", "alert"]);
  const assets = useLoad(() => api<Asset[]>("/api/assets?limit=1000"), [], ["asset"]);
  const alerts = useLoad(() => api<Alert[]>("/api/alerts"), [], ["alert"]);
  const recent = useLoad(() => api<Log[]>("/api/logs?limit=60"), [], ["log"]);
  const health = useLoad(() => api<{ backup_age_hours: number | null }>("/api/health"), [], []);
  const devices = useLoad(() => api<Device[]>("/api/devices"), [], ["reading", "alert"]);
  const [open, setOpen] = useState<Log | null>(null);
  const tp = useTaskPanel((t) => setOpen(t));
  const [finishing, setFinishing] = useState<{ alert: Alert; title: string; sub: string; stock: boolean } | null>(null);

  const pending = tasks.data ?? [];
  const late = pending.filter((x) => x.due_date! < t);
  const due = pending.filter((x) => x.due_date! >= t);
  const doneCount = summary.data?.tasks.done_today ?? (done.data?.length ?? 0);
  const dueCount = summary.data?.tasks.due_today ?? due.length;
  const total = summary.data?.tasks.total_today ?? (doneCount + due.length);
  const lateCount = summary.data?.tasks.late ?? late.length;
  const all = assets.data ?? [];
  const low = lowStock(all);
  const lowCount = summary.data?.assets.low_stock ?? low.length;
  const lowFirst = summary.data?.assets.low_stock_first ?? (low[0] ? { id: low[0].id, name: itemName(low[0], lang) } : null);
  const who = (id: string | null) => personName(users.find((u) => u.id === id)?.display_name ?? "", lang, users.find((u) => u.id === id)?.nickname);

  // Most urgent first. Every line says what is wrong and has one thing to press.
  const needs: Need[] = [];
  const waiting: { alert: Alert; title: string; sub: string }[] = [];
  for (const a of alerts.data ?? []) {
    if (a.resolved_at || a.device_serial.startsWith("stock:")) continue;
    const v = alertView(s, lang, a, all, devices.data ?? []);
    if (a.state === "handled_waiting") { waiting.push({ alert: a, title: v.title, sub: v.sub }); continue; }
    needs.push({
      key: `a${a.id}`, rank: a.severity === "critical" ? 0 : 1, tone: a.severity === "critical" ? "bad" : "warn", icon: "alert",
      title: v.title, sub: v.sub, to: "/sensors", action: s.alertHandle, alert: a,
    });
  }
  for (const x of late)
    needs.push({
      key: x.id, kind: workKind(x), rank: 2, tone: "bad", icon: "work", title: x.title,
      sub: [`${s.due} ${fmtDate(x.due_date, lang)}`, who(x.assignee_id), areaName(areas, x.area_id, lang)].filter(Boolean).join(" · "),
      to: "/tasks", action: s.markDone,
    });
  for (const a of low) {
    const d = innerDetails(a);
    const al = (alerts.data ?? []).find((x) => x.device_serial === `stock:${a.id}` && !x.resolved_at);
    const title = `${itemName(a, lang)}: ${s.stockLow}`;
    const sub = `${s.stockLeft} ${d.quantity ?? "?"} ${unitLabel(String(d.unit ?? ""), lang)} · ${s.minimumStock} ${d.minimum_stock ?? d.minimumStock ?? "?"}`;
    if (al?.state === "handled_waiting") { waiting.push({ alert: al, title, sub }); continue; }
    needs.push({
      key: a.id, rank: 3, tone: "warn", icon: "stock", title, sub,
      to: `/items/${a.id}`, action: al ? s.alertHandle : s.seeAll, alert: al, stock: true,
    });
  }
  if (manager && health.data && (health.data.backup_age_hours == null || health.data.backup_age_hours > 48))
    needs.push({
      key: "backup", rank: 4, tone: "warn", icon: "settings", title: health.data.backup_age_hours == null ? s.noBackup : s.oldBackup,
      sub: s.backupWhy, to: "/settings", action: s.settings,
    });
  needs.sort((a, b) => a.rank - b.rank);
  // late and low come from capped lists, so swap only their share for DB counts.
  const needsCount = Math.max(0, summary.data ? needs.length - late.length - low.length + summary.data.tasks.late + summary.data.assets.low_stock : needs.length);

  const alive = all.filter((a) => ["animal", "group", "plant"].includes(a.type));
  const aliveCount = summary.data?.assets.alive ?? alive.length;
  const photos = (recent.data ?? []).filter((l) => l.photo_ids.length > 0).slice(0, 4);
  const extTiles = Object.values(EXT_MODULES).flatMap((m) => m.overviewTiles ?? []).filter((p) => !p.capability || caps.includes(p.capability));
  const extCards = Object.values(EXT_MODULES).flatMap((m) => m.overviewCards ?? []).filter((p) => !p.capability || caps.includes(p.capability));
  const hour = new Date().getHours();
  const hello = hour < 12 ? s.goodMorning : hour < 17 ? s.goodAfternoon : s.goodEvening;
  const urgent = needs.filter((n) => n.tone === "bad").length;
  // A failed or not-yet-loaded check is unknown, never all-clear. useLoad keeps
  // last data on error and clears the error on success, so retry recovers.
  const critical = [alerts, tasks, assets, devices, summary, ...(manager ? [health] : [])];
  const checkedAt = critical.reduce<number | null>((max, x) => (x.at != null && (max == null || x.at > max) ? x.at : max), null);
  const time = checkedAt != null ? new Date(checkedAt).toLocaleTimeString(lang === "th" ? "th-TH-u-ca-gregory" : "en-GB", { hour: "2-digit", minute: "2-digit" }) : null;
  const checkFailed = critical.some((x) => x.error);
  const checking = critical.some((x) => !x.data && !x.error);
  const unknown = checkFailed || checking;
  const reloadCritical = () => critical.forEach((x) => x.reload());
  const tasksChecking = !tasks.data && !tasks.error;
  const workUnknown = !summary.data || !!summary.error || !tasks.data || !!tasks.error || !done.data || !!done.error;
  const assetsUnknown = !assets.data || !!assets.error;
  const todayJobsEmpty = summary.data ? summary.data.tasks.due_today + summary.data.tasks.done_today === 0 : dueCount + doneCount === 0;
  const loading = tasksChecking;

  return (
    <section>
      <PageHeader
        title={`${hello}${lang === "th" ? " " : ", "}${personName(user?.display_name ?? "", lang, user?.nickname)}`}
        sub={<>{new Date().toLocaleDateString(lang === "th" ? "th-TH-u-ca-gregory" : "en-GB", { weekday: "long", day: "numeric", month: "long", year: "numeric" })}<WeatherNow /></>}
      />
      {checkFailed && (
        <div className="error overview-check-error" role="alert">
          <p><strong>{s.checkFailed}.</strong> {s.checkFailedSub}</p>
          <button type="button" className="btn secondary small" onClick={reloadCritical}>{s.retry}</button>
        </div>
      )}
      <div className="ui-kpis">
        <KpiTile label={s.workToday} value={workUnknown ? "?" : `${doneCount} ${s.doneOf} ${total}`} note={workUnknown ? (tasks.error || done.error ? s.checkFailedShort : s.checking) : lateCount ? `${lateCount} ${s.late}` : s.onTime} tone={tasks.error || done.error || summary.error ? "bad" : workUnknown ? "warn" : lateCount ? "bad" : "ok"} to="/tasks" />
        <KpiTile label={s.needsYou} value={unknown ? "?" : needsCount} note={checkFailed ? s.checkFailedShort : checking ? s.checking : needsCount ? (needs[0]?.title ?? s.allGood) : s.allGood} tone={checkFailed ? "bad" : checking ? "warn" : urgent ? "bad" : needsCount ? "warn" : "ok"} />
        {manager && <CashTile />}
        {manager && <div className="ui-slot"><HoldsTile /></div>}
        {manager && extTiles.slice(0, 1).map((p) => <div key={p.key} className="ui-slot">{p.render()}</div>)}
        {!(manager && extTiles.length >= 1) && (
          <>
            <KpiTile label={s.stockLow} value={assetsUnknown ? "?" : lowCount} note={assetsUnknown ? (assets.error ? s.checkFailedShort : s.checking) : (lowFirst?.name ?? s.allGood)} tone={assetsUnknown ? (assets.error ? "bad" : "warn") : lowCount ? "warn" : "ok"} to={!assetsUnknown && lowFirst ? `/items/${lowFirst.id}` : undefined} />
            <KpiTile label={s.animalsCrops} value={aliveCount} note={s.itemsGrowing} to="/animals" />
          </>
        )}
      </div>
      <div className="ui-cols">
        <div>
          <Card title={s.needsYou}>
            {checkFailed && (
              <Row
                icon={<span className="ui-tone bad"><Icon name="alert" /></span>}
                title={s.checkFailed}
                sub={s.checkFailedSub}
                end={<button type="button" className="btn secondary small" onClick={reloadCritical}>{s.retry}</button>}
              />
            )}
            {checking && !checkFailed && <Skeleton />}
            {!unknown && needs.length === 0 && <p className="muted">{s.allGood}</p>}
            {needs.slice(0, 6).map((n) => {
              const job = late.find((x) => x.id === n.key);
              return (
                <Row
                  key={n.key}
                  icon={<span className={`ui-tone ${n.tone}`}>{n.kind ? <WorkSymbol kind={n.kind} size={22} /> : <Icon name={n.icon} />}</span>}
                  title={job ? <button type="button" className="linklike" onClick={() => tp.open(job)}>{n.title}</button> : n.title}
                  sub={n.sub}
                  to={job ? undefined : n.to}
                  end={
                    job ? <button className="btn secondary small" onClick={() => setOpen(job)}>{n.action}</button>
                    : n.alert ? <button className="btn small" onClick={() => setFinishing({ alert: n.alert!, title: n.title, sub: n.sub, stock: !!n.stock })}>{n.action}</button>
                    : <Link className="btn secondary small" to={n.to}>{n.action}</Link>
                  }
                />
              );
            })}
            {needs.length > 6 && <p className="muted small">+{needs.length - 6}</p>}
            {checkedAt != null && time && <p className="muted small">{s.lastChecked.replace("{time}", time)}</p>}
            {waiting.length > 0 && <h3 className="alert-waiting-head">{s.alertHandledWaiting}</h3>}
            {waiting.map((w) => (
              <Row
                key={w.alert.id}
                icon={<span className="ui-tone info"><Icon name="alert" /></span>}
                title={w.title}
                sub={[who(w.alert.handled_by ?? null) && `${s.alertHandledBy} ${who(w.alert.handled_by ?? null)}`, w.alert.handled_at && fmtDateTime(w.alert.handled_at, lang)].filter(Boolean).join(" · ")}
              />
            ))}
          </Card>
          <Card title={s.today_jobs} action={<Link to="/tasks">{s.seeAll}</Link>}>
            {loading ? <Skeleton /> : tasks.error ? (
              <Row
                icon={<span className="ui-tone bad"><Icon name="alert" /></span>}
                title={s.checkFailed}
                sub={s.checkFailedSub}
                end={<button type="button" className="btn secondary small" onClick={() => tasks.reload()}>{s.retry}</button>}
              />
            ) : todayJobsEmpty ? <p className="muted">{s.noTasks}</p> : null}
            {due.slice(0, 8).map((x) => (
              <Row
                key={x.id}
                icon={<button type="button" className="ui-check" aria-label={`${s.markDone}: ${x.title}`} onClick={() => setOpen(x)} />}
                title={<button type="button" className="linklike" onClick={() => tp.open(x)}><WorkSymbol kind={workKind(x)} /> {x.title}</button>}
                sub={[x.due_time?.slice(0, 5), workWord(s, workKind(x)), areaName(areas, x.area_id, lang)].filter(Boolean).join(" · ")}
                end={x.assignee_id ? <Chip>{who(x.assignee_id)}</Chip> : undefined}
              />
            ))}
            {(done.data ?? []).slice(0, 4).map((x) => (
              <Row key={x.id} icon={<span className="ui-check on">✓</span>} title={<span className="ui-done"><WorkSymbol kind={workKind(x)} /> {x.title}</span>} sub={who(x.completed_by)} />
            ))}
          </Card>
        </div>
        <div>
          {manager && <MoneyCard />}
          {manager && extCards.map((p) => <div key={p.key} className="ui-slot">{p.render()}</div>)}
          <Card title={s.latestPhotos}>
            {recent.data && photos.length === 0 && <EmptyState icon="camera" text={s.noPhotosYet} />}
            <div className="ui-photos">
              {photos.map((l) => (
                <figure key={l.id}><Photo id={l.photo_ids[0]} alt={l.title} /><figcaption>{l.title}</figcaption></figure>
              ))}
            </div>
          </Card>
          <Card title={s.recentWork} action={<Link to="/logs">{s.seeAll}</Link>}>
            {(recent.data ?? []).slice(0, 5).map((l) => (
              <Row key={l.id} title={<><WorkSymbol kind={workKind(l)} /> {l.title}</>} sub={[who(l.completed_by ?? l.created_by ?? null), fmtDate(l.timestamp, lang)].filter(Boolean).join(" · ")} />
            ))}
            {recent.data?.length === 0 && <p className="muted">{s.noLogs}</p>}
          </Card>
        </div>
      </div>
      {tp.panel}
      {finishing && (
        <AlertDialog
          alert={finishing.alert} title={finishing.title} sub={finishing.sub} stock={finishing.stock}
          onClose={(changed) => { setFinishing(null); if (changed) { alerts.reload(); recent.reload(); } }}
        />
      )}
      {open && (
        <CompleteDialog task={open} onClose={(changed) => { setOpen(null); if (changed) { tasks.reload(); done.reload(); recent.reload(); } }} />
      )}
    </section>
  );
}
