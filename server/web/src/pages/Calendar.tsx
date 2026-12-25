import { useEffect, useMemo, useState } from "react";
import { Link, useNavigate } from "react-router";
import { api, today, type Asset, type Log } from "../lib/api";
import { emitLive, fmtDate, isManager, personName, useLoad, useUser, useUsers } from "../lib/app";
import { addDays, isoDay, monthGrid, parseDay, plannedDates, weekDays, type PlannedDate } from "../lib/calendar";
import { useT, type Strings } from "../lib/i18n";
import { Icon } from "../ui";
import { useTaskPanel, showUndoToast } from "../ui/TaskPanel";
import { WORK_FILL, WorkIcon, WorkSymbol, workKind, workWord, type WorkKind } from "../ui/workSymbols";
import { useTaskDrag } from "../lib/taskDrag";
import { CompleteDialog } from "./Today";
import { TaskForm } from "./Tasks";

type CalView = "day" | "week" | "month";
const VIEW_KEY = "farmeez.calView";

// Planned dates are not jobs, so they use the same symbol set dashed (see WorkSymbol).
const PLANNED_KIND: Record<PlannedDate["key"], WorkKind> = {
  expected_harvest_date: "harvest",
  expected_birth_date: "birth",
  expected_butcher_date: "butchering",
  next_service_date: "maintenance",
};

/** One of the four squares of a day in the month view. */
type Square = { key: string; kind: WorkKind; text: string; task?: Log; plan?: PlannedDate };
/** Times to drop a job on, in the day columns. */
const DROP_TIMES = ["06:00", "08:00", "10:00", "12:00", "14:00", "16:00", "18:00"];

function isLate(t: Log, now: string) {
  return t.status !== "done" && !!t.due_date && t.due_date < now;
}

function plannedLabel(s: Strings, p: PlannedDate) {
  return p.key === "expected_harvest_date" ? s.expectedHarvest : p.key === "expected_birth_date" ? s.expectedBirth : p.key === "expected_butcher_date" ? s.expectedButcher : s.serviceDue;
}

function timeOf(t: Log) {
  return t.due_time ? t.due_time.slice(0, 5) : "";
}

function sortWork(rows: Log[]) {
  return [...rows].sort((a, b) => {
    const ta = timeOf(a) || "99:99";
    const tb = timeOf(b) || "99:99";
    return ta.localeCompare(tb) || a.title.localeCompare(b.title);
  });
}

