package com.farmos.mobile.feature.activities

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.app.ActivityCompat
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import com.farmos.mobile.R
import androidx.lifecycle.viewModelScope
import com.farmos.mobile.data.ActivityPickerPreferences
import com.farmos.mobile.data.activitiesForType
import com.farmos.mobile.data.domain.ActivityLifecycleUseCase
import com.farmos.mobile.data.domain.RecordHarvestUseCase
import com.farmos.mobile.data.domain.RecordUndoManager
import com.farmos.mobile.data.domain.StoreActivityUseCase
import androidx.room.withTransaction
import com.farmos.mobile.data.gps.FarmLocationManager
import com.farmos.mobile.data.local.FarmDatabase
import com.farmos.mobile.data.local.dao.ActivityDao
import com.farmos.mobile.data.local.dao.InventoryDetailsDao
import com.farmos.mobile.data.local.dao.PhotoDao
import com.farmos.mobile.data.local.entity.ActivityEntity
import com.farmos.mobile.data.local.entity.ActivityInventoryUsageEntity
import com.farmos.mobile.data.local.entity.ActivityQuantityEntity
import com.farmos.mobile.data.local.entity.ActivityRelatedAssetEntity
import com.farmos.mobile.data.local.entity.ActivityType
import com.farmos.mobile.data.local.entity.AssetEntity
import com.farmos.mobile.data.local.entity.AssetType
import com.farmos.mobile.data.local.entity.PhotoEntity
import com.farmos.mobile.data.media.CapturedPhotoRef
import com.farmos.mobile.data.media.PhotoStorageManager
import com.farmos.mobile.data.repository.AssetRepository
import com.farmos.mobile.data.sync.SyncRecorder
import com.farmos.mobile.extension.ActivitySelection
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import timber.log.Timber

