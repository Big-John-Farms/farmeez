// Overview: in one screen, what needs doing, what is wrong and how the farm is doing.
import { useState } from "react";
import { Link } from "react-router";
import { api, fetchAllAssets, today, type Alert, type Device, type Log, type User } from "../lib/api";
import { alertView } from "../lib/alerts";
import { areaName, fmtDate, fmtDateTime, isManager, itemName, personName, Photo, useAreas, useCapabilities, useLoad, useUser } from "../lib/app";
import EXT_MODULES from "../lib/extensions";
import { HoldsTile } from "./Holds";
import { useT } from "../lib/i18n";
import { nextHarvest, overdueHolds, sortNeeds, stalePhones, type HoldRow, type NeedKind, type PhoneRow } from "../lib/overviewNeeds";
import { Card, Chip, EmptyState, Icon, KpiTile, PageHeader, Row, Skeleton, WorkSymbol, workKind, workWord, type Tone, type WorkKind } from "../ui";
import { AlertDialog } from "../ui/AlertDialog";
import { HelpButton } from "../ui/HelpButton";
import { useTaskPanel } from "../ui/TaskPanel";
import { CompleteDialog, innerDetails, lowStock, WeatherNow } from "./Today";
import { unitLabel } from "../lib/values";
import { CashTile, MoneyCard } from "./Money";

interface Need { kind: NeedKind; work?: WorkKind; key: string; tone: Tone; icon: string; title: string; sub: string; to: string; action: string; alert?: Alert; stock?: boolean }

type OverviewSummary = {
  today: string;
  tasks: { late: number; due_today: number; done_today: number; pending_due_through_today: number; total_today: number };
  assets: { total: number; alive: number; by_type: Record<string, number>; low_stock: number; low_stock_first: { id: string; name: string } | null };
  alerts: { open: number; critical: number };
};

import type { ReviewRow } from "../lib/reviews";

