package com.farmos.mobile.feature.calendar
import com.farmos.mobile.ui.theme.LocalFarmeezColors

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AddTask
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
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
import com.farmos.mobile.data.local.relation.ActivityWithDetails
import com.farmos.mobile.ui.components.activityTypeAccent
import com.farmos.mobile.ui.components.activityTypeIcon
import com.farmos.mobile.ui.components.activityTypeLabel
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import java.time.ZoneId
import com.farmos.mobile.utils.AppDateFormats

// docs/03 §4 — Calendar: month grid with per-day dots (tasks amber, activities green); tap a day
// to list its items; task rows open TaskDetail. Simple-first: hand-rolled grid, no calendar lib.
@Composable
fun CalendarScreen(
    viewModel: CalendarViewModel = hiltViewModel(),
    onBack: () -> Unit,
    onAddTask: (Long) -> Unit,
    onOpenTask: (String) -> Unit
) {
    val uiState by viewModel.uiState.collectAsState()
    val selectedDate by viewModel.selectedDate.collectAsState()
    val locale = LocalConfiguration.current.locales[0]
    val monthFormatter = remember(locale) { AppDateFormats.of("MMMM yyyy", locale) }
    val dayFormatter = remember(locale) { AppDateFormats.of("EEE, d MMM yyyy", locale) }

    Column(Modifier.fillMaxSize()) {
        CalendarTopBar(
            onBack = onBack,
            onAddTask = {
                val millis = selectedDate.atStartOfDay(ZoneId.systemDefault())
                    .toInstant().toEpochMilli()
                onAddTask(millis)
            }
        )
        when (val state = uiState) {
            is CalendarUiState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            is CalendarUiState.Success -> {
                CalendarMonthHeader(state.month, monthFormatter, viewModel)
                WeekdayHeader(locale)
                MonthGrid(state, selectedDate, viewModel::selectDate)
                HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                DayItems(state, selectedDate, dayFormatter, viewModel::goToToday, onOpenTask)
            }
        }
    }
}

@Composable
private fun CalendarTopBar(onBack: () -> Unit, onAddTask: () -> Unit) {
    com.farmos.mobile.ui.design5.D5ScreenHeader(
        title = stringResource(R.string.menu_calendar),
        backLabel = stringResource(R.string.d5_farm),
        onBack = onBack,
        trailing = {
            IconButton(onClick = onAddTask) {
                Icon(
                    Icons.Rounded.AddTask,
                    contentDescription = stringResource(R.string.task_add),
                    tint = LocalFarmeezColors.current.statusOk
                )
            }
        }
    )
}

@Composable
private fun CalendarMonthHeader(
    month: YearMonth,
    formatter: DateTimeFormatter,
    viewModel: CalendarViewModel
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = viewModel::previousMonth) {
            Icon(
                Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                contentDescription = stringResource(R.string.calendar_prev_month)
            )
        }
        Text(
            text = month.format(formatter),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f)
        )
        IconButton(onClick = viewModel::nextMonth) {
            Icon(
                Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = stringResource(R.string.calendar_next_month)
            )
        }
    }
}

