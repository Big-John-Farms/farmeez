package com.farmos.mobile.feature.simpleassets

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.farmos.mobile.data.local.entity.AssetEntity
import com.farmos.mobile.data.local.entity.AssetType
import com.farmos.mobile.data.repository.AssetRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch

// Generic asset list for the base-table-only types (BUILDING/INFRASTRUCTURE/LOCATION,
// docs/01 §1 line 99) — the 5 detailed types keep their own screens.
@HiltViewModel
class SimpleAssetListViewModel @Inject constructor(
    private val assetRepository: AssetRepository,
    savedStateHandle: SavedStateHandle
) : ViewModel() {

    val type: AssetType = checkNotNull(savedStateHandle["type"])

    private val _uiState = MutableStateFlow<SimpleAssetListUiState>(SimpleAssetListUiState.Loading)
    val uiState: StateFlow<SimpleAssetListUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            assetRepository.getActiveByType(type)
                .onStart { _uiState.value = SimpleAssetListUiState.Loading }
                .catch { e -> _uiState.value = SimpleAssetListUiState.Error(e.message ?: "Unknown error") }
                .collect { items ->
                    _uiState.value = if (items.isEmpty()) SimpleAssetListUiState.Empty else SimpleAssetListUiState.Success(items)
                }
        }
    }
}

sealed interface SimpleAssetListUiState {
    data object Loading : SimpleAssetListUiState
    data object Empty : SimpleAssetListUiState
    data class Success(val items: List<AssetEntity>) : SimpleAssetListUiState
    data class Error(val message: String) : SimpleAssetListUiState
}