// TV board (plan M3.3 / W2b): big, calm screens for a wall TV, built to
// review/product-release/tv.html. One GET /api/board call plus live events.
// Readable from 3 m, no scrolling, skips a screen with no data, and an alarm
// takes over at once.
import { useAlarmSound } from "../lib/alarmSound";
import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { api, getToken, setToken, subscribeEvents } from "../lib/api";
import { personName } from "../lib/app";
import { fmtQty, healthBad, unitLabel, valueLabel } from "../lib/values";
import { useT } from "../lib/i18n";
import { ItemPicture } from "../ui/ItemPicture";
import { Icon } from "../ui";
import { WorkSymbol, workKind } from "../ui/workSymbols";
import { orderedBoardScreens, cropRows, pageCount, pageSlice, type BoardScreenId } from "../lib/board";
import L from "leaflet";
import "leaflet/dist/leaflet.css";
// The marker pictures come from the leaflet package, bundled with the app:
// the farm LAN may have no internet, so nothing is loaded from a CDN.
import markerIcon2x from "leaflet/dist/images/marker-icon-2x.png";
import markerIcon from "leaflet/dist/images/marker-icon.png";
import markerShadow from "leaflet/dist/images/marker-shadow.png";

// Leaflet default icon fix
delete (L.Icon.Default.prototype as any)._getIconUrl;
L.Icon.Default.mergeOptions({
  iconRetinaUrl: markerIcon2x,
  iconUrl: markerIcon,
  shadowUrl: markerShadow,
});

interface PersonRef { id: string; name: string; nickname?: string | null }
interface JobRow {
  id: string; title: string; type: string; subtype: string | null;
  person: PersonRef | null; area: string;
  due_date: string | null; due_time: string | null;
  done: boolean; done_at: string | null; late: boolean;
}
interface NeedRow {
  key: string; kind: "alert" | "task" | "stock" | "backup" | "treatment";
  severity: string; state: string; rings?: boolean;
  alert_id?: number; serial?: string; point?: string; value?: number | null;
  min?: number | null; max?: number | null; unit?: string;
  device?: string; place?: string; since?: string | null; handled_at?: string | null;
  first_step?: string; acknowledged_at?: string | null;
  title?: string; person?: PersonRef | null; due_date?: string | null;
  name?: string; quantity?: number; minimum?: number;
  age_hours?: number;
}
interface SensorRow {
  serial: string; point: string; value: number; recorded_at: string;
  unit: string; label: string; device: string; place: string;
  online: boolean; min: number | null; max: number | null; severity: string | null;
  limits_on: boolean; stale: boolean; status: "good" | "watch" | "bad" | "nosignal";
  interval_s: number | null;
}
interface HarvestRow {
  id: string; name: string; type: string; area: string; photo_id: string | null;
  date: string; days: number; quantity: number | null; unit: string;
}
interface CardRow {
  id: string; name: string; type: string; photo_id: string | null;
  details: Record<string, unknown>; species: string; area: string;
  count: number | null; health: string | null; expected: string | null;
  days: number | null; progress: number | null;
}

interface MapField {
  id: string;
  name: string;
  polygon: { type: "Polygon"; coordinates: number[][][] } | null;
  area_sqm: number | null;
}
interface MapData {
  fields: MapField[];
}

interface BoardData {
  farm_name: string; now: string; today: string; timezone: string; lang: string;
  needs: NeedRow[];
  jobs: { total: number; done: number; late: number; rows: JobRow[] };
  sensors: SensorRow[];
  power: SensorRow[];
  harvest: HarvestRow[];
  cards: CardRow[];
  counts: { animals: number; plants: number; places: number };
  cameras: { id?: string; name: string; place?: string; online?: boolean }[];
  board: { screens: string[]; seconds: number; hide_names: boolean; night_dim: boolean; sound: boolean };
  map: MapData | null;
}

type ScreenId = BoardScreenId;
const CROPS_PER_PAGE = 6;

