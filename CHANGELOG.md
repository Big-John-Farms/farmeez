# Changelog

All notable changes to Farmeez are documented here. Format based on
[Keep a Changelog](https://keepachangelog.com/).

## [Unreleased]

### Fixed

- Hub: the last column of the alert limits table lines up with its row.

### Added

- Hub: calendar with drag and drop, stock with a full move history, simple money
  and sale records, harvests, weighing, treatment holds, search, a TV board,
  12 color themes in dark and light, and phone pairing with a QR code.
- Hub: restore from the web page, with a safety copy and undo.
- Go: urgent Hub alerts sound on the phone while the app is open.
- Go: new design, connection to a Hub, and records that are sent when the phone
  is back in range. New and not yet field-tested.
- Hub: solar, battery, grid, pump, aerator and feeder readings have Thai and
  English names and units. On/off values sent as `true`/`false` are now stored
  (they were ignored before), shown as On/Off, and can raise an alert when
  something stops. Monitoring only. See `docs/DEVICES.md`.
- Project roadmap in `docs/ROADMAP.md`.

### Changed

- Hub: the web app opens in the browser and is no longer an installable offline
  app. Phones that installed it clean themselves up on the next visit.
- A sale is one simple record with a receipt number and one money-in entry.
- A stock purchase with a price is also saved once in Money.
- Money is shown in whole baht; the records keep the satang.
- New Farmeez logo in the README, web app and Android launcher.
- Documentation uses American English spelling throughout.

## [0.1.0] — 2026-12-16 (initial public release)

First public release of the Farmeez suite, bringing together the two
components developed since August 2026. They are tested in development,
but not yet field-tested on a working farm:

- **Farmeez Hub (server) beta 0.1** — Docker bundle (FastAPI/PostgreSQL/
  Caddy/Mosquitto) with a Thai/English PWA: today's/overdue tasks,
  repeating schedules, QR-labeled items with photos and history, worker
  PIN login, MQTT/HTTP sensors with threshold/offline alerts and Home
  Assistant discovery, nightly backups.
- **Farmeez Go (Android) v1.0.1** — fully offline field app: typed assets
  with QR labels, immutable activity log with photos/GPS, tasks/calendar,
  workers, reports (CSV/PDF), on-device backup, Thai unit converters
  (rai/ngan/wa), species-care catalog.
- Suite documentation: architecture, sync contract (proposal), feature
  map and roadmap.