// A4: Day / Week / Month calendar with one standard symbol set.
export function Calendar() {
  const { s, lang } = useT();
  const { user } = useUser();
  const users = useUsers();
  const navigate = useNavigate();
  const now = today();
  const canAdd = isManager(user);
  const [view, setView] = useState<CalView>(() => {
    try {
      const v = localStorage.getItem(VIEW_KEY);
      return v === "day" || v === "week" || v === "month" ? v : "month";
    } catch {
      return "month";
    }
  });
  const [cursor, setCursor] = useState(now);
  const [selected, setSelected] = useState<string | null>(null);
  const [formDate, setFormDate] = useState<string | null>(null);

  useEffect(() => {
    try {
      localStorage.setItem(VIEW_KEY, view);
    } catch {
      /* private mode: remember for this tab only */
    }
  }, [view]);

  const curDate = parseDay(cursor);
  const grid = useMemo(() => monthGrid(curDate.getFullYear(), curDate.getMonth()), [curDate.getFullYear(), curDate.getMonth()]);
  const week = useMemo(() => weekDays(cursor), [cursor]);
  // Below the month: today and tomorrow, or the picked day and the one after it.
  const pair = [selected ?? now, addDays(selected ?? now, 1)];
  const inGrid = grid.includes(pair[0]) && grid.includes(pair[1]);
  const from = view === "month" ? (inGrid || pair[0] > grid[0] ? grid[0] : pair[0]) : view === "week" ? week[0] : cursor;
  const to = view === "month" ? (inGrid || pair[1] < grid[41] ? grid[41] : pair[1]) : view === "week" ? week[6] : cursor;

  const tasks = useLoad(() => api<Log[]>(`/api/tasks?due_from=${from}&due_to=${to}&limit=1000`), [from, to], ["tasks"]);
  const done = useLoad(() => api<Log[]>(`/api/tasks?status=done&due_from=${from}&due_to=${to}&limit=1000`), [from, to], ["tasks"]);
  const assets = useLoad(() => api<Asset[]>("/api/assets?limit=1000"), [], ["asset"]);
  const planned = useMemo(() => plannedDates(assets.data ?? []), [assets.data]);
  const allTasks = useMemo(() => {
    const by = new Map<string, Log>();
    for (const t of [...(tasks.data ?? []), ...(done.data ?? [])]) by.set(t.id, t);
    return [...by.values()];
  }, [tasks.data, done.data]);

  const tasksOn = (d: string) => sortWork(allTasks.filter((t) => t.due_date === d));
  const plannedOn = (d: string) => planned.filter((p) => p.day === d);
  const day = selected ?? now;

  const [finish, setFinish] = useState<Log | null>(null);
  const [problem, setProblem] = useState<string>();
  const panel = useTaskPanel((t) => setFinish(t));
  const itemWord = (p: PlannedDate) => (lang === "th" && p.assetNameTh ? p.assetNameTh : p.assetName);
  const save = (id: string, due_date: string, due_time: string | null) =>
    api(`/api/tasks/${id}`, { method: "PATCH", body: { due_date, due_time } });
  // The job jumps at once; if the Hub says no, the real list comes back with the reason.
  const moveTask = async (t: Log, to: string, time?: string | null) => {
    const due_time = time === undefined ? t.due_time : time;
    if (to === t.due_date && (due_time ?? "").slice(0, 5) === timeOf(t)) return;
    setProblem(undefined);
    tasks.setData((tasks.data ?? []).map((x) => (x.id === t.id ? { ...x, due_date: to, due_time } : x)));
    try {
      await save(t.id, to, due_time);
      showUndoToast(`${t.title}: ${s.jobMoved.replace("{day}", `${fmtDate(to, lang)}${due_time ? ` ${due_time.slice(0, 5)}` : ""}`)}`, s.undo, async () => {
        try { await save(t.id, t.due_date!, t.due_time); } catch (x) { setProblem((x as Error).message); }
        emitLive("tasks");
      });
    } catch (x) {
      // The save failed and the reload below may fail too (Wi-Fi gone): put the day back
      // ourselves so the job does not sit on a day it was never moved to.
      tasks.setData((tasks.data ?? []).map((y) => (y.id === t.id ? { ...y, due_date: t.due_date, due_time: t.due_time } : y)));
      setProblem(`${t.title}: ${(x as Error).message}`);
    }
    emitLive("tasks");
  };
  const drag = useTaskDrag<Log>((t, to, time) => void moveTask(t, to, time));
  const grab = (t: Log) => (canAdd && t.status !== "done" ? drag.grab(t, t.title) : {});

  const userName = (id: string | null | undefined) => {
    if (!id) return "";
    const u = users.find((x) => x.id === id);
    return u ? personName(u.display_name, lang, u.nickname) : "";
  };
  const who = (t: Log) => userName(t.assignee_id) || (t.status === "done" ? userName(t.completed_by) : "") || s.anyone;

  const shift = (dir: number) => {
    if (view === "month") {
      const d = parseDay(cursor);
      setCursor(isoDay(new Date(d.getFullYear(), d.getMonth() + dir, 1)));
      setSelected(null);
    } else if (view === "week") {
      setCursor(addDays(cursor, dir * 7));
      setSelected(null);
    } else {
      setCursor(addDays(cursor, dir));
      setSelected(null);
    }
  };
  const goToday = () => {
    setCursor(today());
    setSelected(null);
  };
  const openDay = (d: string) => {
    setCursor(d);
    setSelected(d);
    setView("day");
  };

  const monthLabel = new Date(curDate.getFullYear(), curDate.getMonth(), 1).toLocaleDateString(
    lang === "th" ? "th-TH-u-ca-gregory" : "en-GB",
    { month: "long", year: "numeric" },
  );
  const longDay = (d: string) =>
    new Date(`${d}T00:00:00`).toLocaleDateString(lang === "th" ? "th-TH-u-ca-gregory" : "en-GB", {
      weekday: "long",
      day: "numeric",
      month: "long",
      year: "numeric",
    });
  const weekdays =
    lang === "th" ? ["จ.", "อ.", "พ.", "พฤ.", "ศ.", "ส.", "อา."] : ["Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"];
  const heading = view === "month" ? monthLabel : view === "week" ? `${fmtDate(week[0], lang)} – ${fmtDate(week[6], lang)}` : longDay(cursor);

  const monthSquares = (d: string) => {
    const ts = tasksOn(d);
    const all: Square[] = [
      ...ts.filter((t) => t.status !== "done").map((t) => ({ key: t.id, kind: workKind(t), text: t.title, task: t })),
      ...plannedOn(d).map((p) => ({ key: `${p.assetId}-${p.key}`, kind: PLANNED_KIND[p.key], text: itemWord(p), plan: p })),
      ...ts.filter((t) => t.status === "done").map((t) => ({ key: t.id, kind: workKind(t), text: t.title, task: t })),
    ];
    const shown = all.length > 4 ? all.slice(0, 3) : all;
    return { shown, more: all.length - shown.length, total: all.length, late: ts.some((t) => isLate(t, now)) };
  };

  const taskRow = (t: Log, showTime = true) => {
    const late = isLate(t, now);
    const state = t.status === "done" ? " done" : late ? " late" : "";
    return (
      <div key={t.id} className={`cal-row${state}`} style={{ borderLeft: `6px solid ${WORK_FILL[workKind(t)]}` }} {...grab(t)}
        role="button" tabIndex={0} onClick={() => panel.open(t)} onKeyDown={(e) => { if (e.key === "Enter") panel.open(t); }}>
        <WorkSymbol kind={workKind(t)} size={30} />
        {showTime && <span className="cal-time">{timeOf(t) || s.anyTime}</span>}
        <span className="cal-rowmain">
          <span className="cal-title" title={t.title}>{t.title}</span>
          <span className="cal-sub">
            {workWord(s, workKind(t))} · {who(t)}
            {late && <span className="cal-tag late">{s.lateMark}</span>}
            {t.status === "done" && <span className="cal-tag done">{s.doneMark}</span>}
          </span>
          {t.notes && <span className="cal-notes">{t.notes}</span>}
        </span>
      </div>
    );
  };

  const plannedRow = (p: PlannedDate) => (
    <div key={`${p.assetId}-${p.key}`} className="cal-row planned">
      <WorkSymbol kind={PLANNED_KIND[p.key]} size={30} dashed />
      <span className="cal-time">{plannedLabel(s, p)}</span>
      <span className="cal-rowmain">
        <Link className="cal-title" to={`/items/${p.assetId}`}>
          {lang === "th" && p.assetNameTh ? p.assetNameTh : p.assetName}
        </Link>
        <span className="cal-sub">{s.symbolPlanned}</span>
      </span>
    </div>
  );

  // One day as a column. While a job is dragged, the column shows the times it can go to.
  const dayColumn = (d: string, head: React.ReactNode) => {
    const ts = tasksOn(d);
    const ps = plannedOn(d);
    return (
      <div key={d} className={`cal-week-col${d === now ? " today" : ""}`} data-drop-day={d}>
        <button type="button" className="cal-week-head" onClick={() => openDay(d)} aria-label={`${s.calDay}: ${longDay(d)}`}>{head}</button>
        {ts.length === 0 && ps.length === 0 && <p className="muted small cal-empty">{s.nothingThisDay}</p>}
        {ts.map((t) => taskRow(t))}
        {ps.map(plannedRow)}
        {drag.item && (
          <div className="cal-slots">
            <div data-drop-day={d}>{s.sameTime}{timeOf(drag.item) ? ` · ${timeOf(drag.item)}` : ""}</div>
            {DROP_TIMES.map((h) => <div key={h} data-drop-day={d} data-drop-time={h}>{h}</div>)}
            <div data-drop-day={d} data-drop-time="">{s.anyTime}</div>
          </div>
        )}
      </div>
    );
  };

  const hourView = (d: string) => {
    const ts = tasksOn(d);
    const ps = plannedOn(d);
    const timed = ts.filter((t) => timeOf(t));
    const any = ts.filter((t) => !timeOf(t));
    const hourSet = new Set<number>();
    for (let h = 5; h <= 20; h++) hourSet.add(h);
    for (const t of timed) {
      const h = Number(timeOf(t).slice(0, 2));
      if (Number.isFinite(h)) hourSet.add(h);
    }
    const hours = [...hourSet].sort((a, b) => a - b);
    return (
      <>
        {canAdd && (
          <div className="cal-day-actions">
            <button type="button" className="btn" onClick={() => setFormDate(d)}>
              <Icon name="plus" /> {s.addWorkForDay}
            </button>
          </div>
        )}
        {drag.item && (
          <div className="cal-otherdays">
            {[-1, 1, 2, 3, 7].map((n) => addDays(d, n)).map((x) => <div key={x} data-drop-day={x}>{x === now ? s.today : x === addDays(now, 1) ? s.tomorrow : fmtDate(x, lang)}</div>)}
          </div>
        )}
        <div className="cal-hours">
          {hours.map((h) => {
            const rows = timed.filter((t) => Number(timeOf(t).slice(0, 2)) === h);
            return (
              <div key={h} className={`cal-hour-row${rows.length ? "" : " empty"}`} data-drop-day={d} data-drop-time={`${String(h).padStart(2, "0")}:00`}>
                <span className="cal-hour-label">{String(h).padStart(2, "0")}:00</span>
                <div className="cal-hour-body">
                  {rows.length === 0 ? <span className="cal-hour-empty" aria-hidden>·</span> : rows.map((t) => taskRow(t, false))}
                </div>
              </div>
            );
          })}
        </div>
        <h3 className="cal-anytitle">{s.anyTime}</h3>
        <div className="cal-daylist" data-drop-day={d} data-drop-time="">
          {any.length === 0 && ps.length === 0 && <p className="muted small">{timed.length > 0 ? "—" : s.nothingThisDay}</p>}
          {any.map((t) => taskRow(t, false))}
          {ps.map(plannedRow)}
        </div>
      </>
    );
  };

  return (
    <section>
      <header className="page-head">
        <h1>{s.calendar}</h1>
        <div className="actions cal-nav">
          <button type="button" className="btn secondary" onClick={() => shift(-1)} aria-label={s.calPrev}>
            <span aria-hidden>‹</span> {s.calPrev}
          </button>
          <button type="button" className="btn secondary" onClick={goToday}>
            {s.today}
          </button>
          <button type="button" className="btn secondary" onClick={() => shift(1)} aria-label={s.calNext}>
            {s.calNext} <span aria-hidden>›</span>
          </button>
        </div>
      </header>
      <div className="segmented cal-views" role="group" aria-label={s.calendar}>
        {(["day", "week", "month"] as CalView[]).map((v) => (
          <button
            key={v}
            type="button"
            className={view === v ? "on" : ""}
            aria-pressed={view === v}
            onClick={() => {
              if (view === "month" && selected) setCursor(selected);
              setView(v);
            }}
          >
            {v === "day" ? s.calDay : v === "week" ? s.calWeek : s.calMonth}
          </button>
        ))}
      </div>
      <div className="cal-titlebar">
        <h2>{heading}</h2>
      </div>

      {problem && <p className="error" role="alert">{problem}</p>}
      {view === "month" && (
        <>
          <div className="cal-head">
            {weekdays.map((w) => (
              <div key={w} className="muted small">{w}</div>
            ))}
          </div>
          <div className="cal-grid">
            {grid.map((d) => {
              const c = monthSquares(d);
              const other = d.slice(0, 7) !== cursor.slice(0, 7);
              const cls = ["cal-cell4", other ? "other" : "", d === now ? "today" : "", d === day ? "sel" : ""].filter(Boolean).join(" ");
              return (
                <div key={d} className={cls} data-drop-day={d} onClick={() => { setSelected(d); if (other) setCursor(d); }}>
                  <button type="button" className="cal-num4" aria-pressed={d === day} aria-label={`${longDay(d)} — ${c.total} ${s.workThisDay}`}>
                    {Number(d.slice(8))}{c.late && <b title={s.lateMark}>!</b>}
                  </button>
                  <div className="cal-quads">
                    {c.shown.map((q) => (
                      <button key={q.key} type="button" title={`${workWord(s, q.kind)}: ${q.text}`} aria-label={`${workWord(s, q.kind)}: ${q.text}`}
                        className={`cal-quad${q.task?.status === "done" ? " done" : ""}${q.plan ? " plan" : ""}`} style={{ "--fill": WORK_FILL[q.kind] } as React.CSSProperties}
                        {...(q.task ? grab(q.task) : {})}
                        onClick={(e) => { e.stopPropagation(); if (q.task) panel.open(q.task); else if (q.plan) navigate(`/items/${q.plan.assetId}`); }}>
                        <WorkIcon kind={q.kind} size={26} />
                        <span>{q.text}</span>
                      </button>
                    ))}
                    {c.more > 0 && <span className="cal-quad more"><b>+{c.more}</b></span>}
                  </div>
                </div>
              );
            })}
          </div>
          {canAdd && <p className="muted small">{s.dragHint}</p>}
          <div className="cal-pair">
            {pair.map((d) => dayColumn(d, <><b>{d === now ? s.today : d === addDays(now, 1) ? s.tomorrow : ""}</b> <span>{longDay(d)}</span></>))}
          </div>
        </>
      )}

      {view === "week" && (
        <div className="cal-week">
          {week.map((d) => dayColumn(d, <>
            <span>{new Date(`${d}T00:00:00`).toLocaleDateString(lang === "th" ? "th-TH-u-ca-gregory" : "en-GB", { weekday: "short" })}</span>
            <b>{Number(d.slice(8))}</b>
            {d === now && <em>{s.today}</em>}
          </>))}
        </div>
      )}

      {view === "day" && <div className="cal-day">{hourView(cursor)}</div>}

      {panel.panel}
      {finish && <CompleteDialog task={finish} onClose={() => { setFinish(null); emitLive("tasks"); }} />}
      {formDate && (
        <TaskForm
          kind="task"
          date={formDate}
          onClose={() => {
            setFormDate(null);
            tasks.reload();
            done.reload();
          }}
        />
      )}
    </section>
  );
}
