package app.farmeez.go.feature.tasks

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.farmeez.go.data.domain.CompleteTaskUseCase
import app.farmeez.go.data.local.entity.TaskEntity
import app.farmeez.go.data.local.entity.TaskStatus
import app.farmeez.go.data.repository.TaskRepository
import app.farmeez.go.data.repository.WorkerRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch

// docs/03 §4 — task detail: full record + complete action (docs/02 §10).
// Complete flow: Timestamp → Worker → Notes → status = COMPLETED (read-only from here on).
@HiltViewModel
class TaskDetailViewModel @Inject constructor(
    private val taskRepository: TaskRepository,
    private val completeTaskUseCase: CompleteTaskUseCase,
    workerRepository: WorkerRepository,
    savedStateHandle: SavedStateHandle
) : ViewModel() {

    private val taskId: String = checkNotNull(savedStateHandle["taskId"])

    private val _uiState = MutableStateFlow<TaskDetailUiState>(TaskDetailUiState.Loading)
    val uiState: StateFlow<TaskDetailUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            combine(
                taskRepository.getById(taskId),
                workerRepository.getActive()
            ) { task, workers ->
                if (task == null) {
                    TaskDetailUiState.Error("Task not found")
                } else {
                    TaskDetailUiState.Success(
                        task = task,
                        workerNames = workers.associate { it.id to it.name }
                    )
                }
            }
                .onStart { _uiState.value = TaskDetailUiState.Loading }
                .catch { e -> _uiState.value = TaskDetailUiState.Error(e.message ?: "Unknown error") }
                .collect { _uiState.value = it }
        }
    }

    fun complete(workerId: String?, notes: String?) {
        val current = (_uiState.value as? TaskDetailUiState.Success)?.task ?: return
        if (current.status == TaskStatus.COMPLETED) return
        viewModelScope.launch {
            val withNotes = if (notes.isNullOrBlank()) current else current.copy(notes = notes)
            if (withNotes !== current) taskRepository.update(withNotes)
            completeTaskUseCase(taskId, completedByWorkerId = workerId)
        }
    }
}

sealed interface TaskDetailUiState {
    data object Loading : TaskDetailUiState
    data class Success(
        val task: TaskEntity,
        val workerNames: Map<String, String>
    ) : TaskDetailUiState
    data class Error(val message: String) : TaskDetailUiState
}