function screenHasData(id: ScreenId, data: BoardData): boolean {
  if (id === "farm") return true;
  if (id === "power") return data.power.length > 0;
  if (id === "animals") return data.cards.length > 0;
  if (id === "cameras") return data.cameras.length > 0;
  if (id === "map") return !!(data.map && data.map.fields.length > 0);
  if (id === "work") return data.jobs.rows.length > 0;
  return cropRows(data.harvest, data.cards).length > 0;
}

function pad2(n: number) {
  return String(n).padStart(2, "0");
}
function clockText(d: Date) {
  return `${pad2(d.getHours())}:${pad2(d.getMinutes())}`;
}
function dateText(d: Date, lang: string) {
  return d.toLocaleDateString(lang === "th" ? "th-TH-u-ca-gregory" : "en-GB", {
    weekday: "long", day: "numeric", month: "long",
  });
}
function dateTimeText(iso: string | null | undefined, lang: string) {
  if (!iso) return "";
  const d = new Date(iso);
  return d.toLocaleString(lang === "th" ? "th-TH-u-ca-gregory" : "en-GB", {
    day: "numeric", month: "short", hour: "2-digit", minute: "2-digit", hour12: false,
  });
}
function shortDate(iso: string | null | undefined, lang: string) {
  if (!iso) return "";
  const d = new Date(iso.length === 10 ? `${iso}T00:00:00` : iso);
  return d.toLocaleDateString(lang === "th" ? "th-TH-u-ca-gregory" : "en-GB", { day: "numeric", month: "short" });
}
function sensorValue(row: { point: string; value: number }, s: ReturnType<typeof useT>["s"]) {
  if (row.point === "pump_on") return row.value >= 0.5 ? s.sensorPumpOn : s.sensorPumpOff;
  const digits = row.point === "ph" || row.point === "do_mg_l" ? 2 : row.point === "temp1_c" || row.point === "temp2_c" || row.point === "flow_lpm" ? 1 : 0;
  return Number(row.value).toFixed(digits);
}
const STATUS_MARK: Record<string, string> = { good: "✓", watch: "!", bad: "✕", nosignal: "?" };

