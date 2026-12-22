// Critical alarms, on every page: the whole screen until somebody says "I'm going",
// then a red bar that stays until the reading is good again.
import { useEffect, useRef, useState } from "react";
import { Link } from "react-router";
import { api, type Alert, type Device } from "../lib/api";
import { alertView } from "../lib/alerts";
import { unlockSound, useAlarmSound } from "../lib/alarmSound";
import { areaName, personName, useAreas, useLoad, useUsers } from "../lib/app";
import { useT } from "../lib/i18n";
import { Icon } from "./index";

// Oxygen first, then what has been waiting longest.
const order = (a: Alert) => (a.point === "do_mg_l" ? 0 : a.point.startsWith("do_") ? 1 : 2);

export function AlarmBar() {
  const { s, lang } = useT();
  const users = useUsers();
  const areas = useAreas();
  const alerts = useLoad(() => api<Alert[]>("/api/alerts?limit=500"), [], ["alert"]);
  const devices = useLoad(() => api<Device[]>("/api/devices"), [], ["alert"]);
  const [quietUntil, setQuietUntil] = useState(0);
  const [failed, setFailed] = useState(false);
  const [, tick] = useState(0);
  const box = useRef<HTMLDivElement>(null);
  // Live messages can be lost, and an answer runs out after 10 minutes: look again every 15 seconds.
  const reload = useRef(alerts.reload);
  reload.current = alerts.reload;
  useEffect(() => {
    const timer = window.setInterval(() => { reload.current(); tick((n) => n + 1); }, 15_000);
    return () => window.clearInterval(timer);
  }, []);

  const critical = (alerts.data ?? [])
    .filter((a) => a.severity === "critical" && !a.resolved_at)
    .sort((a, b) => order(a) - order(b) || a.triggered_at.localeCompare(b.triggered_at));
  const ringing = critical.filter((a) => a.rings);
  const open = ringing.length > 0 && Date.now() > quietUntil;
  const blocked = useAlarmSound(open);
  useEffect(() => {
    if (!open) return;
    // Focus the alarm, not its button: somebody typing must not answer it by accident.
    box.current?.focus();
    const title = document.title;
    let on = false;
    const flash = window.setInterval(() => { on = !on; document.title = on ? `🔴 ${s.alarmUrgent}` : title; }, 1000);
    return () => { window.clearInterval(flash); document.title = title; };
  }, [open, s.alarmUrgent]);

  const who = (id: string | null | undefined) => {
    const u = users.find((x) => x.id === id);
    return u ? personName(u.display_name, lang, u.nickname) : s.alarmSomebody;
  };
  const time = (iso: string) => new Date(iso).toLocaleTimeString(lang === "th" ? "th-TH-u-ca-gregory" : "en-GB", { hour: "2-digit", minute: "2-digit" });
  const view = (a: Alert) => {
    const v = alertView(s, lang, a, [], devices.data ?? []);
    const dev = devices.data?.find((d) => d.serial === a.device_serial);
    return { title: v.title, sub: [v.sub, areaName(areas, dev?.area_id ?? null, lang) || (dev?.name ? "" : a.device_serial)].filter(Boolean).join(" · ") };
  };
  const state = (a: Alert) =>
    a.state === "handled_waiting" && a.handled_at ? s.alarmHandled.replace("{who}", who(a.handled_by)).replace("{time}", time(a.handled_at))
      : !a.rings && a.acknowledged_at ? s.alarmOnWay.replace("{who}", who(a.acknowledged_by)).replace("{time}", time(a.acknowledged_at))
        : s.alarmNoOne;
  const going = async (a: Alert) => {
    setFailed(false);
    try { await api(`/api/alerts/${a.id}/acknowledge`, { body: {} }); } catch { setFailed(true); }
    alerts.reload();
  };

  return (
    <>
      {alerts.error && <div className="alarm-bar" role="alert"><Icon name="alert" size={26} /><strong>{s.alarmCannotCheck}</strong></div>}
      {critical.map((a) => {
        const v = view(a);
        return (
          <Link key={a.id} to="/sensors" className={`alarm-bar${a.rings ? " ringing" : ""}`}>
            <Icon name="alert" size={28} />
            <span className="alarm-bar-text"><strong>{v.title}</strong><span>{v.sub}</span></span>
            <span className="alarm-bar-state">{state(a)}</span>
          </Link>
        );
      })}
      {open && (
        <div className="alarm-screen" role="alertdialog" aria-modal="true" aria-label={s.alarmUrgent} tabIndex={-1} ref={box}>
          <div className="alarm-inner">
            <p className="alarm-urgent"><Icon name="alert" size={48} /> {s.alarmUrgent}</p>
            {blocked && <button type="button" className="alarm-sound" onClick={() => void unlockSound()}>{s.alarmSoundOff}</button>}
            {failed && <p className="alarm-failed" role="status">{s.alarmFailed}</p>}
            {ringing.map((a) => {
              const v = view(a);
              return (
                <article key={a.id} className="alarm-one">
                  <h2>{v.title}</h2>
                  <p className="alarm-where">{v.sub}</p>
                  <p className="alarm-since">{s.alarmSince.replace("{n}", String(Math.max(0, Math.floor((Date.now() - Date.parse(a.triggered_at)) / 60000))))}</p>
                  {a.first_step && <p className="alarm-do"><b>{s.alarmDoNow}</b> {a.first_step[lang]}</p>}
                  <button type="button" className="alarm-go" onClick={() => void going(a)}>{s.alarmGoing}</button>
                </article>
              );
            })}
            <button type="button" className="alarm-quiet" onClick={() => setQuietUntil(Date.now() + 120_000)}>{s.alarmQuiet}</button>
          </div>
        </div>
      )}
    </>
  );
}
