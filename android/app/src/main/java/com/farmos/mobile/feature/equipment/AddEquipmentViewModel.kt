package com.farmos.mobile.feature.equipment

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.farmos.mobile.data.local.entity.AssetEntity
import com.farmos.mobile.data.local.entity.AssetStatus
import com.farmos.mobile.data.local.entity.AssetType
import com.farmos.mobile.data.local.entity.EquipmentDetailsEntity
import com.farmos.mobile.data.repository.EquipmentRepository
import com.farmos.mobile.utils.QRGenerator
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

// docs/02 §7 — Add Equipment form: Type → Brand → Model → Serial → Purchase Date →
// Service Interval (days/hours) → Save.
@HiltViewModel
class AddEquipmentViewModel @Inject constructor(
    private val equipmentRepository: EquipmentRepository
) : ViewModel() {

    private val _name = MutableStateFlow("")
    val name: StateFlow<String> = _name.asStateFlow()
    private val _equipmentType = MutableStateFlow("")
    val equipmentType: StateFlow<String> = _equipmentType.asStateFlow()
    private val _brand = MutableStateFlow("")
    val brand: StateFlow<String> = _brand.asStateFlow()
    private val _model = MutableStateFlow("")
    val model: StateFlow<String> = _model.asStateFlow()
    private val _serial = MutableStateFlow("")
    val serial: StateFlow<String> = _serial.asStateFlow()
    private val _purchaseDate = MutableStateFlow<Long?>(null)
    val purchaseDate: StateFlow<Long?> = _purchaseDate.asStateFlow()
    private val _serviceIntervalDays = MutableStateFlow("")
    val serviceIntervalDays: StateFlow<String> = _serviceIntervalDays.asStateFlow()
    private val _serviceIntervalHours = MutableStateFlow("")
    val serviceIntervalHours: StateFlow<String> = _serviceIntervalHours.asStateFlow()

    private val _saved = MutableStateFlow(false)
    val saved: StateFlow<Boolean> = _saved.asStateFlow()

    fun setName(value: String) { _name.value = value }
    fun setEquipmentType(value: String) { _equipmentType.value = value }
    fun setBrand(value: String) { _brand.value = value }
    fun setModel(value: String) { _model.value = value }
    fun setSerial(value: String) { _serial.value = value }
    fun setPurchaseDate(value: Long?) { _purchaseDate.value = value }
    fun setServiceIntervalDays(value: String) { _serviceIntervalDays.value = value.filter { it.isDigit() } }
    fun setServiceIntervalHours(value: String) { _serviceIntervalHours.value = value.filter { it.isDigit() } }

    fun canSave(): Boolean = _name.value.isNotBlank() && _equipmentType.value.isNotBlank()

    fun save() {
        if (!canSave()) return
        val asset = AssetEntity(
            type = AssetType.EQUIPMENT,
            name = _name.value.trim(),
            qrCodeId = QRGenerator.newCode(),
            status = AssetStatus.HEALTHY,
            parentAssetId = null
        )
        val details = EquipmentDetailsEntity(
            assetId = asset.id,
            equipmentType = _equipmentType.value.trim(),
            brand = _brand.value.trim().ifBlank { null },
            model = _model.value.trim().ifBlank { null },
            serial = _serial.value.trim().ifBlank { null },
            purchaseDate = _purchaseDate.value,
            serviceIntervalDays = _serviceIntervalDays.value.toIntOrNull(),
            serviceIntervalHours = _serviceIntervalHours.value.toIntOrNull()
        )
        viewModelScope.launch {
            equipmentRepository.insert(asset, details)
            _saved.value = true
        }
    }
}