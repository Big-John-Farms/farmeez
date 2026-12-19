import { Chart, type ChartConfiguration, registerables } from "chart.js";
import { useEffect, useRef, useState } from "react";
import { api, type Alert, type Device, type Latest, type Threshold } from "../lib/api";
import { fmtDateTime, isManager, useLoad, useUser } from "../lib/app";
import { useT, type Strings } from "../lib/i18n";

const pointName = (s: Strings, point: string) => s.points[point] ?? point;

// On/off points arrive as 1 or 0. Keep in step with "kind": "state" in the API.
const STATE_POINTS = new Set(["grid_on", "pump1_on", "pump2_on", "aerator_on", "feeder_on"]);

function alertText(s: Strings, a: Alert) {
  if (a.point === "offline") return `${a.device_serial} ${s.deviceOffline}`;
  if (STATE_POINTS.has(a.point)) return `${pointName(s, a.point)}: ${a.value ? s.stateOn : s.stateOff} (${a.device_serial})`;
  const low = a.min_value != null && a.value != null && a.value < a.min_value;
  const bound = low ? `${s.alertBelow} ${a.min_value}` : `${s.alertAbove} ${a.max_value}`;
  return `${pointName(s, a.point)} ${a.value ?? ""} ${bound} (${a.device_serial})`;
}

Chart.register(...registerables);

export function Sensors() {
  const { s, lang } = useT();
  const { user } = useUser();
  const latest = useLoad(() => api<Latest[]>("/api/sensors/latest"), [], ["reading"]);
  const alerts = useLoad(() => api<Alert[]>("/api/alerts"), [], ["alert"]);
  const devices = useLoad(() => api<Device[]>("/api/devices"), [], ["reading", "alert"]);
  const [sel, setSel] = useState<{ serial: string; point: string } | null>(null);
  const [hours, setHours] = useState(24);

  const bySerial = new Map<string, Latest[]>();
  for (const r of latest.data ?? []) bySerial.set(r.serial, [...(bySerial.get(r.serial) ?? []), r]);

  return (
    <section>
      <h1>{s.sensors}</h1>
      <h2>{s.alerts}</h2>
      {(alerts.data ?? []).length === 0 && <p className="muted">{s.noAlerts}</p>}
      {(alerts.data ?? []).map((a) => (
        <article key={a.id} className={`card alert ${a.severity}`}>
          <div>
            <div>{alertText(s, a)}</div>
            <div className="muted small">{fmtDateTime(a.triggered_at, lang)}</div>
          </div>
          <div className="actions">
            {!a.acknowledged_at && (
              <button className="btn secondary" onClick={() => api(`/api/alerts/${a.id}/acknowledge`, { body: {} }).then(alerts.reload)}>
                {s.acknowledge}
              </button>
            )}
            <button className="btn secondary" onClick={() => api(`/api/alerts/${a.id}/resolve`, { body: {} }).then(alerts.reload)}>
              {s.resolve}
            </button>
          </div>
        </article>
      ))}
      <h2>{s.latest}</h2>
      {[...bySerial.entries()].map(([serial, rows]) => {
        const dev = devices.data?.find((d) => d.serial === serial);
        return (
          <div key={serial} className="device">
            <div className="device-head">
              <strong>{dev?.name || serial}</strong>
              <span className={dev?.online ? "pill ok" : "pill bad"}>{dev?.online ? s.online : s.offline}</span>
            </div>
            <div className="tiles">
              {rows.map((r) => (
                <button
                  key={r.point}
                  className={`tile ${sel?.serial === serial && sel.point === r.point ? "on" : ""}`}
                  onClick={() => setSel({ serial, point: r.point })}
                >
                  <span className="muted small">{pointName(s, r.point)}</span>
                  <span className="value">
                    {r.kind === "state" ? (r.value ? s.stateOn : s.stateOff) : r.value.toFixed(Math.abs(r.value) < 20 ? 2 : 0)}{" "}
                    <small>{r.unit ?? ""}</small>
                  </span>
                </button>
              ))}
            </div>
          </div>
        );
      })}
      {sel && (
        <>
          <div className="segmented">
            {[
              [24, s.hours24],
              [24 * 7, s.days7],
              [24 * 30, s.days30],
            ].map(([h, label]) => (
              <button key={h} className={hours === h ? "on" : ""} onClick={() => setHours(h as number)}>
                {label}
              </button>
            ))}
          </div>
          <HistoryChart serial={sel.serial} point={sel.point} hours={hours} />
        </>
      )}
      {isManager(user) && <Thresholds devices={devices.data ?? []} />}
    </section>
  );
}

