import { Chart, type ChartConfiguration, registerables } from "chart.js";
import { Activity, BatteryCharging, Droplets, FlaskConical, Gauge, Power, Sprout, Sun, Thermometer, Waves, Wind, type LucideIcon } from "lucide-react";
import { useEffect, useRef, useState } from "react";
import { api, fetchAllAssets, type Alert, type Asset, type Device, type Latest, type SensorLogin, type Threshold } from "../lib/api";
import { SAFE_MIN, alertView } from "../lib/alerts";
import { areaName, fmtDateTime, isManager, personName, useAreas, useLoad, useUser, useUsers } from "../lib/app";
import { useT, type Strings } from "../lib/i18n";
import { unitLabel } from "../lib/values";
import { Chip, Icon, SidePanel } from "../ui";
import { AlertDialog } from "../ui/AlertDialog";

Chart.register(...registerables);

const POINT_ORDER = ["temp1_c", "ph", "do_mg_l", "pump_on", "flow_lpm", "temp2_c", "humidity_pct", "soil_moisture", "tank_level_pct", "solar_battery_pct", "solar_watts"];
const POINT_ICONS: Record<string, LucideIcon> = {
  temp1_c: Thermometer, temp2_c: Thermometer, ph: FlaskConical, do_mg_l: Wind,
  humidity_pct: Droplets, soil_moisture: Sprout, tank_level_pct: Waves,
  pump_on: Power, flow_lpm: Gauge, solar_battery_pct: BatteryCharging, solar_watts: Sun,
  tds_ppm: FlaskConical, ec_us_cm: FlaskConical,
};
const POINT_FAMILY: Record<string, string> = {
  temp1_c: "temp", temp2_c: "temp", ph: "water", do_mg_l: "water", flow_lpm: "water",
  tank_level_pct: "water", humidity_pct: "air", soil_moisture: "soil", pump_on: "power",
  solar_battery_pct: "solar", solar_watts: "solar", tds_ppm: "water", ec_us_cm: "water",
};
const MARK: Record<string, string> = { good: "✓", watch: "!", bad: "✕", nosignal: "?" };

type SensorStatus = "good" | "watch" | "bad" | "nosignal";

function PointSymbol({ point }: { point: string }) {
  const C = POINT_ICONS[point] ?? Activity;
  return (
    <span className={`sensor-sym fam-${POINT_FAMILY[point] ?? "other"}`} aria-hidden>
      <C size={26} strokeWidth={2} />
    </span>
  );
}

const pointWord = (s: Strings, point: string) => s.points[point] ?? point.replace(/_/g, " ");

function formatValue(row: Latest, s: Strings, lang: string): string {
  if (row.point === "pump_on") return row.value >= 0.5 ? s.sensorPumpOn : s.sensorPumpOff;
  const dec = row.point === "ph" || row.point === "do_mg_l" ? 2
    : ["temp1_c", "temp2_c", "flow_lpm"].includes(row.point) ? 1 : 0;
  const num = Number(row.value).toFixed(dec);
  return row.unit ? `${num} ${unitLabel(row.unit, lang)}` : num;
}

function isStale(row: Latest, device: Device | undefined, now: number): boolean {
  if (device && device.online === false) return true;
  const age = Math.max(0, (now - new Date(row.recorded_at).getTime()) / 1000);
  const expected = row.interval_s && row.interval_s > 0 ? row.interval_s : 300;
  return age > Math.max(10, expected * 2);
}

function statusOf(row: Latest, threshold: Threshold | undefined, stale: boolean): SensorStatus {
  if (stale) return "nosignal";
  if (threshold && threshold.enabled !== false) {
    const low = threshold.min_value != null && row.value < threshold.min_value;
    const high = threshold.max_value != null && row.value > threshold.max_value;
    if (low || high) return threshold.severity === "critical" ? "bad" : "watch";
  }
  return "good";
}

/** What the Hub really uses: the farm's limit, or the built-in oxygen limit. Oxygen is always critical. */
function withSafeLimit(t: Threshold | undefined, serial: string, point: string): Threshold | undefined {
  const safe = SAFE_MIN[point];
  if (safe === undefined || t?.enabled === false) return t;
  return { id: 0, device_serial: serial, point, max_value: null, enabled: true, ...t, min_value: t?.min_value ?? safe, severity: "critical" };
}

function statusWord(s: Strings, st: SensorStatus): string {
  return st === "nosignal" ? s.sensorNoSignal : st === "bad" ? s.sensorBad : st === "watch" ? s.sensorWatch : s.sensorGood;
}

