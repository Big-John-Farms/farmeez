package com.farmos.mobile.feature.tasks

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.farmos.mobile.data.domain.CompleteTaskUseCase
import com.farmos.mobile.data.local.entity.TaskEntity
import com.farmos.mobile.data.local.entity.TaskStatus
import com.farmos.mobile.data.repository.TaskRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch

// docs/03 §4 — task detail: full record + complete action (docs/02 §10).
// Complete flow: Timestamp → Worker → Notes → status = COMPLETED (read-only from here on).
@HiltViewModel
class TaskDetailViewModel @Inject constructor(
    private val taskRepository: TaskRepository,
    private val completeTaskUseCase: CompleteTaskUseCase,
    savedStateHandle: SavedStateHandle
) : ViewModel() {

    private val taskId: String = checkNotNull(savedStateHandle["taskId"])

    private val _uiState = MutableStateFlow<TaskDetailUiState>(TaskDetailUiState.Loading)
    val uiState: StateFlow<TaskDetailUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            taskRepository.getById(taskId)
                .map { task ->
                    if (task == null) {
                        TaskDetailUiState.Error("Task not found")
                    } else {
                        TaskDetailUiState.Success(task = task)
                    }
                }
                .onStart { _uiState.value = TaskDetailUiState.Loading }
                .catch { e -> _uiState.value = TaskDetailUiState.Error(e.message ?: "Unknown error") }
                .collect { _uiState.value = it }
        }
    }

    fun start() {
        val current = (_uiState.value as? TaskDetailUiState.Success)?.task ?: return
        if (current.status != TaskStatus.OPEN) return
        viewModelScope.launch { taskRepository.start(taskId) }
    }

    fun complete(workerId: String?, notes: String?) {
        val current = (_uiState.value as? TaskDetailUiState.Success)?.task ?: return
        if (current.status == TaskStatus.COMPLETED) return
        viewModelScope.launch {
            completeTaskUseCase(
                taskId,
                completedByWorkerId = workerId,
                completionNote = notes?.takeIf { it.isNotBlank() }
            )
        }
    }
}

sealed interface TaskDetailUiState {
    data object Loading : TaskDetailUiState
    data class Success(
        val task: TaskEntity
    ) : TaskDetailUiState
    data class Error(val message: String) : TaskDetailUiState
}