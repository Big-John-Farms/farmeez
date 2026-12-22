package com.farmos.mobile.feature.inventory

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.farmos.mobile.data.local.relation.ActivityWithDetails
import com.farmos.mobile.data.local.relation.AssetWithInventoryDetails
import com.farmos.mobile.data.repository.ActivityRepository
import com.farmos.mobile.data.repository.InventoryRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch

// Inventory detail — item (with details) + activity timeline (docs/02 §8).
@HiltViewModel
class InventoryDetailViewModel @Inject constructor(
    private val inventoryRepository: InventoryRepository,
    activityRepository: ActivityRepository,
    savedStateHandle: SavedStateHandle
) : ViewModel() {

    private val assetId: String = checkNotNull(savedStateHandle["assetId"])

    private val _uiState = MutableStateFlow<InventoryDetailUiState>(InventoryDetailUiState.Loading)
    val uiState: StateFlow<InventoryDetailUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            combine(
                inventoryRepository.get(assetId),
                activityRepository.getForAsset(assetId)
            ) { item, activities ->
                InventoryDetailUiState.Success(item, activities)
            }
                .onStart { _uiState.value = InventoryDetailUiState.Loading }
                .catch { e -> _uiState.value = InventoryDetailUiState.Error(e.message ?: "Unknown error") }
                .collect { _uiState.value = it }
        }
    }

    // docs/02 §8 — Restock/Use: atomic quantity delta (DAO adjustQuantity, no read-modify-write).
    fun restock(quantity: Double) {
        viewModelScope.launch { inventoryRepository.restock(assetId, quantity) }
    }

    fun consume(quantity: Double) {
        viewModelScope.launch { inventoryRepository.consume(assetId, quantity) }
    }
}

sealed interface InventoryDetailUiState {
    data object Loading : InventoryDetailUiState
    data class Success(
        val item: AssetWithInventoryDetails,
        val activities: List<ActivityWithDetails>
    ) : InventoryDetailUiState
    data class Error(val message: String) : InventoryDetailUiState
}