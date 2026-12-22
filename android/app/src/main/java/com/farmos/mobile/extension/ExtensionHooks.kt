package com.farmos.mobile.extension

import android.content.Context
import com.farmos.mobile.data.local.entity.TaskEntity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import kotlinx.serialization.json.JsonObject
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * Generic extension contribution points for screens whose extra fields are
 * supplied by an optional extension module. Core renders the slots; when no
 * extension is built in, the sets are empty and the screens show exactly
 * their core fields. Names describe what the slot does, never a product
 * name.
 */

/** Runs once at app start so an extension can register its own background work. */
interface StartupEntry {
    fun onAppStart(context: Context)
}

/** Selection state shared between a core form and contributed fields. */
class TaskSelection {
    var assignedId by mutableStateOf<String?>(null)
    var reminderOn by mutableStateOf(false)
    var reminderAt by mutableStateOf(System.currentTimeMillis())
}

/** Extra fields rendered inside the task form (reminder block, assignment block). */
interface TaskFieldsEntry {
    @Composable
    fun ReminderContent(selection: TaskSelection)

    @Composable
    fun AssignmentContent(selection: TaskSelection, onNavigate: (String) -> Unit)
}

/** Extra info rows rendered in the task detail card. */
interface TaskInfoEntry {
    @Composable
    fun Content(assignedId: String?, reminderAt: Long?, completedById: String?)
}

/** Picker rendered inside the complete-task dialog. */
interface CompletionEntry {
    @Composable
    fun Content(selectedId: String?, onSelectedChange: (String?) -> Unit)
}

/** Extra line rendered in a task list card. */
interface TaskListEntry {
    @Composable
    fun Content(assignedId: String?)
}

/** Selection state for the contributed field in the activity form. */
class ActivitySelection {
    var personId by mutableStateOf<String?>(null)
}

/** Extra field rendered inside the activity (quick log) form. */
interface ActivityFieldsEntry {
    @Composable
    fun Content(selection: ActivitySelection)
}

/** Extra line rendered in an activity list card. */
interface ActivityListEntry {
    @Composable
    fun Content(personId: String?)
}

/** Extra card rendered on the asset hub screen. */
interface AssetHubEntry {
    @Composable
    fun Content(onNavigate: (String) -> Unit)
}

/** Extra button rendered in the task list top bar. */
interface TopBarEntry {
    @Composable
    fun Content(onNavigate: (String) -> Unit)
}

/** Plain report data handed to a contributed export action. */
data class ReportExportData(
    val title: String,
    val headers: List<String>,
    val rows: List<List<String>>,
    val farmName: String?,
    val rangeLabel: String
)

/** One launcher tile contributed by an extension (route is a string destination). */
data class ActionTile(
    val icon: ImageVector,
    val label: String,
    val accent: Color,
    val route: String
)

/** Extra launcher tiles for the quick actions grid. */
interface ExtraTilesEntry {
    fun tiles(context: Context): List<ActionTile>
}

/** Extra export button rendered next to the core CSV export. */
interface ReportActionEntry {
    @Composable
    fun Content(data: ReportExportData, modifier: Modifier)
}

/** Filters the task lists for the paired account (e.g. one person per phone). */
interface TaskListFilterEntry {
    fun filter(
        tasks: List<TaskEntity>,
        pairedRole: String?,
        pairedUserId: String?
    ): List<TaskEntity>
}

/**
 * Applies pulled or push-confirmed rows for extension-synced entities to local
 * storage (the generic row store). Core's own entity handlers stay unchanged;
 * handlers only see the entity names they claim.
 */
interface SyncRowHandler {
    val entities: Set<String>

    suspend fun onPull(
        entity: String,
        id: String,
        rev: Long,
        deleted: Boolean,
        data: JsonObject?,
        pending: Set<String>,
        now: Long
    )

    suspend fun onPushRecord(
        entity: String,
        id: String,
        action: String,
        record: JsonObject?,
        pending: Set<String>,
        rev: Long?,
        now: Long
    )
}

/**
 * Optional work run by the sync engine after photo uploads and before the
 * outbox push (e.g. uploading queued files). Failures must be swallowed by the
 * implementation so a bad item never blocks the sync run.
 */
interface SyncPreflightEntry {
    suspend fun beforePush()
}

/** Documents (or other attached items) listed on an asset detail screen. */
interface AssetDocumentsEntry {
    @Composable
    fun Content(assetId: String)
}
