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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.farmos.mobile.R
import com.farmos.mobile.data.local.entity.TaskEntity
import com.farmos.mobile.data.local.entity.TaskPriority
import com.farmos.mobile.data.local.entity.TaskStatus
import com.farmos.mobile.extension.CompletionEntry
import com.farmos.mobile.extension.TaskInfoEntry
import com.farmos.mobile.extension.TaskListEntry
import com.farmos.mobile.extension.TopBarEntry
import com.farmos.mobile.ui.layout.TwoPaneLayout
import com.farmos.mobile.ui.layout.rememberWindowLayout
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import com.farmos.mobile.utils.AppDateFormats

// docs/03 §4 + docs/01 §12 — task list with 4 tabs (Today/Upcoming/Completed/Overdue);
// card shows priority, title, due date, assigned worker, status, quick-complete button.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskListScreen(
    viewModel: TaskListViewModel = hiltViewModel(),
    onOpenTask: (String) -> Unit = {},
    onAddTask: () -> Unit = {},
    topBarEntries: List<TopBarEntry> = emptyList(),
    cardEntries: List<TaskListEntry> = emptyList(),
    onNavigateRoute: (String) -> Unit = {},
    infoEntries: List<TaskInfoEntry> = emptyList(),
    completionEntries: List<CompletionEntry> = emptyList(),
    onRecordFeed: (assetId: String, taskId: String) -> Unit = { _, _ -> },
    onEditTask: (String) -> Unit = {},
    detailContent: (@Composable (String) -> Unit)? = null
) {
    val uiState by viewModel.uiState.collectAsState()
    var tabIndex by rememberSaveable { mutableIntStateOf(0) }
    val layout = rememberWindowLayout()
    // SRP A3.3: on a tablet the list and detail sit side by side; tapping a job selects
    // it in the detail panel instead of pushing a separate screen.
    var selectedTaskId by rememberSaveable { mutableStateOf<String?>(null) }
    val openTask: (String) -> Unit = if (layout.isTwoPane) {
        { taskId -> selectedTaskId = taskId }
    } else {
        onOpenTask
    }
    val tabs = listOf(
        R.string.task_tab_today,
        R.string.task_tab_upcoming,
        R.string.task_tab_completed,
        R.string.task_tab_overdue
    )

    TwoPaneLayout(
        list = {
    // Single root (Box) so the HorizontalPager page is ONE child — a second root sibling
    // (the FAB Box) would be stacked beside the page and pushed off-screen (build64).
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.TaskAlt, contentDescription = null, tint = LocalFarmeezColors.current.statusOk)
                Text(
                    text = stringResource(R.string.nav_tasks),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 8.dp)
                )
                topBarEntries.forEach { entry -> entry.Content(onNavigateRoute) }
            }
    
            // docs/01 §12 — four equal segments; single-line labels at 12sp so Thai never wraps
            // or clips like the fixed-height TabRow did (owner feedback 2026-08-05).
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                tabs.forEachIndexed { index, labelRes ->
                    val selected = tabIndex == index
                    Surface(
                        onClick = { tabIndex = index },
                        shape = RoundedCornerShape(10.dp),
                        color = if (selected) LocalFarmeezColors.current.statusOk else MaterialTheme.colorScheme.surface,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = stringResource(labelRes),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 10.dp)
                        )
                    }
                }
            }
    
            when (val state = uiState) {
                is TaskListUiState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                is TaskListUiState.Error -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(state.message, color = MaterialTheme.colorScheme.error)
                }
                is TaskListUiState.Success -> {
                    // build63 — owner QA: upcoming tasks are ALWAYS visible regardless of the
                    // selected period tab; the tabs below filter the rest of the list.
                    val pinnedUpcoming = tabIndex != 1 && state.upcoming.isNotEmpty()
                    val urgentOnToday = tabIndex == 0 && state.urgent.isNotEmpty()
                    val tasks = when (tabIndex) {
                        0 -> state.today
                        1 -> state.upcoming
                        2 -> state.completed
                        else -> state.overdue
                    }
                    val emptyLabel = when (tabIndex) {
                        0 -> R.string.task_empty_today
                        1 -> R.string.task_empty_upcoming
                        2 -> R.string.task_empty_completed
                        else -> R.string.task_empty_overdue
                    }
                    if (tasks.isEmpty() && !urgentOnToday && !pinnedUpcoming) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                text = stringResource(emptyLabel),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (pinnedUpcoming) {
                                item {
                                    Text(
                                        text = stringResource(R.string.task_tab_upcoming),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = LocalFarmeezColors.current.statusOk
                                    )
                                }
                                items(state.upcoming, key = { "upcoming-" + it.id }) { task ->
                                    TaskCard(
                                        task = task,
                                        extra = { cardEntries.forEach { entry -> entry.Content(task.assignedWorkerId) } },
                                        showComplete = true,
                                        onOpen = { openTask(task.id) },
                                        onComplete = { viewModel.completeTask(task.id) }
                                    )
                                }
                            }
                            if (urgentOnToday) {
                                item {
                                    Text(
                                        text = stringResource(R.string.task_priority_urgent),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                                items(state.urgent, key = { "urgent-" + it.id }) { task ->
                                    TaskCard(
                                        task = task,
                                        extra = { cardEntries.forEach { entry -> entry.Content(task.assignedWorkerId) } },
                                        showComplete = true,
                                        urgent = true,
                                        onOpen = { openTask(task.id) },
                                        onComplete = { viewModel.completeTask(task.id) }
                                    )
                                }
                                item {
                                    Text(
                                        text = stringResource(R.string.task_tab_today),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(top = 4.dp)
                                    )
                                }
                            }
                            items(tasks, key = { it.id }) { task ->
                                TaskCard(
                                    task = task,
                                    extra = { cardEntries.forEach { entry -> entry.Content(task.assignedWorkerId) } },
                                    showComplete = tabIndex != 2,
                                    onOpen = { openTask(task.id) },
                                    onComplete = { viewModel.completeTask(task.id) }
                                )
                            }
                        }
                    }
                }
            }
        }

    FloatingActionButton(
        onClick = onAddTask,
        containerColor = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        modifier = Modifier
            .align(Alignment.BottomEnd)
            .padding(20.dp)
    ) {
        Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.task_add))
    }
    }
        },
        detail = {
            val taskId = selectedTaskId
            when {
                taskId == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = stringResource(R.string.two_pane_choose_job),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(24.dp)
                    )
                }
                detailContent != null -> detailContent(taskId)
                else -> TaskDetailPane(
                    taskId = taskId,
                    onEdit = { onEditTask(taskId) },
                    infoEntries = infoEntries,
                    completionEntries = completionEntries,
                    onRecordFeed = onRecordFeed
                )
            }
        }
    )
}

