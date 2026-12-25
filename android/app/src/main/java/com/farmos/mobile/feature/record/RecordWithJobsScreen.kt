package com.farmos.mobile.feature.record

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.farmos.mobile.R
import com.farmos.mobile.data.local.entity.TaskEntity
import com.farmos.mobile.data.local.entity.TaskStatus
import com.farmos.mobile.data.repository.TaskRepository
import com.farmos.mobile.ui.design5.D5Group
import com.farmos.mobile.ui.design5.D5IconLate
import com.farmos.mobile.ui.design5.D5LargeTitle
import com.farmos.mobile.ui.design5.D5Row
import com.farmos.mobile.ui.design5.D5SectionHeader
import com.farmos.mobile.ui.design5.d5bg
import com.farmos.mobile.ui.design5.d5sub
import com.farmos.mobile.ui.layout.TwoPaneLayout
import com.farmos.mobile.ui.layout.rememberWindowLayout
import com.farmos.mobile.ui.theme.LocalFarmText
import com.farmos.mobile.ui.theme.LocalFarmeezColors
import com.farmos.mobile.utils.AppDateFormats
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/** SRP A3.3: today's jobs shown beside the record panel on a tablet. */
@HiltViewModel
class RecordJobsViewModel @Inject constructor(
    taskRepository: TaskRepository
) : ViewModel() {

    data class RecordJobsState(
        val late: List<TaskEntity> = emptyList(),
        val todo: List<TaskEntity> = emptyList(),
        val done: List<TaskEntity> = emptyList()
    )

    private val zone = ZoneId.systemDefault()
    private val today: LocalDate = LocalDate.now(zone)
    private val startOfDay = today.atStartOfDay(zone).toInstant().toEpochMilli()
    private val endOfDay = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()

    val state: StateFlow<RecordJobsState> = combine(
        taskRepository.getToday(startOfDay, endOfDay),
        taskRepository.getOverdue(System.currentTimeMillis()),
        taskRepository.getByStatus(TaskStatus.COMPLETED)
    ) { todayTasks, overdue, completed ->
        val doneToday = completed
            .filter { task ->
                val at = task.completedAt
                at != null && at >= startOfDay && at < endOfDay
            }
            .sortedByDescending { it.completedAt }
        val late = overdue.sortedBy { it.dueDate ?: Long.MAX_VALUE }
        val lateIds = late.mapTo(mutableSetOf()) { it.id }
        RecordJobsState(
            late = late,
            // A job due earlier today is listed once, under Late.
            todo = todayTasks.filter { it.status != TaskStatus.COMPLETED && it.id !in lateIds }
                .sortedBy { it.dueDate ?: Long.MAX_VALUE },
            done = doneToday
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, RecordJobsState())
}

/**
 * SRP A3.3: "job list + record panel". On a tablet the day's jobs sit in the left panel
 * and the record form in the right panel, in portrait and in landscape. On a phone the
 * record panel fills the screen as before.
 */
@Composable
fun RecordWithJobsScreen(
    onOpenTask: (String) -> Unit,
    viewModel: RecordJobsViewModel? = null,
    recordPanel: @Composable () -> Unit
) {
    val layout = rememberWindowLayout()
    if (!layout.isTwoPane) {
        recordPanel()
        return
    }
    val jobsViewModel: RecordJobsViewModel = viewModel ?: hiltViewModel()
    val state by jobsViewModel.state.collectAsState()
    val c = LocalFarmeezColors.current
    val t = LocalFarmText.current
    val locale = LocalConfiguration.current.locales[0]
    val dateTime = AppDateFormats.of("d MMM HH:mm").withLocale(locale)
    val day = AppDateFormats.of("EEEE, d MMMM yyyy").withLocale(locale)
    val todayMillis = rememberDayStart()

    TwoPaneLayout(
        list = {
            Column(
                Modifier
                    .fillMaxSize()
                    .background(c.d5bg)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp)
            ) {
                D5LargeTitle(stringResource(R.string.d5_today))
                Text(
                    text = Instant.ofEpochMilli(todayMillis)
                        .atZone(ZoneId.systemDefault()).toLocalDate().format(day),
                    style = t.Body,
                    color = c.d5sub,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
                if (state.late.isEmpty() && state.todo.isEmpty()) {
                    Text(
                        text = stringResource(R.string.d5_all_done),
                        style = t.Body,
                        color = c.d5sub,
                        modifier = Modifier.padding(top = 18.dp, start = 4.dp)
                    )
                }
                if (state.late.isNotEmpty()) {
                    D5SectionHeader(stringResource(R.string.d5_late), red = true, icon = D5IconLate)
                    D5Group {
                        state.late.forEachIndexed { index, task ->
                            JobListRow(task, index != state.late.lastIndex, dateTime, onOpenTask)
                        }
                    }
                }
                if (state.todo.isNotEmpty()) {
                    D5SectionHeader(stringResource(R.string.d5_to_do))
                    D5Group {
                        state.todo.forEachIndexed { index, task ->
                            JobListRow(task, index != state.todo.lastIndex, dateTime, onOpenTask)
                        }
                    }
                }
                if (state.done.isNotEmpty()) {
                    D5SectionHeader(stringResource(R.string.d5_done))
                    D5Group {
                        state.done.forEachIndexed { index, task ->
                            JobListRow(task, index != state.done.lastIndex, dateTime, onOpenTask)
                        }
                    }
                }
            }
        },
        detail = { recordPanel() }
    )
}

@Composable
private fun JobListRow(
    task: TaskEntity,
    divider: Boolean,
    dateTime: java.time.format.DateTimeFormatter,
    onOpenTask: (String) -> Unit
) {
    val subtitle = buildList {
        task.description?.takeIf { it.isNotBlank() }?.let { add(it) }
        task.dueDate?.let {
            add(Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).format(dateTime))
        }
    }.joinToString(" · ").ifBlank { null }
    D5Row(
        title = task.title,
        subtitle = subtitle,
        chevron = true,
        divider = divider,
        onClick = { onOpenTask(task.id) }
    )
}

@Composable
private fun rememberDayStart(): Long {
    val zone = ZoneId.systemDefault()
    return LocalDate.now(zone).atStartOfDay(zone).toInstant().toEpochMilli()
}
