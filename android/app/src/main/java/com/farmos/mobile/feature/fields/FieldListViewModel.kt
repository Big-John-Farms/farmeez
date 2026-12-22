package com.farmos.mobile.feature.fields

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.farmos.mobile.data.local.relation.AssetWithFieldDetails
import com.farmos.mobile.data.repository.FieldRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch

// Field list — Loading/Success/Empty/Error over FieldRepository.getAll() (docs/02 §2).
@HiltViewModel
class FieldListViewModel @Inject constructor(
    private val fieldRepository: FieldRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow<FieldListUiState>(FieldListUiState.Loading)
    val uiState: StateFlow<FieldListUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            fieldRepository.getAll()
                .onStart { _uiState.value = FieldListUiState.Loading }
                .catch { e -> _uiState.value = FieldListUiState.Error(e.message ?: "Unknown error") }
                .collect { items ->
                    _uiState.value = if (items.isEmpty()) FieldListUiState.Empty else FieldListUiState.Success(items)
                }
        }
    }
}

sealed interface FieldListUiState {
    data object Loading : FieldListUiState
    data object Empty : FieldListUiState
    data class Success(val items: List<AssetWithFieldDetails>) : FieldListUiState
    data class Error(val message: String) : FieldListUiState
}
