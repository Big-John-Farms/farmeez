package com.farmos.mobile.feature.equipment

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.farmos.mobile.data.local.relation.AssetWithEquipmentDetails
import com.farmos.mobile.data.repository.EquipmentRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch

// Equipment list — Loading/Success/Empty/Error over EquipmentRepository.getAll() (docs/02 §7).
@HiltViewModel
class EquipmentListViewModel @Inject constructor(
    private val equipmentRepository: EquipmentRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow<EquipmentListUiState>(EquipmentListUiState.Loading)
    val uiState: StateFlow<EquipmentListUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            equipmentRepository.getAll()
                .onStart { _uiState.value = EquipmentListUiState.Loading }
                .catch { e -> _uiState.value = EquipmentListUiState.Error(e.message ?: "Unknown error") }
                .collect { equipment ->
                    _uiState.value = if (equipment.isEmpty()) EquipmentListUiState.Empty else EquipmentListUiState.Success(equipment)
                }
        }
    }
}

sealed interface EquipmentListUiState {
    data object Loading : EquipmentListUiState
    data object Empty : EquipmentListUiState
    data class Success(val equipment: List<AssetWithEquipmentDetails>) : EquipmentListUiState
    data class Error(val message: String) : EquipmentListUiState
}