# Contributing

Issues and pull requests are welcome. Please keep changes focused and do not
commit secrets, personal data, real IP inventories, or machine-local paths
(`local.properties`, `.env`, absolute home-directory paths). CI runs a
denylist scan for exactly those.

## Server (`server/`)

```sh
cd server/api
pip install -r requirements-dev.txt
# tests need a real PostgreSQL 16 (see api/tests/conftest.py):
TEST_DATABASE_URL=postgresql+asyncpg://farmeez:farmeez@localhost:5432/farmeez_test pytest
cd ../web && npm ci && npm run dev
```

Or run the whole stack with Docker: `cd server && docker compose up -d --build`.

## Android (`android/`)

Needs JDK 21 and Android SDK 35. Put `sdk.dir=...` in `android/local.properties`
(never committed) or set `ANDROID_HOME`.

```sh
cd android
./gradlew testDebugUnitTest assembleDebug
```

## Ground rules

- Offline/LAN-first: new features must work without internet access.
- No site-specific names, networks or people in code, docs, seeds or tests —
  use neutral demo data ("Demo Farm", example addresses).
- Schema changes need a migration (server: Alembic · Android: Room migration
  + exported schema JSON).
- API changes must update `docs/SYNC-CONTRACT.md` if they affect the planned
  Android ↔ server sync.