export function Overview() {
  const { s, lang } = useT();
  const { user } = useUser();
  const caps = useCapabilities();
  const areas = useAreas();
  const people = useLoad(() => api<User[]>("/api/users"), [], []);
  const manager = isManager(user);
  const t = today();
  const tasks = useLoad(() => api<Log[]>("/api/tasks"), [], ["tasks"]);
  const done = useLoad(() => api<Log[]>(`/api/tasks?status=done&done_from=${t}&done_to=${t}`), [], ["tasks"]);
  const summary = useLoad(() => api<OverviewSummary>("/api/overview/summary"), [], ["tasks", "asset", "alert"]);
  const assets = useLoad(() => fetchAllAssets(), [], ["asset"]);
  const alerts = useLoad(() => api<Alert[]>("/api/alerts"), [], ["alert"]);
  const recent = useLoad(() => api<Log[]>("/api/logs?limit=60"), [], ["log"]);
  const health = useLoad(() => api<{ backup_age_hours: number | null }>("/api/health"), [], []);
  const devices = useLoad(() => api<Device[]>("/api/devices"), [], ["reading", "alert"]);
  const holds = useLoad(() => api<HoldRow[]>("/api/treatment-holds?active_only=true"), [], []);
  // Phones are a manager's business; a worker simply has no phone list.
  const phones = useLoad(() => (manager ? api<PhoneRow[]>("/api/pair/devices") : Promise.resolve([] as PhoneRow[])), [manager], []);
  // Kept records whose money waits for a decision.
  const reviews = useLoad(() => (manager ? api<ReviewRow[]>("/api/reviews") : Promise.resolve([] as ReviewRow[])), [manager], ["log"]);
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
  const who = (id: string | null) => personName((people.data ?? []).find((u) => u.id === id)?.display_name ?? "", lang, (people.data ?? []).find((u) => u.id === id)?.nickname);
  const overdue = holds.data ? overdueHolds(holds.data, t) : [];
  const quietPhones = phones.data ? stalePhones(phones.data, new Date()) : [];
  const harvest = assets.data ? nextHarvest(all, t) : null;
  const peopleRows = (people.data ?? [])
    .filter((p) => p.active)
    .map((p) => {
      const mine = pending.filter((x) => x.assignee_id === p.id);
      return { p, today: mine.filter((x) => x.due_date === t).length, late: mine.filter((x) => x.due_date! < t).length };
    })
    .sort((a, b) => b.late - a.late || b.today - a.today);


  // Most urgent first, in the owner's order: safety alarm, overdue hold,
  // expired or low stock, late jobs, unsent phones, backup trouble. Every line
  // says what is wrong and has one thing to press.
  const needs: Need[] = [];
  const waiting: { alert: Alert; title: string; sub: string }[] = [];
  for (const a of alerts.data ?? []) {
    if (a.resolved_at) continue;
    const v = alertView(s, lang, a, all, devices.data ?? []);
    if (a.device_serial.startsWith("stock:")) {
      // Low stock is counted from the item below; expiry has no other home.
      if (a.point !== "stock_expiry") continue;
      needs.push({
        kind: "expiry", key: `a${a.id}`, tone: a.severity === "critical" ? "bad" : "warn", icon: "stock",
        title: v.title, sub: v.sub, to: v.stockId ? `/items/${v.stockId}` : "/stock", action: s.alertHandle, alert: a, stock: true,
      });
      continue;
    }
    if (a.state === "handled_waiting") { waiting.push({ alert: a, title: v.title, sub: v.sub }); continue; }
    needs.push({
      kind: "alarm", key: `a${a.id}`, tone: a.severity === "critical" ? "bad" : "warn", icon: "alert",
      title: v.title, sub: v.sub, to: "/sensors", action: s.alertHandle, alert: a,
    });
  }
  for (const h of overdue)
    needs.push({
      kind: "hold", key: `h${h.id}`, tone: "bad", icon: "care",
      title: h.days_over == null ? s.holdNoDate.replace("{name}", h.asset_name)
        : h.days_over === 0 ? s.holdToday.replace("{name}", h.asset_name)
        : s.holdPastDate.replace("{name}", h.asset_name).replace("{days}", String(h.days_over)),
      sub: [h.product_name, h.asset_code].filter(Boolean).join(" · "),
      to: "/holds", action: s.checkHold,
    });
  if (reviews.data?.length)
    needs.push({
      kind: "review", key: "reviews", tone: "warn", icon: "money", title: s.pleaseCheckCount.replace("{n}", String(reviews.data.length)),
      sub: s.pleaseCheckWhy, to: "/please-check", action: s.pleaseCheck,
    });
  for (const a of low) {
    const d = innerDetails(a);
    const al = (alerts.data ?? []).find((x) => x.device_serial === `stock:${a.id}` && !x.resolved_at);
    const title = `${itemName(a, lang)}: ${s.stockLow}`;
    const sub = `${s.stockLeft} ${d.quantity ?? "?"} ${unitLabel(String(d.unit ?? ""), lang)} · ${s.minimumStock} ${d.minimum_stock ?? d.minimumStock ?? "?"}`;
    if (al?.state === "handled_waiting") { waiting.push({ alert: al, title, sub }); continue; }
    needs.push({
      kind: "lowStock", key: a.id, tone: "warn", icon: "stock", title, sub,
      to: `/items/${a.id}`, action: al ? s.alertHandle : s.seeAll, alert: al, stock: true,
    });
  }
  for (const x of late)
    needs.push({
      kind: "lateJob", work: workKind(x), key: x.id, tone: "bad", icon: "work", title: x.title,
      sub: [`${s.due} ${fmtDate(x.due_date, lang)}`, who(x.assignee_id), areaName(areas, x.area_id, lang)].filter(Boolean).join(" · "),
      to: "/tasks", action: s.markDone,
    });
  for (const p of quietPhones) {
    const seen = p.last_seen_at ?? p.paired_at ?? null;
    const days = seen ? Math.max(1, Math.floor((Date.now() - Date.parse(seen)) / 86_400_000)) : 0;
    needs.push({
      kind: "phone", key: `p${p.id ?? p.name}`, tone: "bad", icon: "phone",
      title: p.last_seen_at
        ? s.phoneQuiet.replace("{name}", p.name ?? s.phone).replace("{days}", String(days))
        : s.phoneNeverSeen.replace("{name}", p.name ?? s.phone),
      sub: seen ? `${s.lastSeen ?? ""} ${fmtDateTime(seen, lang)}`.trim() : "",
      to: "/people", action: s.seePhones,
    });
  }
  if (manager && health.data && (health.data.backup_age_hours == null || health.data.backup_age_hours > 48))
    needs.push({
      kind: "backup", key: "backup", tone: "warn", icon: "settings", title: health.data.backup_age_hours == null ? s.noBackup : s.oldBackup,
      sub: s.backupWhy, to: "/settings", action: s.settings,
    });
  const ordered = sortNeeds(needs);
  // late and low come from capped lists, so swap only their share for DB counts.
  const needsCount = Math.max(0, summary.data ? ordered.length - late.length - low.length + summary.data.tasks.late + summary.data.assets.low_stock : ordered.length);

  const alive = all.filter((a) => ["animal", "group", "plant"].includes(a.type));
  const aliveCount = summary.data?.assets.alive ?? alive.length;
  const photos = (recent.data ?? []).filter((l) => l.photo_ids.length > 0).slice(0, 4);
  const extTiles = Object.values(EXT_MODULES).flatMap((m) => m.overviewTiles ?? []).filter((p) => !p.capability || caps.includes(p.capability));
  const extCards = Object.values(EXT_MODULES).flatMap((m) => m.overviewCards ?? []).filter((p) => !p.capability || caps.includes(p.capability));
  const hour = new Date().getHours();
  const hello = hour < 12 ? s.goodMorning : hour < 17 ? s.goodAfternoon : s.goodEvening;
  const urgent = ordered.filter((n) => n.tone === "bad").length;
  // A failed or not-yet-loaded check is unknown, never all-clear. useLoad keeps
  // last data on error and clears the error on success, so retry recovers.
  const critical = [alerts, tasks, assets, devices, summary, holds, ...(manager ? [health, phones, reviews] : [])];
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
        actions={<HelpButton job="morning-check" />}
      />
      {checkFailed && (
        <div className="error overview-check-error" role="alert">
          <p><strong>{s.checkFailed}.</strong> {s.checkFailedSub}</p>
          <button type="button" className="btn secondary small" onClick={reloadCritical}>{s.retry}</button>
        </div>
      )}
      <div className="ui-kpis">
        <KpiTile label={s.workToday} value={workUnknown ? "?" : `${doneCount} ${s.doneOf} ${total}`} note={workUnknown ? (tasks.error || done.error ? s.checkFailedShort : s.checking) : lateCount ? `${lateCount} ${s.late}` : s.onTime} tone={tasks.error || done.error || summary.error ? "bad" : workUnknown ? "warn" : lateCount ? "bad" : "ok"} to="/tasks" />
        <KpiTile label={s.needsYou} value={unknown ? "?" : needsCount} note={checkFailed ? s.checkFailedShort : checking ? s.checking : needsCount ? (ordered[0]?.title ?? s.allGood) : s.allGood} tone={checkFailed ? "bad" : checking ? "warn" : urgent ? "bad" : needsCount ? "warn" : "ok"} />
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
            {ordered.map((n) => {
              const job = late.find((x) => x.id === n.key);
              return (
                <Row
                  key={n.key}
                  icon={<span className={`ui-tone ${n.tone}`}>{n.work ? <WorkSymbol kind={n.work} size={22} /> : <Icon name={n.icon} />}</span>}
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
            {needsCount > ordered.length && <p className="muted small">+{needsCount - ordered.length}</p>}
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
          <Card title={s.peopleToday} action={<Link to="/people">{s.seeAll}</Link>}>
            {people.error ? <p className="muted">{s.notKnownYet}</p> : !people.data ? <Skeleton lines={2} /> : peopleRows.length === 0 ? <p className="muted">{s.noTasks}</p> : peopleRows.slice(0, 6).map((r) => (
              <Row
                key={r.p.id}
                icon={<span className="ui-tone info"><Icon name="people" /></span>}
                title={personName(r.p.display_name, lang, r.p.nickname)}
                sub={[r.today ? s.peopleJobsToday.replace("{n}", String(r.today)) : "", r.late ? s.peopleLate.replace("{n}", String(r.late)) : ""].filter(Boolean).join(" · ")}
                to="/people"
                end={r.late ? <Chip tone="bad">{r.late}</Chip> : undefined}
              />
            ))}
          </Card>
          <Card title={s.nextHarvest}>
            {!assets.data ? <p className="muted">{s.notKnownYet}</p> : harvest ? (
              <Row
                icon={<span className="ui-tone info"><Icon name="plant" /></span>}
                title={harvest.item.name}
                sub={[fmtDate(harvest.date, lang), harvest.days === 0 ? s.nextHarvestToday : s.nextHarvestIn.replace("{days}", String(harvest.days))].join(" · ")}
                to={`/items/${harvest.item.id}`}
              />
            ) : <p className="muted">{s.nextHarvestNone}<br /><span className="small">{s.nextHarvestNoneWhy}</span></p>}
          </Card>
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
