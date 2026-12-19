# Farmeez feature map

What this repository contains: the free, open-source software as
shipped today.

## Implemented

**Farmeez Go (Android, offline):**

- Farm assets and inventory (plants, animals, equipment, fields,
  buildings).
- QR identification and scanning.
- Activities and historical records.
- Tasks, reminders and notifications.
- Worker records.
- Photographs and location information.
- Reports (CSV/PDF) and local backups.

**Farmeez Hub (server + PWA, self-hosted on the farm LAN):**

- Farm management dashboard.
- Tasks and recurring schedules.
- Worker access and PIN authentication.
- Asset records and QR identification.
- Sensor monitoring and historical readings.
- Configurable environmental alerts.
- MQTT and HTTP sensor integration.
- Solar, battery, pump, aerator and feeder monitoring (watching only;
  see [Connecting devices](DEVICES.md)).
- Home Assistant integration.
- Automated database and photo backups.

## Explicit non-goals

- Government payroll/tax reporting (e.g. US-style FICA/social-security
  filings): out of scope for the Thai small-farm product. CSV export
  covers working with any accountant a farmer chooses.
- Gamification/streaks: farmer-first software, no points — just calm,
  useful records.
- Cloud lock-in: everything must keep working on the farm LAN with no
  internet.
