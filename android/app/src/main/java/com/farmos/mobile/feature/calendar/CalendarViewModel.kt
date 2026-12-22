package com.farmos.mobile.feature.calendar

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.farmos.mobile.data.local.entity.TaskEntity
import com.farmos.mobile.data.local.relation.ActivityWithDetails
import com.farmos.mobile.data.repository.ActivityRepository
import com.farmos.mobile.data.repository.TaskRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn

// docs/03 §4 — Calendar: one month window of tasks (dueDate) + activities (startedAt) grouped by
// day. The visible month is a StateFlow; switching months re-subscribes the window (flatMapLatest).
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class CalendarViewModel @Inject constructor(
    private val taskRepository: TaskRepository,
    private val activityRepository: ActivityRepository
) : ViewModel() {

    private val _month = MutableStateFlow(YearMonth.now())
    val month: StateFlow<YearMonth> = _month.asStateFlow()

    private val _selectedDate = MutableStateFlow(LocalDate.now())
    val selectedDate: StateFlow<LocalDate> = _selectedDate.asStateFlow()

    val uiState: StateFlow<CalendarUiState> = _month
        .flatMapLatest { month ->
            val zone = ZoneId.systemDefault()
            val start = month.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val end = month.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val todayStart = LocalDate.now(zone).atStartOfDay(zone).toInstant().toEpochMilli()
            combine(
                taskRepository.getByDateRange(start, end),
                activityRepository.getBetween(start, end),
                taskRepository.getUpcoming(todayStart)
            ) { tasks, activities, upcoming ->
                CalendarUiState.Success(
                    month = month,
                    tasksByDay = tasks.mapNotNull { task ->
                        task.dueDate?.let { date -> date.toLocalDate() to task }
                    }.groupBy({ it.first }) { it.second },
                    activitiesByDay = activities.groupBy { it.activity.startedAt.toLocalDate() },
                    upcoming = upcoming
                )
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CalendarUiState.Loading)

    fun previousMonth() { _month.value = _month.value.minusMonths(1) }

    fun nextMonth() { _month.value = _month.value.plusMonths(1) }

    fun goToToday() {
        _month.value = YearMonth.now()
        _selectedDate.value = LocalDate.now()
    }

    fun selectDate(date: LocalDate) { _selectedDate.value = date }

    private fun Long.toLocalDate(): LocalDate =
        Instant.ofEpochMilli(this).atZone(ZoneId.systemDefault()).toLocalDate()
}

sealed interface CalendarUiState {
    data object Loading : CalendarUiState
    data class Success(
        val month: YearMonth,
        val tasksByDay: Map<LocalDate, List<TaskEntity>>,
        val activitiesByDay: Map<LocalDate, List<ActivityWithDetails>>,
        val upcoming: List<TaskEntity> = emptyList()
    ) : CalendarUiState
}
