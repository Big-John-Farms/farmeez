import { useEffect, useRef } from "react";
import L from "leaflet";
import "leaflet/dist/leaflet.css";
import { Link, useSearchParams } from "react-router";
import { api, type Asset } from "../lib/api";
import { itemName, useLoad } from "../lib/app";
import { itemTarget, polygonOf, type Ring } from "../lib/locator";
import { ringAreaSquareMeters } from "../lib/plotArea";
import { areaToSqm, sqmToThaiLandText } from "../lib/thaiUnits";
import { useT } from "../lib/i18n";

// HC6: farm map. Fields are polygons, items are pins, the farm is a house pin.
// No external tile provider: see docs/DATA_SOURCES.md. The farm's own drawing
// on the grid background is the whole page, and it works with the internet off.
const SW_CORNER: [number, number] = [15.5, 100.5]; // plain default center; the farm sets its own

interface FarmSettings {
  farm_lat: number | null;
  farm_lng: number | null;
}

/** Leaflet wants [lat, lng]; the stored ring is GeoJSON [lng, lat]. Swap once, here. */
const toLatLng = (ring: Ring): [number, number][] => ring.map(([lng, lat]) => [lat, lng]);

const escapeHtml = (text: string): string =>
  text.replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[c] as string);

/** The area the owner typed on the item, if any (the Hub stores it, it does not recompute it). */
function typedAreaOf(a: Asset): { value: number; unit: string } | null {
  const field = ((a.details as unknown as Record<string, unknown>)?.field ?? {}) as Record<string, unknown>;
  const value = Number(field.area_value ?? field.areaValue);
  const unit = String(field.area_unit ?? field.areaUnit ?? "");
  return Number.isFinite(value) && value > 0 ? { value, unit } : null;
}

export function FarmMap() {
  const { s, lang } = useT();
  const holder = useRef<HTMLDivElement | null>(null);
  const map = useRef<L.Map | null>(null);
  const overlay = useRef<L.LayerGroup | null>(null);
  const fitted = useRef(false);
  const settings = useLoad(() => api<FarmSettings>("/api/settings"), [], []);
  const assets = useLoad(() => api<Asset[]>("/api/assets?limit=1000"), [], ["asset"]);
  const [params] = useSearchParams();
  const focus = params.get("focus");
  const areaLine = (a: Asset): string => {
    const sqm = ringAreaSquareMeters(polygonOf(a));
    if (sqm == null) return "";
    const line = s.mapOutlineArea.replace("{area}", sqmToThaiLandText(sqm, lang));
    const typed = typedAreaOf(a);
    if (!typed) return line;
    const typedSqm = areaToSqm(typed.value, typed.unit);
    if (Math.abs(typedSqm - sqm) <= typedSqm * 0.1) return line;
    return `${line} · ${s.mapTypedArea.replace("{area}", sqmToThaiLandText(typedSqm, lang))}`;
  };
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
    const m = map.current;
    const group = overlay.current;
    if (!m || !group) return;
    group.clearLayers();
    const points: [number, number][] = [];

    if (farm) {
      L.marker(farm, {
        title: s.farmPin,
        alt: s.farmPin,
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
        const area = areaLine(a);
        L.polygon(toLatLng(ring), { color: "#7cb342", weight: 2, fillOpacity: 0.25 })
          .bindTooltip(`${escapeHtml(itemName(a, lang))}${area ? `<br>${escapeHtml(area)}` : ""}`)
          .addTo(group);
        points.push(...toLatLng(ring));
      } else if (a.lat != null && a.lon != null) {
        L.circleMarker([a.lat, a.lon], { radius: 6, color: "#d97706", weight: 2, fillOpacity: 0.9 })
          .bindPopup(`<a href="/items/${a.id}">${escapeHtml(itemName(a, lang))}</a><br><small>${escapeHtml(a.code)}</small>`)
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
        const area = areaLine(focusAsset);
        L.polygon(toLatLng(ring), { color: mark || undefined, weight: 4, fillOpacity: 0.25 })
          .bindTooltip(`${escapeHtml(itemName(focusAsset, lang))}${area ? `<br>${escapeHtml(area)}` : ""}`)
          .addTo(group);
      }
      if (focusPoint) {
        L.marker(focusPoint, {
          title: itemName(focusAsset, lang),
          alt: itemName(focusAsset, lang),
          icon: L.divIcon({
            className: "map-pin-focus",
            html: '<svg width="30" height="30" viewBox="0 0 24 24" aria-hidden="true"><path d="M12 2C8.1 2 5 5.1 5 9c0 5.2 7 13 7 13s7-7.8 7-13c0-3.9-3.1-7-7-7zm0 9.5A2.5 2.5 0 1 1 12 6.5a2.5 2.5 0 0 1 0 5z"/></svg>',
            iconSize: [30, 30],
            iconAnchor: [15, 30],
          }),
        })
          .bindTooltip(escapeHtml(itemName(focusAsset, lang)))
          .openTooltip()
          .addTo(group);
      }
    }
    const ready = assets.data !== null && settings.data !== null;
    if (focusPoint) {
      fitted.current = true;
      m.setView(focusPoint, 17);
    } else if (!fitted.current && ready && points.length > 0) {
      // Wait for the fields and the farm pin together. Fitting on the pin alone
      // zoomed to 16 and left the small plots tiny when the assets arrived later.
      fitted.current = true;
      if (points.length === 1) m.setView(points[0], 16);
      else m.fitBounds(L.latLngBounds(points).pad(0.2));
    }
  }, [assets.data, settings.data, farm, lang, s.farmPin, focus]);

  return (
    <section>
      <header className="page-head">
        <h1>{s.map}</h1>
      </header>
      <p className="muted small">
        {farm ? `${s.farmLocation}: ${farm[0].toFixed(6)}, ${farm[1].toFixed(6)}` : s.noFarmLocation}{" "}
        <Link to="/settings">{s.settings}</Link>
      </p>
      <div ref={holder} className="map-canvas" />
    </section>
  );
}
