package com.farmos.mobile.feature.plants

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.farmos.mobile.data.local.relation.AssetWithPlantDetails
import com.farmos.mobile.data.repository.PlantRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch

// Plant list — Loading/Success/Empty/Error over PlantRepository.getAll().
@HiltViewModel
class PlantListViewModel @Inject constructor(
    private val plantRepository: PlantRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow<PlantListUiState>(PlantListUiState.Loading)
    val uiState: StateFlow<PlantListUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            plantRepository.getAll()
                .onStart { _uiState.value = PlantListUiState.Loading }
                .catch { e -> _uiState.value = PlantListUiState.Error(e.message ?: "Unknown error") }
                .collect { plants ->
                    _uiState.value = if (plants.isEmpty()) PlantListUiState.Empty else PlantListUiState.Success(plants)
                }
        }
    }
}

sealed interface PlantListUiState {
    data object Loading : PlantListUiState
    data object Empty : PlantListUiState
    data class Success(val plants: List<AssetWithPlantDetails>) : PlantListUiState
    data class Error(val message: String) : PlantListUiState
}
