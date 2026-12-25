package com.farmos.mobile.feature.tasks

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import com.farmos.mobile.R
import com.farmos.mobile.data.local.entity.TaskPriority
import com.farmos.mobile.extension.TaskFieldsEntry
import com.farmos.mobile.extension.TaskSelection
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import com.farmos.mobile.utils.AppDateFormats
import com.farmos.mobile.ui.design5.FarmDatePickerDialog

// docs/02 §10 — Add Task form: Title → Asset (optional) → Priority → Due Date →
// contributed fields → Save. Due Date picker preselects today.
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AddTaskScreen(
    viewModel: AddTaskViewModel = hiltViewModel(),
    onBack: () -> Unit,
    onSaved: () -> Unit,
    fieldsEntries: List<TaskFieldsEntry> = emptyList(),
    onNavigate: (String) -> Unit = {},
) {
    val saved by viewModel.saved.collectAsState()
    LaunchedEffect(saved) { if (saved) onSaved() }

    val title by viewModel.title.collectAsState()
    val description by viewModel.description.collectAsState()
    val assets by viewModel.assets.collectAsState()
    val assetId by viewModel.assetId.collectAsState()
    val priority by viewModel.priority.collectAsState()
    val dueDate by viewModel.dueDate.collectAsState()
    // Contributed-fields selection holder (owned by the view model, seeded
    // from the edited task's stored values so plain edits preserve them).
    val selection = viewModel.extensionSelection

    var showDuePicker by remember { mutableStateOf(false) }
    var assetExpanded by remember { mutableStateOf(false) }
    val duePickerState = rememberDatePickerState(initialSelectedDateMillis = toUtcDateMillis(dueDate))

    Column(Modifier.fillMaxSize()) {
        com.farmos.mobile.ui.design5.D5ScreenHeader(
            title = stringResource(viewModel.editingTitleRes),
            backLabel = stringResource(R.string.d5_farm),
            onBack = onBack
        )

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
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Sentences),
                label = { Text(stringResource(R.string.task_title)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = description,
                onValueChange = viewModel::setDescription,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Sentences),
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
                            Icon(
                                Icons.Rounded.CalendarMonth,
                                contentDescription = stringResource(R.string.task_due_date)
                            )
                        }
                    },
                    modifier = Modifier.weight(1f)
                )
            }

            fieldsEntries.forEach { entry -> entry.ReminderContent(selection) }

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

            fieldsEntries.forEach { entry -> entry.AssignmentContent(selection, onNavigate) }

            Spacer(Modifier.height(8.dp))

            Button(
                onClick = {
                    viewModel.save(
                        selection.assignedId,
                        if (selection.reminderOn) selection.reminderAt else null
                    )
                },
                enabled = viewModel.canSave(),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
            ) {
                Icon(Icons.Rounded.TaskAlt, contentDescription = null)
                Text(stringResource(R.string.action_save), modifier = Modifier.padding(start = 8.dp))
            }
            Spacer(Modifier.height(16.dp))
        }
    }

    if (showDuePicker) {
        FarmDatePickerDialog(
            initialMillis = dueDate,
            onDismiss = { showDuePicker = false },
            onPick = { viewModel.setDueDate(it); showDuePicker = false },
            utcDate = false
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

private fun toUtcDateMillis(epochMillis: Long): Long =
    Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).toLocalDate()
        .atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

private fun fromUtcDateMillis(utcMillis: Long): Long =
    Instant.ofEpochMilli(utcMillis).atZone(ZoneOffset.UTC).toLocalDate()
        .atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

private val addTaskDateFormatter: DateTimeFormatter = AppDateFormats.of("d MMM yyyy")

private fun formatDate(epochMillis: Long): String =
    Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).format(addTaskDateFormatter)