function limitsText(s: Strings, threshold: Threshold | undefined, unit: string | null, lang: string): string {
  if (!threshold || threshold.enabled === false || (threshold.min_value == null && threshold.max_value == null)) return s.sensorNoLimits;
  const parts: string[] = [];
  const u = unit ? ` ${unitLabel(unit, lang)}` : "";
  if (threshold.min_value != null) parts.push(s.sensorTooLowBelow.replace("{v}", `${threshold.min_value}${u}`));
  if (threshold.max_value != null) parts.push(s.sensorTooHighAbove.replace("{v}", `${threshold.max_value}${u}`));
  return parts.join(" · ");
}

function updatedText(s: Strings, iso: string, now: number): string {
  const sec = Math.max(0, Math.floor((now - new Date(iso).getTime()) / 1000));
  if (sec < 60) return s.sensorUpdatedNow;
  const min = Math.floor(sec / 60);
  if (min < 60) return s.sensorUpdatedMin.replace("{n}", String(min));
  const h = Math.floor(min / 60);
  if (h < 24) return s.sensorUpdatedHour.replace("{n}", String(h));
  return s.sensorUpdatedDay.replace("{n}", String(Math.floor(h / 24)));
}

function Sparkline({ serial, point, stamp }: { serial: string; point: string; stamp: string }) {
  const { data } = useLoad(
    () => api<{ t: string; v: number }[]>(`/api/sensors/history?serial=${encodeURIComponent(serial)}&point=${encodeURIComponent(point)}&hours=24`),
    [serial, point, stamp],
    [],
  );
  const pts = data ?? [];
  if (pts.length < 2) return <span className="sensor-spark empty" aria-hidden />;
  const vals = pts.map((p) => p.v);
  const min = Math.min(...vals), max = Math.max(...vals);
  const range = max - min || 1;
  const w = 180, h = 36;
  const poly = pts.map((p, i) => `${(i / (pts.length - 1) * w).toFixed(1)},${(h - 2 - (p.v - min) / range * (h - 4)).toFixed(1)}`).join(" ");
  return (
    <svg className="sensor-spark" viewBox={`0 0 ${w} ${h}`} role="img" aria-label="24 hour line" preserveAspectRatio="none">
      <polyline points={poly} fill="none" stroke="currentColor" strokeWidth="2" vectorEffect="non-scaling-stroke" />
    </svg>
  );
}

