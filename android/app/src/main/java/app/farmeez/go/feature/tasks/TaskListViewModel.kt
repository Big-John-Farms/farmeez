package app.farmeez.go.feature.tasks

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.farmeez.go.data.domain.CompleteTaskUseCase
import app.farmeez.go.data.local.entity.TaskEntity
import app.farmeez.go.data.local.entity.TaskStatus
import app.farmeez.go.data.repository.TaskRepository
import app.farmeez.go.data.repository.WorkerRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch

// docs/03 §4 — task list with Today / Upcoming / Completed / Overdue tabs (docs/02 §10).
// Tab boundaries: Today = [startOfDay, endOfDay), Upcoming = dueDate >= endOfDay,
// Overdue = dueDate < now. Worker names joined for the "assigned to" card line.
@HiltViewModel
class TaskListViewModel @Inject constructor(
    private val taskRepository: TaskRepository,
    private val completeTaskUseCase: CompleteTaskUseCase,
    workerRepository: WorkerRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow<TaskListUiState>(TaskListUiState.Loading)
    val uiState: StateFlow<TaskListUiState> = _uiState.asStateFlow()

    init {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val startOfDay = today.atStartOfDay(zone).toInstant().toEpochMilli()
        val endOfDay = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val now = System.currentTimeMillis()

        viewModelScope.launch {
            // Typed combine overloads cap at 5 flows, so the five task lists are merged
            // first (all Flow<List<TaskEntity>>), then joined with workers.
            val tasks = combine(
                taskRepository.getToday(startOfDay, endOfDay),
                taskRepository.getUpcoming(endOfDay),
                taskRepository.getByStatus(TaskStatus.COMPLETED),
                taskRepository.getOverdue(now),
                taskRepository.getUrgentActive()
            ) { todayTasks, upcoming, completed, overdue, urgent ->
                TaskBundle(todayTasks, upcoming, completed, overdue, urgent)
            }
            combine(tasks, workerRepository.getActive()) { bundle, workers ->
                TaskListUiState.Success(
                    today = bundle.today,
                    upcoming = bundle.upcoming,
                    completed = bundle.completed,
                    overdue = bundle.overdue,
                    urgent = bundle.urgent,
                    workerNames = workers.associate { it.id to it.name }
                )
            }
                .onStart { _uiState.value = TaskListUiState.Loading }
                .catch { e -> _uiState.value = TaskListUiState.Error(e.message ?: "Unknown error") }
                .collect { _uiState.value = it }
        }
    }

    private data class TaskBundle(
        val today: List<TaskEntity>,
        val upcoming: List<TaskEntity>,
        val completed: List<TaskEntity>,
        val overdue: List<TaskEntity>,
        val urgent: List<TaskEntity>
    )

    fun completeTask(taskId: String) {
        viewModelScope.launch {
            completeTaskUseCase(taskId)
        }
    }
}

sealed interface TaskListUiState {
    data object Loading : TaskListUiState
    data class Success(
        val today: List<TaskEntity>,
        val upcoming: List<TaskEntity>,
        val completed: List<TaskEntity>,
        val overdue: List<TaskEntity>,
        val urgent: List<TaskEntity>,
        val workerNames: Map<String, String>
    ) : TaskListUiState
    data class Error(val message: String) : TaskListUiState
}