// docs/02 §9 — shared activity-entry wizard: Type → Select Asset → Date → Notes →
// Photos → Inventory Used → Save, pre-filled by the route (assetId + activityType). Asset is
// required (every activity rows against a primary asset); inventory used rows deduct stock.
@HiltViewModel
class QuickLogViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val storeActivityUseCase: StoreActivityUseCase,
    private val recordHarvestUseCase: RecordHarvestUseCase,
    private val activityLifecycleUseCase: ActivityLifecycleUseCase,
    private val photoDao: PhotoDao,
    private val database: FarmDatabase,
    private val syncRecorder: SyncRecorder,
    private val photoStorage: PhotoStorageManager,
    private val activityDao: ActivityDao,
    private val inventoryDetailsDao: InventoryDetailsDao,
    private val pickerPrefs: ActivityPickerPreferences,
    private val undoManager: RecordUndoManager,
    assetRepository: AssetRepository,
    savedStateHandle: SavedStateHandle
) : ViewModel() {

    // One validation unit for an "Inventory Used" row; row ids keep Compose keys stable.
    data class InventoryUsageRow(
        val id: String = UUID.randomUUID().toString(),
        val inventoryAssetId: String? = null,
        val quantityText: String = "",
        val unit: String = ""
    )

    private val _type = MutableStateFlow<ActivityType?>(null)
    val type: StateFlow<ActivityType?> = _type.asStateFlow()

    private val _assetId = MutableStateFlow<String?>(savedStateHandle.get<String>("assetId"))
    val assetId: StateFlow<String?> = _assetId.asStateFlow()

    private val _date = MutableStateFlow(System.currentTimeMillis())
    val date: StateFlow<Long> = _date.asStateFlow()

    // Selection holder for the contributed person picker field.
    val extensionSelection = ActivitySelection()

    private val _notes = MutableStateFlow("")
    val notes: StateFlow<String> = _notes.asStateFlow()

    private val _yieldKg = MutableStateFlow("")
    val yieldKg: StateFlow<String> = _yieldKg.asStateFlow()

    // build49 — selectable yield unit + inventory-item unit lookup for row prefill (owner feedback 2026-08-07).
    private val _yieldUnit = MutableStateFlow("kg")
    val yieldUnit: StateFlow<String> = _yieldUnit.asStateFlow()
    private val inventoryUnitByAsset = mutableMapOf<String, String>()

    // build56 — optional harvest-to-inventory credit (docs/02 §5); credits only when the
    // yield unit matches the target item's stock unit (RecordHarvestUseCase semantics).
    private val _harvestToInventoryId = MutableStateFlow<String?>(null)
    val harvestToInventoryId: StateFlow<String?> = _harvestToInventoryId.asStateFlow()

    // PhotoEntity rows land only at save(); unsaved files are removed in onCleared().
    private val _capturedPhotos = MutableStateFlow<List<CapturedPhotoRef>>(emptyList())
    val capturedPhotos: StateFlow<List<CapturedPhotoRef>> = _capturedPhotos.asStateFlow()
    private val savedPhotoIds = mutableSetOf<String>()

    private val _inventoryRows = MutableStateFlow<List<InventoryUsageRow>>(emptyList())
    val inventoryRows: StateFlow<List<InventoryUsageRow>> = _inventoryRows.asStateFlow()

    private val _assets = MutableStateFlow<List<AssetEntity>>(emptyList())
    val assets: StateFlow<List<AssetEntity>> = _assets.asStateFlow()

    private val _inventoryAssets = MutableStateFlow<List<AssetEntity>>(emptyList())
    val inventoryAssets: StateFlow<List<AssetEntity>> = _inventoryAssets.asStateFlow()

    private val _saved = MutableStateFlow(false)
    val saved: StateFlow<Boolean> = _saved.asStateFlow()

    // In-flight guard: a double tap on Save must not insert two activities (double stock
    // deduction / double harvest credit / double SALE headcount).
    private val _saving = MutableStateFlow(false)
    val saving: StateFlow<Boolean> = _saving.asStateFlow()

    private val _saveFailed = MutableStateFlow(false)
    val saveFailed: StateFlow<Boolean> = _saveFailed.asStateFlow()

    // A specific reason beside the generic failure, so a lost record is explained.
    private val _saveErrorRes = MutableStateFlow<Int?>(null)
    val saveErrorRes: StateFlow<Int?> = _saveErrorRes.asStateFlow()

    // build61 — SPOILAGE (amount spoiled) and SALE (count/amount sold) entry fields.
    private val _amountText = MutableStateFlow("")
    val amountText: StateFlow<String> = _amountText.asStateFlow()
    private val _amountUnit = MutableStateFlow("")
    val amountUnit: StateFlow<String> = _amountUnit.asStateFlow()

    // build53 — GPS capture for an activity (Doc 05 §9 DoD: "photos and GPS"); mirrors the
    // AddField/FieldDetail pattern (FarmLocationManager live fix + runtime permission flow).
    private val locationManager by lazy { FarmLocationManager(context) }

    private val _gpsLatitude = MutableStateFlow<Double?>(null)
    val gpsLatitude: StateFlow<Double?> = _gpsLatitude.asStateFlow()

    private val _gpsLongitude = MutableStateFlow<Double?>(null)
    val gpsLongitude: StateFlow<Double?> = _gpsLongitude.asStateFlow()

    private val _gpsBusy = MutableStateFlow(false)
    val gpsBusy: StateFlow<Boolean> = _gpsBusy.asStateFlow()

    private val _gpsUnavailable = MutableStateFlow(false)
    val gpsUnavailable: StateFlow<Boolean> = _gpsUnavailable.asStateFlow()

    private val _gpsPermissionDenied = MutableStateFlow(false)
    val gpsPermissionDenied: StateFlow<Boolean> = _gpsPermissionDenied.asStateFlow()

    // Add-tab picker personalization (owner feedback 2026-08-05).
    private val _favorites = MutableStateFlow(
        pickerPrefs.favoriteActivityNames().mapNotNull { name ->
            runCatching { enumValueOf<ActivityType>(name) }.getOrNull()
        }.toSet()
    )
    val favorites: StateFlow<Set<ActivityType>> = _favorites.asStateFlow()

    private val _usageCounts = MutableStateFlow<Map<ActivityType, Int>>(emptyMap())
    val usageCounts: StateFlow<Map<ActivityType, Int>> = _usageCounts.asStateFlow()

    private val _groupOrder = MutableStateFlow(pickerPrefs.groupOrder())
    val groupOrder: StateFlow<List<AssetType>> = _groupOrder.asStateFlow()

    init {
        savedStateHandle.get<String>("activityType")?.let { raw ->
            _type.value = runCatching { enumValueOf<ActivityType>(raw) }.getOrNull()
        }
        viewModelScope.launch {
            assetRepository.getActive().collect { assets ->
                _assets.value = assets
                _inventoryAssets.value = assets.filter { it.type == AssetType.INVENTORY_ITEM }
            }
        }
        viewModelScope.launch {
            runCatching { inventoryDetailsDao.getAllDetails() }.onSuccess { details ->
                inventoryUnitByAsset.putAll(details.associate { it.assetId to it.unit })
            }
        }
        viewModelScope.launch {
            activityDao.countByType().collect { counts ->
                _usageCounts.value = counts.associate { it.activityType to it.count }
            }
        }
    }

    fun toggleFavorite(type: ActivityType) {
        val updated = _favorites.value.toMutableSet().apply {
            if (!add(type)) remove(type)
        }
        _favorites.value = updated
        pickerPrefs.saveFavorites(updated.map { it.name }.toSet())
    }

    fun reorderGroups(order: List<AssetType>) {
        _groupOrder.value = order
        pickerPrefs.saveGroupOrder(order)
    }

    fun setType(value: ActivityType) { _type.value = value }
    fun clearType() { _type.value = null }
    fun setAssetId(value: String?) { _assetId.value = value }
    fun setDate(value: Long) { _date.value = value }
    fun setNotes(value: String) { _notes.value = value }
    fun setYieldKg(value: String) { _yieldKg.value = value.filter { it.isDigit() || it == '.' } }
    fun setYieldUnit(value: String) { _yieldUnit.value = value }
    fun setAmountText(value: String) { _amountText.value = value.filter { it.isDigit() || it == '.' } }
    fun setAmountUnit(value: String) { _amountUnit.value = value }

    fun setHarvestToInventoryId(id: String?) {
        _harvestToInventoryId.value = id
        if (id != null) inventoryUnitByAsset[id]?.takeIf { it.isNotBlank() }?.let { _yieldUnit.value = it }
    }

    /**
     * B1/B2: set the physical unit for the activity type and prefill the last amount used
     * for this type at this place (or blank -> shown as 0), never a hard-coded 5.
     */
    fun prefillRecordAmount(type: ActivityType?, assetId: String?) {
        val spec = recordAmountSpec(type)
        _yieldUnit.value = when (type) {
            ActivityType.HARVEST -> "kg"
            else -> spec?.unit ?: "kg"
        }
        _yieldKg.value = if (type != null && assetId != null && spec != null) {
            pickerPrefs.lastAmount(type, assetId).orEmpty()
        } else {
            ""
        }
    }

    fun captureGps() {
        if (_gpsBusy.value) return
        viewModelScope.launch {
            _gpsBusy.value = true
            _gpsUnavailable.value = false
            try {
                val granted = ActivityCompat.checkSelfPermission(
                    context, Manifest.permission.ACCESS_FINE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED
                if (!granted) {
                    _gpsPermissionDenied.value = true
                    return@launch
                }
                val location = locationManager.getCurrentLocation()
                if (location != null) {
                    _gpsLatitude.value = location.latitude
                    _gpsLongitude.value = location.longitude
                    _gpsPermissionDenied.value = false
                } else {
                    _gpsUnavailable.value = true
                }
            } catch (_: Exception) {
                _gpsUnavailable.value = true
            } finally {
                _gpsBusy.value = false
            }
        }
    }

    fun onGpsPermissionDenied() { _gpsPermissionDenied.value = true }

    fun clearGps() {
        _gpsLatitude.value = null
        _gpsLongitude.value = null
        _gpsUnavailable.value = false
        _gpsPermissionDenied.value = false
    }

    fun addInventoryRow() { _inventoryRows.value += InventoryUsageRow() }

    fun removeInventoryRow(id: String) { _inventoryRows.value = _inventoryRows.value.filterNot { it.id == id } }

    fun setInventoryRowAsset(rowId: String, assetId: String?) {
        _inventoryRows.value = _inventoryRows.value.map {
            if (it.id == rowId) {
                val unit = if (it.unit.isBlank()) inventoryUnitByAsset[assetId].orEmpty() else it.unit
                it.copy(inventoryAssetId = assetId, unit = unit)
            } else it
        }
    }

    fun setInventoryRowUnit(rowId: String, unit: String) {
        _inventoryRows.value = _inventoryRows.value.map {
            if (it.id == rowId) it.copy(unit = unit) else it
        }
    }

    fun setInventoryRowQuantity(rowId: String, text: String) {
        val clean = text.filter { c -> c.isDigit() || c == '.' }
        _inventoryRows.value = _inventoryRows.value.map {
            if (it.id == rowId) it.copy(quantityText = clean) else it
        }
    }

    fun canSave(): Boolean {
        if (_saving.value) return false
        val type = _type.value ?: return false
        val assetId = _assetId.value ?: return false
        val assetType = _assets.value.firstOrNull { it.id == assetId }?.type ?: return false
        return activitiesForType[assetType]?.contains(type) == true
    }

    fun addPhotos(photos: List<CapturedPhotoRef>) {
        _capturedPhotos.value = (_capturedPhotos.value + photos).distinctBy { it.id }
    }

    fun removePhoto(id: String) {
        _capturedPhotos.value = _capturedPhotos.value.filterNot { it.id == id }
    }

    fun save(personId: String?) {
        if (!canSave()) return
        val assetId = _assetId.value!!
        val type = _type.value!!
        val activityDate = _date.value
        _saveFailed.value = false
        _saveErrorRes.value = null
        _saving.value = true
        viewModelScope.launch {
            try {
                val activity = ActivityEntity(
                    assetId = assetId,
                    activityType = type,
                    workerId = personId,
                    startedAt = activityDate,
                    notes = _notes.value.trim().ifBlank { null },
                    latitude = _gpsLatitude.value,
                    longitude = _gpsLongitude.value
                )
                val spec = recordAmountSpec(type)
                val harvestTargetId = _harvestToInventoryId.value
                val harvestTargetUnit = harvestTargetId?.let { inventoryDetailsDao.getById(it)?.unit }?.trim().orEmpty()
                val enteredUnit = _yieldUnit.value.trim().ifBlank { "kg" }
                if (type == ActivityType.HARVEST && harvestTargetId != null) {
                    // Never rewrite the number into another unit: 10 lb is not 10 kg.
                    if (harvestTargetUnit.isBlank()) {
                        _saveErrorRes.value = R.string.activity_save_harvest_target_missing
                        _saveFailed.value = true
                        return@launch
                    }
                    if (!enteredUnit.equals(harvestTargetUnit, ignoreCase = true)) {
                        _saveErrorRes.value = R.string.activity_save_harvest_unit_mismatch
                        _saveFailed.value = true
                        return@launch
                    }
                    if ((_yieldKg.value.toDoubleOrNull() ?: 0.0) <= 0.0) {
                        _saveErrorRes.value = R.string.activity_save_harvest_amount
                        _saveFailed.value = true
                        return@launch
                    }
                }
                val quantities = buildList {
                    if (type == ActivityType.HARVEST) {
                        _yieldKg.value.toDoubleOrNull()?.takeIf { it > 0 }?.let {
                            add(ActivityQuantityEntity(activityId = activity.id, measure = "WEIGHT", value = it, unit = enteredUnit))
                        }
                    } else if (type == ActivityType.SPOILAGE || type == ActivityType.SALE || type == ActivityType.PURCHASE) {
                        // B7: these types use their own amount field; never also save the
                        // stepper value as a second AMOUNT row.
                        _amountText.value.toDoubleOrNull()?.takeIf { it > 0 }?.let {
                            add(ActivityQuantityEntity(activityId = activity.id, measure = "AMOUNT", value = it, unit = _amountUnit.value))
                        }
                    } else if (spec != null) {
                        // B1/B2: physical unit per type; no amount rows for check/fix/note/plant.
                        _yieldKg.value.toDoubleOrNull()?.takeIf { it > 0 }?.let {
                            add(ActivityQuantityEntity(activityId = activity.id, measure = spec.measure, value = it, unit = spec.unit))
                        }
                    }
                }
                val inventoryUsed = _inventoryRows.value.mapNotNull { row ->
                    val qty = row.quantityText.toDoubleOrNull()
                    if (row.inventoryAssetId != null && qty != null && qty > 0) {
                        ActivityInventoryUsageEntity(
                            activityId = activity.id,
                            inventoryAssetId = row.inventoryAssetId,
                            quantityUsed = qty,
                            unit = row.unit
                        )
                    } else null
                }
                // A5: activity, stock use, harvest credit, lifecycle/status and outbox rows
                // commit together or roll back together (no split half-written records).
                database.withTransaction {
                    storeActivityUseCase(
                        activity = activity,
                        quantities = quantities,
                        inventoryUsed = inventoryUsed,
                        relatedAssets = listOf(ActivityRelatedAssetEntity(activityId = activity.id, assetId = assetId))
                    )
                    // docs/02 §5 — credit the yield into the chosen stock item (unit-exact).
                    if (type == ActivityType.HARVEST && harvestTargetId != null && quantities.isNotEmpty()) {
                        recordHarvestUseCase(
                            harvestedToInventoryId = harvestTargetId,
                            quantities = quantities
                        )
                    }
                    // build61 — BREEDING/BIRTH/SPOILAGE/SALE lifecycle side effects
                    // (gestation-based expected birth, birth date, stock deduction, SOLD status).
                    activityLifecycleUseCase(
                        type = type,
                        assetId = assetId,
                        quantity = if (type == ActivityType.SPOILAGE || type == ActivityType.SALE) {
                            _amountText.value.toDoubleOrNull()
                        } else null,
                        quantityUnit = if (type == ActivityType.SPOILAGE || type == ActivityType.SALE) {
                            _amountUnit.value
                        } else null,
                        activityDateMs = activityDate,
                        throwOnError = true
                    )
                }
                try {
                    database.withTransaction {
                        _capturedPhotos.value.forEach { ref ->
                            val photo = PhotoEntity(
                                id = ref.id,
                                activityId = activity.id,
                                localUri = ref.localUri,
                                thumbnailUri = ref.thumbnailUri
                            )
                            photoDao.insert(photo)
                            syncRecorder.photo(photo)
                            savedPhotoIds += ref.id
                        }
                    }
                } catch (e: Exception) {
                    // Photos failing must not lose the already-committed activity row.
                    Timber.e(e, "Photo persist failed for activity %s", activity.id)
                }
                if (spec != null) {
                    _yieldKg.value.toDoubleOrNull()?.takeIf { it > 0 }?.let {
                        pickerPrefs.saveLastAmount(type, assetId, _yieldKg.value)
                    }
                }
                if (type == ActivityType.SPOILAGE || type == ActivityType.SALE || type == ActivityType.PURCHASE) {
                    _amountText.value.toDoubleOrNull()?.takeIf { it > 0 }?.let {
                        pickerPrefs.saveLastAmount(type, assetId, _amountText.value)
                    }
                }
                undoManager.offer(activity.id)
                _saved.value = true
            } catch (_: Exception) {
                _saveFailed.value = true
            } finally {
                _saving.value = false
            }
        }
    }

    // build64 — the Add tab now lives inside a persistent HorizontalPager (Screen.TabHost), so
    // this VM survives page swipes instead of being recreated per visit. Consuming the saved
    // flag right after navigation keeps the saved→onSaved LaunchedEffect from re-firing (which
    // would bounce the user back to the Dashboard page) and resets the form for the next entry.
    fun consumeSaved() {
        _saved.value = false
        _saveFailed.value = false
        _type.value = null
        _assetId.value = null
        _date.value = System.currentTimeMillis()
        extensionSelection.personId = null
        _notes.value = ""
        _yieldKg.value = ""
        _yieldUnit.value = "kg"
        _saveErrorRes.value = null
        _harvestToInventoryId.value = null
        _inventoryRows.value = emptyList()
        _amountText.value = ""
        _amountUnit.value = ""
        clearGps()
        // Discarded captures must not leak their files to disk — delete unsaved refs.
        _capturedPhotos.value.filterNot { it.id in savedPhotoIds }.forEach { photoStorage.delete(it) }
        savedPhotoIds.clear()
        _capturedPhotos.value = emptyList()
    }

    override fun onCleared() {
        _capturedPhotos.value.filterNot { it.id in savedPhotoIds }.forEach { photoStorage.delete(it) }
    }
}