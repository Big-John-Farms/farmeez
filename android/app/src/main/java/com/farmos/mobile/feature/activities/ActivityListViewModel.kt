package com.farmos.mobile.feature.activities

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.farmos.mobile.data.local.entity.ActivityType
import com.farmos.mobile.data.repository.ActivityRepository
import com.farmos.mobile.data.repository.AssetRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch

// docs/03 §4 — global activity timeline, filterable by type. Asset/worker names joined here so
// the UI never touches relation tables; getAll() keeps retired assets resolvable on old rows.
@HiltViewModel
class ActivityListViewModel @Inject constructor(
    private val activityRepository: ActivityRepository,
    private val assetRepository: AssetRepository
) : ViewModel() {

    data class ActivityRow(
        val id: String,
        val type: ActivityType,
        val assetName: String,
        val workerId: String?,
        val startedAt: Long,
        val notes: String?
    )

    private val _uiState = MutableStateFlow<ActivityListUiState>(ActivityListUiState.Loading)
    val uiState: StateFlow<ActivityListUiState> = _uiState.asStateFlow()

    private val _filter = MutableStateFlow<ActivityType?>(null)
    val filter: StateFlow<ActivityType?> = _filter.asStateFlow()

    init {
        viewModelScope.launch {
            combine(
                activityRepository.getAll(),
                assetRepository.getAll(),
                _filter
            ) { activities, assets, filter ->
                val assetNames = assets.associate { it.id to it.name }
                val rows = activities
                    .filter { filter == null || it.activity.activityType == filter }
                    .map { activity ->
                        ActivityRow(
                            id = activity.activity.id,
                            type = activity.activity.activityType,
                            assetName = assetNames[activity.activity.assetId] ?: "\u2014",
                            workerId = activity.activity.workerId,
                            startedAt = activity.activity.startedAt,
                            notes = activity.activity.notes
                        )
                    }
                ActivityListUiState.Success(rows)
            }
                .onStart { _uiState.value = ActivityListUiState.Loading }
                .catch { e -> _uiState.value = ActivityListUiState.Error(e.message ?: "Unknown error") }
                .collect { _uiState.value = it }
        }
    }

    fun setFilter(value: ActivityType?) { _filter.value = value }
}

sealed interface ActivityListUiState {
    data object Loading : ActivityListUiState
    data class Success(val rows: List<ActivityListViewModel.ActivityRow>) : ActivityListUiState
    data class Error(val message: String) : ActivityListUiState
}