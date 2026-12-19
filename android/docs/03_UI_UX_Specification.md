# Document 03 — UI/UX Specification (Resolved)

## 1. Design Principles (merged)

Mobile-first · Offline-first · One-handed operation · **Gloved-hand touch targets** · Camera-first · QR-first · Minimal typing · Maximum 3 taps to complete a common task (harvest log, water log, add task) · No screen is ever blank without an explanation (empty/loading/error states on every screen).

## 2. Design Tokens (resolved — see Document 00 §2, conflicts #5/#6)

| Token | Value | Source |
|---|---|---|
| Primary action button height | **72dp** | Gemini (sized for gloves, not yet field-tested) |
| List row minimum height | **64dp** | Gemini |
| Inline/secondary icon button minimum | 56dp (absolute floor, never for primary actions) | ChatGPT (Material generic minimum) |
| Spacing between clickable elements | 16dp minimum | Both agree |
| Primary button text | 22sp | Gemini |
| Body text | 18sp | Gemini (ChatGPT's 16sp is the floor for secondary/caption-adjacent text only) |
| Key metric values | 28sp | Gemini |
| Caption / smallest allowed text | 14sp | ChatGPT |
| Card corner radius | 12dp | ChatGPT |
| Button corner radius | 16dp | Both |
| Icon size (primary buttons) | 36dp | Gemini |
| Icon size (general) | 32dp | ChatGPT |
| Default theme | Dark, OLED pure black `#000000` background | Gemini (outdoor glare + battery) |
| Secondary theme | Light (user-selectable) | ChatGPT |
| Haptic feedback | On every primary button press (`HapticFeedbackType.LongPress`) | Gemini |
| Icon set | Material Symbols Rounded, filled, no mixed packs | ChatGPT |

### Color tokens (status semantics — never rely on color alone, always pair with an icon)

```kotlin
val PureBlack        = Color(0xFF161210)  // Deep espresso-brown black (background)
val DarkSurface       = Color(0xFF1E1915)  // Warm dark earth surface (surfaceVariant)
val DarkCardSurface    = Color(0xFF262016)  // Card surface — warm walnut brown
val FarmGreenPrimary   = Color(0xFF5EA84A)  // Rice-leaf green / healthy / plant accent
val FarmGreenOnPrimary = Color(0xFF0A1A0E)
val FarmSandPrimary   = Color(0xFFC2A878)  // Warm sand-brown / primary action buttons
val FarmSandOnPrimary = Color(0xFF171006)  // Near-black espresso text on sand
val HarvestAmber       = Color(0xFFE0B43C)  // Reminder / attention
val AlertRed           = Color(0xFFD96C5A)  // Critical / overdue
val InfoBlue           = Color(0xFF6FA8C9)  // Informational
val ArchivedGrey       = Color(0xFF8A8578)  // Archived / retired
val FarmViolet         = Color(0xFFA87B45)  // Soil brown / inventory accent
val FarmTeal           = Color(0xFF4C9E8F)  // Paddy-water teal / field accent
val FarmOrange         = Color(0xFFC4703E)  // Clay terracotta / building accent
val FarmCyan           = Color(0xFFC9A961)  // Rice-straw gold / infrastructure accent
val TextHighContrast   = Color(0xFFF2EFE6)
val TextSecondary      = Color(0xFFA9A291)
```

Re-tuned 2026-08-06 v2 (owner feedback: "too much green, too monochrome — buttons
sand/brown, more natural colors"): warm espresso earth surfaces replace green-black;
`primary` = sand-brown buttons; leaf green is an accent only. Per-type/per-activity
hues (`assetTypeAccent`, `activityTypeAccent`) keep lists colorful — never color alone,
always paired with an icon/emoji.

## 3. Bottom Navigation (5 items, unchanged from ChatGPT — correct and simple)

🏠 Dashboard · 🌱 Assets · ✅ Tasks · ➕ Add · 📊 Reports

## 4. Full Screen Inventory (24 screens)

| Screen | Route | Purpose |
|---|---|---|
| Splash | `Splash` | App startup, DB init check |
| Dashboard | `Dashboard` | Home — weather, today's tasks, overdue, quick actions, recent activity |
| Search | `Search` | Global search |
| Notifications | `Notifications` | Alert list |
| Calendar | `Calendar` | Timeline of tasks/activities/reminders |
| Asset Categories | `AssetHub` | Tabs: Plants / Animals / Equipment / Buildings / Inventory / Fields |
| Asset List | `AssetList(type: AssetType)` | Filtered list for one type |
| Asset Detail | `AssetDetail(assetId: String)` | Header, quick actions, activities, photos, docs, timeline, map, notes |
| Tasks | `TaskList` | Today's / Upcoming / Completed / Overdue |
| Task Detail | `TaskDetail(taskId: String)` | Full task record + complete action |
| Activity Log | `ActivityList` | Global activity timeline, filterable |
| New Activity | `QuickLog(assetId: String?, activityType: ActivityType?)` | Shared activity-entry wizard (§9 in Doc 02) |
| Reports | `Reports` | Report picker + date filter |
| Report Detail | `ReportDetail(reportType: String)` | CSV/PDF export |
| Settings | `Settings` | Language, Theme, Backup, AI, Maps, Notifications, About |
| QR Scanner | `QrScanner` | ML Kit live scan → auto-navigate on match |
| Camera | `Camera(returnTo: String)` | Fast capture, multi-shot, thumbnail grid |
| Map | `Map` | All assets with GPS, tap-to-open |
| Backup/Restore | `BackupRestore` | One-tap backup, one-tap restore (with destructive-restore confirmation) |
| Worker List | `WorkerList` | Add/edit workers |
| Field/Land Detail | (part of `AssetDetail`, `type=FIELD`) | Polygon map, area in Rai/Ngan/SqWa or metric |
| Inventory Detail | (part of `AssetDetail`, `type=INVENTORY_ITEM`) | Stock level, usage history |
| About | (part of `Settings`) | Version, licenses |
| Language/Theme picker | (part of `Settings`) | Instant switch, no restart |

## 5. Type-Safe Navigation (Compose Navigation 2.8+, kotlinx.serialization)

Extends Gemini's pattern (which only covered 6 of the 24 screens above) to the full inventory:

```kotlin
sealed interface Screen {
    @Serializable data object Splash : Screen
    @Serializable data object Dashboard : Screen
    @Serializable data object Search : Screen
    @Serializable data object Notifications : Screen
    @Serializable data object Calendar : Screen
    @Serializable data object AssetHub : Screen
    @Serializable data class AssetList(val type: AssetType) : Screen
    @Serializable data class AssetDetail(val assetId: String) : Screen
    @Serializable data object TaskList : Screen
    @Serializable data class TaskDetail(val taskId: String) : Screen
    @Serializable data object ActivityList : Screen
    @Serializable data class QuickLog(val assetId: String? = null, val activityType: String? = null) : Screen
    @Serializable data object Reports : Screen
    @Serializable data class ReportDetail(val reportType: String) : Screen
    @Serializable data object Settings : Screen
    @Serializable data object QrScanner : Screen
    @Serializable data class Camera(val returnTo: String) : Screen
    @Serializable data object MapScreen : Screen
    @Serializable data object BackupRestore : Screen
    @Serializable data object WorkerList : Screen
}
```

`NavHost` wiring follows Gemini's demonstrated pattern exactly (one `composable<Screen.X>` block per route, `backStackEntry.toRoute()` for typed args) — generate the remaining 18 blocks as a single micro-prompt task (see Document 05, Sprint 3).

## 6. Reusable Components (merged inventory)

| Category | Components |
|---|---|
| Buttons | `GlovedActionButton` (primary, 72dp — Gemini reference impl below), `SecondaryButton`, `DangerButton`, `IconButton`, `QRScanFab` |
| Cards | `WeatherCard`, `TaskCard`, `ReminderCard`, `MetricCard`, `ActivityCard`, `AssetCard`, `NotificationCard`, `PhotoCard`, `MapCard` |
| Inputs | `LargeTextField`, `DatePicker`, `TimePicker`, `Dropdown`, `SegmentedButtons`, `ToggleChips`, `LargeNumberInput`, `VoiceInputButton` |
| Lists | `AssetList`, `TaskList`, `ActivityList`, `PhotoGrid`, `Timeline` |
| Navigation | `TopBar`, `BottomNavBar`, `SearchBar` |
| Dialogs | `ConfirmDialog`, `DeleteConfirmDialog`, `QrResultDialog`, `LoadingView`, `ErrorView`, `EmptyState` |
| QR | `QRGenerator`, `QRScannerView`, `QRPreview` |
| Photos | `CameraPreview`, `Gallery`, `FullscreenPhotoViewer` |
| Status | `StatusChip` (paired icon + color, never color alone) |

Every screen: `Loading / Success / Empty / Error` state — enforced convention, no exceptions.

### Reference implementation — `GlovedActionButton`

```kotlin
@Composable
fun GlovedActionButton(
    text: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = FarmSandPrimary,
    contentColor: Color = FarmSandOnPrimary
) {
    val haptic = LocalHapticFeedback.current
    Button(
        onClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); onClick() },
        modifier = modifier.fillMaxWidth().height(72.dp),
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(containerColor = containerColor, contentColor = contentColor),
        elevation = ButtonDefaults.buttonElevation(defaultElevation = 4.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(36.dp))
            Spacer(Modifier.width(16.dp))
            Text(text, fontSize = 22.sp)
        }
    }
}
```

## 7. Dashboard Layout

```
App Bar (farm name, notification bell)
Weather Card
Today's Tasks
Overdue Tasks
Upcoming Events
Quick Actions: 📷 Scan QR · ➕ New Activity · 🌱 Add Asset · 📋 New Task · 🔍 Search
Recent Activity
Bottom Navigation
```

## 8. Asset Detail Layout

```
Header (Photo, QR badge, Name, Status Chip)
Quick Action buttons (type-specific, 72dp, from §9 of Document 02)
Information (type-specific fields)
Activities (Timeline)
Photos (Grid)
Documents
Map (if GPS present)
Notes
```

## 9. Asset Card (list item, 64dp min)

Photo thumbnail · Status color chip + icon · Name · Type · GPS icon (if present) · QR icon (if present) · Last activity summary · Next reminder (if any). Tap anywhere → `AssetDetail`.

## 10. Icon Standard

| Function | Icon | Function | Icon |
|---|---|---|---|
| Dashboard | 🏠 | Task | ✅ |
| Plant | 🌱 | Calendar | 📅 |
| Harvest | 🌾 | Search | 🔍 |
| Animal | 🐄 | Reports | 📊 |
| Equipment | 🚜 | Settings | ⚙ |
| Building | 🏠 | Backup | 💾 |
| Water | 💧 | AI | 🤖 |
| Fertilizer | 🧪 | Camera | 📷 |
| Spray | ☠ | QR | ◱ |
| Feed | 🍽 | GPS | 📍 |
| Vaccination | 💉 | Inventory | 📦 |
| Maintenance | 🔧 | | |

(Documentation shorthand only — implement with Material Symbols Rounded, not literal emoji glyphs, per coding standards.)