@Composable
private fun WeekdayHeader(locale: Locale) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        DayOfWeek.entries.forEach { day ->
            Text(
                text = day.getDisplayName(TextStyle.SHORT, locale),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun MonthGrid(
    state: CalendarUiState.Success,
    selectedDate: LocalDate,
    onSelectDate: (LocalDate) -> Unit
) {
    val today = LocalDate.now()
    val firstOfMonth = state.month.atDay(1)
    // Monday-first grid: ISO day 1 = Monday, so leading blanks = dayOfWeek.value - 1.
    val leadingBlanks = firstOfMonth.dayOfWeek.value - 1
    val cells = (0 until 42).map { index ->
        val day = index - leadingBlanks + 1
        if (day in 1..state.month.lengthOfMonth()) state.month.atDay(day) else null
    }
    cells.chunked(7).forEach { week ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            week.forEach { date ->
                DayCell(
                    date = date,
                    hasTasks = date != null && state.tasksByDay.containsKey(date),
                    hasActivities = date != null && state.activitiesByDay.containsKey(date),
                    isToday = date == today,
                    isSelected = date == selectedDate,
                    onClick = { date?.let(onSelectDate) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun DayCell(
    date: LocalDate?,
    hasTasks: Boolean,
    hasActivities: Boolean,
    isToday: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .heightIn(min = 52.dp)
            .padding(2.dp)
            .then(
                if (isSelected) Modifier.border(2.dp, LocalFarmeezColors.current.statusOk, RoundedCornerShape(8.dp))
                else Modifier
            )
            .clickable(enabled = date != null, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        if (date != null) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .background(if (isToday) LocalFarmeezColors.current.statusOk else Color.Transparent, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = date.dayOfMonth.toString(),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                    color = if (isToday) Color.White else MaterialTheme.colorScheme.onSurface
                )
            }
            Row(Modifier.height(8.dp), verticalAlignment = Alignment.CenterVertically) {  // R5 fixed presentational size
                if (hasTasks) DayDot(LocalFarmeezColors.current.statusWarn)
                if (hasActivities) DayDot(LocalFarmeezColors.current.statusOk)
            }
        }
    }
}

@Composable
private fun DayDot(color: Color) {
    Box(
        Modifier
            .padding(horizontal = 1.5.dp)
            .size(5.dp)
            .background(color, CircleShape)
    )
}

@Composable
private fun ColumnScope.DayItems(
    state: CalendarUiState.Success,
    selectedDate: LocalDate,
    dayFormatter: DateTimeFormatter,
    onGoToday: () -> Unit,
    onOpenTask: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .weight(1f)
            .padding(horizontal = 16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = selectedDate.format(dayFormatter),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onGoToday) {
                Text(stringResource(R.string.calendar_today))
            }
        }
        val tasks = state.tasksByDay[selectedDate].orEmpty()
        val activities = state.activitiesByDay[selectedDate].orEmpty()
        val upcoming = state.upcoming.filter { task ->
            task.dueDate?.let { it.toLocalDateForCalendar() > selectedDate } == true
        }.take(15)
        if (tasks.isEmpty() && activities.isEmpty() && upcoming.isEmpty()) {
            Text(
                text = stringResource(R.string.calendar_no_items),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 16.dp)
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (tasks.isNotEmpty()) {
                    item { DaySectionLabel(stringResource(R.string.calendar_tasks)) }
                    items(tasks, key = { it.id }) { task ->
                        CalendarTaskRow(task, onClick = { onOpenTask(task.id) })
                    }
                }
                if (activities.isNotEmpty()) {
                    item { DaySectionLabel(stringResource(R.string.calendar_activities)) }
                    items(activities, key = { it.activity.id }) { activity ->
                        CalendarActivityRow(activity)
                    }
                }
                if (upcoming.isNotEmpty()) {
                    item { DaySectionLabel(stringResource(R.string.calendar_upcoming)) }
                    items(upcoming, key = { "up-" + it.id }) { task ->
                        CalendarTaskRow(task, showDate = true, onClick = { onOpenTask(task.id) })
                    }
                }
            }
        }
    }
}

@Composable
private fun DaySectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 4.dp)
    )
}

@Composable
private fun CalendarTaskRow(task: TaskEntity, showDate: Boolean = false, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(12.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Rounded.TaskAlt,
                contentDescription = null,
                tint = taskPriorityColor(task.priority)
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = task.title,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (showDate) formatUpcomingSubtitle(task) else taskSubtitle(task),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun CalendarActivityRow(activity: ActivityWithDetails) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(12.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                activityTypeIcon(activity.activity.activityType),
                contentDescription = null,
                tint = activityTypeAccent(activity.activity.activityType)
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = activityTypeLabel(activity.activity.activityType),
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = activitySubtitle(activity),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

private val calendarTimeFormatter: DateTimeFormatter = AppDateFormats.of("HH:mm")

private fun Long.toLocalDateForCalendar(): LocalDate =
    java.time.Instant.ofEpochMilli(this).atZone(ZoneId.systemDefault()).toLocalDate()

@Composable
private fun formatUpcomingSubtitle(task: TaskEntity): String {
    val date = task.dueDate?.let { it.toLocalDateForCalendar().format(AppDateFormats.of("d MMM yyyy")) } ?: return task.title
    val time = task.dueDate?.let { formatTime(it) }.orEmpty()
    return if (time.isNotBlank()) "$date · $time" else date
}

@Composable
private fun taskSubtitle(task: TaskEntity): String {
    val time = task.dueDate?.let { formatTime(it) }
    val status = if (task.status == TaskStatus.COMPLETED) stringResource(R.string.task_status_completed) else null
    return listOfNotNull(time, status).joinToString("  ·  ")
}

private fun activitySubtitle(activity: ActivityWithDetails): String =
    listOfNotNull(
        formatTime(activity.activity.startedAt),
        activity.activity.notes
    ).joinToString("  ·  ")

private fun formatTime(epochMillis: Long): String =
    java.time.Instant.ofEpochMilli(epochMillis)
        .atZone(java.time.ZoneId.systemDefault())
        .format(calendarTimeFormatter)

@Composable
private fun taskPriorityColor(priority: TaskPriority): Color = when (priority) {
    TaskPriority.URGENT -> MaterialTheme.colorScheme.error
    TaskPriority.HIGH -> LocalFarmeezColors.current.statusWarn
    else -> LocalFarmeezColors.current.statusOk
}
