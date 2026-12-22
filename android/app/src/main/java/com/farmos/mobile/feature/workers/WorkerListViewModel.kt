package com.farmos.mobile.feature.workers

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.farmos.mobile.data.local.entity.WorkerEntity
import com.farmos.mobile.data.repository.WorkerRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch

// docs/02 §11 + docs/03 §4 — worker list (active workers); deactivate = soft flag flip.
@HiltViewModel
class WorkerListViewModel @Inject constructor(
    private val workerRepository: WorkerRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow<WorkerListUiState>(WorkerListUiState.Loading)
    val uiState: StateFlow<WorkerListUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            workerRepository.getActive()
                .onStart { _uiState.value = WorkerListUiState.Loading }
                .catch { e -> _uiState.value = WorkerListUiState.Error(e.message ?: "Unknown error") }
                .collect { workers ->
                    _uiState.value = if (workers.isEmpty()) {
                        WorkerListUiState.Empty
                    } else {
                        WorkerListUiState.Success(workers)
                    }
                }
        }
    }

    fun deactivate(workerId: String) {
        viewModelScope.launch { workerRepository.deactivate(workerId) }
    }
}

sealed interface WorkerListUiState {
    data object Loading : WorkerListUiState
    data object Empty : WorkerListUiState
    data class Success(val workers: List<WorkerEntity>) : WorkerListUiState
    data class Error(val message: String) : WorkerListUiState
}