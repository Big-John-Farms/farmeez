package com.farmos.mobile.feature.tasks
import com.farmos.mobile.ui.theme.LocalFarmeezColors

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.farmos.mobile.R
import com.farmos.mobile.data.activitiesForType
import com.farmos.mobile.data.local.entity.ActivityType
import com.farmos.mobile.data.local.entity.TaskEntity
import com.farmos.mobile.data.local.entity.TaskPriority
import com.farmos.mobile.data.local.entity.TaskStatus
import com.farmos.mobile.extension.CompletionEntry
import com.farmos.mobile.extension.TaskInfoEntry
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import com.farmos.mobile.utils.AppDateFormats

// docs/03 §4 + docs/02 §10 — task detail: full record; Complete dialog captures worker +
// notes, then the record turns read-only (status COMPLETED).
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskDetailScreen(
    viewModel: TaskDetailViewModel = hiltViewModel(),
    onBack: () -> Unit = {},
    onEdit: () -> Unit = {},
    infoEntries: List<TaskInfoEntry> = emptyList(),
    completionEntries: List<CompletionEntry> = emptyList(),
    // G21 (SRP A2.1): a task with an asset gets a "Record feed" action that opens the
    // prefilled record flow (QuickLog with assetId + FEED + taskId), so feeding a planned pond
    // takes: task row (1) -> task (2) -> Save in the prefilled flow (3). Saving the feed
    // closes that task so the farmer is not asked to feed twice or tick twice.
    onRecordFeed: (assetId: String, taskId: String) -> Unit = { _, _ -> }
) {
    val uiState by viewModel.uiState.collectAsState()
    var showCompleteDialog by rememberSaveable { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        com.farmos.mobile.ui.design5.D5ScreenHeader(
            title = stringResource(R.string.task_label),
            backLabel = stringResource(R.string.d5_farm),
            onBack = onBack,
            trailing = {
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onEdit) {
                Icon(Icons.Rounded.Edit, contentDescription = stringResource(R.string.asset_edit))
                }
            }
        )
        when (val state = uiState) {
            is TaskDetailUiState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            is TaskDetailUiState.Error -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(state.message, color = MaterialTheme.colorScheme.error)
            }
            is TaskDetailUiState.Success -> TaskDetailContent(
                state = state,
                onComplete = { showCompleteDialog = true },
                onStart = { viewModel.start() },
                onRecordFeed = onRecordFeed,
                infoEntries = infoEntries
            )
        }
    }

    if (showCompleteDialog) {
        val state = uiState as? TaskDetailUiState.Success
        if (state != null) {
            CompleteTaskDialog(
                task = state.task,
                pickerEntries = completionEntries,
                onDismiss = { showCompleteDialog = false },
                onConfirm = { workerId, notes ->
                    showCompleteDialog = false
                    viewModel.complete(workerId, notes)
                }
            )
        }
    }
}