export function Sensors() {
  const { s, lang } = useT();
  const { user } = useUser();
  const latest = useLoad(() => api<Latest[]>("/api/sensors/latest"), [], ["reading"]);
  const alerts = useLoad(() => api<Alert[]>("/api/alerts"), [], ["alert"]);
  const assets = useLoad(() => fetchAllAssets(), [], ["asset"]);
  const devices = useLoad(() => api<Device[]>("/api/devices"), [], ["reading", "alert"]);
  const thresholds = useLoad(() => api<Threshold[]>("/api/thresholds"), [], []);
  const areas = useAreas();
  const [sel, setSel] = useState<{ serial: string; point: string } | null>(null);
  const now = Date.now();
  const deviceBy = new Map((devices.data ?? []).map((d) => [d.serial, d]));
  const thresholdFor = (serial: string, point: string) =>
    withSafeLimit((thresholds.data ?? []).find((t) => t.device_serial === serial && t.point === point), serial, point);
  const groups = new Map<string, { areaId: string | null; rows: Latest[] }>();
  for (const row of latest.data ?? []) {
    const dev = deviceBy.get(row.serial);
    const key = dev?.area_id ?? "";
    const g = groups.get(key) ?? { areaId: dev?.area_id ?? null, rows: [] };
    g.rows.push(row);
    groups.set(key, g);
  }
  const groupList = [...groups.values()].map((g) => ({
    ...g,
    rows: [...g.rows].sort((a, b) => {
      const ai = POINT_ORDER.indexOf(a.point), bi = POINT_ORDER.indexOf(b.point);
      return (ai < 0 ? 99 : ai) - (bi < 0 ? 99 : bi) || a.point.localeCompare(b.point);
    }),
  })).sort((a, b) => (areaName(areas, a.areaId, lang) || s.sensorNoPlace).localeCompare(areaName(areas, b.areaId, lang) || s.sensorNoPlace));
  const selectedRow = sel ? (latest.data ?? []).find((r) => r.serial === sel.serial && r.point === sel.point) : null;
  const selectedDevice = sel ? deviceBy.get(sel.serial) : undefined;
  const selectedThreshold = sel ? thresholdFor(sel.serial, sel.point) : undefined;
  const manager = isManager(user);

  return (
    <section>
      <h1>{s.sensors}</h1>
      <AlertsSection alerts={alerts.data ?? []} assets={assets.data ?? []} devices={devices.data ?? []} reload={alerts.reload} />
      {latest.data && latest.data.length === 0 && <p className="muted">{s.sensorNoSensors}</p>}
      {groupList.map((g) => {
        const place = areaName(areas, g.areaId, lang) || s.sensorNoPlace;
        return (
          <div className="sensor-place" key={g.areaId ?? "none"}>
            <h2>{place}</h2>
            <div className="sensor-grid">
              {g.rows.map((row) => {
                const dev = deviceBy.get(row.serial);
                const threshold = thresholdFor(row.serial, row.point);
                const stale = isStale(row, dev, now);
                const status = statusOf(row, threshold, stale);
                return (
                  <button type="button" key={`${row.serial}/${row.point}`}
                          className={`sensor-card st-${status}`}
                          onClick={() => setSel({ serial: row.serial, point: row.point })}
                          aria-label={`${pointWord(s, row.point)} — ${statusWord(s, status)}`}>
                    <span className="sensor-top">
                      <PointSymbol point={row.point} />
                      <span className="sensor-headtext">
                        <span className="sensor-name">{pointWord(s, row.point)}</span>
                        {dev?.name && <span className="sensor-device">{dev.name}</span>}
                      </span>
                    </span>
                    <span className="sensor-value">{formatValue(row, s, lang)}</span>
                    <span className={`sensor-status st-${status}`}>
                      <b className="sensor-mark" aria-hidden>{MARK[status]}</b> {statusWord(s, status)}
                    </span>
                    <Sparkline serial={row.serial} point={row.point} stamp={row.recorded_at} />
                    {stale
                      ? <span className="sensor-nosignal">{s.sensorNoSignalSince.replace("{t}", fmtDateTime(row.recorded_at, lang))}</span>
                      : <span className="sensor-updated">{updatedText(s, row.recorded_at, now)}</span>}
                    <span className="sensor-limits">{limitsText(s, threshold, row.unit, lang)}</span>
                  </button>
                );
              })}
            </div>
          </div>
        );
      })}
      {sel && selectedRow && (
        <SensorPanel key={`${sel.serial}/${sel.point}`} row={selectedRow} device={selectedDevice}
                     threshold={selectedThreshold} areas={areas} manager={manager}
                     onClose={() => setSel(null)}
                     onChanged={() => { thresholds.reload(); devices.reload(); }} />
      )}
    </section>
  );
}

