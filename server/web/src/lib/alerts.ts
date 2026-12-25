// Plain-words description of an alert, used on Overview, Sensors and the TV board.
import type { Alert, Asset, Device } from "./api";
import { itemName } from "./app";
import type { Strings } from "./i18n";

export interface AlertView {
  title: string;
  sub: string;
  icon: "alert" | "stock" | "sensor";
  stockId?: string;
}

/** The built-in low limit, used until the farm sets its own (same as SAFE_MIN on the Hub). */
export const SAFE_MIN: Record<string, number> = { do_mg_l: 3 };

export const fmtReading = (v: number | null | undefined) => (v == null ? "" : String(Math.round(v * 100) / 100));

export function alertView(s: Strings, lang: "en" | "th", a: Alert, assets: Asset[], devices: Device[]): AlertView {
  if (a.point === "low_stock" && a.device_serial.startsWith("stock:")) {
    const id = a.device_serial.slice(6);
    const item = assets.find((x) => x.id === id);
    return {
      title: `${item ? itemName(item, lang) : s.stockLow}: ${s.alertLowStockWord}`,
      sub: `${s.stockLeft} ${fmtReading(a.value) || "?"} · ${s.minimumStock} ${fmtReading(a.min_value) || "?"}`,
      icon: "stock",
      stockId: id,
    };
  }
  if (a.point === "stock_expiry" && a.device_serial.startsWith("stock:")) {
    const id = a.device_serial.slice(6);
    const item = assets.find((x) => x.id === id);
    const days = Math.round(a.value ?? 0);
    return {
      title: `${item ? itemName(item, lang) : s.stockExpiry}: ${days < 0 ? s.expiredDaysAgo.replace("{n}", String(-days)) : s.expiresInDays.replace("{n}", String(days))}`,
      sub: s.useItFirst,
      icon: "stock",
      stockId: id,
    };
  }
  const dev = devices.find((d) => d.serial === a.device_serial);
  const place = dev?.name ?? "";
  if (a.point === "offline") return { title: `${place || s.sensors} · ${s.alertNoSignal}`, sub: s.alarmNobodyWatching, icon: "sensor" };
  if (a.point === "do_lost") return { title: s.points.do_lost, sub: [place, s.alarmNobodyWatching].filter(Boolean).join(" · "), icon: "sensor" };
  if (a.point === "do_falling")
    return { title: `${s.points.do_falling} ${fmtReading(a.min_value)} → ${fmtReading(a.value)} ${a.unit ?? ""}`.trim(), sub: place, icon: "alert" };
  const name = s.points[a.point] ?? a.point.replace(/_/g, " ");
  const low = a.min_value != null && a.value != null && a.value < a.min_value;
  const side = low ? s.belowLimit : s.aboveLimit;
  const limit = low ? a.min_value : a.max_value;
  return {
    title: `${name} ${fmtReading(a.value)}${a.unit ? ` ${a.unit}` : ""}`.trim(),
    sub: [place, limit == null ? side : `${side} (${fmtReading(limit)})`].filter(Boolean).join(" · "),
    icon: "alert",
  };
}
