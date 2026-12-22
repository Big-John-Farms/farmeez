// C4: offline farm sketch, selected pin, and the plant row/tree plot finder.
import { useMemo, useState } from "react";
import { Link, useNavigate } from "react-router";
import { api, type Area, type Asset } from "../lib/api";
import { areaName, itemName, useLoad } from "../lib/app";
import { useT } from "../lib/i18n";
import {
  assetPoint,
  filterPlants,
  itemTarget,
  makeProjector,
  plotLayout,
  polygonOf,
  rowOf,
  treeNoOf,
} from "../lib/locator";
import { Icon } from "./icons";

function trimName(text: string, max = 20): string {
  return text.length > max ? `${text.slice(0, max - 1)}…` : text;
}

function ringCenter(ring: [number, number][]): { lon: number; lat: number } {
  const n = Math.max(1, ring.length);
  return { lon: ring.reduce((s, p) => s + p[0], 0) / n, lat: ring.reduce((s, p) => s + p[1], 0) / n };
}

export function ItemLocator({
  asset,
  areas,
  treeFinderEnabled,
}: {
  asset: Asset;
  areas: Area[];
  treeFinderEnabled: boolean;
}) {
  const { s, lang } = useT();
  const navigate = useNavigate();
  const allLoad = useLoad(() => api<Asset[]>("/api/assets?limit=1000"), [], ["asset"]);
  const canPlot = asset.type === "plant" && treeFinderEnabled;
  const plantsLoad = useLoad(
    () =>
      canPlot
        ? api<Asset[]>(
            `/api/assets?type=plant&limit=1000${asset.area_id ? `&area_id=${encodeURIComponent(asset.area_id)}` : ""}`,
          )
        : Promise.resolve([] as Asset[]),
    [asset.id, asset.area_id, canPlot],
    ["asset"],
  );
  const [mode, setMode] = useState<"map" | "plot">("map");
  const [query, setQuery] = useState("");
  const all = allLoad.data ?? [];
  const place = asset.area_id ? areaName(areas, asset.area_id, lang) : "";
  const row = rowOf(asset);
  const tree = treeNoOf(asset);
  const pos = [row != null ? `${s.row} ${row}` : "", tree != null ? `${s.treeNo} ${tree}` : ""].filter(Boolean).join(" · ");
  const target = useMemo(() => itemTarget(asset, all), [asset, all]);

  const shapes = useMemo(
    () =>
      all
        .map((a) => ({ a, ring: polygonOf(a) }))
        .filter((x) => x.ring.length >= 3),
    [all],
  );
  const loosePoints = useMemo(
    () =>
      all
        .filter((a) => a.id !== asset.id && polygonOf(a).length < 3)
        .map((a) => ({ a, p: assetPoint(a) }))
        .filter((x): x is { a: Asset; p: { lat: number; lon: number } } => Boolean(x.p)),
    [all, asset.id],
  );
  const geoPoints = useMemo(() => {
    const out: { lat: number; lon: number }[] = [];
    for (const { ring } of shapes) for (const [lon, lat] of ring) out.push({ lat, lon });
    for (const { p } of loosePoints) out.push(p);
    if (target) out.push(target);
    return out;
  }, [shapes, loosePoints, target]);
  const proj = useMemo(() => makeProjector(geoPoints, 600, 360, 34), [geoPoints]);

  const plants = plantsLoad.data ?? [];
  const plantById = useMemo(() => new Map(plants.map((a) => [a.id, a])), [plants]);
  const dots = useMemo(() => plotLayout(plants, 600, 320, 28), [plants]);
  const matches = useMemo(() => filterPlants(plants, query, lang), [plants, query, lang]);
  const hitIds = useMemo(() => new Set(matches.map((a) => a.id)), [matches]);
  const loadError = (message: string, reload: () => void) => (
    <div className="locator-empty" role="alert">
      <p>{s.locatorLoadError}: {message}</p>
      <button type="button" className="btn secondary small" onClick={reload}>{s.retry}</button>
    </div>
  );

  const mapBody = () => {
    if (allLoad.error) return loadError(allLoad.error, allLoad.reload);
    if (!allLoad.data) return <p className="muted locator-loading">…</p>;
    if (!target) {
      return (
        <div className="locator-empty">
          <p>{s.noPlace}</p>
          <Link className="btn secondary small" to={`/items/${asset.id}/edit`}>
            {s.setPlace}
          </Link>
        </div>
      );
    }
    const tx = proj.x(target.lon);
    const ty = proj.y(target.lat);
    const labelX = Math.max(50, Math.min(550, tx));
    const labelY = ty > 92 ? ty - 56 : Math.min(346, ty + 24);
    return (
      <>
        <Link
          to={`/map?focus=${encodeURIComponent(asset.id)}`}
          className="locator-sketch-link"
          aria-label={`${s.openMap}: ${itemName(asset, lang)}`}
        >
          <svg className="locator-svg" viewBox="0 0 600 360" role="img" aria-label={s.farmSketch}>
            <rect x="0" y="0" width="600" height="360" rx="20" fill="var(--raised)" />
            {shapes.map(({ a, ring }) => {
              const pts = ring.map(([lon, lat]) => `${proj.x(lon).toFixed(1)},${proj.y(lat).toFixed(1)}`).join(" ");
              const fill = a.type === "water" ? "var(--status-ok-soft)" : "color-mix(in srgb, var(--primary) 16%, var(--surface))";
              return (
                <polygon
                  key={a.id}
                  points={pts}
                  fill={fill}
                  stroke="var(--primary)"
                  strokeWidth="2.5"
                  strokeLinejoin="round"
                />
              );
            })}
            {loosePoints.map(({ a, p }) => (
              <circle key={a.id} cx={proj.x(p.lon)} cy={proj.y(p.lat)} r="4" fill="var(--muted)" opacity="0.55" />
            ))}
            {shapes.slice(0, 9).map(({ a, ring }) => {
              const c = ringCenter(ring);
              return (
                <text
                  key={`label-${a.id}`}
                  x={proj.x(c.lon)}
                  y={proj.y(c.lat)}
                  textAnchor="middle"
                  className="locator-area-label"
                >
                  {trimName(itemName(a, lang), 18)}
                </text>
              );
            })}
            <g transform={`translate(${tx.toFixed(1)} ${ty.toFixed(1)})`} className="locator-pin">
              <ellipse cx="0" cy="2" rx="12" ry="4" fill="var(--ink)" opacity="0.18" />
              <path
                d="M0 0 C-7 -12 -18 -22 -18 -34 A18 18 0 1 1 18 -34 C18 -22 7 -12 0 0Z"
                fill="var(--primary)"
                stroke="var(--surface)"
                strokeWidth="3"
              />
              <circle cx="0" cy="-34" r="6" fill="var(--surface)" />
            </g>
            <text x={labelX} y={labelY} textAnchor="middle" className="locator-pin-label">
              {trimName(itemName(asset, lang), 24)}
            </text>
            <g transform="translate(556 30)" className="locator-north" aria-hidden>
              <path d="M0 -15 L8 9 L0 4 L-8 9Z" fill="var(--primary)" />
              <text x="0" y="26" textAnchor="middle">
                {s.north}
              </text>
            </g>
          </svg>
        </Link>
        <div className="locator-foot">
          <span className="muted small">
            {s.area}: {place || s.noPlace}
            {pos ? ` · ${s.position}: ${pos}` : ""}
          </span>
          <Link className="btn secondary small" to={`/map?focus=${encodeURIComponent(asset.id)}`}>
            <Icon name="map" size={17} /> {s.openMap}
          </Link>
        </div>
      </>
    );
  };

  const plotBody = () => {
    if (plantsLoad.error) return loadError(plantsLoad.error, plantsLoad.reload);
    return (
    <>
      <div className="locator-find">
        <label className="locator-search">
          <Icon name="search" size={18} />
          <input
            type="search"
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            placeholder={s.findTree}
            aria-label={s.findTree}
          />
        </label>
        {query.trim() && (
          <div className="locator-results">
            {matches.length === 0 ? (
              <p className="muted small">{s.treeNotFound}</p>
            ) : (
              matches.slice(0, 12).map((a) => {
                const r = rowOf(a);
                const t = treeNoOf(a);
                return (
                  <Link
                    key={a.id}
                    to={`/items/${a.id}`}
                    className={`locator-result${a.id === asset.id ? " on" : ""}`}
                  >
                    <b>{itemName(a, lang)}</b>
                    <span className="muted small">
                      {a.code}
                      {r != null ? ` · ${s.row} ${r}` : ""}
                      {t != null ? ` · ${s.treeNo} ${t}` : ""}
                    </span>
                  </Link>
                );
              })
            )}
          </div>
        )}
      </div>
      {!plantsLoad.data ? (
        <p className="muted locator-loading">…</p>
      ) : (
        <svg className="plot-svg" viewBox="0 0 600 320" role="img" aria-label={s.plotView}>
          <rect x="0" y="0" width="600" height="320" rx="20" fill="var(--raised)" />
          {dots.map((d) => {
            const sel = d.id === asset.id;
            const hit = Boolean(query.trim()) && hitIds.has(d.id);
            const baseR = dots.length <= 12 ? 10 : dots.length <= 80 ? 5 : 2.4;
            const plant = plantById.get(d.id);
            const r = plant ? rowOf(plant) : null;
            const t = plant ? treeNoOf(plant) : null;
            const label = plant
              ? [itemName(plant, lang), r != null ? `${s.row} ${r}` : "", t != null ? `${s.treeNo} ${t}` : ""].filter(Boolean).join(" · ")
              : d.id;
            const go = () => { if (!sel) navigate(`/items/${d.id}`); };
            return (
              <circle
                key={d.id}
                cx={d.x}
                cy={d.y}
                r={sel ? baseR + 2.5 : hit ? baseR + 1.5 : baseR}
                className={`plot-dot${sel ? " sel" : ""}${hit ? " hit" : ""}`}
                tabIndex={sel ? 0 : -1}
                role="button"
                aria-label={label}
                aria-pressed={sel}
                onClick={go}
                onKeyDown={(e) => {
                  if (e.key === "Enter" || e.key === " ") {
                    e.preventDefault();
                    go();
                  }
                }}
              />
            );
          })}
          {dots.filter((d) => d.id === asset.id).map((d) => (
            <g key={`${d.id}-halo`}>
              <circle cx={d.x} cy={d.y} r={dots.length <= 12 ? 17 : 8} className="plot-halo" />
              <text
                x={Math.max(54, Math.min(546, d.x))}
                y={d.y > 270 ? d.y - 18 : d.y + 28}
                textAnchor="middle"
                className="plot-label"
              >
                {trimName(itemName(asset, lang), 24)}
                {row != null ? ` · ${s.row} ${row}` : ""}
                {tree != null ? ` · ${s.treeNo} ${tree}` : ""}
              </text>
            </g>
          ))}
        </svg>
      )}
      <div className="locator-foot">
        <span className="muted small">
          {s.area}: {place || s.noPlace}
          {pos ? ` · ${s.position}: ${pos}` : ""}
        </span>
        <Link className="btn secondary small" to={`/map?focus=${encodeURIComponent(asset.id)}`}>
          <Icon name="map" size={17} /> {s.openMap}
        </Link>
      </div>
    </>
    );
  };

  return (
    <section className="locator-card">
      <header className="locator-head">
        <div>
          <h2>{s.whereIsIt}</h2>
          <p className="locator-place">
            {s.area}: <b>{place || s.noPlace}</b>
            {pos ? ` · ${s.position}: ${pos}` : ""}
          </p>
        </div>
        {canPlot && (
          <div className="segmented locator-switch">
            <button
              type="button"
              className={mode === "map" ? "on" : ""}
              aria-pressed={mode === "map"}
              onClick={() => setMode("map")}
            >
              {s.farmSketch}
            </button>
            <button
              type="button"
              className={mode === "plot" ? "on" : ""}
              aria-pressed={mode === "plot"}
              onClick={() => setMode("plot")}
            >
              {s.plotView}
            </button>
          </div>
        )}
      </header>
      {mode === "plot" && canPlot ? plotBody() : mapBody()}
    </section>
  );
}