// docs/01 §12 — task card: priority, title, due date, assigned to, status, quick complete.
@Composable
private fun TaskCard(
    task: TaskEntity,
    extra: @Composable () -> Unit = {},
    showComplete: Boolean,
    onOpen: () -> Unit,
    onComplete: () -> Unit,
    urgent: Boolean = false
) {
    Card(
        onClick = onOpen,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Rounded.Flag,
                contentDescription = null,
                tint = if (urgent) MaterialTheme.colorScheme.error else priorityColor(task.priority),
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = task.title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = buildString {
                        append(priorityLabel(task.priority))
                        if (task.dueDate != null) {
                            append(" · ")
                            append(formatDate(task.dueDate))
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                extra()
            }
            if (showComplete && task.status != TaskStatus.COMPLETED) {
                IconButton(onClick = onComplete) {
                    Icon(
                        Icons.Rounded.CheckCircle,
                        contentDescription = stringResource(R.string.task_complete),
                        tint = LocalFarmeezColors.current.statusOk
                    )
                }
            }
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

@Composable
private fun priorityColor(priority: TaskPriority): Color = when (priority) {
    TaskPriority.LOW -> MaterialTheme.colorScheme.onSurfaceVariant
    TaskPriority.NORMAL -> LocalFarmeezColors.current.statusOk
    TaskPriority.HIGH -> LocalFarmeezColors.current.statusWarn
    TaskPriority.URGENT -> MaterialTheme.colorScheme.error
}

private val taskListDateFormatter: DateTimeFormatter = AppDateFormats.of("d MMM")

private fun formatDate(epochMillis: Long): String =
    Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).format(taskListDateFormatter)
