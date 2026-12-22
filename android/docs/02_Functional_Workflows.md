# Document 02 — Functional Workflows & Business Rules (Resolved)

Source: ChatGPT Doc 02, re-pointed at the schema in `01_Database_Schema.md`. No material change to the workflows themselves — ChatGPT's functional spec was the strongest source document in the set. Field names updated to match resolved entities.

---

## 1. Core Business Rules

- Single owner per farm; 0–10 part-time workers who **cannot log in** (no auth in v1 — see §11).
- Offline-first: 100% of core CRUD works with no network.
- One local SQLite (Room) database, one `FarmProfileEntity` row.
- Every `AssetEntity` can have: photos, notes, documents, a QR code, GPS, and activity history.
- Activities are immutable: editing writes a new `ActivityEntity` row with `supersedesActivityId` set and marks the old row `isSuperseded = true`. Never `UPDATE` an existing activity's business fields in place.
- Soft delete only: `isArchived = true`, rows are never physically removed. Deleting a Plant retains its Activities; selling an Animal retains its history; retiring Equipment retains its service history; a Task, once completed, becomes read-only.

## 2. Asset Relationships

```
FarmProfile (single row)
  └── Assets (type: FIELD | PLANT | ANIMAL | EQUIPMENT | BUILDING | INFRASTRUCTURE | INVENTORY_ITEM | LOCATION)
        ├── Activities  (assetId FK, required; optional extra linked assets via activity_related_assets)
        ├── Photos, Documents (assetId OR activityId FK)
        ├── Tasks (assetId FK, optional)
        └── Reminders (assetId FK, optional)
Workers
  ├── Activities (workerId FK, optional)
  └── Tasks (assignedWorkerId FK, optional)
```

## 3. QR Code Rules

- QR payload = a short public code only (`qrCodeId`, e.g. `FARM-9F2C84E1`), never raw farm data.
- `qrCodeId` is a separate, mutable, unique-indexed column on `AssetEntity` — **not** the primary key. Regenerating a QR label just writes a new `qrCodeId`; the previous code becomes an orphaned lookup miss (per rule: "QR regenerated → previous QR invalidated").
- Flow: `Scan → ML Kit reads qrCodeId → AssetDao.getByQrCode() → open AssetDetailRoute(assetId)`.

## 4. Plant Workflow

```
Add Plant → Choose Field (parentAssetId) → Species → Variety → Plant Date
→ Photos → Capture GPS → Generate QR → Save
```
Quick actions on a Plant: Harvest, Water, Fertilize, Spray, Prune, Inspect, Note.

## 5. Harvest Workflow

```
Scan/Select Plant → Activity type = HARVEST → Enter Quantity + Unit (ActivityQuantityEntity)
→ Photos (optional) → Save
```
On save (repository-layer, not DB trigger — keeps logic testable in Kotlin, not SQL):
1. Update `PlantDetailsEntity.lastHarvestDate` and increment `yieldTotal`.
2. Insert the `ActivityEntity` (type HARVEST) + its `ActivityQuantityEntity` rows.
3. If a `ReminderEntity` (type HARVEST) exists for this asset, mark completed and optionally schedule the next one from a recurrence rule.

## 6. Animal Workflow

```
Add Animal → Individual or Group (isGroup/groupCount) → Species → Breed
→ Birth/Purchase Date → Photos → GPS → QR → Save
```
Quick actions: Feed, Vaccinate, Health Check, Weight, Breed (→ creates a HATCH activity + optionally a new Animal asset), Butcher (→ sets `status = RETIRED`, history retained), Note.

## 7. Equipment Workflow

```
Add Equipment → Type → Brand → Model → Serial → Purchase Date → Photo → QR
→ Service Interval (days/hours) → Save
```
Quick actions: Service (updates `runningHours`, `nextServiceDate`), Fuel, Inspect, Note. Retiring equipment sets `status = RETIRED`; history retained.

## 8. Inventory Workflow

```
Add Item → Category → Quantity → Unit → Minimum Stock → Supplier → Save
```
Usage: any `ActivityInventoryUsageEntity` row decrements `InventoryDetailsEntity.quantity` in the same transaction as the activity insert. If the resulting quantity < `minimumStock`, enqueue a `NotificationEntity` (type `LOW_INVENTORY`). Zeroed inventory is retained, never deleted.

## 9. Activity Workflow (generic entry point)

```
New Activity → Choose Type → Scan QR (optional) or Select Asset → Date → Worker
→ Notes → Photos → Inventory Used (optional) → Save
```
This is the shared modal behind every quick-action button above; the asset/type/quantity fields are just pre-filled differently depending on entry point.

