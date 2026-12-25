// Thin API client. The token lives in localStorage so a trusted phone stays signed in.
import { dictionaries } from "./i18n";
import { fetchAllPages } from "./paging";

export type Role = "owner" | "manager" | "worker";
export interface User {
  id: string;
  username: string;
  display_name: string;
  nickname?: string | null;
  short_name?: string;
  role: Role;
  lang: "en" | "th";
  theme: string | null;
  ui_mode: string | null;
  active: boolean;
  login_flags: Record<string, boolean>;
  has_password: boolean;
}
export interface Area {
  id: string;
  name: string;
  name_th: string | null;
  kind: string | null;
  notes: string | null;
  active: boolean;
}
export interface Asset {
  id: string;
  code: string;
  type: string;
  name: string;
  name_th: string | null;
  area_id: string | null;
  parent_id: string | null;
  photo_id: string | null;
  details: Record<string, string>;
  notes: string | null;
  status: string;
  condition?: string | null;
  lat?: number | null;
  lon?: number | null;
  gps_accuracy_m?: number | null;
  created_at: string;
  updated_at: string;
}
export interface Quantity {
  value: number;
  unit: string;
  label?: string | null;
}
export interface Log {
  id: string;
  type: string;
  status: "pending" | "done";
  title: string;
  notes: string | null;
  quantities: Quantity[];
  timestamp: string;
  due_date: string | null;
  due_time: string | null;
  assignee_id: string | null;
  area_id: string | null;
  schedule_id: string | null;
  completed_by: string | null;
  completed_at: string | null;
  primary_asset_id?: string | null;
  subtype?: string | null;
  created_by?: string | null;
  supersedes_id?: string | null;
  superseded?: boolean;
  assets: { id: string; code: string; type: string; name: string; name_th: string | null }[];
  photo_ids: string[];
}
export interface Schedule {
  id: string;
  title: string;
  notes: string | null;
  log_type: string;
  repeat: "daily" | "weekly" | "monthly";
  interval: number;
  start_date: string;
  end_date: string | null;
  due_time: string | null;
  assignee_id: string | null;
  area_id: string | null;
  asset_ids: string[];
  active: boolean;
}
export interface Latest {
  serial: string;
  point: string;
  value: number;
  recorded_at: string;
  previous_at?: string | null;
  interval_s?: number | null;
  unit: string | null;
  label: string;
}
export interface Device {
  serial: string;
  name: string | null;
  area_id: string | null;
  firmware: string | null;
  points: string[];
  last_seen: string | null;
  online: boolean;
  login_username?: string | null;
  login_created_at?: string | null;
}
/** One-time response when a manager makes a per-sensor MQTT login. */
export interface SensorLogin {
  serial: string;
  username: string;
  password: string;
  topic: string;
}
export interface Alert {
  id: number;
  device_serial: string;
  point: string;
  value: number | null;
  min_value: number | null;
  max_value: number | null;
  severity: string;
  message: string;
  triggered_at: string;
  acknowledged_at: string | null;
  acknowledged_by?: string | null;
  /** critical, and nobody is on the way: take over the screen */
  rings?: boolean;
  first_step?: { en: string; th: string };
  resolved_at: string | null;
  handled_at?: string | null;
  handled_by?: string | null;
  handled_log_id?: string | null;
  /** open = needs you now; handled_waiting = handled, reading still bad; resolved */
  state?: "open" | "handled_waiting" | "resolved";
  unit?: string | null;
}
export interface Threshold {
  id: number;
  device_serial: string;
  point: string;
  min_value: number | null;
  max_value: number | null;
  severity: "warning" | "critical";
  enabled: boolean;
}

const TOKEN_KEY = "farmeez.token";

export function getToken(): string | null {
  try {
    return localStorage.getItem(TOKEN_KEY);
  } catch {
    return null;
  }
}
export function setToken(token: string | null) {
  try {
    if (token) localStorage.setItem(TOKEN_KEY, token);
    else localStorage.removeItem(TOKEN_KEY);
  } catch {
    /* private mode: stay signed in for this tab only */
  }
}

export class ApiError extends Error {
  constructor(
    public status: number,
    message: string,
    /** True when no Hub answered at all (power cut, Wi-Fi down). */
    public network = false,
  ) {
    super(message);
  }
}

function uiLang(): "en" | "th" {
  try {
    const value = localStorage.getItem("farmeez.lang") ?? document.documentElement.lang;
    return value === "en" ? "en" : "th";
  } catch {
    return "th";
  }
}

function hubMessage(key: "noContactHub" | "hubProblem"): string {
  return dictionaries[uiLang()][key];
}

/** Turn a Hub 422 detail (string or validation list) into plain sentences. */
function detailText(detail: unknown): string {
  if (typeof detail === "string") return detail;
  if (Array.isArray(detail)) {
    return detail
      .map((item) => {
        if (typeof item === "string") return item;
        if (item && typeof item === "object") {
          const row = item as { loc?: unknown[]; msg?: string };
          const loc = Array.isArray(row.loc)
            ? row.loc.filter((part) => part !== "body" && part !== "query" && part !== "path").join(" ")
            : "";
          const msg = row.msg ?? JSON.stringify(item);
          return loc ? `${loc}: ${msg}` : msg;
        }
        return String(item);
      })
      .filter(Boolean)
      .join(" · ");
  }
  if (detail && typeof detail === "object") return JSON.stringify(detail);
  return detail == null ? "" : String(detail);
}

