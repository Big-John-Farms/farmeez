# Farmeez Hub (server, beta 0.1)

Farm management server for small farms: one Docker Compose bundle plus a web
app for computers, tablets and phones. Thai and English.
Part of the [Farmeez](../README.md) suite — see
[Architecture](../docs/ARCHITECTURE.md) and the
[Feature Map](../docs/FEATURE-MAP.md).

## What's in the beta

- **Today**: each worker sees their tasks for today and anything overdue, and ticks them off with an optional photo, note and quantity.
- **Scan**: point the phone at a QR label to open that plant, animal, pond or machine. A code can also be typed in.
- **Items**: add an item with a photo and details, then print A4 sheets of QR labels. Each item keeps a history of everything logged against it.
- **Tasks**: one-off or repeating (daily, weekly or monthly) and assigned to a person. A notification is sent when a task is assigned and again before it is due.
- **Sensors**: readings arrive over MQTT or HTTP. Set minimum and maximum limits to get alerts, view history charts, and see an offline alert when a device stops reporting.
- **Home Assistant**: every sensor point is published through MQTT discovery, so Home Assistant and Frigate setups on the same broker see it automatically.
- **Calendar**: day, week and month. Drag a job to another day or time.
- **Stock, money and sales**: what came in and went out, what is left, and a simple sale record.
- **Treatment holds**: a sale or harvest made during a hold is kept and flagged for review.
- **TV board**: a read-only screen for the farm, without money.
- **Settings**: people (workers sign in with a PIN), areas, notifications, backups, and the phone certificate.

## Install

On any Linux machine on the farm network:

```sh
./install.sh
```

The script installs Docker if it's missing (Debian/Ubuntu), writes `.env` with fresh secrets and the machine's IP address, starts everything, and prints the address to open. It never overwrites an existing `.env`.

Manual alternative: `cp .env.example .env`, fill it in, then `docker compose up -d --build`.

Then open `https://<server-ip>` and create the owner account. Give the server a fixed IP address (a DHCP reservation in the router) so phones and sensors can always find it.

### Phones (one-time)

1. Connect the phone to the farm Wi-Fi.
2. Open `http://<server-ip>/ca.crt` and install the certificate:
   - **Android:** Settings → Security → Install certificate → CA certificate.
   - **iPhone:** Settings → Profile Downloaded → Install. Then go to Settings → General → About → Certificate Trust Settings and turn on full trust for the certificate.
3. Open `https://<server-ip>`.

To connect the Farmeez Go app, open People on the Hub, choose the phone button next to the person, and scan the code with the app.

### Sensors and controllers

- **MQTT:** publish JSON to `farm/<serial>/sensors` on port 1883, using the `devices` login from `.env`.
- **HTTP:** `POST /api/sensors` with header `X-Ingest-Key`.
- **Payload:** a flat JSON object, for example `{"ph": 7.1, "do_mg_l": 5.2, "temp1_c": 28.4}`.
- **Solar, pumps, aeration and feeders:** see [Connecting devices](../docs/DEVICES.md).

### Backups

- Every night at the hour set in Settings, Farmeez Hub writes the database and photos to `BACKUP_PATH`.
- `BACKUP_PATH` can be a local folder or a mounted network share.
- Choose the folder name and how many copies to keep in Settings → Backups.
- To restore, open Settings → Data and backup → Restore. The Hub saves a safety copy first, and the restore can be undone.
- By hand: use `pg_restore` with the `db.dump` file inside the archive, then copy back the `photos/` folder.

## Layout

| Path | What |
|---|---|
| `api/` | FastAPI backend, PostgreSQL models, migrations and tests |
| `web/` | React web app and the Caddy web server config |
| `deploy/mosquitto/` | MQTT broker config. Anonymous access is off. |
| `docker-compose.yml` | web, api, db, mqtt |

## Development

```sh
cd api && pip install -r requirements-dev.txt
TEST_DATABASE_URL=postgresql+asyncpg://farmeez:farmeez@localhost:5432/farmeez_test pytest
cd ../web && npm ci && npm run dev
```

Tests run against a real PostgreSQL 16 database named by
`TEST_DATABASE_URL` (see `api/tests/conftest.py`); CI provisions one.
