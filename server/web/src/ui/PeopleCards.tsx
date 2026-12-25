// The people of the farm at a glance: their work, their phone and what to do about it.
import { useMemo, useState, type ReactNode } from "react";
import { api, today, type Log, type User } from "../lib/api";
import { addDays, weekDays } from "../lib/calendar";
import { fmtDate, fmtDateTime, personInitial, personName, useLoad, useUser } from "../lib/app";
import { useT } from "../lib/i18n";
import { PhonePanel, type SyncDevice } from "./PhonePanel";
import { useTaskPanel } from "./TaskPanel";
import { WorkSymbol, workKind } from "./workSymbols";

export type PersonFact = { label: string; value: ReactNode; bad?: boolean };

export function PeopleCards({ people, facts, actions }: {
  people: User[];
  /** More facts from an extension. */
  facts?: (p: User) => PersonFact[];
  actions?: (p: User) => ReactNode;
}) {
  const { s, lang } = useT();
  const { user } = useUser();
  const now = today();
  const monday = weekDays(now)[0];
  const devices = useLoad(() => api<SyncDevice[]>("/api/pair/devices"), [], []);
  const open = useLoad(() => api<Log[]>(`/api/tasks?due_to=${addDays(now, 60)}&limit=1000`), [], ["tasks", "log"]);
  const done = useLoad(() => api<Log[]>(`/api/tasks?status=done&done_from=${monday}&limit=1000`), [], ["tasks", "log"]);
  const [phoneOf, setPhoneOf] = useState<User | null>(null);
  const task = useTaskPanel();
  const rows = useMemo(() => people.map((p) => {
    const mine = (open.data ?? []).filter((t) => t.assignee_id === p.id && t.status !== "done")
      .sort((a, b) => `${a.due_date}${a.due_time ?? "99"}`.localeCompare(`${b.due_date}${b.due_time ?? "99"}`));
    const phones = (devices.data ?? []).filter((d) => d.user_id === p.id && !d.revoked_at && d.platform !== "tv");
    const finished = (done.data ?? []).filter((t) => (t.completed_by ?? t.assignee_id) === p.id);
    const seen = [...phones.map((d) => d.last_seen_at), ...finished.map((t) => t.completed_at)].filter((x): x is string => !!x)
      .sort((a, b) => Date.parse(b) - Date.parse(a))[0];
    return { p, mine, phones, finished, seen, late: mine.filter((t) => t.due_date! < now).length, todays: mine.filter((t) => t.due_date === now).length };
  }).sort((a, b) => Number(b.p.active) - Number(a.p.active)), [people, open.data, done.data, devices.data, now]);
  const loading = !open.data || !done.data;
  // "not loaded" and "could not load" are not "none": the phone button and the
  // empty job line wait for a real answer.
  const tasksReady = !loading && !open.error && !done.error;
  const devicesReady = devices.data !== null && !devices.error;
  return (
    <>
      <ul className="people-grid">
        {rows.map(({ p, mine, phones, finished, seen, late, todays }) => {
          const list: PersonFact[] = [
            { label: s.today, value: loading ? "…" : todays },
            { label: s.lateMark, value: loading ? "…" : late, bad: late > 0 },
            { label: s.doneThisWeek, value: loading ? "…" : finished.length },
            ...(facts?.(p) ?? []),
          ];
          return (
            <li key={p.id} className={`card person-card${p.active ? "" : " off"}`}>
              <div className="person-top">
                <span className="avatar">{personInitial(p.display_name, p.nickname)}</span>
                <span className="person-name">
                  <b>{personName(p.display_name, lang, p.nickname)}</b>
                  <small>{[s[p.role], p.nickname && p.nickname !== p.display_name ? personName(p.display_name, lang, p.nickname) : "", p.active ? "" : s.inactive].filter(Boolean).join(" · ")}</small>
                </span>
                {p.active && devicesReady && (
                  <button type="button" className={`btn small${phones.length ? " secondary" : ""}`} onClick={() => setPhoneOf(p)}>
                    {phones.length ? `✓ ${s.phone}${phones.length > 1 ? ` × ${phones.length}` : ""}` : `+ ${s.phone}`}
                  </button>
                )}
              </div>
              <dl className="person-facts">
                {list.map((f) => <div key={f.label} className={f.bad ? "bad" : ""}><dt>{f.label}</dt><dd>{f.value}</dd></div>)}
              </dl>
              {mine.length > 0 ? (
                <div className="person-jobs">
                  {mine.slice(0, 3).map((t) => (
                    <button key={t.id} type="button" onClick={() => task.open(t)}>
                      <WorkSymbol kind={workKind(t)} size={24} />
                      <span>{t.title}</span>
                      <b className={t.due_date! < now ? "bad" : ""}>{t.due_date === now ? (t.due_time?.slice(0, 5) ?? s.today) : fmtDate(t.due_date, lang)}</b>
                    </button>
                  ))}
                </div>
              ) : tasksReady && <p className="muted small">{s.nothingNext}</p>}
              <div className="person-foot">
                <small className="muted">{seen ? `${s.lastSeen}: ${fmtDateTime(seen, lang)}` : ""}{p.id === user?.id ? (seen ? ` · ${s.pairMe}` : s.pairMe) : ""}</small>
                {actions?.(p)}
              </div>
            </li>
          );
        })}
      </ul>
      {phoneOf && <PhonePanel person={phoneOf} devices={devices.data ?? []} devicesLoaded={devicesReady} onClose={() => setPhoneOf(null)} onChanged={devices.reload} />}
      {task.panel}
    </>
  );
}
