// Thin API client. The token lives in localStorage so a trusted phone stays signed in.

export type Role = "owner" | "manager" | "worker";
export interface User {
  id: string;
  username: string;
  display_name: string;
  role: Role;
  lang: "en" | "th";
  active: boolean;
  has_pin: boolean;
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
  unit: string | null;
  label: string;
  kind: "state" | "number";
}
export interface Device {
  serial: string;
  name: string | null;
  area_id: string | null;
  firmware: string | null;
  points: string[];
  last_seen: string | null;
  online: boolean;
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
  resolved_at: string | null;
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
  ) {
    super(message);
  }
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
  } catch (e) {
    // No network (worker out of Wi-Fi range): keep completions and logs and send them later.
    if (method === "POST" && !opts.form && QUEUEABLE.test(path)) {
      enqueue({ path, body: opts.body ?? {}, at: new Date().toISOString() });
      return { queued: true } as T;
    }
    throw e;
  }
  if (res.status === 401 && token) {
    setToken(null);
    window.location.assign("/login");
  }
  if (!res.ok) {
    let msg = res.statusText;
    try {
      const j = await res.json();
      msg = typeof j.detail === "string" ? j.detail : JSON.stringify(j.detail);
    } catch {
      /* not JSON */
    }
    throw new ApiError(res.status, msg);
  }
  if (res.status === 204) return undefined as T;
  return res.json() as Promise<T>;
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
  const res = await fetch(`/api/photos/${id}?thumb=${thumb}`, { headers: { Authorization: `Bearer ${getToken()}` } });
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

export function today(): string {
  const d = new Date();
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;
}

// ── Offline outbox ────────────────────────────────────────────────────────
// Task completions and new logs made without a connection are stored on the
// phone and sent, in order, as soon as the server can be reached again.
// Completing a task twice is harmless on the server.

const OUTBOX_KEY = "farmeez.outbox";
const QUEUEABLE = /^\/api\/(tasks\/[0-9a-f-]+\/complete|logs)$/;
export interface Queued {
  path: string;
  body: unknown;
  at: string;
}

export function outbox(): Queued[] {
  try {
    return JSON.parse(localStorage.getItem(OUTBOX_KEY) ?? "[]");
  } catch {
    return [];
  }
}
function saveOutbox(items: Queued[]) {
  try {
    localStorage.setItem(OUTBOX_KEY, JSON.stringify(items));
  } catch {
    /* storage unavailable */
  }
  window.dispatchEvent(new Event("farmeez-outbox"));
}
function enqueue(item: Queued) {
  saveOutbox([...outbox(), item]);
}
/** Task ids completed offline but not yet sent (hide them from the to-do list). */
export function queuedTaskIds(): Set<string> {
  return new Set(outbox().map((q) => q.path.match(/^\/api\/tasks\/([^/]+)\/complete$/)?.[1]).filter(Boolean) as string[]);
}

let flushing = false;
export async function flushOutbox(): Promise<number> {
  if (flushing || !getToken()) return 0;
  flushing = true;
  let sent = 0;
  try {
    for (;;) {
      const [next] = outbox();
      if (!next) break;
      let res: Response;
      try {
        res = await fetch(next.path, {
          method: "POST",
          headers: { "Content-Type": "application/json", Authorization: `Bearer ${getToken()}` },
          body: JSON.stringify(next.body),
        });
      } catch {
        break; // still offline
      }
      if (res.status === 401 || res.status >= 500) break; // try again later
      // 2xx done; other 4xx (e.g. task deleted meanwhile) can never succeed, so drop it.
      saveOutbox(outbox().slice(1));
      sent++;
    }
  } finally {
    flushing = false;
  }
  return sent;
}