function HistoryChart({ serial, point, hours }: { serial: string; point: string; hours: number }) {
  const canvas = useRef<HTMLCanvasElement>(null);
  const { data } = useLoad(
    () => api<{ t: string; v: number }[]>(`/api/sensors/history?serial=${encodeURIComponent(serial)}&point=${encodeURIComponent(point)}&hours=${hours}`),
    [serial, point, hours],
    ["reading"],
  );
  useEffect(() => {
    if (!canvas.current || !data) return;
    const cfg: ChartConfiguration<"line"> = {
      type: "line",
      data: {
        labels: data.map((d) => new Date(d.t).toLocaleString([], { month: "short", day: "numeric", hour: "2-digit", minute: "2-digit" })),
        datasets: [{ label: point, data: data.map((d) => d.v), borderColor: "#2f6b3a", pointRadius: data.length < 30 ? 3 : 0, tension: 0.25 }],
      },
      options: { animation: false, responsive: true, plugins: { legend: { display: false } }, scales: { x: { ticks: { maxTicksLimit: 6 } } } },
    };
    const chart = new Chart(canvas.current, cfg);
    return () => chart.destroy();
  }, [data, point]);
  return (
    <div className="chart">
      <canvas ref={canvas} />
    </div>
  );
}

function Thresholds({ devices }: { devices: Device[] }) {
  const { s } = useT();
  const { data, reload } = useLoad(() => api<Threshold[]>("/api/thresholds"), [], []);
  const [msg, setMsg] = useState<string>();
  const rows = devices.flatMap((d) => d.points.map((p) => ({ serial: d.serial, point: p })));
  if (!rows.length) return null;
  return (
    <>
      <h2>{s.thresholds}</h2>
      <table className="table">
        <thead>
          <tr>
            <th />
            <th>{s.min}</th>
            <th>{s.max}</th>
            <th />
          </tr>
        </thead>
        <tbody>
          {rows.map((r) => {
            const t = data?.find((x) => x.device_serial === r.serial && x.point === r.point);
            return (
              <ThresholdRow
                key={`${r.serial}/${r.point}/${t?.id ?? "new"}`}
                serial={r.serial}
                point={r.point}
                t={t}
                onSaved={() => {
                  setMsg(s.saved);
                  reload();
                }}
              />
            );
          })}
        </tbody>
      </table>
      {msg && <p className="muted">{msg}</p>}
    </>
  );
}

function ThresholdRow({ serial, point, t, onSaved }: { serial: string; point: string; t?: Threshold; onSaved: () => void }) {
  const { s } = useT();
  const [min, setMin] = useState(t?.min_value?.toString() ?? "");
  const [max, setMax] = useState(t?.max_value?.toString() ?? "");
  const [critical, setCritical] = useState(t?.severity === "critical");
  return (
    <tr>
      <td className="small">
        {serial} · {pointName(s, point)}
      </td>
      {STATE_POINTS.has(point) ? (
        <td colSpan={2}>
          <select
            aria-label={pointName(s, point)}
            value={min !== "" ? "off" : max !== "" ? "on" : ""}
            onChange={(e) => {
              setMin(e.target.value === "off" ? "1" : "");
              setMax(e.target.value === "on" ? "0" : "");
            }}
          >
            <option value="">{s.noAlert}</option>
            <option value="off">{s.alertWhenOff}</option>
            <option value="on">{s.alertWhenOn}</option>
          </select>
        </td>
      ) : (
        <>
          <td>
            <input inputMode="decimal" value={min} onChange={(e) => setMin(e.target.value)} />
          </td>
          <td>
            <input inputMode="decimal" value={max} onChange={(e) => setMax(e.target.value)} />
          </td>
        </>
      )}
      <td>
        <div className="cell-actions">
          <label className="inline small">
            <input type="checkbox" checked={critical} onChange={(e) => setCritical(e.target.checked)} />!
          </label>
          <button
            className="btn secondary small"
            onClick={() =>
              api("/api/thresholds", {
                method: "PUT",
                body: {
                  device_serial: serial,
                  point,
                  min_value: min === "" ? null : Number(min),
                  max_value: max === "" ? null : Number(max),
                  severity: critical ? "critical" : "warning",
                },
              }).then(onSaved)
            }
          >
            {s.save}
          </button>
        </div>
      </td>
    </tr>
  );
}
