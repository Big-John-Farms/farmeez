# Farmeez Go (Android App) — Master Specification
## Document 00: Executive Summary, Source Critique & Resolved Decisions

Status: FINAL — supersedes all prior ChatGPT/Gemini draft documents.
Audience: coding agent (Claude Code, OpenCode, Codex, Aider, or Android Studio's built-in agent) + human reviewer.

---

## 1. Source Material Inventory

| Source | Contribution | Depth |
|---|---|---|
| ChatGPT Doc 01 (Foundation) | Vision, nav structure, screen/asset/activity taxonomy, icon list | High breadth, no code |
| ChatGPT Doc 02 (Functional) | Business rules, 10 workflows, notification/report/backup rules | High breadth, no code |
| ChatGPT Doc 03 (Technical) | Per-entity SQL-style schema, package layout, security, sync (future) | Medium depth, no code |
| ChatGPT Doc 04 (Developer) | Compose screen list, ViewModels/DAOs/Repos by name, MVP order | Medium depth, no code |
| ChatGPT Doc 05–12 | ERD, nav flow, screen inventory table, ASCII wireframes, icon table, milestones | Reference tables |
| ChatGPT Source-code-level docs | database.md/api.md/ui-components.md/coding-standards.md/bootstrap.md/sprint-plan.md | Best-organized reference set |
| ChatGPT Roadmap | Agentic build workflow, git flow, review checklist, prompt templates | **Excellent, kept almost verbatim** |
| Gemini Batch 1 (Data Model) | Working Room code: generic `AssetEntity`/`LogEntity`/`QuantityEntity`/`PhotoEntity`, DAOs, `@Relation` pattern | Low breadth, **real compilable code** |
| Gemini Batch 2 (UX/Hardware) | Type-safe Compose Nav, gloved-hand design tokens, working QR analyzer + GPS code | Low breadth, **real compilable code** |
| Gemini Batch 3 (Localization) | Thai unit converter code, strings.xml, `build.gradle.kts`, handoff prompt | Narrow, **real compilable code** |
| Gemini Addendum 1 | Smart-home (Matter/HomeAssistant/HomeKit/Tuya) + LINE/WhatsApp bot + cloud Vision AI + a *third*, different Asset schema | Scope-creep, internally inconsistent |
| "PDF" master spec | Zip bundle containing a 5-page condensation of Batches 1–3 only | Fully redundant, no new content |

**Bottom line:** ChatGPT wrote a thorough farm-management app spec but never produced code. Gemini produced real, mostly-correct Kotlin but only for a thin vertical slice, then contradicted itself in Addendum 1 with unrelated smart-home/chatbot scope and a second incompatible schema. This document set merges ChatGPT's completeness with Gemini's working code, resolves every direct conflict below, and quarantines Addendum 1's scope creep into Document 06 (deferred/future).

---

## 2. Conflict Matrix — Direct Contradictions Found

| # | Topic | ChatGPT position | Gemini position | Resolution (see linked doc) |
|---|---|---|---|---|
| 1 | Primary key strategy | `Long` autoincrement PK + separate `uuid` column, per entity | `String` UUID as the PK itself | **Gemini wins.** UUID-as-PK avoids a redundant column, is offline-generation-safe (no collision risk when two devices create records before a future sync exists), and matches the QR-code identity model directly. → `01_Database_Schema.md` |
| 2 | Asset data model | One Room table per asset type (Plant, Animal, Equipment, Field, Building, Inventory) | One generic `AssetEntity` + `AssetType` enum, no type-specific columns at all | **Hybrid.** Generic `AssetEntity` for shared fields + real FK targets, plus a 1:1 "detail" table per type for typed columns (`PlantDetailsEntity`, `AnimalDetailsEntity`, etc.). Gemini's model is architecturally cleaner (single FK parent for Activities/Photos/Docs → real cascading `@ForeignKey`, not a manually-enforced `assetType+assetId` pair) but Gemini's version is **underspecified** — it has nowhere to store species, breed, serial number, etc. ChatGPT's per-type columns are real requirements; they're relocated into detail tables instead of duplicated into every future join table. → `01_Database_Schema.md` |
| 3 | Second, incompatible Asset schema (Addendum 1) | N/A | Addendum 1 proposes *yet another* `assets` table: `farm_id`, `status`, `metadata_json` blob — different from Batch 1's own `AssetEntity` | **Rejected.** A JSON metadata blob loses SQL queryability/report-ability and duplicates what Batch 1 already modeled properly. Not adopted. Addendum 1's schema is discarded entirely in favor of resolution #2. |
| 4 | `minSdk` | API 29 (Android 10) — Doc 04 | API 26 (Android 8.0) — Batch 3 `build.gradle.kts` | **Gemini's 26 wins.** Target users are budget-phone farmers in rural Thailand; Android 10+ excludes a meaningful share of real devices still in service. API 26 is the practical floor for CameraX + ML Kit + WorkManager. → `04_Technical_Architecture_and_Build_Setup.md` |
| 5 | Touch target minimum | 56dp (Material 3 generic minimum) | 72dp primary / 64dp list rows (explicitly designed for wet screens + work gloves) | **Gemini wins as the enforced floor.** 56dp is Material's generic accessibility minimum, not a field-tested spec for the stated persona. 72dp/64dp becomes the rule; 56dp is kept only as the absolute floor for minor inline icon buttons that are never a primary action. → `03_UI_UX_Specification.md` |
| 6 | Theme | Material 3 default dark + light, no explicit background color | Pure OLED black (`#000000`) explicitly for outdoor sunlight glare + battery | **Merged.** OLED black dark theme is the default; light theme remains available as ChatGPT specified (some users work indoors/at night and don't want pure black). |
| 7 | Navigation implementation | Screen names listed, no routing code | Real type-safe Compose Navigation (`sealed interface Screen` + `@Serializable`) but only 6 of the 24 required screens are wired | **Gemini's pattern, ChatGPT's completeness.** Extend the type-safe route pattern to cover the full 24-screen inventory. → `03_UI_UX_Specification.md` |
| 8 | Hardware code quality | Not provided (tech stack named only) | Working `QrCodeAnalyzer` has a real bug: it never stops analyzing after a match, so it keeps firing `onQrCodeDetected` for every subsequent frame and never calls `scanner.close()` | **Bug fixed in this handoff.** See corrected analyzer in `04_Technical_Architecture_and_Build_Setup.md`. |
| 9 | Activity/Log ↔ multiple assets | ERD (Doc 05) explicitly claims Activities reference "any combination of" Plant/Animal/Equipment/Field/Inventory/Worker (implies M:N) | `LogEntity` only supports a single `assetId` (1:N) | **Gap fix.** Keep a required single `assetId` for the common case (fast queries, simple UI) and add an optional join table `activity_related_assets` for the rare multi-asset case, so the M:N claim in the ERD is actually implementable. → `01_Database_Schema.md` |
| 10 | Terminology: "Activity" vs "Log" | "Activity" used throughout every UI screen, icon, and workflow doc | "Log" used in the data layer only | **"Activity" wins everywhere** (entity renamed `ActivityEntity`) — it's user-facing in 100% of the UI spec; "Log" only ever appeared in the data-layer code, where renaming costs nothing. |
| 11 | Smart-home (Matter/Home Assistant/HomeKit/Tuya), LINE/WhatsApp bot, cloud Vision AI (Addendum 1) | ChatGPT's own "Future Modules (Disabled by Default)" list explicitly restricts anything beyond core CRUD to optional, non-architecture-affecting extensions, and Doc 02/03 mandate "no account required," "no cloud," "100% offline" | Addendum 1 assumes a live cloud backend, webhook server, and a bidirectional chat bot are core | **Rejected from v1 core.** This is scope creep that contradicts the project's own stated offline-first, single-farmer, no-account constraint. Fully quarantined to `06_Future_Modules_Deferred_Scope.md`, including a feasibility critique (Apple HomeKit in particular cannot be natively bridged from Android without a non-standard, unsupported implementation). |
| 12 | Paddy rice unit conversion | Not addressed | `1 Tang = 15 kg` hardcoded constant | **Kept as a default, made user-editable.** Actual paddy weight per thang varies ~10–15kg with moisture/variety/region; hardcoding it will produce silently wrong yield numbers for some farmers. Store as a `Settings` value with 15kg as the pre-filled default. → `02_Functional_Workflows.md` |

---

## 3. Critique By Design Area

**Data model.** ChatGPT's fully-normalized per-type tables are the more common "textbook" Android approach and are easy for a coding agent to generate correctly, but they force every cross-cutting table (Photo, Document, Activity, Task) into a polymorphic `assetType + assetId` pair that Room cannot express as a real foreign key — referential integrity and cascade deletes become manual repository-layer code instead of database guarantees. Gemini's single generic `AssetEntity` fixes that but throws away every type-specific attribute in the process, which isn't actually a viable farm app (a plant record with no species/variety field is not usable). The hybrid resolved here keeps one real FK parent (`AssetEntity`) and pushes typed attributes into per-type 1:1 detail tables — this is a standard, well-understood pattern (sometimes called "class table inheritance") and gets both benefits at once.

**UX ergonomics.** ChatGPT's spec is comprehensive on structure (screens, cards, dashboard sections) but its ergonomic numbers (56dp, generic Material typography scale) are default Material Design values, not values derived from the stated field conditions (gloves, sun glare, wet screens). Gemini's Batch 2 is narrower in scope but its numbers are actually justified against the persona. The resolved spec keeps ChatGPT's structure and swaps in Gemini's ergonomic tokens.

**Hardware/integration code.** Gemini is the only source with compiling reference code (QR analyzer, GPS manager, Compose Navigation, Thai unit converter, `build.gradle.kts`). All of it is adopted as the base implementation, with one real bug fixed (QR analyzer never stops scanning after a hit).

**Localization.** Gemini's Thai unit math is correct for Rai/Ngan/Sq Wa (1,600 / 400 / 4 m² — standard, verifiable conversions). The Tang→kg constant is a reasonable rounded default but should not be hardcoded, since real paddy weight varies by moisture and grain type.

**Process/workflow (how to actually build it).** ChatGPT's Roadmap document — micro-scoped single-file prompts, compile-after-every-file, git commit per milestone, explicit review checklist — is well-reasoned and required almost no changes. It is carried forward nearly verbatim in `05_Coding_Standards_and_Agent_Workflow.md`, updated only to reference the resolved entity names.

**Scope discipline.** Addendum 1 is the one place both projects' own stated principles get violated. It's technically interesting (Matter, Home Assistant, Tuya, LINE/WhatsApp bots, cloud Vision AI) but has no connection to the stated MVP persona (single owner, 0–10 part-time workers, offline-first, no account) and would require infrastructure (cloud hosting, webhook endpoints, ongoing third-party API costs) the other 90% of the spec explicitly rules out. It is deferred, not deleted — see Document 06 for how to leave room for it later without touching core architecture.

---

## 4. Resolved Document Set

| Doc | Contents |
|---|---|
| `01_Database_Schema.md` | Final Room schema (entities, enums, relations, DAOs, repositories) |
| `02_Functional_Workflows.md` | Business rules, per-asset workflows, notifications, search, reports, backup, GPS, attachments |
| `03_UI_UX_Specification.md` | Design tokens, screen inventory, navigation graph, components, wireframes, icons |
| `04_Technical_Architecture_and_Build_Setup.md` | Tech stack, package structure, Gradle, permissions, hardware code, localization |
| `05_Coding_Standards_and_Agent_Workflow.md` | Standards, git flow, agentic build protocol, sprint plan, prompt templates, Definition of Done |
| `06_Future_Modules_Deferred_Scope.md` | Everything explicitly excluded from v1, and why |

Read `00` → `01` → `04` → `05` before writing any code. `02`/`03` are referenced per-feature as each module is built.
