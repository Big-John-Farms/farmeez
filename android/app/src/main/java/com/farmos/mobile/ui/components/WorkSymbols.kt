package com.farmos.mobile.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp
import com.farmos.mobile.data.local.entity.ActivityType
import com.farmos.mobile.ui.theme.LocalFarmeezColors

/**
 * The same work symbols as the Farmeez Hub web console (M1B.3 / H2).
 *
 * One shape, one meaning: the 14 Lucide-style shapes below match
 * web/src/ui/workSymbols.tsx. Every screen in the phone app uses
 * activityTypeIcon() so the shape, colour family and word never drift.
 */
enum class WorkKind {
    FEEDING, PLANTING, WATERING, FERTILIZER, TREATMENT, HARVEST,
    BIRTH, DEATH, BUTCHERING, SALE, MAINTENANCE, MOVEMENT, CHECK, GENERAL
}

/** Phone activity types folded into the same 14 work kinds as the web console. */
fun workKindOf(type: ActivityType): WorkKind = when (type) {
    ActivityType.FEED -> WorkKind.FEEDING
    ActivityType.PLANT, ActivityType.PRUNE -> WorkKind.PLANTING
    ActivityType.WATER, ActivityType.WATER_CHANGE -> WorkKind.WATERING
    ActivityType.FERTILIZE -> WorkKind.FERTILIZER
    ActivityType.SPRAY, ActivityType.VACCINATE -> WorkKind.TREATMENT
    ActivityType.HARVEST -> WorkKind.HARVEST
    ActivityType.BREEDING, ActivityType.BIRTH, ActivityType.HATCH -> WorkKind.BIRTH
    ActivityType.DEATH -> WorkKind.DEATH
    ActivityType.BUTCHER -> WorkKind.BUTCHERING
    ActivityType.SALE, ActivityType.PURCHASE -> WorkKind.SALE
    ActivityType.CLEAN, ActivityType.MAINTENANCE, ActivityType.FUEL -> WorkKind.MAINTENANCE
    ActivityType.MOVEMENT -> WorkKind.MOVEMENT
    ActivityType.HEALTH_CHECK, ActivityType.WEIGHT, ActivityType.INSPECTION -> WorkKind.CHECK
    ActivityType.INVENTORY_ADJUSTMENT, ActivityType.SPOILAGE, ActivityType.NOTE -> WorkKind.GENERAL
}

private fun strokeIcon(name: String, paths: List<String>): ImageVector {
    val builder = ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    )
    paths.forEach { d ->
        builder.addPath(
            pathData = PathParser().parsePathString(d).toNodes(),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        )
    }
    return builder.build()
}

// Shapes copied from web/src/ui/workSymbols.tsx (Lucide 24-grid + the drawn cow).
private val CowPaths = listOf(
    "M7.5 8h9c1.4 0 2.5 1.1 2.5 2.5v4.5a5 5 0 0 1-5 5h-4a5 5 0 0 1-5-5v-4.5C5 9.1 6.1 8 7.5 8z",
    "M7 8 4.5 3.5M17 8l2.5-4.5M5 11H2.5M19 11h2.5",
    "M9.5 17h5",
    "M 8.7 12.5 a 0.8 0.8 0 1 0 1.6 0 a 0.8 0.8 0 1 0 -1.6 0 z",
    "M 13.7 12.5 a 0.8 0.8 0 1 0 1.6 0 a 0.8 0.8 0 1 0 -1.6 0 z",
)

