package app.farmeez.go.feature.tasks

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
import app.farmeez.go.R
import app.farmeez.go.data.local.entity.TaskEntity
import app.farmeez.go.data.local.entity.TaskPriority
import app.farmeez.go.data.local.entity.TaskStatus
import app.farmeez.go.ui.theme.AlertRed
import app.farmeez.go.ui.theme.DarkCardSurface
import app.farmeez.go.ui.theme.FarmGreenPrimary
import app.farmeez.go.ui.theme.HarvestAmber
import app.farmeez.go.ui.theme.TextSecondary
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import app.farmeez.go.utils.AppDateFormats

// docs/03 §4 + docs/02 §10 — task detail: full record; Complete dialog captures worker +
// notes, then the record turns read-only (status COMPLETED).
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskDetailScreen(
    viewModel: TaskDetailViewModel = hiltViewModel(),
    onBack: () -> Unit = {},
    onEdit: () -> Unit = {}
) {
    val uiState by viewModel.uiState.collectAsState()
    var showCompleteDialog by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.action_back))
            }
            Text(
                text = stringResource(R.string.task_label),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 4.dp)
            )
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onEdit) {
                Icon(Icons.Rounded.Edit, contentDescription = stringResource(R.string.asset_edit))
            }
        }
        when (val state = uiState) {
            is TaskDetailUiState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            is TaskDetailUiState.Error -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(state.message, color = AlertRed)
            }
            is TaskDetailUiState.Success -> TaskDetailContent(
                state = state,
                onComplete = { showCompleteDialog = true }
            )
        }
    }

    if (showCompleteDialog) {
        val state = uiState as? TaskDetailUiState.Success
        if (state != null) {
            CompleteTaskDialog(
                task = state.task,
                workerNames = state.workerNames,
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
    onComplete: () -> Unit
) {
    val task = state.task
    val completed = task.status == TaskStatus.COMPLETED
    val assignedName = task.assignedWorkerId?.let { state.workerNames[it] }
    val completedByName = task.completedByWorkerId?.let { state.workerNames[it] }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = DarkCardSurface),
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
                        tint = if (completed) FarmGreenPrimary else priorityColor(task.priority),
                        modifier = Modifier.size(28.dp)
                    )
                }
                Text(
                    text = if (completed) stringResource(R.string.task_status_completed)
                    else priorityLabel(task.priority),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (completed) FarmGreenPrimary else priorityColor(task.priority)
                )
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = DarkCardSurface),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                InfoRow(stringResource(R.string.task_priority), priorityLabel(task.priority))
                task.dueDate?.let {
                    InfoRow(stringResource(R.string.task_due_date), formatDate(it))
                }
                task.reminderDate?.let {
                    InfoRow(stringResource(R.string.task_reminder), formatDate(it))
                }
                InfoRow(
                    stringResource(R.string.task_assign_worker),
                    assignedName ?: stringResource(R.string.task_unassigned)
                )
                task.completedAt?.let {
                    InfoRow(stringResource(R.string.task_completed_at), formatDate(it))
                }
                completedByName?.let {
                    InfoRow(stringResource(R.string.task_completed_by), it)
                }
            }
        }

        task.notes?.let { notes ->
            Card(
                colors = CardDefaults.cardColors(containerColor = DarkCardSurface),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = notes,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(16.dp)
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
    workerNames: Map<String, String>,
    onDismiss: () -> Unit,
    onConfirm: (String?, String?) -> Unit
) {
    var workerId by remember { mutableStateOf(task.assignedWorkerId) }
    var notes by remember { mutableStateOf("") }
    var workerExpanded by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.task_complete_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.task_complete_dialog_body))
                ExposedDropdownMenuBox(
                    expanded = workerExpanded,
                    onExpandedChange = { workerExpanded = it }
                ) {
                    OutlinedTextField(
                        value = workerId?.let { workerNames[it] } ?: stringResource(R.string.task_unassigned),
                        onValueChange = {},
                        readOnly = true,
                        label = { Text(stringResource(R.string.task_completed_by)) },
                        trailingIcon = {
                            ExposedDropdownMenuDefaults.TrailingIcon(expanded = workerExpanded)
                        },
                        modifier = Modifier
                            .menuAnchor()
                            .fillMaxWidth()
                    )
                    ExposedDropdownMenu(
                        expanded = workerExpanded,
                        onDismissRequest = { workerExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.task_unassigned)) },
                            onClick = {
                                workerId = null
                                workerExpanded = false
                            }
                        )
                        workerNames.forEach { (id, name) ->
                            DropdownMenuItem(
                                text = { Text(name) },
                                onClick = {
                                    workerId = id
                                    workerExpanded = false
                                }
                            )
                        }
                    }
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
            color = TextSecondary,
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

private fun priorityColor(priority: TaskPriority): Color = when (priority) {
    TaskPriority.LOW -> TextSecondary
    TaskPriority.NORMAL -> FarmGreenPrimary
    TaskPriority.HIGH -> HarvestAmber
    TaskPriority.URGENT -> AlertRed
}

private val taskDetailDateFormatter: DateTimeFormatter = AppDateFormats.of("d MMM yyyy")

private fun formatDate(epochMillis: Long): String =
    Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).format(taskDetailDateFormatter)