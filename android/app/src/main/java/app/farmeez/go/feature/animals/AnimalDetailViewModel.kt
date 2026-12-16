package app.farmeez.go.feature.animals

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.farmeez.go.data.local.entity.AssetStatus
import app.farmeez.go.data.local.relation.ActivityWithDetails
import app.farmeez.go.data.local.relation.AssetWithAnimalDetails
import app.farmeez.go.data.repository.ActivityRepository
import app.farmeez.go.data.repository.AnimalRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch

// Animal detail — animal (with details) + activity timeline, plus docs/02 §6 Butcher (→ RETIRED).
@HiltViewModel
class AnimalDetailViewModel @Inject constructor(
    private val animalRepository: AnimalRepository,
    activityRepository: ActivityRepository,
    savedStateHandle: SavedStateHandle
) : ViewModel() {

    private val assetId: String = checkNotNull(savedStateHandle["assetId"])

    private val _uiState = MutableStateFlow<AnimalDetailUiState>(AnimalDetailUiState.Loading)
    val uiState: StateFlow<AnimalDetailUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            combine(
                animalRepository.get(assetId),
                activityRepository.getForAsset(assetId)
            ) { animal, activities ->
                AnimalDetailUiState.Success(animal, activities)
            }
                .onStart { _uiState.value = AnimalDetailUiState.Loading }
                .catch { e -> _uiState.value = AnimalDetailUiState.Error(e.message ?: "Unknown error") }
                .collect { _uiState.value = it }
        }
    }

    // docs/02 §6 — Butcher is a soft state change (RETIRED), history retained.
    fun butcher() {
        viewModelScope.launch { animalRepository.setStatus(assetId, AssetStatus.RETIRED) }
    }
}

sealed interface AnimalDetailUiState {
    data object Loading : AnimalDetailUiState
    data class Success(
        val animal: AssetWithAnimalDetails,
        val activities: List<ActivityWithDetails>
    ) : AnimalDetailUiState
    data class Error(val message: String) : AnimalDetailUiState
}
