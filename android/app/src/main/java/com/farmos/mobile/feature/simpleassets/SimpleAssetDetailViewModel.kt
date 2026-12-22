package com.farmos.mobile.feature.simpleassets

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.farmos.mobile.data.local.entity.AssetEntity
import com.farmos.mobile.data.local.entity.AssetType
import com.farmos.mobile.data.local.relation.ActivityWithDetails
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

// Generic detail for BUILDING/INFRASTRUCTURE/LOCATION (docs/01 §1 line 99): base-table
// asset + activity timeline, quick actions from activitiesForType.
@HiltViewModel
class SimpleAssetDetailViewModel @Inject constructor(
    private val assetRepository: AssetRepository,
    private val activityRepository: ActivityRepository,
    savedStateHandle: SavedStateHandle
) : ViewModel() {

    private val assetId: String = checkNotNull(savedStateHandle["assetId"])

    private val _uiState = MutableStateFlow<SimpleAssetDetailUiState>(SimpleAssetDetailUiState.Loading)
    val uiState: StateFlow<SimpleAssetDetailUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            combine(
                assetRepository.getById(assetId),
                activityRepository.getForAsset(assetId)
            ) { asset, activities ->
                if (asset == null) SimpleAssetDetailUiState.Error("Asset not found")
                else SimpleAssetDetailUiState.Success(asset, activities)
            }
                .onStart { _uiState.value = SimpleAssetDetailUiState.Loading }
                .catch { e -> _uiState.value = SimpleAssetDetailUiState.Error(e.message ?: "Unknown error") }
                .collect { _uiState.value = it }
        }
    }
}

sealed interface SimpleAssetDetailUiState {
    data object Loading : SimpleAssetDetailUiState
    data class Success(
        val asset: AssetEntity,
        val activities: List<ActivityWithDetails>
    ) : SimpleAssetDetailUiState
    data class Error(val message: String) : SimpleAssetDetailUiState
}