/**
 * SRP A3.3: the detail panel of the tablet task screen. The list stays visible beside it;
 * selecting another job reloads this panel without pushing a route.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TaskDetailPane(
    taskId: String,
    viewModel: TaskDetailPaneViewModel = hiltViewModel(),
    onEdit: () -> Unit = {},
    infoEntries: List<TaskInfoEntry> = emptyList(),
    completionEntries: List<CompletionEntry> = emptyList(),
    onRecordFeed: (assetId: String, taskId: String) -> Unit = { _, _ -> }
) {
    val uiState by viewModel.uiState.collectAsState()
    LaunchedEffect(taskId) { viewModel.select(taskId) }
    var showCompleteDialog by rememberSaveable(taskId) { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.task_label),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onEdit) {
                Icon(Icons.Rounded.Edit, contentDescription = stringResource(R.string.asset_edit))
            }
        }
        when (val state = uiState) {
            null, is TaskDetailUiState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            is TaskDetailUiState.Error -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(state.message, color = MaterialTheme.colorScheme.error)
            }
            is TaskDetailUiState.Success -> TaskDetailContent(
                state = state,
                onComplete = { showCompleteDialog = true },
                onStart = { viewModel.start() },
                onRecordFeed = onRecordFeed,
                infoEntries = infoEntries
            )
        }
    }

    if (showCompleteDialog) {
        val state = uiState as? TaskDetailUiState.Success
        if (state != null) {
            CompleteTaskDialog(
                task = state.task,
                pickerEntries = completionEntries,
                onDismiss = { showCompleteDialog = false },
                onConfirm = { workerId, notes ->
                    showCompleteDialog = false
                    viewModel.complete(workerId, notes)
                }
            )
        }
    }
}

@Composable
internal fun TaskDetailContent(
    state: TaskDetailUiState.Success,
    onComplete: () -> Unit,
    onStart: () -> Unit,
    onRecordFeed: (assetId: String, taskId: String) -> Unit,
    infoEntries: List<TaskInfoEntry>
) {
    val task = state.task
    val completed = task.status == TaskStatus.COMPLETED
    val speaker = com.farmos.mobile.ui.design5.rememberD5Speaker()
    val statusLine = if (completed) stringResource(R.string.task_status_completed)
    else priorityLabel(task.priority)
    val readAloud = jobReadAloudText(
        task = task,
        statusLine = statusLine,
        dueLabel = stringResource(R.string.task_due_date),
        notesLabel = stringResource(R.string.task_complete_notes)
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = task.title,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Icon(
                        if (completed) Icons.Rounded.CheckCircle else Icons.Rounded.Flag,
                        contentDescription = null,
                        tint = if (completed) LocalFarmeezColors.current.statusOk else priorityColor(task.priority),
                        modifier = Modifier.size(28.dp)
                    )
                }
                Text(
                    text = if (completed) stringResource(R.string.task_status_completed)
                    else priorityLabel(task.priority),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (completed) LocalFarmeezColors.current.statusOk else priorityColor(task.priority)
                )
            }
        }

        OutlinedButton(
            onClick = { speaker.speak(readAloud) },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
        ) {
            Icon(Icons.Rounded.VolumeUp, contentDescription = null)
            Text(
                stringResource(R.string.task_listen),
                modifier = Modifier.padding(start = 8.dp)
            )
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                InfoRow(stringResource(R.string.task_priority), priorityLabel(task.priority))
                task.dueDate?.let {
                    InfoRow(stringResource(R.string.task_due_date), formatDate(it))
                }
                task.completedAt?.let {
                    InfoRow(stringResource(R.string.task_completed_at), formatDate(it))
                }
                infoEntries.forEach { entry ->
                    entry.Content(task.assignedWorkerId, task.reminderDate, task.completedByWorkerId)
                }
            }
        }

        task.notes?.let { notes ->
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = notes,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(16.dp)
                )
            }
        }

        if (task.status == TaskStatus.OPEN) {
            OutlinedButton(
                onClick = onStart,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                Text(
                    stringResource(R.string.task_start),
                    modifier = Modifier.padding(start = 8.dp)
                )
            }
        }

        // G21: only a task whose asset can be fed (an animal, e.g. the fish in a pond)
        // gets the one-tap "Record feed" action: the prefilled record flow (QuickLog with
        // assetId + FEED) opens from this button. Other asset types never see a dead flow.
        if (activitiesForType[state.assetType]?.contains(ActivityType.FEED) == true) {
            OutlinedButton(
                onClick = { task.assetId?.let { onRecordFeed(it, task.id) } },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                Text(
                    stringResource(R.string.task_record_feed),
                    modifier = Modifier.padding(start = 8.dp)
                )
            }
        }

        if (!completed) {
            Button(
                onClick = onComplete,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
            ) {
                Icon(Icons.Rounded.CheckCircle, contentDescription = null)
                Text(
                    stringResource(R.string.task_complete),
                    modifier = Modifier.padding(start = 8.dp)
                )
            }
        }
    }
}

/** G32 (SRP A3.2): the words the phone reads out for a job, in the order shown on screen. */
internal fun jobReadAloudText(
    task: TaskEntity,
    statusLine: String,
    dueLabel: String,
    notesLabel: String,
    dueText: String? = task.dueDate?.let { formatDate(it) }
): String = buildList {
    add(task.title)
    if (statusLine.isNotBlank()) add(statusLine)
    if (dueText != null) add("$dueLabel $dueText")
    task.description?.takeIf { it.isNotBlank() }?.let { add(it) }
    task.notes?.takeIf { it.isNotBlank() }?.let { add("$notesLabel $it") }
}.joinToString(". ")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CompleteTaskDialog(
    task: TaskEntity,
    pickerEntries: List<CompletionEntry>,
    onDismiss: () -> Unit,
    onConfirm: (String?, String?) -> Unit
) {
    // SRP A3.3: the typed note survives turning the device while the dialog is open.
    var workerId by rememberSaveable(task.id) { mutableStateOf(task.assignedWorkerId) }
    var notes by rememberSaveable(task.id) { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.task_complete_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.task_complete_dialog_body))
                pickerEntries.forEach { entry ->
                    entry.Content(workerId) { selected -> workerId = selected }
                }
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text(stringResource(R.string.task_complete_notes)) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(workerId, notes) }) {
                Text(stringResource(R.string.action_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        }
    )
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(140.dp)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun priorityLabel(priority: TaskPriority): String = when (priority) {
    TaskPriority.LOW -> stringResource(R.string.task_priority_low)
    TaskPriority.NORMAL -> stringResource(R.string.task_priority_normal)
    TaskPriority.HIGH -> stringResource(R.string.task_priority_high)
    TaskPriority.URGENT -> stringResource(R.string.task_priority_urgent)
}

@Composable
private fun priorityColor(priority: TaskPriority): Color = when (priority) {
    TaskPriority.LOW -> MaterialTheme.colorScheme.onSurfaceVariant
    TaskPriority.NORMAL -> LocalFarmeezColors.current.statusOk
    TaskPriority.HIGH -> LocalFarmeezColors.current.statusWarn
    TaskPriority.URGENT -> MaterialTheme.colorScheme.error
}

private val taskDetailDateFormatter: DateTimeFormatter = AppDateFormats.of("d MMM yyyy")

private fun formatDate(epochMillis: Long): String =
    Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).format(taskDetailDateFormatter)