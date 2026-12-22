package com.farmos.mobile.feature.edit

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.farmos.mobile.R
import com.farmos.mobile.data.local.dao.AnimalDetailsDao
import com.farmos.mobile.data.local.dao.EquipmentDetailsDao
import com.farmos.mobile.data.local.dao.FieldDetailsDao
import com.farmos.mobile.data.local.dao.InventoryDetailsDao
import com.farmos.mobile.data.local.dao.PlantDetailsDao
import com.farmos.mobile.data.local.entity.AnimalDetailsEntity
import com.farmos.mobile.data.local.entity.AssetEntity
import com.farmos.mobile.data.local.entity.AssetType
import com.farmos.mobile.data.local.entity.EquipmentDetailsEntity
import com.farmos.mobile.data.local.entity.FieldDetailsEntity
import com.farmos.mobile.data.local.entity.InventoryDetailsEntity
import com.farmos.mobile.data.local.entity.PlantDetailsEntity
import com.farmos.mobile.data.repository.AssetRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

// docs/03 §1 — Edit Asset (build56, owner QA): change the name, notes and the key detail
// fields of any asset after it has been added. Loads the base row + the type's 1:1 detail
// row, edits a flat key→value map, then saves both rows (same repos the Add flows use).
@HiltViewModel
class EditAssetViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val assetRepository: AssetRepository,
    private val plantDetailsDao: PlantDetailsDao,
    private val animalDetailsDao: AnimalDetailsDao,
    private val equipmentDetailsDao: EquipmentDetailsDao,
    private val inventoryDetailsDao: InventoryDetailsDao,
    private val fieldDetailsDao: FieldDetailsDao
) : ViewModel() {

    private val assetId: String = savedStateHandle["assetId"] ?: ""

    private val _asset = MutableStateFlow<AssetEntity?>(null)
    val asset: StateFlow<AssetEntity?> = _asset.asStateFlow()

    // Flat editable fields — keyed by the labels the screen renders.
    private val _fields = MutableStateFlow<List<EditField>>(emptyList())
    val fields: StateFlow<List<EditField>> = _fields.asStateFlow()

    private var plant: PlantDetailsEntity? = null
    private var animal: AnimalDetailsEntity? = null
    private var equipment: EquipmentDetailsEntity? = null
    private var inventory: InventoryDetailsEntity? = null
    private var fieldDetails: FieldDetailsEntity? = null

    private val _saving = MutableStateFlow(false)
    val saving: StateFlow<Boolean> = _saving.asStateFlow()
    private val _saved = MutableStateFlow(false)
    val saved: StateFlow<Boolean> = _saved.asStateFlow()
    private val _undoArchive = MutableStateFlow<AssetEntity?>(null)
    val undoArchive: StateFlow<AssetEntity?> = _undoArchive.asStateFlow()
    private var undoTimer: Job? = null

    init {
        load()
    }

    private fun load() {
        viewModelScope.launch {
            val a = assetRepository.getByIdOnce(assetId) ?: return@launch
            _asset.value = a
            val list = mutableListOf(
                EditField(KEY_NAME, R.string.field_name, a.name),
                EditField(KEY_NOTES, R.string.asset_edit_notes, a.notes.orEmpty())
            )
            when (a.type) {
                AssetType.PLANT -> {
                    plant = plantDetailsDao.getById(assetId)
                    list += EditField(KEY_SPECIES, R.string.field_species, plant?.species.orEmpty())
                    list += EditField(KEY_VARIETY, R.string.field_variety, plant?.variety.orEmpty())
                }
                AssetType.ANIMAL -> {
                    animal = animalDetailsDao.getById(assetId)
                    list += EditField(KEY_SPECIES, R.string.field_species, animal?.species.orEmpty())
                    list += EditField(KEY_BREED, R.string.field_breed, animal?.breed.orEmpty())
                }
                AssetType.EQUIPMENT -> {
                    equipment = equipmentDetailsDao.getById(assetId)
                    list += EditField(KEY_BRAND, R.string.field_brand, equipment?.brand.orEmpty())
                    list += EditField(KEY_MODEL, R.string.field_model, equipment?.model.orEmpty())
                    list += EditField(KEY_SERIAL, R.string.field_serial, equipment?.serial.orEmpty())
                }
                AssetType.INVENTORY_ITEM -> {
                    inventory = inventoryDetailsDao.getById(assetId)
                    list += EditField(KEY_CATEGORY, R.string.field_category, inventory?.category.orEmpty())
                    list += EditField(KEY_SUPPLIER, R.string.field_supplier, inventory?.supplier.orEmpty())
                    list += EditField(KEY_QUANTITY, R.string.field_quantity, inventory?.quantity?.toString().orEmpty(), numeric = true)
                    list += EditField(KEY_UNIT, R.string.field_unit, inventory?.unit.orEmpty())
                    list += EditField(KEY_MIN_STOCK, R.string.field_minimum_stock, inventory?.minimumStock?.toString().orEmpty(), numeric = true)
                    list += EditField(KEY_UNIT_COST, R.string.field_unit_cost, inventory?.unitCost?.toString().orEmpty(), numeric = true)
                }
                AssetType.FIELD -> {
                    fieldDetails = fieldDetailsDao.getById(assetId)
                    list += EditField(KEY_AREA_VALUE, R.string.field_area, fieldDetails?.areaValue?.toString().orEmpty(), numeric = true)
                    list += EditField(KEY_AREA_UNIT, R.string.field_area_unit, fieldDetails?.areaUnit ?: "rai", unitSelect = true)
                }
                else -> Unit
            }
            _fields.value = list
        }
    }

    fun updateField(key: String, value: String) {
        _fields.value = _fields.value.map {
            if (it.key == key) it.copy(value = value) else it
        }
    }

    fun canSave(): Boolean = _asset.value != null && name().isNotBlank() && !_saving.value

    fun save() {
        val a = _asset.value ?: return
        viewModelScope.launch {
            _saving.value = true
            val updated = a.copy(
                name = name().trim(),
                notes = notes().trim().takeIf { it.isNotEmpty() },
                updatedAt = System.currentTimeMillis()
            )
            assetRepository.updateWithDetails(updated) {
                when (a.type) {
                    AssetType.PLANT -> {
                        val d = plant ?: PlantDetailsEntity(assetId, species = "")
                        plantDetailsDao.update(
                            d.copy(
                                species = field(KEY_SPECIES).trim().ifEmpty { d.species },
                                variety = field(KEY_VARIETY).trim().ifEmpty { d.variety }
                            )
                        )
                    }
                    AssetType.ANIMAL -> {
                        val d = animal ?: AnimalDetailsEntity(assetId, species = "")
                        animalDetailsDao.update(
                            d.copy(
                                species = field(KEY_SPECIES).trim().ifEmpty { d.species },
                                breed = field(KEY_BREED).trim().ifEmpty { d.breed }
                            )
                        )
                    }
                    AssetType.EQUIPMENT -> {
                        val d = equipment ?: EquipmentDetailsEntity(assetId, equipmentType = "")
                        equipmentDetailsDao.update(
                            d.copy(
                                brand = field(KEY_BRAND).trim().ifEmpty { d.brand },
                                model = field(KEY_MODEL).trim().ifEmpty { d.model },
                                serial = field(KEY_SERIAL).trim().ifEmpty { d.serial }
                            )
                        )
                    }
                    AssetType.INVENTORY_ITEM -> {
                        val d = inventory ?: InventoryDetailsEntity(assetId, category = "", quantity = 0.0, unit = "")
                        inventoryDetailsDao.update(
                            d.copy(
                                category = field(KEY_CATEGORY).trim().ifEmpty { d.category },
                                supplier = field(KEY_SUPPLIER).trim().ifEmpty { d.supplier },
                                quantity = field(KEY_QUANTITY).toDoubleOrNull() ?: d.quantity,
                                unit = field(KEY_UNIT).trim().ifEmpty { d.unit },
                                minimumStock = field(KEY_MIN_STOCK).toDoubleOrNull() ?: d.minimumStock,
                                unitCost = field(KEY_UNIT_COST).toDoubleOrNull() ?: d.unitCost
                            )
                        )
                    }
                    AssetType.FIELD -> {
                        val d = fieldDetails ?: FieldDetailsEntity(assetId, areaValue = 0.0, areaUnit = "rai")
                        fieldDetailsDao.update(
                            d.copy(
                                areaValue = field(KEY_AREA_VALUE).toDoubleOrNull() ?: d.areaValue,
                                areaUnit = field(KEY_AREA_UNIT).ifEmpty { d.areaUnit }
                            )
                        )
                    }
                    else -> Unit
                }
            }
            _saved.value = true
            _saving.value = false
        }
    }

    // C1: archive is immediate with a 10 s Undo bar (no are-you-sure dialog).
    fun archive() {
        val a = _asset.value ?: return
        viewModelScope.launch {
            assetRepository.archive(a.id)
            _undoArchive.value = a
            undoTimer?.cancel()
            undoTimer = viewModelScope.launch {
                delay(10_000)
                if (_undoArchive.value?.id == a.id) _undoArchive.value = null
            }
        }
    }

    fun undoArchive() {
        val snapshot = _undoArchive.value ?: return
        undoTimer?.cancel()
        _undoArchive.value = null
        viewModelScope.launch {
            assetRepository.update(snapshot)
        }
    }

    private fun name(): String = field(KEY_NAME)
    private fun notes(): String = field(KEY_NOTES)
    private fun field(key: String): String = _fields.value.firstOrNull { it.key == key }?.value.orEmpty()

    companion object {
        const val KEY_NAME = "name"
        const val KEY_NOTES = "notes"
        const val KEY_SPECIES = "species"
        const val KEY_VARIETY = "variety"
        const val KEY_BREED = "breed"
        const val KEY_BRAND = "brand"
        const val KEY_MODEL = "model"
        const val KEY_SERIAL = "serial"
        const val KEY_CATEGORY = "category"
        const val KEY_SUPPLIER = "supplier"
        const val KEY_QUANTITY = "quantity"
        const val KEY_UNIT = "unit"
        const val KEY_MIN_STOCK = "minimumStock"
        const val KEY_UNIT_COST = "unitCost"
        const val KEY_AREA_VALUE = "areaValue"
        const val KEY_AREA_UNIT = "areaUnit"
    }
}

data class EditField(
    val key: String,
    val labelRes: Int,
    val value: String,
    val numeric: Boolean = false,
    val unitSelect: Boolean = false
)