export function Board() {
  const { s, lang } = useT();
  const [ready, setReady] = useState(false);
  const [data, setData] = useState<BoardData | null>(null);
  const [lastOk, setLastOk] = useState<number | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [index, setIndex] = useState(0);
  const [paused, setPaused] = useState(false);
  const [answered, setAnswered] = useState<Record<number, boolean>>({});
  const [now, setNow] = useState(() => new Date());
  const [tick, setTick] = useState(0);
  const reloadRef = useRef<() => void>(() => {});
  const mapRef = useRef<L.Map | null>(null);
  const mapLayerRef = useRef<L.LayerGroup | null>(null);
  const mapFittedRef = useRef(false);
  const mapContainerRef = useRef<HTMLDivElement | null>(null);

  // A TV link carries its read-only code in the fragment (/board#t=...) so
  // the code is not sent in HTTP requests or server logs; old ?t= links still work.
  useEffect(() => {
    const hash = new URLSearchParams(window.location.hash.replace(/^#/, ""));
    const params = new URLSearchParams(window.location.search);
    const fromUrl = hash.get("t") || params.get("t");
    if (fromUrl) {
      setToken(fromUrl);
      window.history.replaceState({}, "", "/board");
    }
    setReady(true);
  }, []);

  const load = useCallback(async () => {
    if (!getToken()) return;
    try {
      const d = await api<BoardData>(`/api/board?lang=${lang}`);
      setData(d);
      setLastOk(Date.now());
      setError(null);
    } catch (x) {
      setError((x as Error).message);
    }
  }, [lang]);
  reloadRef.current = load;

  useEffect(() => {
    if (!ready) return;
    void load();
    const timer = window.setInterval(() => void reloadRef.current(), 60_000);
    return () => window.clearInterval(timer);
  }, [ready, load]);

  // Live events: a reading, alert or work record refreshes the board at once.
  useEffect(() => {
    if (!ready) return;
    let debounce: number | undefined;
    const stop = subscribeEvents(["reading", "alert", "tasks", "log", "asset"], () => {
      window.clearTimeout(debounce);
      debounce = window.setTimeout(() => void reloadRef.current(), 400);
    });
    return () => {
      stop();
      window.clearTimeout(debounce);
    };
  }, [ready]);

  // Clock, internal page turns and the "not connected" wording.
  useEffect(() => {
    const timer = window.setInterval(() => {
      setNow(new Date());
      setTick((t) => t + 1);
    }, 1000);
    return () => window.clearInterval(timer);
  }, []);

  const screens = useMemo(() => {
    if (!data) return [];
    // Settings order wins; the fixed list only filters out unknown ids.
    return orderedBoardScreens(data.board.screens, (id) => screenHasData(id, data));
  }, [data]);

  const seconds = Math.max(5, data?.board.seconds ?? 20);
  const screen: ScreenId | null = screens.length ? screens[index % screens.length] : null;

  // Rotation, remote keys and pausing. F2/A4: `tick` (the 1 s clock) must NOT be a
  // dependency — it restarted this timer every second, so screens never changed.
  useEffect(() => {
    if (!screens.length || paused) return;
    const timer = window.setTimeout(() => setIndex((i) => (i + 1) % screens.length), seconds * 1000);
    return () => window.clearTimeout(timer);
  }, [screens.length, seconds, paused, index]);

  const openAlerts = useMemo(
    () => (data?.needs ?? []).filter((n) => n.kind === "alert" && n.state === "open" && n.severity === "critical"),
    [data],
  );
  // Several alarms take turns (F1/B4), one per screen interval.
  const [alarmIdx, setAlarmIdx] = useState(0);
  useEffect(() => {
    if (openAlerts.length <= 1) return;
    const timer = window.setInterval(() => setAlarmIdx((i) => i + 1), seconds * 1000);
    return () => window.clearInterval(timer);
  }, [openAlerts.length, seconds]);
  // Ringing takes over the wall. Once somebody is going it becomes a red line, so the farm stays visible.
  const ringing = openAlerts.filter((n) => n.rings && !answered[n.alert_id ?? 0]);
  useAlarmSound(ringing.length > 0);
  const alarm = ringing.length ? ringing[alarmIdx % ringing.length] : null;

  const answerAlarm = useCallback(async () => {
    if (!alarm) return;
    setAnswered((a) => ({ ...a, [alarm.alert_id ?? 0]: true }));
    // The one narrow TV write: "I am going", saved with the time on the server.
    try {
      await api(`/api/board/alerts/${alarm.alert_id}/going`, { method: "POST" });
    } catch {
      /* no usable token: the local answer is enough on the wall */
    }
  }, [alarm]);

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (e.key === "ArrowRight") { setPaused(false); setIndex((i) => (screens.length ? (i + 1) % screens.length : 0)); }
      else if (e.key === "ArrowLeft") { setPaused(false); setIndex((i) => (screens.length ? (i - 1 + screens.length) % screens.length : 0)); }
      else if (e.key === "Enter" || e.key === " ") {
        e.preventDefault();
        if (alarm) void answerAlarm();
        else setPaused((p) => !p);
      } else if (e.key === "Escape" || e.key === "Backspace") {
        if (alarm) setPaused(true);
        else setPaused(false);
      }
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [screens.length, alarm, answerAlarm]);

  // Map screen: create the Leaflet map once while the screen is active.
  useEffect(() => {
    if (screen !== "map" || !mapContainerRef.current) {
      if (mapRef.current) {
        mapRef.current.remove();
        mapRef.current = null;
        mapLayerRef.current = null;
        mapFittedRef.current = false;
      }
      return;
    }
    if (mapRef.current) return;
    const m = L.map(mapContainerRef.current, {
      center: [13.7563, 100.5018], // plain default until a field gives bounds
      zoom: 13,
      zoomControl: true,
      attributionControl: true,
    });
    // No external tile layer: the farm's own drawing on a plain background works offline.
    // See docs/DATA_SOURCES.md before adding any provider here.
    mapLayerRef.current = L.layerGroup().addTo(m);
    mapRef.current = m;
  }, [screen]);

  // Map screen: redraw the farm's own drawing in place; the map itself is not rebuilt,
  // so pan and zoom survive every poll and SSE update.
  useEffect(() => {
    const m = mapRef.current;
    const group = mapLayerRef.current;
    if (!m || !group || !data?.map) return;
    group.clearLayers();
    const bounds: [number, number][] = [];
    for (const field of data.map.fields) {
      try {
        const ring = field.polygon?.coordinates?.[0];
        if (!Array.isArray(ring) || ring.length < 3) continue;
        const latLngs = ring.map(([lng, lat]) => [lat, lng] as [number, number]);
        L.polygon(latLngs, { color: "#7cb342", weight: 3, fillOpacity: 0.2, fillColor: "#7cb342" })
          .bindTooltip(`${field.name}${field.area_sqm !== null ? ` · ${(field.area_sqm / 1600).toFixed(2)} rai` : ""}`)
          .addTo(group);
        bounds.push(...latLngs);
      } catch {
        // Malformed polygon: skip it, never crash the board.
      }
    }
    if (!mapFittedRef.current && bounds.length > 0) {
      mapFittedRef.current = true;
      m.fitBounds(L.latLngBounds(bounds).pad(0.1));
    }
  }, [data?.map, lang]);

  const disconnectedFor = lastOk === null ? null : (Date.now() - lastOk) / 1000;
  const disconnected = disconnectedFor !== null && disconnectedFor > 120;
  const disconnectedSince = lastOk !== null ? new Date(lastOk) : null;
  const night = data?.board.night_dim && (now.getHours() >= 22 || now.getHours() < 6);
  const shift = [[0, 0], [2, 1], [0, 2], [1, 0]][index % 4];

  if (!getToken()) {
    return (
      <div className="board-tv board-tv-empty">
        <h1 className="visually-hidden">{s.boardTv}</h1>
        <img src="/brand/farmeez-wordmark.png" alt={s.appName} className="board-tv-wordmark" />
        <p>{s.boardOpenHint}</p>
      </div>
    );
  }
  if (!data) {
    return (
      <div className="board-tv board-tv-empty">
        <h1 className="visually-hidden">{s.boardTv}</h1>
        <img src="/brand/farmeez-wordmark.png" alt={s.appName} className="board-tv-wordmark" />
        <p className="board-tv-big">{error ? error : s.boardLoading}</p>
      </div>
    );
  }

  const hideNames = data.board.hide_names;
  const who = (p: PersonRef | null | undefined) => (!p || !p.name || hideNames ? "" : personName(p.name, lang, p.nickname));
  const cardPages = Math.max(1, Math.ceil(data.cards.length / 6));
  const cardPage = Math.floor(tick / 10) % cardPages;
  const shownCards = data.cards.slice(cardPage * 6, cardPage * 6 + 6);
  // Crops pages like animals: plants only, six rows, harvest row and plant card never doubled.
  const crops = cropRows(data.harvest, data.cards);
  const cropPages = pageCount(crops.length, CROPS_PER_PAGE);
  const cropPage = Math.floor(tick / 10) % cropPages;
  const shownCrops = pageSlice(crops, cropPage, CROPS_PER_PAGE);
  const jobsShown = data.jobs.rows.slice(0, 5); // F2: at 26 px+ text, five rows fit the card

  return (
    <div className={`board-tv${night ? " night" : ""}${disconnected ? " stale" : ""}`}
         style={{ transform: `translate(${shift[0]}px, ${shift[1]}px)` }}>
      {screen && <h1 className="visually-hidden">{s.boardTv}: {data.farm_name}</h1>}
      <header className="btv-head">
        <img src="/brand/farmeez-wordmark.png" alt={s.appName} className="btv-logo" />
        <div className="btv-farm-name">{data.farm_name}</div>
        <div className="btv-when">
          <span>{dateText(now, lang)}</span>
          <b>{clockText(now)}</b>
        </div>
      </header>

      {!screen && (
        <main className="btv-main btv-setup">
          <h1>{s.boardSetupTitle}</h1>
          <p>{s.boardSetupHint}</p>
        </main>
      )}

      {screen === "farm" && (
        <main className="btv-main btv-farm-main">
          <section className={`btv-card btv-needs${data.needs.length ? "" : " calm"}`}>
            <h2>{s.boardNeeds}</h2>
            {data.needs.length === 0 && <p className="btv-big btv-good">✓ {s.boardAllGood}</p>}
            {data.needs.slice(0, 5).map((n) => (
              <NeedLine key={n.key} need={n} s={s} lang={lang} who={who} />
            ))}
          </section>
          <section className="btv-card btv-jobs">
            <h2>
              {s.boardTodayWork}
              <span className="btv-count">{data.jobs.done} / {data.jobs.total} {s.boardDoneWord}</span>
            </h2>
            {jobsShown.map((j) => (
              <div key={j.id} className={`btv-job${j.done ? " done" : ""}`}>
                <span className="btv-work"><WorkSymbol kind={workKind(j)} size={30} /></span>
                <span className="btv-job-main">
                  <span className="btv-job-title">{j.title}</span>
                  <span className="btv-job-sub">
                    {[who(j.person), j.area].filter(Boolean).join(" · ")}
                  </span>
                </span>
                <span className={`btv-job-time${j.late ? " late" : j.done ? " ok" : ""}`}>
                  {j.done ? `✓ ${j.done_at ? clockText(new Date(j.done_at)) : ""}` : j.late ? s.boardLate : (j.due_time ?? "")}
                </span>
              </div>
            ))}
            {data.jobs.rows.length === 0 && <p className="btv-mid">{s.noTasks}</p>}
          </section>
          <section className="btv-card btv-side">
            {data.power.length > 0 && (
              <>
                <h2>{s.boardPowerWater}</h2>
                <div className="btv-mini-grid">
                  {data.power.map((r) => (
                    <div key={`${r.serial}:${r.point}`} className={`btv-mini st-${r.status}`}>
                      <span>{s.points[r.point] ?? r.label}</span>
                      <b>{sensorValue(r, s)}<small>{unitLabel(r.unit, lang)}</small></b>
                    </div>
                  ))}
                </div>
              </>
            )}
            {data.harvest.length > 0 && <h2>{s.boardNextHarvest}</h2>}
            {data.harvest.slice(0, 3).map((h) => (
              <div key={h.id} className="btv-harvest">
                <span className="btv-harvest-name">{h.name}</span>
                <span className="btv-harvest-when">
                  {h.days <= 0 ? s.boardReadyNow : `${shortDate(h.date, lang)} · ${h.days} ${s.daysWord}`}
                  {h.quantity ? ` · ${fmtQty(h.quantity, lang)} ${unitLabel(h.unit, lang)}` : ""}
                </span>
              </div>
            ))}
            <div className="btv-counts">
              <span><b>{data.counts.animals}</b> {s.boardAnimals}</span>
              <span><b>{data.counts.plants}</b> {s.boardCrops}</span>
              <span><b>{data.counts.places}</b> {s.boardPlaces}</span>
            </div>
          </section>
        </main>
      )}

      {screen === "power" && (
        <main className="btv-main btv-power">
          <div className="btv-tiles">
            {data.power.map((r) => (
              <section key={`${r.serial}:${r.point}`} className={`btv-card btv-tile st-${r.status}`}>
                <h2>{s.points[r.point] ?? r.label}</h2>
                <div className="btv-value">{sensorValue(r, s)}<small>{unitLabel(r.unit, lang)}</small></div>
                <div className="btv-sub">{[r.device, r.place].filter(Boolean).join(" · ")}</div>
                <div className={`btv-status st-${r.status}`}>
                  <b>{STATUS_MARK[r.status]}</b> {r.status === "nosignal" ? s.sensorNoSignal : r.status === "bad" ? s.sensorBad : r.status === "watch" ? s.sensorWatch : s.sensorGood}
                </div>
                <div className="btv-sub">
                  {r.stale ? s.sensorNoSignalSince.replace("{t}", dateTimeText(r.recorded_at, lang)) : s.boardUpdatedAt.replace("{t}", dateTimeText(r.recorded_at, lang))}
                </div>
                {(r.min !== null || r.max !== null) && (
                  <div className="btv-sub">
                    {r.min !== null ? `${s.sensorLimitLow} ${r.min}${r.unit ? ` ${unitLabel(r.unit, lang)}` : ""}` : ""}
                    {r.min !== null && r.max !== null ? " · " : ""}
                    {r.max !== null ? `${s.sensorLimitHigh} ${r.max}${r.unit ? ` ${unitLabel(r.unit, lang)}` : ""}` : ""}
                  </div>
                )}
              </section>
            ))}
          </div>
          <section className="btv-card btv-equipment">
            <h2>{s.boardSensors}</h2>
            <div className="btv-equipment-rows">
              {[...new Map(data.sensors.map((r) => [r.serial, r])).values()].map((r) => (
                <div key={r.serial} className="btv-job">
                  <span className="btv-job-main">
                    <span className="btv-job-title">{r.device}</span>
                    <span className="btv-job-sub">{r.place}</span>
                  </span>
                  <span className={`btv-job-time ${r.stale ? "late" : r.online ? "ok" : "late"}`}>
                    {r.stale ? s.sensorNoSignal : s.boardConnected}
                  </span>
                </div>
              ))}
            </div>
          </section>
        </main>
      )}

      {screen === "animals" && (
        <main className="btv-main btv-animals">
          <div className="btv-animal-grid">
            {shownCards.map((a) => (
              <section key={a.id} className="btv-card btv-animal">
                <div className="btv-animal-top">
                  <span className="btv-animal-pic">
                    <ItemPicture item={{ type: a.type, name: a.name, photo_id: a.photo_id, details: a.details }} size="4.6em" />
                  </span>
                  <span className="btv-animal-main">
                    <span className="btv-animal-name">{a.name}{a.count ? ` · ${a.count}` : ""}</span>
                    <span className="btv-sub">{[valueLabel("species", a.species, lang), a.area].filter(Boolean).join(" · ")}</span>
                  </span>
                </div>
                <div className="btv-animal-lines">
                  {a.health && <div className={`btv-health${healthBad(a.health) ? " bad" : ""}`}>{valueLabel("health", a.health, lang)}</div>}
                  {(() => {
                    const d = (a.details.animal ?? a.details) as Record<string, unknown>;
                    const weight = d.weight_kg;
                    const breed = d.breed;
                    return weight || breed
                      ? <div className="btv-sub">{[breed ? valueLabel("breed", breed, lang) : "", weight ? `${fmtQty(weight, lang)} ${unitLabel("kg", lang)}` : ""].filter(Boolean).join(" · ")}</div>
                      : null;
                  })()}
                  {a.expected && (
                    <div className="btv-sub">
                      {a.days !== null && a.days <= 0 ? s.boardReadyNow : `${shortDate(a.expected, lang)}${a.days !== null ? ` · ${a.days} ${s.daysWord}` : ""}`}
                    </div>
                  )}
                </div>
                {a.progress !== null && (
                  <div className="btv-progress"><i style={{ width: `${Math.round(a.progress * 100)}%` }} /></div>
                )}
              </section>
            ))}
          </div>
          {cardPages > 1 && <div className="btv-pages">{cardPage + 1} / {cardPages}</div>}
        </main>
      )}

      {screen === "cameras" && (
        <main className="btv-main btv-cameras">
          <div className="btv-tiles">
            {data.cameras.map((cam, i) => (
              <section key={cam.id ?? i} className="btv-card btv-tile">
                <h2>{cam.name}</h2>
                <div className="btv-sub">{cam.place ?? ""}</div>
                <div className={`btv-status ${cam.online ? "st-good" : "st-nosignal"}`}>
                  <b>{cam.online ? "●" : "?"}</b> {cam.online ? s.boardCameraLive : s.boardCameraOff}
                </div>
              </section>
            ))}
          </div>
        </main>
      )}

      {screen === "work" && (
        <main className="btv-main btv-work">
          <section className="btv-card btv-jobs">
            <h2>
              {s.boardScreenWork}
              <span className="btv-count">{data.jobs.done} / {data.jobs.total} {s.boardDoneWord}</span>
            </h2>
            {data.jobs.rows.map((j) => (
              <div key={j.id} className={`btv-job${j.done ? " done" : ""}`}>
                <span className="btv-work"><WorkSymbol kind={workKind(j)} size={30} /></span>
                <span className="btv-job-main">
                  <span className="btv-job-title">{j.title}</span>
                  <span className="btv-job-sub">
                    {[(hideNames ? "" : who(j.person)), j.area].filter(Boolean).join(" · ")}
                  </span>
                </span>
                <span className={`btv-job-time${j.late ? " late" : j.done ? " ok" : ""}`}>
                  {j.done ? `✓ ${j.done_at ? clockText(new Date(j.done_at)) : ""}` : j.late ? s.boardLate : (j.due_time ?? "")}
                </span>
              </div>
            ))}
            {data.jobs.rows.length === 0 && <p className="btv-mid">{s.noTasks}</p>}
          </section>
        </main>
      )}

      {screen === "crops" && (
        <main className="btv-main btv-crops">
          <section className="btv-card btv-harvest-list">
            <h2>{s.boardScreenCrops}</h2>
            {crops.length === 0 ? (
              <p className="btv-mid">{s.boardNoCrops}</p>
            ) : (
              <>
                {shownCrops.map((row) => {
                  if ("date" in row) {
                    return (
                      <div key={row.id} className="btv-harvest">
                        <span className="btv-harvest-name">{row.name}</span>
                        <span className="btv-harvest-when">
                          {row.days <= 0 ? s.boardReadyNow : `${shortDate(row.date, lang)} · ${row.days} ${s.daysWord}`}
                          {row.quantity ? ` · ${fmtQty(row.quantity, lang)} ${unitLabel(row.unit, lang)}` : ""}
                        </span>
                      </div>
                    );
                  }
                  const d = row.details as Record<string, unknown>;
                  const plant = (d.plant ?? d) as Record<string, unknown>;
                  const qty = plant.yield_total ?? plant.quantity;
                  const unit = plant.yield_unit ?? plant.unit;
                  return (
                    <div key={row.id} className="btv-harvest">
                      <span className="btv-harvest-name">{row.name}</span>
                      <span className="btv-harvest-when">
                        {row.expected
                          ? (row.days !== null && row.days <= 0
                            ? s.boardReadyNow
                            : `${shortDate(row.expected, lang)}${row.days !== null ? ` · ${row.days} ${s.daysWord}` : ""}`)
                          : row.species}
                        {qty !== undefined && unit ? ` · ${fmtQty(Number(qty), lang)} ${unitLabel(String(unit), lang)}` : ""}
                      </span>
                    </div>
                  );
                })}
                {cropPages > 1 && <div className="btv-pages">{cropPage + 1} / {cropPages}</div>}
              </>
            )}
          </section>
        </main>
      )}
      {screen === "map" && data.map && (
        <main className="btv-main btv-map">
          <section className="btv-card btv-map-canvas" style={{ flex: 1, minHeight: 0, padding: 0, overflow: "hidden" }} ref={mapContainerRef}>
          </section>
        </main>
      )}

      <footer className="btv-foot">
        <span className={disconnected ? "btv-off" : "btv-on"}>
          {disconnected && disconnectedSince
            ? s.boardNotConnectedSince.replace("{t}", clockText(disconnectedSince))
            : "● " + s.boardConnected}
        </span>
        <span className="btv-ticker">
          {data.harvest[0] ? `${s.boardNextHarvest}: ${data.harvest[0].name}` : `${s.boardTodayWork}: ${data.jobs.done} / ${data.jobs.total}`}
        </span>
        {paused && <span className="btv-paused">{s.boardPaused}</span>}
        <span className="btv-dots">
          {screens.map((id, i) => <i key={id} className={i === index % screens.length ? "on" : ""} />)}
        </span>
        <span className="btv-hint">{s.boardRemoteHint}</span>
      </footer>

      {!alarm && openAlerts.length > 0 && (
        <div className="btv-alarm-line" role="alert">
          <Icon name="alert" size={40} />
          <span>
            <b>{openAlerts.map((n) => [s.points[n.point ?? ""] ?? n.point, n.device].filter(Boolean).join(" · ")).join("   |   ")}</b>
            {" "}{s.boardAlarmAnswered}
          </span>
        </div>
      )}
      {alarm && (
        <div className="btv-alarm" role="alert">
          <header className="btv-alarm-head">
            <b>{data.farm_name}</b>
            <b>{clockText(now)}</b>
          </header>
          <div className="btv-alarm-body">
            <div className="btv-alarm-title">
              <span className="btv-alarm-sym"><Icon name="alert" size={64} /></span>
              {s.points[alarm.point ?? ""] ?? alarm.point}
              {alarm.value !== null && alarm.value !== undefined
                ? ` ${Number(alarm.value).toFixed(alarm.point === "ph" || alarm.point === "do_mg_l" ? 2 : alarm.point === "temp1_c" || alarm.point === "temp2_c" || alarm.point === "flow_lpm" ? 1 : 0)} ${unitLabel(alarm.unit, lang)}`
                : ""}
            </div>
            <div className="btv-alarm-where">
              {[alarm.device, alarm.place].filter(Boolean).join(" · ")}
              {alarm.since ? ` · ${s.alertSince} ${dateTimeText(alarm.since, lang)}` : ""}
            </div>
            <div className="btv-alarm-do">
              <b>{s.boardAlarmDo}</b> {alarm.first_step ?? s.boardAlarmFirstStep}
            </div>
            {ringing.length > 1 && (
              <div className="btv-alarm-where">
                {s.boardAlarmCount.replace("{i}", String((alarmIdx % ringing.length) + 1)).replace("{n}", String(ringing.length))}
              </div>
            )}
          </div>
          <footer className="btv-alarm-foot">{s.boardAlarmPress}</footer>
        </div>
      )}
    </div>
  );
}

function NeedLine({ need, s, lang, who }: {
  need: NeedRow;
  s: ReturnType<typeof useT>["s"];
  lang: string;
  who: (p: PersonRef | null | undefined) => string;
}) {
  if (need.kind === "alert") {
    const isStock = need.point === "low_stock" || need.point === "stock_expiry";
    const label = need.point === "low_stock" ? s.stockLow : need.point === "stock_expiry" ? s.stockExpiry : (s.points[need.point ?? ""] ?? need.point ?? "");
    const expiryDays = need.point === "stock_expiry" && need.value !== null && need.value !== undefined
      ? Math.round(Number(need.value))
      : null;
    const value = need.point === "stock_expiry" && expiryDays !== null
      ? ` · ${expiryDays < 0 ? s.expiredDaysAgo.replace("{n}", String(-expiryDays)) : s.expiresInDays.replace("{n}", String(expiryDays))}`
      : !isStock && need.value !== null && need.value !== undefined
      ? ` ${Number(need.value).toFixed(2).replace(/\.?0+$/, "")}${need.unit ? ` ${unitLabel(need.unit, lang)}` : ""}`
      : "";
    return (
      <div className={`btv-need ${need.severity}${need.state === "handled_waiting" ? " waiting" : ""}`}>
        <span className="btv-need-mark">{need.severity === "critical" ? "✕" : "!"}</span>
        <span className="btv-need-main">
          <b>{label}{value}</b>
          <span>{[need.device, need.place].filter(Boolean).join(" · ")}
            {need.since ? ` · ${s.alertSince} ${dateTimeText(need.since, lang)}` : ""}</span>
          {need.state === "handled_waiting" && <span className="btv-waiting">{s.alertHandledWaiting}</span>}
        </span>
      </div>
    );
  }
  if (need.kind === "task") {
    return (
      <div className="btv-need warn">
        <span className="btv-need-mark">!</span>
        <span className="btv-need-main">
          <b>{need.title}</b>
          <span>{[who(need.person), need.due_date ? `${s.due} ${shortDate(need.due_date, lang)}` : ""].filter(Boolean).join(" · ")}</span>
        </span>
      </div>
    );
  }
  if (need.kind === "stock") {
    return (
      <div className="btv-need warn">
        <span className="btv-need-mark">!</span>
        <span className="btv-need-main">
          <b>{need.name}</b>
          <span>{s.boardStockLeft} {fmtQty(need.quantity, lang)} {unitLabel(need.unit, lang)} · {s.minimumStock} {need.minimum}</span>
        </span>
      </div>
    );
  }
  return (
    <div className="btv-need warn">
      <span className="btv-need-mark">!</span>
      <span className="btv-need-main">
        <b>{s.boardBackupOld}</b>
        <span>{s.boardBackupOldWhy}</span>
      </span>
    </div>
  );
}
