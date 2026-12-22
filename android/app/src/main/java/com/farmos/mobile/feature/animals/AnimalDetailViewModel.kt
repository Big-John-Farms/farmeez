package com.farmos.mobile.feature.animals

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.farmos.mobile.data.local.entity.AssetStatus
import com.farmos.mobile.data.local.relation.ActivityWithDetails
import com.farmos.mobile.data.local.relation.AssetWithAnimalDetails
import com.farmos.mobile.data.repository.ActivityRepository
import com.farmos.mobile.data.repository.AnimalRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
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

    private val _undoButcher = MutableStateFlow<AssetStatus?>(null)
    val undoButcher: StateFlow<AssetStatus?> = _undoButcher.asStateFlow()
    private var undoTimer: Job? = null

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
    // C1: immediate with a 10 s Undo bar (no are-you-sure dialog).
    fun butcher() {
        val previous = (uiState.value as? AnimalDetailUiState.Success)?.animal?.asset?.status
            ?: AssetStatus.HEALTHY
        viewModelScope.launch {
            animalRepository.setStatus(assetId, AssetStatus.RETIRED)
            _undoButcher.value = previous
            undoTimer?.cancel()
            undoTimer = viewModelScope.launch {
                delay(10_000)
                if (_undoButcher.value == previous) _undoButcher.value = null
            }
        }
    }

    fun undoButcher() {
        val previous = _undoButcher.value ?: return
        undoTimer?.cancel()
        _undoButcher.value = null
        viewModelScope.launch { animalRepository.setStatus(assetId, previous) }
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
