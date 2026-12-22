import { createContext, useContext, useEffect, useRef, useState } from "react";
import { api, ApiError, photoUrl, uploadPhoto, queuePhoto, type Area, type User } from "./api";
import { useT } from "./i18n";

export const UserContext = createContext<{ user: User | null; setUser: (u: User | null) => void }>({
  user: null,
  setUser: () => {},
});
/** Hub capabilities from /api/hub/info; extension pages gate on them. */
export const CapabilitiesContext = createContext<string[]>([]);
export const useUser = () => useContext(UserContext);
export const useCapabilities = () => useContext(CapabilitiesContext);
export const isManager = (u: User | null) => !!u && (u.role === "owner" || u.role === "manager");

/** A random UUID v4 for retry-safe records; works without crypto.randomUUID. */
export function newId(): string {
  if (typeof crypto.randomUUID === "function") return crypto.randomUUID();
  const bytes = crypto.getRandomValues(new Uint8Array(16));
  bytes[6] = (bytes[6] & 0x0f) | 0x40; // version 4
  bytes[8] = (bytes[8] & 0x3f) | 0x80; // variant 10xx
  const hex = Array.from(bytes, (b) => b.toString(16).padStart(2, "0")).join("");
  return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`;
}

/** Load data on mount and when deps change; refetch on live server events. */
export function useLoad<T>(load: () => Promise<T>, deps: unknown[] = [], liveEvents: string[] = []) {
  const [data, setData] = useState<T | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [status, setStatus] = useState<number | null>(null);
  const [at, setAt] = useState<number | null>(null);
  const [tick, setTick] = useState(0);
  useEffect(() => {
    let alive = true;
    load()
      .then((d) => alive && (setData(d), setError(null), setStatus(null), setAt(Date.now())))
      .catch(
        (e) =>
          alive &&
          (setError(String(e.message ?? e)), setStatus(e instanceof ApiError ? e.status : null)),
      );
    return () => {
      alive = false;
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [...deps, tick]);
  useLive(liveEvents, () => setTick((t) => t + 1));
  return { data, error, status, at, reload: () => setTick((t) => t + 1), setData };
}

type Listener = (event: string) => void;
const listeners = new Set<Listener>();
export function emitLive(event: string) {
  listeners.forEach((l) => l(event));
}
export function useLive(events: string[], fn: () => void) {
  const ref = useRef(fn);
  ref.current = fn;
  const key = events.join(",");
  useEffect(() => {
    if (!key) return;
    const wanted = new Set(key.split(","));
    const l: Listener = (e) => wanted.has(e) && ref.current();
    listeners.add(l);
    return () => void listeners.delete(l);
  }, [key]);
}

export function useAreas() {
  return useLoad(() => api<Area[]>("/api/areas"), [], []).data ?? [];
}

export function useUsers() {
  return useLoad(() => api<User[]>("/api/users"), [], []).data ?? [];
}

export function Photo({ id, thumb = true, alt = "", onMissing }: { id: string; thumb?: boolean; alt?: string; onMissing?: () => void }) {
  const [src, setSrc] = useState<string>();
  useEffect(() => {
    photoUrl(id, thumb).then(setSrc).catch(() => { setSrc(undefined); onMissing?.(); });
  }, [id, thumb]);
  return src ? <img className="photo" src={src} alt={alt} /> : <div className="photo placeholder" />;
}

/** Camera button that uploads immediately when online, queues when offline. */
export function PhotoInput({ onPhoto, label, kind, refId }: { onPhoto: (id: string) => void; label?: string; kind: "asset" | "log"; refId?: string }) {
  const { s } = useT();
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState<string>();
  const [offline, setOffline] = useState(false);
  return (
    <label className="btn secondary photo-btn">
      {busy ? "..." : (label ?? (offline ? (s.takePhoto + " (offline)") : s.takePhoto))}
      <input
        type="file"
        accept="image/*"
        capture="environment"
        hidden
        disabled={busy}
        onChange={async (e) => {
          const f = e.target.files?.[0];
          e.target.value = "";
          if (!f) return;
          setBusy(true);
          setErr(undefined);
          try {
            onPhoto(await uploadPhoto(f));
            setOffline(false);
          } catch (x) {
            // Network error: queue for later upload
            const msg = String((x as Error).message);
            if (msg.includes("NetworkError") || msg.includes("Failed to fetch") || msg.includes("offline")) {
              const id = await queuePhoto(f, kind, refId ?? null);
              setOffline(true);
              // For now, return a local ID so the UI can proceed
              onPhoto(`local:${id}`);
            } else {
              setErr(msg);
            }
          } finally {
            setBusy(false);
          }
        }}
      />
      {err && <span className="error">{err}</span>}
      {offline && <span className="muted small">Queued for upload</span>}
    </label>
  );
}

export function areaName(areas: Area[], id: string | null, lang: string) {
  const a = areas.find((x) => x.id === id);
  if (!a) return "";
  return lang === "th" && a.name_th ? a.name_th : a.name;
}

export function itemName(a: { name: string; name_th: string | null }, lang: string) {
  return lang === "th" && a.name_th ? a.name_th : a.name;
}

export { personName, personInitial } from "./person";

export function fmtDate(iso: string | null, lang: string) {
  if (!iso) return "";
  const d = new Date(iso.length === 10 ? iso + "T00:00:00" : iso);
  // Gregorian calendar in both languages, so dates match records and labels.
  return d.toLocaleDateString(lang === "th" ? "th-TH-u-ca-gregory" : "en-GB", { day: "numeric", month: "short", year: "numeric" });
}

export function fmtDateTime(iso: string, lang: string) {
  const d = new Date(iso);
  return d.toLocaleString(lang === "th" ? "th-TH-u-ca-gregory" : "en-GB", {
    day: "numeric",
    month: "short",
    hour: "2-digit",
    minute: "2-digit",
  });
}