function SensorPanel({ row, device, threshold, areas, manager, onClose, onChanged }: {
  row: Latest; device: Device | undefined; threshold: Threshold | undefined;
  areas: ReturnType<typeof useAreas>; manager: boolean; onClose: () => void; onChanged: () => void;
}) {
  const { s, lang } = useT();
  const [hours, setHours] = useState(24);
  const [min, setMin] = useState(threshold?.min_value?.toString() ?? "");
  const [max, setMax] = useState(threshold?.max_value?.toString() ?? "");
  const [severity, setSeverity] = useState<"warning" | "critical">(threshold?.severity ?? "warning");
  const [limitMsg, setLimitMsg] = useState<string>();
  const [name, setName] = useState(device?.name ?? "");
  const [areaId, setAreaId] = useState(device?.area_id ?? "");
  const [devMsg, setDevMsg] = useState<string>();
  const [err, setErr] = useState<string>();
  const now = Date.now();
  const stale = isStale(row, device, now);
  const status = statusOf(row, threshold, stale);
  const devName = device?.name || s.sensorNoPlace;

  async function saveLimits(e: React.FormEvent) {
    e.preventDefault();
    setErr(undefined); setLimitMsg(undefined);
    try {
      await api("/api/thresholds", {
        method: "PUT",
        body: {
          device_serial: row.serial, point: row.point,
          min_value: min.trim() === "" ? null : Number(min),
          max_value: max.trim() === "" ? null : Number(max),
          severity,
          enabled: min.trim() !== "" || max.trim() !== "",
        },
      });
      setLimitMsg(s.sensorLimitsSaved);
      onChanged();
    } catch (x) { setErr((x as Error).message); }
  }

  async function saveDevice(e: React.FormEvent) {
    e.preventDefault();
    setErr(undefined); setDevMsg(undefined);
    try {
      await api(`/api/devices/${encodeURIComponent(row.serial)}`, {
        method: "PATCH",
        body: { name: name.trim() || null, area_id: areaId || null },
      });
      setDevMsg(s.sensorDeviceSaved);
      onChanged();
    } catch (x) { setErr((x as Error).message); }
  }

  return (
    <SidePanel title={`${pointWord(s, row.point)} · ${devName}`} onClose={onClose}>
      <div className="sensor-detail">
        <div className="sensor-detail-head">
          <PointSymbol point={row.point} />
          <div>
            <div className="sensor-big">{formatValue(row, s, lang)}</div>
            <div className={`sensor-status st-${status}`}>
              <b className="sensor-mark" aria-hidden>{MARK[status]}</b> {statusWord(s, status)}
            </div>
            <div className="muted small">
              {stale ? s.sensorNoSignalSince.replace("{t}", fmtDateTime(row.recorded_at, lang)) : updatedText(s, row.recorded_at, now)}
            </div>
            <div className="muted small">{limitsText(s, threshold, row.unit, lang)}</div>
          </div>
        </div>
        <div className="segmented">
          {([[24, s.sensorChart24], [24 * 7, s.sensorChart7], [24 * 30, s.sensorChart30]] as [number, string][]).map(([h, label]) => (
            <button key={h} type="button" className={hours === h ? "on" : ""} onClick={() => setHours(h)}>{label}</button>
          ))}
        </div>
        <BigChart serial={row.serial} point={row.point} hours={hours} unit={row.unit} />
        {err && <p className="error" role="alert">{err}</p>}
        {manager && (
          <form className="card sensor-form" onSubmit={saveLimits}>
            <h3>{s.sensorLimits}</h3>
            <div className="row">
              <label>{s.sensorLimitLow} ({row.unit ? unitLabel(row.unit, lang) : "—"})
                <input inputMode="decimal" value={min} onChange={(e) => setMin(e.target.value)} />
              </label>
              <label>{s.sensorLimitHigh} ({row.unit ? unitLabel(row.unit, lang) : "—"})
                <input inputMode="decimal" value={max} onChange={(e) => setMax(e.target.value)} />
              </label>
            </div>
            <label>{s.sensorSeverity}
              <select value={severity} onChange={(e) => setSeverity(e.target.value as "warning" | "critical")}>
                <option value="warning">{s.sensorWarning}</option>
                <option value="critical">{s.sensorCritical}</option>
              </select>
            </label>
            <div className="actions">
              <button className="btn" type="submit">{s.sensorSaveLimits}</button>
              {limitMsg && <span className="muted small" role="status">{limitMsg}</span>}
            </div>
          </form>
        )}
        {!manager && <p className="muted small">{s.sensorLimitsManagerOnly}</p>}
        {manager && (
          <form className="card sensor-form" onSubmit={saveDevice}>
            <h3>{s.sensorDeviceName}</h3>
            <label>{s.sensorDeviceName}
              <input value={name} onChange={(e) => setName(e.target.value)} maxLength={128} />
            </label>
            <label>{s.sensorPlace}
              <select value={areaId} onChange={(e) => setAreaId(e.target.value)}>
                <option value="">{s.sensorNoPlace}</option>
                {areas.map((a) => <option key={a.id} value={a.id}>{areaName(areas, a.id, lang)}</option>)}
              </select>
            </label>
            <div className="actions">
              <button className="btn secondary" type="submit">{s.sensorSaveDevice}</button>
              {devMsg && <span className="muted small" role="status">{devMsg}</span>}
            </div>
          </form>
        )}
        {manager && <SensorLoginForm serial={row.serial} device={device} onChanged={onChanged} />}
      </div>
    </SidePanel>
  );
}

/** Manager action: make one MQTT login for this sensor. The password comes back once. */
function SensorLoginForm({ serial, device, onChanged }: {
  serial: string; device: Device | undefined; onChanged: () => void;
}) {
  const { s } = useT();
  const [busy, setBusy] = useState(false);
  const [result, setResult] = useState<SensorLogin | null>(null);
  const [err, setErr] = useState<string>();

  async function makeLogin() {
    setErr(undefined);
    setResult(null);
    setBusy(true);
    try {
      const r = await api<SensorLogin>(`/api/devices/${encodeURIComponent(serial)}/login`, {
        method: "POST",
        body: {},
      });
      setResult(r);
      onChanged();
    } catch (x) {
      setErr((x as Error).message);
    } finally {
      setBusy(false);
    }
  }

  const existing = device?.login_username;
  return (
    <form className="card sensor-form" onSubmit={(e) => { e.preventDefault(); void makeLogin(); }}>
      <h3>{s.sensorLogin}</h3>
      <p className="muted small">{s.sensorLoginHint}</p>
      {existing && !result && (
        <>
          <p className="muted small">{s.sensorLoginExisting.replace("{username}", existing)}</p>
          <p className="muted small">{s.sensorLoginReplaceNote}</p>
        </>
      )}
      <div className="actions">
        <button className="btn" type="submit" disabled={busy}>{s.sensorLoginMake}</button>
      </div>
      {err && <p className="error" role="alert">{err}</p>}
      {result && (
        <div className="sensor-login-result" role="status">
          <p>{s.sensorLoginDone}</p>
          <dl>
            <dt>{s.sensorLoginUsername}</dt>
            <dd><code>{result.username}</code></dd>
            <dt>{s.sensorLoginPassword}</dt>
            <dd><code>{result.password}</code></dd>
            <dt>{s.sensorLoginTopic}</dt>
            <dd><code>{result.topic}</code></dd>
          </dl>
        </div>
      )}
    </form>
  );
}

