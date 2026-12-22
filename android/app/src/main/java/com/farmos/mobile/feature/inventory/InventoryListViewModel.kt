package com.farmos.mobile.feature.inventory

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.farmos.mobile.data.local.relation.AssetWithInventoryDetails
import com.farmos.mobile.data.repository.InventoryRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch

// Inventory list — Loading/Success/Empty/Error over InventoryRepository.getAll() (docs/02 §8).
@HiltViewModel
class InventoryListViewModel @Inject constructor(
    private val inventoryRepository: InventoryRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow<InventoryListUiState>(InventoryListUiState.Loading)
    val uiState: StateFlow<InventoryListUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            inventoryRepository.getAll()
                .onStart { _uiState.value = InventoryListUiState.Loading }
                .catch { e -> _uiState.value = InventoryListUiState.Error(e.message ?: "Unknown error") }
                .collect { items ->
                    _uiState.value = if (items.isEmpty()) InventoryListUiState.Empty else InventoryListUiState.Success(items)
                }
        }
    }
}

sealed interface InventoryListUiState {
    data object Loading : InventoryListUiState
    data object Empty : InventoryListUiState
    data class Success(val items: List<AssetWithInventoryDetails>) : InventoryListUiState
    data class Error(val message: String) : InventoryListUiState
}