export async function api<T>(path: string, opts: { method?: string; body?: unknown; form?: FormData } = {}): Promise<T> {
  const headers: Record<string, string> = {};
  const token = getToken();
  if (token) headers.Authorization = `Bearer ${token}`;
  let body: BodyInit | undefined;
  if (opts.form) body = opts.form;
  else if (opts.body !== undefined) {
    headers["Content-Type"] = "application/json";
    body = JSON.stringify(opts.body);
  }
  const method = opts.method ?? (body ? "POST" : "GET");
  let res: Response;
  try {
    res = await fetch(path, { method, headers, body });
  } catch (err) {
    if (err instanceof DOMException && err.name === "AbortError") throw err;
    throw new ApiError(0, hubMessage("noContactHub"), true);
  }
  if (res.status === 401 && token) {
    setToken(null);
    window.location.assign("/login");
  }
  if (!res.ok) {
    let msg = "";
    try {
      const j = await res.json();
      msg = detailText(j.detail ?? j);
    } catch {
      /* not JSON: a proxy or crash page */
    }
    if (!msg) {
      if (res.status === 502 || res.status === 503 || res.status === 504) {
        throw new ApiError(res.status, hubMessage("noContactHub"), true);
      }
      if (res.status >= 500) msg = hubMessage("hubProblem");
      else msg = res.statusText;
    }
    throw new ApiError(res.status, msg);
  }
  if (res.status === 204) return undefined as T;
  return res.json() as Promise<T>;
}

/** Read every page from a list endpoint so a big farm never stops at one page. */
export function apiAll<T>(
  path: string,
  params: Record<string, string | number | boolean | undefined> = {},
): Promise<T[]> {
  return fetchAllPages(async (offset, limit) => {
    const q = new URLSearchParams();
    for (const [k, v] of Object.entries(params)) if (v !== undefined) q.set(k, String(v));
    q.set("limit", String(limit));
    q.set("offset", String(offset));
    return api<T[]>(`${path}?${q.toString()}`);
  });
}

/** All matching assets across pages; pickers and lookups stay complete above 1000 items. */
export function fetchAllAssets(
  params: Record<string, string | number | boolean | undefined> = {},
): Promise<Asset[]> {
  return apiAll<Asset>("/api/assets", params);
}

/** Shrink a camera photo on the phone before upload (max 2048 px, JPEG). */
async function shrink(file: File): Promise<Blob> {
  try {
    const bmp = await createImageBitmap(file, { imageOrientation: "from-image" });
    const scale = Math.min(1, 2048 / Math.max(bmp.width, bmp.height));
    const canvas = document.createElement("canvas");
    canvas.width = Math.round(bmp.width * scale);
    canvas.height = Math.round(bmp.height * scale);
    canvas.getContext("2d")!.drawImage(bmp, 0, 0, canvas.width, canvas.height);
    return await new Promise((ok, fail) => canvas.toBlob((b) => (b ? ok(b) : fail()), "image/jpeg", 0.85));
  } catch {
    return file; // older browsers: let the server do it
  }
}

/** Upload a photo immediately (online path). */
export async function uploadPhoto(file: File): Promise<string> {
  const form = new FormData();
  form.append("file", await shrink(file), "photo.jpg");
  const r = await api<{ id: string }>("/api/photos", { form });
  return r.id;
}

/** Photo queue item for offline storage. */
export interface QueuedPhoto {
  id: string;            // local UUID
  blob: Blob;            // shrunk JPEG
  kind: "asset" | "log"; // what it belongs to
  refId: string | null;  // asset id or log id (null = pending)
  at: string;            // ISO timestamp
}

/** IndexedDB helper for photo queue (handles large blobs better than localStorage). */
const PHOTO_DB_NAME = "farmeez-photos";
const PHOTO_STORE = "queue";

function openPhotoDb(): Promise<IDBDatabase> {
  return new Promise((resolve, reject) => {
    const req = indexedDB.open(PHOTO_DB_NAME, 1);
    req.onupgradeneeded = () => {
      const db = req.result;
      if (!db.objectStoreNames.contains(PHOTO_STORE)) {
        db.createObjectStore(PHOTO_STORE, { keyPath: "id" });
      }
    };
    req.onsuccess = () => resolve(req.result);
    req.onerror = () => reject(req.error);
  });
}

export async function queuePhoto(file: File, kind: "asset" | "log", refId: string | null): Promise<string> {
  const db = await openPhotoDb();
  const shrunk = await shrink(file);
  const id = crypto.randomUUID();
  const item: QueuedPhoto = { id, blob: shrunk, kind, refId, at: new Date().toISOString() };
  return new Promise((resolve, reject) => {
    const tx = db.transaction(PHOTO_STORE, "readwrite");
    tx.objectStore(PHOTO_STORE).add(item);
    tx.oncomplete = () => resolve(id);
    tx.onerror = () => reject(tx.error);
  });
}

