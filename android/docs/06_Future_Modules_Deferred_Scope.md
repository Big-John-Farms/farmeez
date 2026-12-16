# Document 06 — Future Modules / Deferred Scope

Everything below is explicitly **out of v1 core**. It must never require a change to the schema in `01_Database_Schema.md` or the navigation graph in `03_UI_UX_Specification.md` — each item should be buildable later as an isolated module behind a `Settings` feature flag (`aiEnabled`, a future `smartHomeEnabled`, etc.), consistent with ChatGPT's own "Future Modules (Disabled by Default)" rule, which this document restores after Gemini's Addendum 1 violated it.

## 1. Why Addendum 1 is excluded from core

Addendum 1 (Matter / Home Assistant / Apple HomeKit / Tuya smart-home control, a LINE + WhatsApp bidirectional bot, and a cloud Vision-AI "photo-to-task" pipeline) contradicts three explicit, load-bearing constraints stated elsewhere in the same specification set:

- "Offline-first... No login required... No account required... No telemetry in v1" (ChatGPT Doc 02/03).
- "These [future] modules must be architected as optional extensions **without affecting the core application**" (ChatGPT Doc 02 §22).
- The target user is a single farm owner with 0–10 part-time workers on a phone — not an operator of a cloud-hosted IoT platform.

Addendum 1 assumes a live cloud backend (Supabase/Firebase/Node.js), a public webhook endpoint for LINE/WhatsApp, and an external Vision AI API call on every photo — none of which exist in, or are compatible with, an offline-first single-device app without first building and hosting an entirely separate backend service. That's a different product with a different cost structure (hosting, API billing, uptime obligations), not a v1 feature.

Addendum 1 also introduced a third, incompatible Asset schema (`assets` table with `metadata_json`) that conflicts with its own Batch 1 schema — this was rejected outright in Document 00 §2, conflict #3, independent of the scope question.

## 2. Feasibility notes on the specific integrations proposed

| Integration | Feasibility as an Android-native feature |
|---|---|
| Matter (local fabric) | Technically real (Google supports Matter commissioning APIs on Android) but requires the farmer to already own Matter-certified hardware — not applicable to the stated MVP persona. |
| Home Assistant | Straightforward REST/WebSocket client if the farmer already self-hosts Home Assistant — a small niche of the target user base. Fine as an *optional* connector, never a dependency. |
| Apple HomeKit | **Not natively feasible from Android.** HomeKit Accessory Protocol has no official non-Apple SDK; implementing a HAP controller on Android means reverse-engineering/maintaining an unofficial protocol stack. This is disproportionate effort for a Thai-farmer-focused Android app and should not be scoped as a real deliverable. |
| Tuya Cloud/Local API | Feasible (Tuya publishes an Android SDK) but is a vendor-lock-in cloud dependency contrary to "offline-first." Local-API-only mode is closer to acceptable, still deferred. |
| LINE / WhatsApp bidirectional bot | Requires a hosted backend with a public webhook — out of scope for an offline phone app by definition. LINE is the right channel for the Thai market if a hosted relay is ever added; not a v1 concern. |
| Cloud Vision-AI photo triage | Requires network + a paid API + a backend to receive the LINE/WhatsApp media — same objection as above, plus a recurring per-call API cost. |

## 3. Full deferred list (unchanged from ChatGPT Doc 02 §22, plus Addendum 1 items)

- AI Advisor (on-device or cloud)
- Drone Logs
- IoT Sensors / Weather Station hardware
- Cloud Sync (schema hook already reserved: `isSynced` flags on `AssetEntity`/`ActivityEntity`)
- Multi-user / authentication
- Web Dashboard
- Livestock Genetics tracking
- Smart-home device control (Matter / Home Assistant / HomeKit / Tuya)
- LINE / WhatsApp bidirectional messaging bot
- Cloud Vision-AI photo-to-task pipeline

## 4. Rule for reviving any of these later

Before implementing any item on this list: write a new spec document scoped only to that feature, confirm it can be toggled off entirely via a Settings flag, and confirm it introduces no required schema migration for users who never enable it. If it needs a schema migration regardless (e.g. any item), that migration must be additive (new nullable column/table), never a rewrite of the tables in `01_Database_Schema.md`.
