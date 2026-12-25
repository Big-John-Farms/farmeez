package com.farmos.mobile.feature.people

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.farmos.mobile.R
import com.farmos.mobile.data.local.entity.WorkerEntity
import com.farmos.mobile.data.repository.WorkerRepository
import com.farmos.mobile.feature.workers.WorkersNavEntry
import com.farmos.mobile.extension.ActivityFieldsEntry
import com.farmos.mobile.extension.ActivityListEntry
import com.farmos.mobile.extension.ActivitySelection
import com.farmos.mobile.extension.CompletionEntry
import com.farmos.mobile.extension.TaskFieldsEntry
import com.farmos.mobile.extension.TaskInfoEntry
import com.farmos.mobile.extension.TaskListEntry
import com.farmos.mobile.extension.TaskSelection
import com.farmos.mobile.utils.AppDateFormats
import com.farmos.mobile.utils.personDisplayName
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** Shared people directory for the contributed fields below. */
@HiltViewModel
class PeopleViewModel @Inject constructor(
    workerRepository: WorkerRepository
) : ViewModel() {

    val workers: StateFlow<List<WorkerEntity>> = workerRepository.getActive()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val names: StateFlow<Map<String, String>> = workers
        .map { list -> list.associate { it.id to personDisplayName(it.name, it.nickname) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())
}

/** The task form's contributed fields: reminder toggle/date and assignment picker. */
object CoreTaskFieldsEntry : TaskFieldsEntry {

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    override fun ReminderContent(selection: TaskSelection) {
        var showPicker by remember { mutableStateOf(false) }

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
                checked = selection.reminderOn,
                onCheckedChange = { selection.reminderOn = it }
            )
        }
        if (selection.reminderOn) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = formatReminderDate(selection.reminderAt),
                    onValueChange = {},
                    readOnly = true,
                    label = { Text(stringResource(R.string.task_reminder_date)) },
                    trailingIcon = {
                        IconButton(onClick = { showPicker = true }) {
                            Icon(
                                Icons.Rounded.CalendarMonth,
                                contentDescription = stringResource(R.string.task_reminder_date)
                            )
                        }
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        }

        if (showPicker) {
            val pickerState = androidx.compose.material3.rememberDatePickerState(
                initialSelectedDateMillis = toUtcReminderMillis(selection.reminderAt)
            )
            DatePickerDialog(
                onDismissRequest = { showPicker = false },
                confirmButton = {
                    TextButton(onClick = {
                        showPicker = false
                        pickerState.selectedDateMillis?.let {
                            selection.reminderAt = fromUtcReminderMillis(it)
                        }
                    }) { Text(stringResource(R.string.date_confirm)) }
                },
                dismissButton = {
                    TextButton(onClick = { showPicker = false }) {
                        Text(stringResource(R.string.action_cancel))
                    }
                }
            ) {
                DatePicker(state = pickerState)
            }
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    override fun AssignmentContent(selection: TaskSelection, onNavigate: (String) -> Unit) {
        val viewModel: PeopleViewModel = hiltViewModel()
        val workers by viewModel.workers.collectAsState()
        var expanded by remember { mutableStateOf(false) }

        ExposedDropdownMenuBox(
            expanded = expanded,
            onExpandedChange = { expanded = it }
        ) {
            OutlinedTextField(
                value = workers.firstOrNull { it.id == selection.assignedId }
                    ?.let { personDisplayName(it.name, it.nickname) }
                    ?: stringResource(R.string.task_unassigned),
                onValueChange = {},
                readOnly = true,
                label = { Text(stringResource(R.string.task_assign_worker)) },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                modifier = Modifier
                    .menuAnchor()
                    .fillMaxWidth()
            )
            ExposedDropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false }
            ) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.task_unassigned)) },
                    onClick = {
                        selection.assignedId = null
                        expanded = false
                    }
                )
                workers.forEach { worker ->
                    DropdownMenuItem(
                        text = { Text(personDisplayName(worker.name, worker.nickname)) },
                        onClick = {
                            selection.assignedId = worker.id
                            expanded = false
                        }
                    )
                }
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.task_add_worker)) },
                    onClick = {
                        expanded = false
                        onNavigate(WorkersNavEntry.ROUTE)
                    }
                )
            }
        }
    }
}

/** Extra info rows in the task detail card (reminder, assignee, completed by). */
object CoreTaskInfoEntry : TaskInfoEntry {