private val SproutPaths = listOf(
    "M14 9.536V7a4 4 0 0 1 4-4h1.5a.5.5 0 0 1 .5.5V5a4 4 0 0 1-4 4 4 4 0 0 0-4 4c0 2 1 3 1 5a5 5 0 0 1-1 3",
    "M4 9a5 5 0 0 1 8 4 5 5 0 0 1-8-4",
    "M5 21h14",
)
private val DropletsPaths = listOf(
    "M7 16.3c2.2 0 4-1.83 4-4.05 0-1.16-.57-2.26-1.71-3.19S7.29 6.75 7 5.3c-.29 1.45-1.14 2.84-2.29 3.76S3 11.1 3 12.25c0 2.22 1.8 4.05 4 4.05",
    "M12.56 6.6A11 11 0 0 0 14 3.02c.5 2.5 2 4.9 4 6.5s3 3.5 3 5.5a6.98 6.98 0 0 1-11.91 4.97",
)
private val FlaskPaths = listOf(
    "M14 2v6a2 2 0 0 0 .245.96l5.51 10.08A2 2 0 0 1 18 22H6a2 2 0 0 1-1.755-2.96l5.51-10.08A2 2 0 0 0 10 8V2",
    "M6.453 15h11.094",
    "M8.5 2h7",
)
private val SyringePaths = listOf(
    "m18 2 4 4",
    "m17 7 3-3",
    "M19 9 8.7 19.3c-1 1-2.5 1-3.4 0l-.6-.6c-1-1-1-2.5 0-3.4L15 5",
    "m9 11 4 4",
    "m5 19-3 3",
    "m14 4 6 6",
)
private val WheatPaths = listOf(
    "M2 22 16 8",
    "M3.47 12.53 5 11l1.53 1.53a3.5 3.5 0 0 1 0 4.94L5 19l-1.53-1.53a3.5 3.5 0 0 1 0-4.94",
    "M7.47 8.53 9 7l1.53 1.53a3.5 3.5 0 0 1 0 4.94L9 15l-1.53-1.53a3.5 3.5 0 0 1 0-4.94",
    "M11.47 4.53 13 3l1.53 1.53a3.5 3.5 0 0 1 0 4.94L13 11l-1.53-1.53a3.5 3.5 0 0 1 0-4.94",
    "M20 2h2v2a4 4 0 0 1-4 4h-2V6a4 4 0 0 1 4-4",
    "M11.47 17.47 13 19l-1.53 1.53a3.5 3.5 0 0 1-4.94 0L5 19l1.53-1.53a3.5 3.5 0 0 1 4.94 0",
    "M15.47 13.47 17 15l-1.53 1.53a3.5 3.5 0 0 1-4.94 0L9 15l1.53-1.53a3.5 3.5 0 0 1 4.94 0",
    "M19.47 9.47 21 11l-1.53 1.53a3.5 3.5 0 0 1-4.94 0L13 11l1.53-1.53a3.5 3.5 0 0 1 4.94 0",
)
private val BabyPaths = listOf(
    "M10 16c.5.3 1.2.5 2 .5s1.5-.2 2-.5",
    "M15 12h.01",
    "M19.38 6.813A9 9 0 0 1 20.8 10.2a2 2 0 0 1 0 3.6 9 9 0 0 1-17.6 0 2 2 0 0 1 0-3.6A9 9 0 0 1 12 3c2 0 3.5 1.1 3.5 2.5s-.9 2.5-2 2.5c-.8 0-1.5-.4-1.5-1",
    "M9 12h.01",
)
private val SkullPaths = listOf(
    "m12.5 17-.5-1-.5 1z",
    "M15 22a1 1 0 0 0 1-1v-1a2 2 0 0 0 1.56-3.25 8 8 0 1 0-11.12 0A2 2 0 0 0 8 20v1a1 1 0 0 0 1 1z",
    "M 14 12 a 1 1 0 1 0 2 0 a 1 1 0 1 0 -2 0 z",
    "M 8 12 a 1 1 0 1 0 2 0 a 1 1 0 1 0 -2 0 z",
)
private val AxePaths = listOf(
    "m14 12-8.381 8.38a1 1 0 0 1-3.001-3L11 9",
    "M15 15.5a.5.5 0 0 0 .5.5A6.5 6.5 0 0 0 22 9.5a.5.5 0 0 0-.5-.5h-1.672a2 2 0 0 1-1.414-.586l-5.062-5.062a1.205 1.205 0 0 0-1.704 0L9.352 5.648a1.205 1.205 0 0 0 0 1.704l5.062 5.062A2 2 0 0 1 15 13.828z",
)
private val BanknotePaths = listOf(
    "M4 6h16a2 2 0 0 1 2 2v8a2 2 0 0 1 -2 2h-16a2 2 0 0 1 -2 -2v-8a2 2 0 0 1 2 -2z",
    "M 10 12 a 2 2 0 1 0 4 0 a 2 2 0 1 0 -4 0 z",
    "M6 12h.01M18 12h.01",
)
private val WrenchPaths = listOf(
    "M14.7 6.3a1 1 0 0 0 0 1.4l1.6 1.6a1 1 0 0 0 1.4 0l3.106-3.105c.32-.322.863-.22.983.218a6 6 0 0 1-8.259 7.057l-7.91 7.91a1 1 0 0 1-2.999-3l7.91-7.91a6 6 0 0 1 7.057-8.259c.438.12.54.662.219.984z",
)
private val MovementPaths = listOf(
    "m16 3 4 4-4 4",
    "M20 7H4",
    "m8 21-4-4 4-4",
    "M4 17h16",
)
private val EyePaths = listOf(
    "M2.062 12.348a1 1 0 0 1 0-.696 10.75 10.75 0 0 1 19.876 0 1 1 0 0 1 0 .696 10.75 10.75 0 0 1-19.876 0",
    "M 9 12 a 3 3 0 1 0 6 0 a 3 3 0 1 0 -6 0 z",
)
private val ListChecksPaths = listOf(
    "M13 5h8",
    "M13 12h8",
    "M13 19h8",
    "m3 17 2 2 4-4",
    "m3 7 2 2 4-4",
)