export async function getQueuedPhotos(): Promise<QueuedPhoto[]> {
  const db = await openPhotoDb();
  return new Promise((resolve, reject) => {
    const tx = db.transaction(PHOTO_STORE, "readonly");
    const req = tx.objectStore(PHOTO_STORE).getAll();
    req.onsuccess = () => resolve(req.result);
    req.onerror = () => reject(req.error);
  });
}

export async function removeQueuedPhoto(id: string): Promise<void> {
  const db = await openPhotoDb();
  return new Promise((resolve, reject) => {
    const tx = db.transaction(PHOTO_STORE, "readwrite");
    tx.objectStore(PHOTO_STORE).delete(id);
    tx.oncomplete = () => resolve();
    tx.onerror = () => reject(tx.error);
  });
}

/** Upload a queued photo (online path). Returns the server photo ID. */
export async function uploadQueuedPhoto(item: QueuedPhoto): Promise<string> {
  const form = new FormData();
  form.append("file", item.blob, "photo.jpg");
  const res = await fetch("/api/photos", {
    method: "POST",
    headers: { Authorization: `Bearer ${getToken()}` },
    body: form,
  });
  if (!res.ok) throw new ApiError(res.status, "photo upload failed");
  const { id } = await res.json();
  return id;
}

/** Flush all queued photos. Returns number uploaded. */
export async function flushPhotoQueue(): Promise<number> {
  if (!getToken()) return 0;
  const items = await getQueuedPhotos();
  let sent = 0;
  for (const item of items) {
    try {
      await uploadQueuedPhoto(item);
      // If the photo was for a pending asset/log, the server returns the photo ID.
      // The caller should update the asset/log with this photo ID.
      await removeQueuedPhoto(item.id);
      sent++;
    } catch {
      break; // still offline or error
    }
  }
  return sent;
}

const blobCache = new Map<string, string>();
/** Photos need the auth header, so fetch them as blobs and use object URLs. */
export async function photoUrl(id: string, thumb = true): Promise<string> {
  const key = `${id}:${thumb}`;
  const hit = blobCache.get(key);
  if (hit) return hit;
  let res = await fetch(`/api/photos/${id}?thumb=${thumb}`, { headers: { Authorization: `Bearer ${getToken()}` } });
  // F2/A6: a TV code cannot use the general photo route; board pictures load
  // through the board-only address instead.
  if (res.status === 403) {
    res = await fetch(`/api/board/photos/${id}?thumb=${thumb}`, { headers: { Authorization: `Bearer ${getToken()}` } });
  }
  if (!res.ok) throw new ApiError(res.status, "photo");
  const url = URL.createObjectURL(await res.blob());
  blobCache.set(key, url);
  return url;
}

export async function openPdf(path: string) {
  const win = window.open("", "_blank");
  const res = await fetch(path, { headers: { Authorization: `Bearer ${getToken()}` } });
  const url = URL.createObjectURL(await res.blob());
  if (win) win.location.href = url;
  else window.location.href = url;
}

/** Download a file with the auth header (CSV/ZIP export): the browser needs a blob. */
export async function download(path: string, filename: string) {
  const res = await fetch(path, { headers: { Authorization: `Bearer ${getToken()}` } });
  const url = URL.createObjectURL(await res.blob());
  const a = document.createElement("a");
  a.href = url;
  a.download = filename;
  a.click();
  URL.revokeObjectURL(url);
}

/** Subscribe to live server events with the Authorization header (no token in URL). */
export function subscribeEvents(names: string[], onEvent: (name: string) => void): () => void {
  const wanted = new Set(names);
  let stopped = false;
  let controller: AbortController | null = null;
  let retry: number | undefined;

  const connect = async () => {
    if (stopped) return;
    controller = new AbortController();
    try {
      const res = await fetch("/api/events", {
        headers: {
          Authorization: `Bearer ${getToken() ?? ""}`,
          Accept: "text/event-stream",
        },
        signal: controller.signal,
      });
      if (!res.ok || !res.body) throw new Error(`events ${res.status}`);
      const reader = res.body.getReader();
      const decoder = new TextDecoder();
      let buffer = "";
      while (!stopped) {
        const { value, done } = await reader.read();
        if (done) break;
        buffer += decoder.decode(value, { stream: true });
        let cut = buffer.indexOf("\n\n");
        while (cut >= 0) {
          const block = buffer.slice(0, cut);
          buffer = buffer.slice(cut + 2);
          let eventName = "message";
          for (const line of block.split("\n")) {
            if (line.startsWith("event:")) eventName = line.slice(6).trim();
          }
          if (wanted.has(eventName)) onEvent(eventName);
          cut = buffer.indexOf("\n\n");
        }
      }
    } catch {
      // Abort or network failure: retry below unless disposed.
    }
    if (!stopped) retry = window.setTimeout(() => void connect(), 5000);
  };

  void connect();
  return () => {
    stopped = true;
    controller?.abort();
    window.clearTimeout(retry);
  };
}

export function today(): string {
  const d = new Date();
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;
}