    @Composable
    override fun Content(assignedId: String?, reminderAt: Long?, completedById: String?) {
        val viewModel: PeopleViewModel = hiltViewModel()
        val names by viewModel.names.collectAsState()

        reminderAt?.let {
            CoreInfoRow(stringResource(R.string.task_reminder), formatReminderDate(it))
        }
        CoreInfoRow(
            stringResource(R.string.task_assign_worker),
            assignedId?.let { names[it] } ?: stringResource(R.string.task_unassigned)
        )
        completedById?.let { id ->
            names[id]?.let { name ->
                CoreInfoRow(stringResource(R.string.task_completed_by), name)
            }
        }
    }
}

/** Person picker inside the complete-task dialog. */
object CoreTaskCompletionEntry : CompletionEntry {

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    override fun Content(selectedId: String?, onSelectedChange: (String?) -> Unit) {
        val viewModel: PeopleViewModel = hiltViewModel()
        val workers by viewModel.workers.collectAsState()
        var expanded by remember { mutableStateOf(false) }

        ExposedDropdownMenuBox(
            expanded = expanded,
            onExpandedChange = { expanded = it }
        ) {
            OutlinedTextField(
                value = workers.firstOrNull { it.id == selectedId }
                    ?.let { personDisplayName(it.name, it.nickname) }
                    ?: stringResource(R.string.task_unassigned),
                onValueChange = {},
                readOnly = true,
                label = { Text(stringResource(R.string.task_completed_by)) },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                modifier = Modifier
                    .menuAnchor()
                    .fillMaxWidth()
            )
            ExposedDropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false }
            ) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.task_unassigned)) },
                    onClick = {
                        onSelectedChange(null)
                        expanded = false
                    }
                )
                workers.forEach { worker ->
                    DropdownMenuItem(
                        text = { Text(personDisplayName(worker.name, worker.nickname)) },
                        onClick = {
                            onSelectedChange(worker.id)
                            expanded = false
                        }
                    )
                }
            }
        }
    }
}

/** Assignee line in a task list card. */
object CoreTaskListEntry : TaskListEntry {

    @Composable
    override fun Content(assignedId: String?) {
        val viewModel: PeopleViewModel = hiltViewModel()
        val names by viewModel.names.collectAsState()
        assignedId?.let { id ->
            names[id]?.let { name ->
                Text(
                    text = name,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/** Person picker in the activity (quick log) form. */
object CoreActivityFieldsEntry : ActivityFieldsEntry {

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    override fun Content(selection: ActivitySelection) {
        val viewModel: PeopleViewModel = hiltViewModel()
        val workers by viewModel.workers.collectAsState()
        var expanded by remember { mutableStateOf(false) }

        ExposedDropdownMenuBox(
            expanded = expanded,
            onExpandedChange = { expanded = it }
        ) {
            OutlinedTextField(
                value = workers.firstOrNull { it.id == selection.personId }
                    ?.let { personDisplayName(it.name, it.nickname) }
                    ?: stringResource(R.string.activity_no_worker),
                onValueChange = {},
                readOnly = true,
                label = { Text(stringResource(R.string.activity_worker)) },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                modifier = Modifier
                    .menuAnchor()
                    .fillMaxWidth()
            )
            ExposedDropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false }
            ) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.activity_no_worker)) },
                    onClick = {
                        selection.personId = null
                        expanded = false
                    }
                )
                workers.forEach { worker ->
                    DropdownMenuItem(
                        text = { Text(personDisplayName(worker.name, worker.nickname)) },
                        onClick = {
                            selection.personId = worker.id
                            expanded = false
                        }
                    )
                }
            }
        }
    }
}

/** Person line in an activity list card. */
object CoreActivityListEntry : ActivityListEntry {

    @Composable
    override fun Content(personId: String?) {
        val viewModel: PeopleViewModel = hiltViewModel()
        val names by viewModel.names.collectAsState()
        personId?.let { id ->
            names[id]?.let { name ->
                Text(
                    text = name,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun CoreInfoRow(label: String, value: String) {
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

private val coreDateFormatter: DateTimeFormatter = AppDateFormats.of("d MMM yyyy")

private fun formatReminderDate(epochMillis: Long): String =
    Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).format(coreDateFormatter)

private fun toUtcReminderMillis(epochMillis: Long): Long =
    Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).toLocalDate()
        .atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

private fun fromUtcReminderMillis(utcMillis: Long): Long =
    Instant.ofEpochMilli(utcMillis).atZone(ZoneOffset.UTC).toLocalDate()
        .atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