function BigChart({ serial, point, hours, unit }: { serial: string; point: string; hours: number; unit: string | null }) {
  const canvas = useRef<HTMLCanvasElement>(null);
  const { s, lang } = useT();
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
        labels: data.map((d) => new Date(d.t).toLocaleString(lang === "th" ? "th-TH-u-ca-gregory" : "en-GB", { day: "numeric", month: "short", hour: "2-digit", minute: "2-digit", hour12: false })),
        datasets: [{
          label: point,
          data: data.map((d) => d.v),
          borderColor: getComputedStyle(document.documentElement).getPropertyValue("--primary").trim(),
          backgroundColor: "transparent",
          pointRadius: data.length < 30 ? 3 : 0,
          tension: 0.25,
          borderWidth: 2,
        }],
      },
      options: {
        animation: false, responsive: true, maintainAspectRatio: false,
        plugins: { legend: { display: false } },
        scales: {
          x: { ticks: { maxTicksLimit: 6 } },
          y: { title: { display: !!unit, text: unit ? unitLabel(unit, lang) : "" } },
        },
      },
    };
    const chart = new Chart(canvas.current, cfg);
    return () => chart.destroy();
  }, [data, point, unit, lang]);
  return (
    <div className="sensor-chart">
      <canvas ref={canvas} aria-label={s.sensorChart24} />
    </div>
  );
}

/** Open alerts, each with one big button to finish it like a task. */
export function AlertsSection({ alerts, assets, devices, reload }: { alerts: Alert[]; assets: Asset[]; devices: Device[]; reload: () => void }) {
  const { s, lang } = useT();
  const users = useUsers();
  const [finishing, setFinishing] = useState<{ alert: Alert; title: string; sub: string; stock: boolean } | null>(null);
  const who = (id: string | null | undefined) => personName(users.find((u) => u.id === id)?.display_name ?? "", lang, users.find((u) => u.id === id)?.nickname);
  return (
    <>
      <h2>{s.alerts}</h2>
      {alerts.length === 0 && <p className="muted">{s.noAlerts}</p>}
      {alerts.map((a) => {
        const v = alertView(s, lang, a, assets, devices);
        const waiting = a.state === "handled_waiting";
        return (
          <article key={a.id} className={`card alert ${a.severity} ${waiting ? "waiting" : ""}`}>
            <div className="alert-body">
              <div className="alert-title"><Icon name={v.icon === "stock" ? "stock" : v.icon === "sensor" ? "sensor" : "alert"} /> {v.title}</div>
              {v.sub && <div className="muted">{v.sub}</div>}
              <div className="muted small">{s.alertSince} {fmtDateTime(a.triggered_at, lang)}</div>
              {waiting && (
                <div className="alert-waiting">
                  <Chip tone="info">{s.alertHandledWaiting}</Chip>
                  <span className="muted small">{[who(a.handled_by) && `${s.alertHandledBy} ${who(a.handled_by)}`, a.handled_at && fmtDateTime(a.handled_at, lang)].filter(Boolean).join(" · ")}</span>
                </div>
              )}
            </div>
            {!waiting && (
              <div className="actions">
                <button className="btn" onClick={() => setFinishing({ alert: a, title: v.title, sub: v.sub, stock: !!v.stockId })}>{s.alertHandle}</button>
                {!a.acknowledged_at && (
                  <button className="btn secondary" onClick={() => api(`/api/alerts/${a.id}/acknowledge`, { body: {} }).then(reload)}>{s.acknowledge}</button>
                )}
              </div>
            )}
          </article>
        );
      })}
      {finishing && <AlertDialog alert={finishing.alert} title={finishing.title} sub={finishing.sub} stock={finishing.stock} onClose={(changed) => { setFinishing(null); if (changed) reload(); }} />}
    </>
  );
}
