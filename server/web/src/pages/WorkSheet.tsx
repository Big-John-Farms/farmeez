import { Link } from "react-router";
import { api, download, today, type Log } from "../lib/api";
import { areaName, fmtDate, personName, useAreas, useLoad, useUsers } from "../lib/app";
import { useT } from "../lib/i18n";
import { WorkSymbol, workKind } from "../ui/workSymbols";

function jobRow(t: Log, done: boolean, area: string, lang: "en" | "th") {
  return (
    <div className={`sheet-row${done ? " done" : ""}`} key={t.id}>
      <span className={`sheet-tick${done ? " on" : ""}`} aria-hidden>{done ? "✓" : ""}</span>
      <span className="sheet-time">{t.due_time?.slice(0, 5) || ""}</span>
      <WorkSymbol kind={workKind(t)} size={22} />
      <span className="sheet-main">
        <span className="sheet-title">{t.title}</span>
        {area && <span className="sheet-sub">{area}</span>}
      </span>
      <span className="sheet-area">{t.status === "done" ? "" : fmtDate(t.due_date, lang)}</span>
    </div>
  );
}

/** A printable day sheet for one person (or Anyone): late, today, done today, with tick boxes. */
export function WorkSheet() {
  const { s, lang } = useT();
  const users = useUsers();
  const areas = useAreas();
  const params = new URLSearchParams(window.location.search);
  const person = params.get("person") || "anyone";
  const date = params.get("date") || today();
  const setup = useLoad(() => api<{ farm_name?: string }>("/api/setup"), [], []);
  const pending = useLoad(() => api<Log[]>(`/api/tasks?due_to=${date}&limit=1000`), [date], ["tasks"]);
  const done = useLoad(() => api<Log[]>(`/api/tasks?status=done&done_from=${date}&done_to=${date}&limit=500`), [date], ["tasks"]);
  const match = (t: Log) => person === "all" ? true : person === "anyone" ? t.assignee_id === null : t.assignee_id === person;
  const byTime = (a: Log, b: Log) => (a.due_time ?? "99:99").localeCompare(b.due_time ?? "99:99") || a.title.localeCompare(b.title);
  const late = (pending.data ?? []).filter((t) => match(t) && !!t.due_date && t.due_date < date).sort(byTime);
  const todayRows = (pending.data ?? []).filter((t) => match(t) && t.due_date === date).sort(byTime);
  const doneRows = (done.data ?? []).filter(match).sort(byTime);
  const user = person === "anyone" || person === "all" ? null : users.find((u) => u.id === person);
  const who = person === "all" ? s.allPeople : person === "anyone" ? s.anyone : personName(user?.display_name ?? "", lang, user?.nickname);

  return (
    <section className="work-sheet">
      <div className="work-sheet-tools no-print">
        <Link className="btn secondary" to="/tasks">{s.back} · {s.tasks}</Link>
        <button type="button" className="btn" onClick={() => window.print()}>{s.printDaySheet}</button>
        <button type="button" className="btn secondary"
                onClick={() => download(`/api/work-sheet.csv?start=${date}&end=${date}&person=${encodeURIComponent(person)}&lang=${lang}`, `work-sheet-${date}.csv`)}>
          {s.workSheetCsv}
        </button>
      </div>
      <header className="sheet-head">
        <h1>{setup.data?.farm_name || "Farmeez"}</h1>
        <h2>{s.workSheetTitle} · {fmtDate(date, lang)}</h2>
        <p>{s.workSheetPerson}: <b>{who}</b> · {s.workSheetDate}: <b>{fmtDate(date, lang)}</b></p>
      </header>
      {late.length === 0 && todayRows.length === 0 && doneRows.length === 0 && <p className="muted">{s.workSheetEmpty}</p>}
      {late.length > 0 && (
        <div className="sheet-section">
          <h3>{s.late} <span className="sheet-count">{late.length}</span></h3>
          {late.map((t) => jobRow(t, false, areaName(areas, t.area_id, lang), lang))}
        </div>
      )}
      {todayRows.length > 0 && (
        <div className="sheet-section">
          <h3>{s.today} <span className="sheet-count">{todayRows.length}</span></h3>
          {todayRows.map((t) => jobRow(t, false, areaName(areas, t.area_id, lang), lang))}
        </div>
      )}
      {doneRows.length > 0 && (
        <div className="sheet-section sheet-done">
          <h3>{s.doneToday} <span className="sheet-count">{doneRows.length}</span></h3>
          {doneRows.map((t) => jobRow(t, true, areaName(areas, t.area_id, lang), lang))}
        </div>
      )}
    </section>
  );
}
