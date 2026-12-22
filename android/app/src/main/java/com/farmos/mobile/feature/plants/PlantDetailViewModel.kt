package com.farmos.mobile.feature.plants

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.farmos.mobile.data.local.relation.ActivityWithDetails
import com.farmos.mobile.data.local.relation.AssetWithPlantDetails
import com.farmos.mobile.data.repository.ActivityRepository
import com.farmos.mobile.data.repository.PlantRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch

// Plant detail — plant (with details) + its activity timeline, combined into one state.
@HiltViewModel
class PlantDetailViewModel @Inject constructor(
    plantRepository: PlantRepository,
    activityRepository: ActivityRepository,
    savedStateHandle: SavedStateHandle
) : ViewModel() {

    private val assetId: String = checkNotNull(savedStateHandle["assetId"])

    private val _uiState = MutableStateFlow<PlantDetailUiState>(PlantDetailUiState.Loading)
    val uiState: StateFlow<PlantDetailUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            combine(
                plantRepository.get(assetId),
                activityRepository.getForAsset(assetId)
            ) { plant, activities ->
                PlantDetailUiState.Success(plant, activities)
            }
                .onStart { _uiState.value = PlantDetailUiState.Loading }
                .catch { e -> _uiState.value = PlantDetailUiState.Error(e.message ?: "Unknown error") }
                .collect { _uiState.value = it }
        }
    }
}

sealed interface PlantDetailUiState {
    data object Loading : PlantDetailUiState
    data class Success(
        val plant: AssetWithPlantDetails,
        val activities: List<ActivityWithDetails>
    ) : PlantDetailUiState
    data class Error(val message: String) : PlantDetailUiState
}
