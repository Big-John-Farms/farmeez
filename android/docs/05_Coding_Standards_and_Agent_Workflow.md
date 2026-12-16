# Document 05 — Coding Standards & Agentic Build Workflow (Resolved)

ChatGPT's Roadmap document was the strongest source for *process* and required almost no change. It is carried forward here, updated to reference the resolved schema/entity names from Documents 01–04.

## 1. Coding Standards

- Kotlin only, Compose only, MVVM + Repository pattern, Material 3.
- One class per file. No Compose screen file over ~300 lines — extract components.
- ViewModels hold UI state only, no SQL, no direct DAO access — Repository is the only DB boundary.
- DAOs contain SQL only, nothing else.
- No hardcoded strings — always `strings.xml`. No hardcoded numeric constants that are actually farmer-configurable (e.g. `paddyTangToKg`) — those live in Settings/DataStore.
- Icons: Material Symbols Rounded only, filled, no mixed icon packs.
- Comments explain *why*, never restate obvious code.
- Logging: Timber; strip debug logging from release builds.
- No `TODO()`, no `FIXME`, no commented-out code in anything committed to `main`/`develop`.

## 2. Naming

`AssetEntity` → `AssetDao` → `AssetRepository` (or `PlantRepository` etc. per Document 01 §10) → `PlantViewModel` → `PlantDetailScreen`. Consistent suffixing, no abbreviations.

## 3. Git Workflow

```
main
develop
feature/<module>     e.g. feature/plants, feature/qr, feature/tasks
```
Commit format: `feat: / fix: / refactor: / docs: / test:`. Merge to `develop` only after: builds clean, tests pass, review checklist (below) passes.

## 4. Agentic Development Protocol

```
1. Read Spec (the relevant section of Documents 01–04)
   ↓
2. Generate ONE file (never a module, never "the whole app")
   ↓
3. Compile & fix immediately — never let errors accumulate
   ↓
4. Run the review checklist
   ↓
5. Commit
   ↓
6. Next file
```

**Recommended tooling split** (agent-agnostic — use whichever is actually available):
- **Coding agent** (Claude Code, OpenCode, Codex, Aider, or Android Studio's built-in AI assistant) does the file-by-file generation described above.
- **Android Studio** is used for compiling, the emulator, and interactive debugging — not as the primary code generator.
- A separate reviewing model/session (or a second pass by the same agent) applies the checklist below before every commit — catching an agent's own mistakes in the same context it wrote them in is unreliable.

### Review checklist (every generated file, before commit)

- [ ] Compiles with zero warnings introduced
- [ ] Follows naming convention in §2
- [ ] No duplicated logic already in another file
- [ ] No unused imports
- [ ] No hardcoded strings (resource keys only)
- [ ] Error handling present on every DB/IO call
- [ ] Idiomatic Kotlin (no Java-style boilerplate)
- [ ] No commented-out code, no `TODO()`/`FIXME`
- [ ] If it's a DAO/Entity: matches Document 01 exactly — field names, FK, cascade rules

## 5. Prompt Templates

**Good prompt** (narrow, one file, explicit spec reference):
```
Read /docs/01_Database_Schema.md, section 4 (Activity).
Implement ActivityEntity.kt exactly as specified, including the
ActivityRelatedAssetEntity and ActivityInventoryUsageEntity tables in the same section.
Use Room annotations. Kotlin only. No placeholders. Modify only these three files.
```

**Bad prompt** (avoid):
```
Build the activity logging feature.
```

## 6. Build Order (MVP milestones)

```
01 Gradle/project bootstrap        08 Components (Document 03 §6)
02 Theme (Document 03 §2)           09 Dashboard (fake data first)
03 Navigation shell (empty screens) 10 Connect dashboard to Room
04 Room database + all entities     11 Plants module (full vertical slice)
05 All DAOs                         12 Animals module
06 All Repositories                 13 Equipment module
07 All ViewModels                   14 Inventory module
                                     15 Fields module
                                     16 Tasks + Workers
                                     17 Activities (generic QuickLog wizard)
                                     18 Camera + Photos
                                     19 QR generation + scanning
                                     20 Notifications (WorkManager)
                                     21 Reports (CSV/PDF)
                                     22 Backup/Restore
                                     23 Maps
                                     24 Settings + Localization (EN/TH)
                                     25 (Deferred — see Document 06) AI / Sync / Smart-home
```
Every numbered step must leave the app in a runnable, compiling state. Commit after each.

## 7. Milestones

| Milestone | Scope |
|---|---|
| Alpha | Dashboard, Plants, Animals, Equipment, QR, Photos |
| Beta | Tasks, Reports, Notifications, Inventory, Backup |
| Release Candidate | Bug fixing, performance pass, EN/TH localization QA, CSV/PDF export QA |
| v1.0 | Feature-complete per Definition of Done below, stable |

## 8. Testing

- Unit: Repositories, use cases, ViewModels.
- UI: Dashboard, QR scan flow, Add Asset, Add Activity, Reports export.
- Migration tests: every Room `Migration` gets a round-trip test before merge.

## 9. Definition of Done — v1.0

A farmer can, fully offline:
- Create and manage every asset type (Field, Plant, Animal, Equipment, Building, Infrastructure, Inventory, Location).
- Scan a QR code and instantly open the matching asset.
- Record an activity with photos and GPS in 3 taps or fewer.
- Assign and complete tasks.
- Receive local reminders/notifications for due tasks, maintenance, harvest, vaccination, and low inventory.
- See today's work from the dashboard.
- Track equipment service history.
- Export CSV/PDF reports and share them.
- Back up and restore the entire dataset via a single ZIP.
- Use the app fully in English or Thai, switching instantly.

Nothing in Document 06 (deferred scope) is required for v1.0.
