package com.farmos.mobile.feature.simpleassets

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.farmos.mobile.data.local.entity.AssetEntity
import com.farmos.mobile.data.local.entity.AssetStatus
import com.farmos.mobile.data.local.entity.AssetType
import com.farmos.mobile.data.repository.AssetRepository
import com.farmos.mobile.utils.QRGenerator
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

// Add Building/Infrastructure/Location — base-table-only asset form (docs/01 §1 line 99):
// Name → Notes → Save; QR auto-generated on insert like every other asset type.
@HiltViewModel
class AddSimpleAssetViewModel @Inject constructor(
    private val assetRepository: AssetRepository,
    savedStateHandle: SavedStateHandle
) : ViewModel() {

    val type: AssetType = checkNotNull(savedStateHandle["type"])

    private val _name = MutableStateFlow("")
    val name: StateFlow<String> = _name.asStateFlow()

    private val _notes = MutableStateFlow("")
    val notes: StateFlow<String> = _notes.asStateFlow()

    private val _saved = MutableStateFlow(false)
    val saved: StateFlow<Boolean> = _saved.asStateFlow()

    fun setName(value: String) { _name.value = value }
    fun setNotes(value: String) { _notes.value = value }

    fun canSave(): Boolean = _name.value.isNotBlank()

    fun save() {
        if (!canSave()) return
        val asset = AssetEntity(
            type = type,
            name = _name.value.trim(),
            qrCodeId = QRGenerator.newCode(),
            status = AssetStatus.HEALTHY,
            notes = _notes.value.trim().ifBlank { null }
        )
        viewModelScope.launch {
            assetRepository.insert(asset)
            _saved.value = true
        }
    }
}