## 10. Task Workflow

```
Create: Title → Asset (optional) → Priority → Due Date → Assign Worker → Reminder → Save
Complete: Timestamp → Worker → Notes → Photo (optional) → status = COMPLETED (read-only from here on)
```

## 11. Worker Workflow

```
Add Worker → Name → Phone → Role → Active
```
Workers never authenticate. They exist only as an assignable/attributable label on Tasks and Activities — this is intentional (no login = zero account-recovery support burden for a single-owner offline app) and should not be "fixed" by adding auth later without a deliberate product decision.

## 12. Notification Rules

Generated automatically by repository-layer logic (WorkManager periodic checks), never by a manual trigger:

| Trigger | Source check |
|---|---|
| Task Due / Task Overdue | `TaskEntity.dueDate` vs now, `status != COMPLETED` |
| Harvest Due | `PlantDetailsEntity.expectedHarvestDate` approaching |
| Vaccination Due | `ReminderEntity` type `VACCINATION_REMINDER` |
| Maintenance Due | `EquipmentDetailsEntity.nextServiceDate` approaching |
| Inventory Low | `InventoryDetailsEntity.quantity < minimumStock` |
| Weather Alert | `WeatherCacheEntity` payload thresholds (severe rain/heat/wind) |
| Backup Reminder | last successful backup timestamp > 24h ago |

## 13. Search

Global search indexes: asset name, species, variety, serial number, worker name, task title, activity type, and `qrCodeId` (exact match). Supports partial match, voice input (Android `SpeechRecognizer`), and QR/barcode scan as alternate "search" entry points. Live-updates as the user types (debounced `Flow` query, ~250ms).

## 14. Calendar

Displays: Tasks (by `dueDate`), Activities (by `startedAt`), harvest due dates, service due dates, births/vaccinations due, and custom `ReminderEntity` rows. Tapping any item opens its record.

## 15. Reports

| Report | Source |
|---|---|
| Activity Summary | `ActivityEntity` grouped by type/date range |
| Harvest Summary | `ActivityQuantityEntity` where parent activity type = HARVEST |
| Inventory Levels / Usage | `InventoryDetailsEntity` + `ActivityInventoryUsageEntity` |
| Equipment Service | `EquipmentDetailsEntity` service dates/hours |
| Animal / Plant Register | `AssetEntity` + respective details table |
| Task Completion | `TaskEntity` by status/date |
| Expense Summary | `InventoryDetailsEntity.unitCost` × usage + Equipment purchase/fuel activities |
| Worker Activity | `ActivityEntity` grouped by `workerId` |

Export: CSV (flat, one file per report) and PDF (formatted, for printing/sharing), both via Android Share Sheet. Date filters: Today / Week / Month / Year / Custom range.

## 16. Backup Rules

- Automatic local backup: daily, silent (WorkManager).
- Manual backup/restore: one tap each.
- Package format: single ZIP —
  ```
  backup.zip
    database.db
    photos/
    documents/
    settings.json
  ```
- Restore **completely replaces** existing local data, only after explicit user confirmation (irreversible — the confirmation dialog must say so plainly).

## 17. GPS Rules

- Captured automatically via `FusedLocationProviderClient` (see `04_Technical_Architecture_and_Build_Setup.md` for the corrected implementation) whenever an asset or activity is created/updated.
- Manual override always allowed (drag-pin on map).
- Google Maps only (no alternate map provider in v1).
- Stored: latitude, longitude, accuracy (meters), timestamp. Optional field polygon (`FieldDetailsEntity.polygonJson`).

## 18. Attachment Rules

Photos, PDFs, manuals, receipts, certificates, and (optional) videos are allowed on every asset and every activity. No attachment count limit; storage is bounded only by device space, and the backup ZIP is expected to grow accordingly — surface a device-storage warning in Settings once local media exceeds a configurable threshold rather than silently failing.

## 19. Localization

Every UI string is a translation key (`strings.xml` — see Document 04). Supported: English, Thai. Language switches instantly, no restart. The paddy-rice `Tang → kg` conversion constant (default 15) lives in Settings as a **user-editable** value, not a hardcoded constant — actual weight per thang varies with moisture content and grain variety, so a hardcoded value will silently misreport yield for some farmers/regions.

## 20. Deferred (see Document 06)

AI Advisor, Drone Logs, IoT Sensors, Weather Station hardware, Cloud Sync, Multi-user, Web Dashboard, Livestock Genetics, Smart-home device control (Matter/Home Assistant/HomeKit/Tuya), LINE/WhatsApp bot, cloud Vision-AI photo triage. All must be optional extensions that do not require changes to the core schema or navigation graph above.
