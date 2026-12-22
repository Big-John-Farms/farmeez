package com.farmos.mobile.feature.animals

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.farmos.mobile.data.local.relation.AssetWithAnimalDetails
import com.farmos.mobile.data.repository.AnimalRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch

// Animal list — Loading/Success/Empty/Error over AnimalRepository.getAll() (docs/02 §6).
@HiltViewModel
class AnimalListViewModel @Inject constructor(
    private val animalRepository: AnimalRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow<AnimalListUiState>(AnimalListUiState.Loading)
    val uiState: StateFlow<AnimalListUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            animalRepository.getAll()
                .onStart { _uiState.value = AnimalListUiState.Loading }
                .catch { e -> _uiState.value = AnimalListUiState.Error(e.message ?: "Unknown error") }
                .collect { animals ->
                    _uiState.value = if (animals.isEmpty()) AnimalListUiState.Empty else AnimalListUiState.Success(animals)
                }
        }
    }
}

sealed interface AnimalListUiState {
    data object Loading : AnimalListUiState
    data object Empty : AnimalListUiState
    data class Success(val animals: List<AssetWithAnimalDetails>) : AnimalListUiState
    data class Error(val message: String) : AnimalListUiState
}
