# Farmeez Go (Android app)

Android field app for small farms: plants, animals, equipment, inventory,
fields and buildings, tasks, workers, activity logs with photos and GPS,
calendar, QR labels, notifications, reports and backup. Thai and English.
Works fully offline — no account, no server required.

Part of the [Farmeez](../README.md) suite. The Hub (server/PWA) is the team
dashboard; Go is the phone app you carry in the field. Sync between them is
planned — see [Sync Contract](../docs/SYNC-CONTRACT.md) and
[Roadmap](ROADMAP.md).

## Status

- Version 1.0.1 (build 65), single user / single phone, offline-first.
- Hardening included: backup/restore safety, DB transactions, idempotent
  task completion, Thai-locale CE dates.
- Multi-user sync with the Hub is planned — see the
  [Sync Contract](../docs/SYNC-CONTRACT.md).

## Stack

Kotlin 2.x, Jetpack Compose (BOM 2024.12.01), Material 3, Room (schema v4,
migrations in `FarmDatabase.kt`, exported schemas in `app/schemas/`), Hilt,
WorkManager, DataStore, CameraX + ML Kit (QR), ZXing (QR labels), Coil,
Play Services Location, Timber.
minSdk 26, targetSdk 35, one `:app` module.
Package id `app.farmeez.go`; the displayed app name is **Farmeez Go**
(ฟาร์มีซ โก).

## Build

Needs a full JDK 21 and the Android SDK 35.

```bash
./gradlew --no-daemon assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
./gradlew testDebugUnitTest
```

Point Gradle at your SDK via `local.properties` (`sdk.dir=...`, never
committed) or the `ANDROID_HOME` environment variable.

## Layout

```
app/src/main/java/app/farmeez/go/
  data/        Room entities, DAOs, repositories, use cases, backup, notifications, weather, species catalogue
  feature/     one folder per screen group (ViewModel + Screen)
  ui/          theme, navigation (FarmNavHost, Screen), shared components (SatelliteMap, QuickActionBar, ...)
  utils/       Thai unit converter (rai/ngan/wa), GeoJSON, QR, date formats
docs/          specifications 00–06 (schema, workflows, UI, architecture, coding standards, deferred scope)
```

## Data model in one paragraph

Every physical thing is a row in `assets` (8 types) with a type-specific detail table.
Work is recorded as immutable `activities` (edits create a new row) with quantities,
inventory usage, photos and GPS. Tasks, reminders, notifications, workers and documents
hang off assets. All primary keys are UUIDs, which makes later server sync straightforward.

Worker records can include phone, pay type/rate and personal-data notes.
That data never leaves the phone except in backups/exports you create —
treat backup ZIPs as sensitive.

## Backups

Daily ZIP (database + photos + settings) in the app's private storage, last 5 kept.
These stay on the phone. Copy them off the phone until Hub sync exists.