private val workIcons: Map<WorkKind, ImageVector> by lazy {
    mapOf(
        WorkKind.FEEDING to strokeIcon("WorkFeeding", CowPaths),
        WorkKind.PLANTING to strokeIcon("WorkPlanting", SproutPaths),
        WorkKind.WATERING to strokeIcon("WorkWatering", DropletsPaths),
        WorkKind.FERTILIZER to strokeIcon("WorkFertilizer", FlaskPaths),
        WorkKind.TREATMENT to strokeIcon("WorkTreatment", SyringePaths),
        WorkKind.HARVEST to strokeIcon("WorkHarvest", WheatPaths),
        WorkKind.BIRTH to strokeIcon("WorkBirth", BabyPaths),
        WorkKind.DEATH to strokeIcon("WorkDeath", SkullPaths),
        WorkKind.BUTCHERING to strokeIcon("WorkButchering", AxePaths),
        WorkKind.SALE to strokeIcon("WorkSale", BanknotePaths),
        WorkKind.MAINTENANCE to strokeIcon("WorkMaintenance", WrenchPaths),
        WorkKind.MOVEMENT to strokeIcon("WorkMovement", MovementPaths),
        WorkKind.CHECK to strokeIcon("WorkCheck", EyePaths),
        WorkKind.GENERAL to strokeIcon("WorkGeneral", ListChecksPaths),
    )
}

fun workKindIcon(kind: WorkKind): ImageVector = workIcons.getValue(kind)

/** The one icon map for every screen that lists or records work. */
fun activityTypeIcon(type: ActivityType): ImageVector = workKindIcon(workKindOf(type))

/** Foreground symbol colour from the active theme tokens (same families as the web console). */
@Composable
fun activityTypeAccent(type: ActivityType): Color = workKindAccent(workKindOf(type))

@Composable
fun workKindAccent(kind: WorkKind): Color {
    val c = LocalFarmeezColors.current
    return when (kind) {
        WorkKind.FEEDING -> c.accent
        WorkKind.PLANTING -> c.statusOk
        WorkKind.WATERING -> c.statusWater
        WorkKind.FERTILIZER -> c.statusBig
        WorkKind.TREATMENT -> c.statusOverdue
        WorkKind.HARVEST -> c.statusWarn
        WorkKind.BIRTH -> c.statusBig
        WorkKind.DEATH -> c.muted
        WorkKind.BUTCHERING -> c.statusOverdue
        WorkKind.SALE -> c.primary
        WorkKind.MAINTENANCE -> c.muted
        WorkKind.MOVEMENT -> c.statusWater
        WorkKind.CHECK -> c.ink
        WorkKind.GENERAL -> c.muted
    }
}
