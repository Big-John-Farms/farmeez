package com.farmos.mobile.feature.inventory

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.farmos.mobile.data.local.entity.AssetEntity
import com.farmos.mobile.data.local.entity.AssetStatus
import com.farmos.mobile.data.local.entity.AssetType
import com.farmos.mobile.data.local.entity.InventoryDetailsEntity
import com.farmos.mobile.data.repository.InventoryRepository
import com.farmos.mobile.utils.QRGenerator
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

// docs/02 §8 — Add Item form: Category → Quantity → Unit → Minimum Stock → Supplier → Save.
// unitCost is included per BUILD_PLAN Step 14 (cost tracking); entity column exists in docs/01 §3.
@HiltViewModel
class AddInventoryViewModel @Inject constructor(
    private val inventoryRepository: InventoryRepository
) : ViewModel() {

    private val _name = MutableStateFlow("")
    val name: StateFlow<String> = _name.asStateFlow()
    private val _category = MutableStateFlow("")
    val category: StateFlow<String> = _category.asStateFlow()
    private val _quantity = MutableStateFlow("")
    val quantity: StateFlow<String> = _quantity.asStateFlow()
    private val _unit = MutableStateFlow("")
    val unit: StateFlow<String> = _unit.asStateFlow()
    private val _minimumStock = MutableStateFlow("")
    val minimumStock: StateFlow<String> = _minimumStock.asStateFlow()
    private val _supplier = MutableStateFlow("")
    val supplier: StateFlow<String> = _supplier.asStateFlow()
    private val _unitCost = MutableStateFlow("")
    val unitCost: StateFlow<String> = _unitCost.asStateFlow()

    private val _saved = MutableStateFlow(false)
    val saved: StateFlow<Boolean> = _saved.asStateFlow()

    fun setName(value: String) { _name.value = value }
    fun setCategory(value: String) { _category.value = value }
    fun setQuantity(value: String) { _quantity.value = value.filter { it.isDigit() || it == '.' } }
    fun setUnit(value: String) { _unit.value = value }
    fun setMinimumStock(value: String) { _minimumStock.value = value.filter { it.isDigit() || it == '.' } }
    fun setSupplier(value: String) { _supplier.value = value }
    fun setUnitCost(value: String) { _unitCost.value = value.filter { it.isDigit() || it == '.' } }

    fun canSave(): Boolean = _name.value.isNotBlank() && _category.value.isNotBlank() && _unit.value.isNotBlank()

    fun save() {
        if (!canSave()) return
        val asset = AssetEntity(
            type = AssetType.INVENTORY_ITEM,
            name = _name.value.trim(),
            qrCodeId = QRGenerator.newCode(),
            status = AssetStatus.HEALTHY,
            parentAssetId = null
        )
        val details = InventoryDetailsEntity(
            assetId = asset.id,
            category = _category.value.trim(),
            quantity = _quantity.value.toDoubleOrNull() ?: 0.0,
            unit = _unit.value.trim(),
            minimumStock = _minimumStock.value.toDoubleOrNull() ?: 0.0,
            supplier = _supplier.value.trim().ifBlank { null },
            unitCost = _unitCost.value.toDoubleOrNull()
        )
        viewModelScope.launch {
            inventoryRepository.insert(asset, details)
            _saved.value = true
        }
    }
}