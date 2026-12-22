import { useEffect, useRef, useState } from "react";
import L from "leaflet";
import "leaflet/dist/leaflet.css";
import { Link, useSearchParams } from "react-router";
import { api, type Asset } from "../lib/api";
import { itemName, useLoad } from "../lib/app";
import { itemTarget } from "../lib/locator";
import { useT } from "../lib/i18n";

// HC6: farm map. Fields are polygons, items are pins, the farm is a house pin.
// Tiles need the internet; offline the grid background and the outlines still draw.
const SW_CORNER: [number, number] = [15.5, 100.5]; // plain default center; the farm sets its own

interface FarmSettings {
  farm_lat: number | null;
  farm_lng: number | null;
}

const TILES = {
  street: {
    url: "https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png",
    attribution: "© OpenStreetMap contributors",
  },
  satellite: {
    url: "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}",
    attribution: "Imagery © Esri",
  },
};

/** Go stores the field boundary as a GeoJSON Polygon (lng,lat) under details.field. */
function polygonOf(a: Asset): [number, number][] {
  const details = a.details as unknown as Record<string, unknown>;
  const field = (details?.field ?? {}) as Record<string, unknown>;
  const raw = (field.polygonJson ?? details?.polygonJson) as string | undefined;
  if (!raw) return [];
  try {
    const ring = JSON.parse(raw)?.coordinates?.[0] ?? [];
    return ring
      .filter((p: unknown) => Array.isArray(p) && p.length >= 2)
      .map((p: number[]) => [Number(p[1]), Number(p[0])] as [number, number]);
  } catch {
    return [];
  }
}

export function FarmMap() {
  const { s, lang } = useT();
  const holder = useRef<HTMLDivElement | null>(null);
  const map = useRef<L.Map | null>(null);
  const overlay = useRef<L.LayerGroup | null>(null);
  const tile = useRef<L.TileLayer | null>(null);
  const fitted = useRef(false);
  const [satellite, setSatellite] = useState(false);
  const [noTiles, setNoTiles] = useState(false);
  const settings = useLoad(() => api<FarmSettings>("/api/settings"), [], []);
  const assets = useLoad(() => api<Asset[]>("/api/assets?limit=1000"), [], ["asset"]);
  const [params] = useSearchParams();
  const focus = params.get("focus");
  const farm: [number, number] | null =
    settings.data?.farm_lat != null && settings.data?.farm_lng != null
      ? [settings.data.farm_lat, settings.data.farm_lng]
      : null;

  useEffect(() => {
    if (!holder.current || map.current) return;
    const m = L.map(holder.current, { center: farm ?? SW_CORNER, zoom: 15 });
    overlay.current = L.layerGroup().addTo(m);
    map.current = m;
    return () => {
      m.remove();
      map.current = null;
      overlay.current = null;
      fitted.current = false;
    };
    // The map is created once; location changes are handled by the draw effect.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  useEffect(() => {
    if (!map.current) return;
    if (tile.current) tile.current.remove();
    setNoTiles(false);
    const layer = L.tileLayer(satellite ? TILES.satellite.url : TILES.street.url, {
      attribution: `${satellite ? TILES.satellite.attribution : TILES.street.attribution} · Leaflet (BSD)`,
      maxZoom: 19,
    });
    layer.on("tileerror", () => setNoTiles(true));
    layer.addTo(map.current);
    tile.current = layer;
  }, [satellite]);

  useEffect(() => {
    const m = map.current;
    const group = overlay.current;
    if (!m || !group) return;
    group.clearLayers();
    const points: [number, number][] = [];

    if (farm) {
      L.marker(farm, {
        icon: L.divIcon({
          className: "map-pin-house",
          html: '<svg width="26" height="26" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true"><path d="M12 2 1 12h4v9h5v-6h4v6h5v-9h4z"/></svg>',
          iconSize: [26, 26],
          iconAnchor: [13, 26],
        }),
      })
        .bindTooltip(s.farmPin)
        .addTo(group);
      points.push(farm);
    }

    for (const a of assets.data ?? []) {
      const ring = polygonOf(a);
      if (ring.length >= 3) {
        L.polygon(ring, { color: "#7cb342", weight: 2, fillOpacity: 0.25 })
          .bindTooltip(itemName(a, lang))
          .addTo(group);
        points.push(...ring);
      } else if (a.lat != null && a.lon != null) {
        L.circleMarker([a.lat, a.lon], { radius: 6, color: "#d97706", weight: 2, fillOpacity: 0.9 })
          .bindPopup(`<a href="/items/${a.id}">${itemName(a, lang)}</a><br><small>${a.code}</small>`)
          .addTo(group);
        points.push([a.lat, a.lon]);
      }
    }

    // C4: /map?focus=<asset> centers on that item and marks it.
    const focusAsset = focus ? (assets.data ?? []).find((a) => a.id === focus) : null;
    let focusPoint: [number, number] | null = null;
    if (focusAsset) {
      const target = itemTarget(focusAsset, assets.data ?? []);
      if (target) focusPoint = [target.lat, target.lon];
      const ring = polygonOf(focusAsset);
      const mark = getComputedStyle(document.documentElement).getPropertyValue("--status-warn").trim();
      if (ring.length >= 3) {
        L.polygon(
          ring.map(([lon, lat]) => [lat, lon] as [number, number]),
          { color: mark || undefined, weight: 4, fillOpacity: 0.25 },
        )
          .bindTooltip(itemName(focusAsset, lang))
          .addTo(group);
      }
      if (focusPoint) {
        L.marker(focusPoint, {
          icon: L.divIcon({
            className: "map-pin-focus",
            html: '<svg width="30" height="30" viewBox="0 0 24 24" aria-hidden="true"><path d="M12 2C8.1 2 5 5.1 5 9c0 5.2 7 13 7 13s7-7.8 7-13c0-3.9-3.1-7-7-7zm0 9.5A2.5 2.5 0 1 1 12 6.5a2.5 2.5 0 0 1 0 5z"/></svg>',
            iconSize: [30, 30],
            iconAnchor: [15, 30],
          }),
        })
          .bindTooltip(itemName(focusAsset, lang))
          .openTooltip()
          .addTo(group);
      }
    }
    if (focusPoint) {
      fitted.current = true;
      m.setView(focusPoint, 17);
    } else if (!fitted.current && points.length > 0) {
      fitted.current = true;
      if (points.length === 1) m.setView(points[0], 16);
      else m.fitBounds(L.latLngBounds(points).pad(0.2));
    }
  }, [assets.data, settings.data, farm, lang, s.farmPin, focus]);

  return (
    <section>
      <header className="page-head">
        <h1>{s.map}</h1>
        <div className="segmented">
          <button className={satellite ? "" : "on"} onClick={() => setSatellite(false)}>{s.street}</button>
          <button className={satellite ? "on" : ""} onClick={() => setSatellite(true)}>{s.satellite}</button>
        </div>
      </header>
      <p className="muted small">
        {farm ? `${s.farmLocation}: ${farm[0].toFixed(6)}, ${farm[1].toFixed(6)}` : s.noFarmLocation}{" "}
        <Link to="/settings">{s.settings}</Link>
      </p>
      {noTiles && <p className="pill bad">{s.offlineTiles}</p>}
      <div ref={holder} className="map-canvas" />
    </section>
  );
}
