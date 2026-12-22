package com.farmos.mobile.feature.equipment

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.farmos.mobile.data.local.relation.ActivityWithDetails
import com.farmos.mobile.data.local.relation.AssetWithEquipmentDetails
import com.farmos.mobile.data.repository.ActivityRepository
import com.farmos.mobile.data.repository.EquipmentRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch

// Equipment detail — equipment (with details) + activity timeline (docs/02 §7).
@HiltViewModel
class EquipmentDetailViewModel @Inject constructor(
    private val equipmentRepository: EquipmentRepository,
    activityRepository: ActivityRepository,
    savedStateHandle: SavedStateHandle
) : ViewModel() {

    private val assetId: String = checkNotNull(savedStateHandle["assetId"])

    private val _uiState = MutableStateFlow<EquipmentDetailUiState>(EquipmentDetailUiState.Loading)
    val uiState: StateFlow<EquipmentDetailUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            combine(
                equipmentRepository.get(assetId),
                activityRepository.getForAsset(assetId)
            ) { equipment, activities ->
                EquipmentDetailUiState.Success(equipment, activities)
            }
                .onStart { _uiState.value = EquipmentDetailUiState.Loading }
                .catch { e -> _uiState.value = EquipmentDetailUiState.Error(e.message ?: "Unknown error") }
                .collect { _uiState.value = it }
        }
    }

    // docs/02 §7 — Service: accumulate running hours, roll nextServiceDate by the configured interval.
    fun recordService(hoursAdded: Double) {
        viewModelScope.launch {
            val details = (_uiState.value as? EquipmentDetailUiState.Success)?.equipment?.details
            val now = System.currentTimeMillis()
            val nextService = details?.let {
                when {
                    it.serviceIntervalDays != null -> now + it.serviceIntervalDays * DAY_MILLIS
                    it.serviceIntervalHours != null -> now + it.serviceIntervalHours * HOUR_MILLIS
                    else -> null
                }
            }
            equipmentRepository.recordService(assetId, hoursAdded, nextService)
        }
    }

    private companion object {
        const val DAY_MILLIS = 24L * 60 * 60 * 1000
        const val HOUR_MILLIS = 60L * 60 * 1000
    }
}

sealed interface EquipmentDetailUiState {
    data object Loading : EquipmentDetailUiState
    data class Success(
        val equipment: AssetWithEquipmentDetails,
        val activities: List<ActivityWithDetails>
    ) : EquipmentDetailUiState
    data class Error(val message: String) : EquipmentDetailUiState
}