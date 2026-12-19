# Farmeez architecture

Farmeez is one suite, two main parts, designed to converge:

```
┌─────────────────────────────┐   LAN (HTTPS)    ┌──────────────────────────┐
│ Farmeez Hub (server/)       │◄────────────────►│ Phones (PWA) + sensors   │
│  FastAPI · PostgreSQL 16    │   MQTT / HTTP    │  MQTT devices, HA/Frigate│
│  Caddy · Mosquitto          │                  └──────────────────────────┘
│  Docker Compose bundle      │
└──────────────┬──────────────┘
               │ planned sync (docs/SYNC-CONTRACT.md)
┌──────────────▼──────────────┐
│ Farmeez Go         │
│ Android · Kotlin · Room     │  fully offline today;
│  (android/)                 │  sync is planned (see docs/SYNC-CONTRACT.md)
└─────────────────────────────┘
```

## Farmeez Hub (`server/`)

- **API** — FastAPI (async SQLAlchemy 2, PostgreSQL 16, Alembic migrations):
  auth (owner password; worker 6-digit PIN; login throttling), users/roles,
  areas, assets ("items") with QR codes and photos, logs, tasks + schedules,
  devices/readings/thresholds/alerts, settings, backups, WebAuthn-style push
  subscriptions, SSE events.
- **Web PWA** — React/TypeScript/Vite + Caddy (Today, Tasks, Items, Scan,
  Sensors, Login, Settings). Installable on Android/iPhone home screens.
- **Sensors** — MQTT (`farm/<serial>/sensors`, authenticated broker) or
  `POST /api/sensors` with ingest key; every sensor point is republished via
  MQTT discovery for Home Assistant / Frigate.
- **Ops** — one `docker-compose.yml` (web, api, db, mqtt); `install.sh`
  writes `.env` with fresh secrets and never overwrites it. Nightly backups
  of DB + photos to a configurable path.

## Farmeez Go (`android/`)

Kotlin · Jetpack Compose · Room (schema v4, exported schemas) · Hilt ·
WorkManager · CameraX + ML Kit QR · Coil · Timber. Package id
`app.farmeez.go`.

- Every physical thing is a row in `assets` (8 types) with a type-specific
  detail table (plant/animal/equipment/field/inventory/…). Keys are UUIDs.
- Work is recorded as immutable `activities` (edits append a new row) with
  quantities, inventory usage, photos and GPS. Tasks, reminders,
  notifications, workers and documents hang off assets.
- Reports export CSV/PDF; backup is a daily ZIP (DB + photos + settings) in
  app-private storage.
- The only network call today is Open-Meteo weather (no key, coarse
  coordinates). Sync to Hub does not exist yet — see the sync contract.

## Domain mapping (today → suite)

| Concept | Hub | Go (Android) |
|---|---|---|
| Item/asset | unified `assets` (plant/animal/pond/machine) | typed `assets` + detail tables |
| Work record | `logs` (incl. tasks) | immutable `activities` |
| Recurring work | `schedules` → generated tasks | tasks + reminders |
| Person | `users` (roles, PIN for workers) | `workers` (pay type/rate, phone, personal notes) |
| Place | `areas` | fields + farm profile |
| Sensor | devices/readings/thresholds/alerts | — |

## Principles (non-negotiable)

1. **Offline-first LAN.** No domain, account or cloud service required.
2. **Generic software.** Site-specific names/IPs/people are configuration
   (env, settings, DB), never code.
3. **Privacy by default.** Farm data stays on farm hardware; exports are
   explicit user actions.
4. **Open interfaces.** MQTT + Home Assistant discovery; documented HTTP.
5. **Original code.** Third-party components are used only under their own
   licenses (see THIRD-PARTY-NOTICES.md); no external project's code, text
   or assets are copied in.
