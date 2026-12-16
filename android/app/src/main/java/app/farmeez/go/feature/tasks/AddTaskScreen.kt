package app.farmeez.go.feature.tasks

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import app.farmeez.go.R
import app.farmeez.go.data.local.entity.TaskPriority
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import app.farmeez.go.utils.AppDateFormats

// docs/02 §10 — Add Task form: Title → Asset (optional) → Priority → Due Date → Assign
// Worker → Reminder → Save. Due Date picker preselects today; Reminder is an optional date.
// build63 — the Assign Worker dropdown gains "Add new worker…" (owner QA: choose AND add).
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AddTaskScreen(
    viewModel: AddTaskViewModel = hiltViewModel(),
    onBack: () -> Unit,
    onSaved: () -> Unit,
    onAddWorker: () -> Unit = {}
) {
    val saved by viewModel.saved.collectAsState()
    LaunchedEffect(saved) { if (saved) onSaved() }

    val title by viewModel.title.collectAsState()
    val description by viewModel.description.collectAsState()
    val assets by viewModel.assets.collectAsState()
    val workers by viewModel.workers.collectAsState()
    val assetId by viewModel.assetId.collectAsState()
    val priority by viewModel.priority.collectAsState()
    val dueDate by viewModel.dueDate.collectAsState()
    val assignedWorkerId by viewModel.assignedWorkerId.collectAsState()
    val reminderEnabled by viewModel.reminderEnabled.collectAsState()
    val reminderDate by viewModel.reminderDate.collectAsState()

    var showDuePicker by remember { mutableStateOf(false) }
    var showReminderPicker by remember { mutableStateOf(false) }
    var assetExpanded by remember { mutableStateOf(false) }
    var workerExpanded by remember { mutableStateOf(false) }
    val duePickerState = rememberDatePickerState(initialSelectedDateMillis = toUtcDateMillis(dueDate))
    val reminderPickerState = rememberDatePickerState(initialSelectedDateMillis = toUtcDateMillis(reminderDate))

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
                text = stringResource(viewModel.editingTitleRes),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 4.dp)
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedTextField(
                value = title,
                onValueChange = viewModel::setTitle,
                label = { Text(stringResource(R.string.task_title)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = description,
                onValueChange = viewModel::setDescription,
                label = { Text(stringResource(R.string.task_description)) },
                minLines = 2,
                modifier = Modifier.fillMaxWidth()
            )

            Text(stringResource(R.string.task_priority), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TaskPriority.entries.forEach { p ->
                    FilterChip(
                        selected = priority == p,
                        onClick = { viewModel.setPriority(p) },
                        label = { Text(priorityLabel(p)) }
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = formatDate(dueDate),
                    onValueChange = {},
                    readOnly = true,
                    label = { Text(stringResource(R.string.task_due_date)) },
                    trailingIcon = {
                        IconButton(onClick = { showDuePicker = true }) {
                            Icon(Icons.Rounded.CalendarMonth, contentDescription = null)
                        }
                    },
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.task_reminder),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = reminderEnabled,
                    onCheckedChange = viewModel::setReminderEnabled
                )
            }
            if (reminderEnabled) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = formatDate(reminderDate),
                        onValueChange = {},
                        readOnly = true,
                        label = { Text(stringResource(R.string.task_reminder_date)) },
                        trailingIcon = {
                            IconButton(onClick = { showReminderPicker = true }) {
                                Icon(Icons.Rounded.CalendarMonth, contentDescription = null)
                            }
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            ExposedDropdownMenuBox(
                expanded = assetExpanded,
                onExpandedChange = { assetExpanded = it }
            ) {
                OutlinedTextField(
                    value = assets.firstOrNull { it.id == assetId }?.name
                        ?: stringResource(R.string.task_asset_none),
                    onValueChange = {},
                    readOnly = true,
                    label = { Text(stringResource(R.string.task_asset)) },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = assetExpanded) },
                    modifier = Modifier
                        .menuAnchor()
                        .fillMaxWidth()
                )
                ExposedDropdownMenu(
                    expanded = assetExpanded,
                    onDismissRequest = { assetExpanded = false }
                ) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.task_asset_none)) },
                        onClick = {
                            viewModel.setAssetId(null)
                            assetExpanded = false
                        }
                    )
                    assets.forEach { asset ->
                        DropdownMenuItem(
                            text = { Text(asset.name) },
                            onClick = {
                                viewModel.setAssetId(asset.id)
                                assetExpanded = false
                            }
                        )
                    }
                }
            }

            ExposedDropdownMenuBox(
                expanded = workerExpanded,
                onExpandedChange = { workerExpanded = it }
            ) {
                OutlinedTextField(
                    value = workers.firstOrNull { it.id == assignedWorkerId }?.name
                        ?: stringResource(R.string.task_unassigned),
                    onValueChange = {},
                    readOnly = true,
                    label = { Text(stringResource(R.string.task_assign_worker)) },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = workerExpanded) },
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
                            viewModel.setAssignedWorkerId(null)
                            workerExpanded = false
                        }
                    )
                    workers.forEach { worker ->
                        DropdownMenuItem(
                            text = { Text(worker.name) },
                            onClick = {
                                viewModel.setAssignedWorkerId(worker.id)
                                workerExpanded = false
                            }
                        )
                    }
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.task_add_worker)) },
                        onClick = {
                            workerExpanded = false
                            onAddWorker()
                        }
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            Button(
                onClick = viewModel::save,
                enabled = viewModel.canSave(),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
            ) {
                Icon(Icons.Rounded.TaskAlt, contentDescription = null)
                Text(stringResource(R.string.action_save), modifier = Modifier.padding(start = 8.dp))
            }
            Spacer(Modifier.height(16.dp))
        }
    }

    if (showDuePicker) {
        DatePickerDialog(
            onDismissRequest = { showDuePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    showDuePicker = false
                    duePickerState.selectedDateMillis?.let { viewModel.setDueDate(fromUtcDateMillis(it)) }
                }) { Text(stringResource(R.string.date_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { showDuePicker = false }) { Text(stringResource(R.string.action_cancel)) }
            }
        ) {
            DatePicker(state = duePickerState)
        }
    }

    if (showReminderPicker) {
        DatePickerDialog(
            onDismissRequest = { showReminderPicker = false },
            confirmButton = {
                TextButton(onClick = {
                    showReminderPicker = false
                    reminderPickerState.selectedDateMillis?.let { viewModel.setReminderDate(fromUtcDateMillis(it)) }
                }) { Text(stringResource(R.string.date_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { showReminderPicker = false }) { Text(stringResource(R.string.action_cancel)) }
            }
        ) {
            DatePicker(state = reminderPickerState)
        }
    }
}

@Composable
private fun priorityLabel(priority: TaskPriority): String = when (priority) {
    TaskPriority.LOW -> stringResource(R.string.task_priority_low)
    TaskPriority.NORMAL -> stringResource(R.string.task_priority_normal)
    TaskPriority.HIGH -> stringResource(R.string.task_priority_high)
    TaskPriority.URGENT -> stringResource(R.string.task_priority_urgent)
}

private fun toUtcDateMillis(epochMillis: Long): Long =
    Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).toLocalDate()
        .atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

private fun fromUtcDateMillis(utcMillis: Long): Long =
    Instant.ofEpochMilli(utcMillis).atZone(ZoneOffset.UTC).toLocalDate()
        .atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

private val addTaskDateFormatter: DateTimeFormatter = AppDateFormats.of("d MMM yyyy")

private fun formatDate(epochMillis: Long): String =
    Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).format(addTaskDateFormatter)