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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
    completionEntries: List<CompletionEntry> = emptyList()
) {
    val uiState by viewModel.uiState.collectAsState()
    var showCompleteDialog by remember { mutableStateOf(false) }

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
private fun TaskDetailContent(
    state: TaskDetailUiState.Success,
    onComplete: () -> Unit,
    onStart: () -> Unit,
    infoEntries: List<TaskInfoEntry>
) {
    val task = state.task
    val completed = task.status == TaskStatus.COMPLETED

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
                    .height(56.dp)
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                Text(
                    stringResource(R.string.task_start),
                    modifier = Modifier.padding(start = 8.dp)
                )
            }
        }

        if (!completed) {
            Button(
                onClick = onComplete,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CompleteTaskDialog(
    task: TaskEntity,
    pickerEntries: List<CompletionEntry>,
    onDismiss: () -> Unit,
    onConfirm: (String?, String?) -> Unit
) {
    var workerId by remember { mutableStateOf(task.assignedWorkerId) }
    var notes by remember { mutableStateOf("") }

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