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
import com.farmos.mobile.data.form.SavedFormField
import com.farmos.mobile.data.gps.FarmLocationManager
import com.farmos.mobile.data.holds.HoldDraft
import com.farmos.mobile.data.holds.HoldGate
import com.farmos.mobile.data.holds.HoldGateRules
import com.farmos.mobile.data.holds.HoldSaveResult
import com.farmos.mobile.data.holds.TreatmentHoldRepository
import com.farmos.mobile.data.local.FarmDatabase
import com.farmos.mobile.data.local.dao.ActivityDao
import com.farmos.mobile.data.local.dao.AnimalDetailsDao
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
import com.farmos.mobile.data.local.entity.TaskStatus
import com.farmos.mobile.data.media.CapturedPhotoRef
import com.farmos.mobile.data.media.PhotoStorageManager
import com.farmos.mobile.data.repository.AssetRepository
import com.farmos.mobile.data.repository.TaskRepository
import com.farmos.mobile.data.sync.PairingRepository
import com.farmos.mobile.data.sync.SyncRecorder
import com.farmos.mobile.data.weigh.WeighDraft
import com.farmos.mobile.data.weigh.WeighSampleRepository
import com.farmos.mobile.data.weigh.WeighSaveResult
import com.farmos.mobile.extension.ActivitySelection
import com.farmos.mobile.feature.holds.FarmDay
import com.farmos.mobile.feature.holds.HoldRules
import com.farmos.mobile.feature.holds.HoldStatusRules
import com.farmos.mobile.feature.holds.HoldView
import com.farmos.mobile.feature.holds.holdErrorRes
import com.farmos.mobile.feature.weigh.WeighRules
import com.farmos.mobile.feature.weigh.WeighSample
import com.farmos.mobile.feature.weigh.weighErrorRes
import com.farmos.mobile.utils.CURRENCY_CODE
import com.farmos.mobile.utils.parseMoneyToSatang
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import timber.log.Timber

// SavedStateHandle keys for the record form (typed values survive recreation).
private const val KEY_TYPE = "ql_type"
private const val KEY_ASSET_ID = "ql_asset_id"
private const val KEY_DATE = "ql_date"
private const val KEY_NOTES = "ql_notes"
private const val KEY_YIELD_KG = "ql_yield_kg"
private const val KEY_YIELD_UNIT = "ql_yield_unit"
private const val KEY_HARVEST_TO = "ql_harvest_to"
private const val KEY_HOLD_PRODUCT = "ql_hold_product"
private const val KEY_HOLD_REASON = "ql_hold_reason"
private const val KEY_HOLD_OUTPUT = "ql_hold_output"
private const val KEY_HOLD_DAYS = "ql_hold_days"
private const val KEY_HOLD_SOURCE = "ql_hold_source"
private const val KEY_HOLD_NOTE = "ql_hold_note"
private const val KEY_WEIGH_COUNT = "ql_weigh_count"
private const val KEY_WEIGH_TOTAL = "ql_weigh_total"
private const val KEY_WEIGH_UNIT = "ql_weigh_unit"
private const val KEY_AMOUNT = "ql_amount"
private const val KEY_AMOUNT_UNIT = "ql_amount_unit"
private const val KEY_SALE_MONEY = "ql_sale_money"

/** an unconfirmed sale larger than what is on hand. */
enum class OversellKind { STOCK, HEADS }

data class OversellAsk(
    val kind: OversellKind,
    val available: Double,
    val requested: Double,
    val unit: String
)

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
    private val animalDetailsDao: AnimalDetailsDao,
    private val pickerPrefs: ActivityPickerPreferences,
    private val undoManager: RecordUndoManager,
    private val treatmentHoldRepository: TreatmentHoldRepository,
    private val weighSampleRepository: WeighSampleRepository,
    assetRepository: AssetRepository,
    private val taskRepository: TaskRepository,
    private val savedStateHandle: SavedStateHandle
) : ViewModel() {

    /** A hold draft the Hub would refuse: the whole record rolls back. */
    private class HoldSaveException(val error: com.farmos.mobile.feature.holds.HoldError) :
        IllegalStateException("treatment hold refused")

    // One validation unit for an "Inventory Used" row; row ids keep Compose keys stable.
    data class InventoryUsageRow(
        val id: String = UUID.randomUUID().toString(),
        val inventoryAssetId: String? = null,
        val quantityText: String = "",
        val unit: String = ""
    )

    // typed form fields live in SavedStateHandle so turning the device or
    // recreating the activity keeps every entry.
    private val _type = MutableStateFlow<ActivityType?>(
        savedStateHandle.get<String>(KEY_TYPE)?.takeIf { it.isNotEmpty() }?.let { raw ->
            runCatching { enumValueOf<ActivityType>(raw) }.getOrNull()
        }
    )
    val type: StateFlow<ActivityType?> = _type.asStateFlow()

    private val _assetId = MutableStateFlow(
        savedStateHandle.get<String>(KEY_ASSET_ID)?.takeIf { it.isNotEmpty() }
            ?: savedStateHandle.get<String>("assetId")
    )
    val assetId: StateFlow<String?> = _assetId.asStateFlow()

    // set only when the record flow was opened from a task ("Record feed"), so saving
    // the record closes that task and the farmer is not asked to feed or tick twice.
    private val taskId: String? = savedStateHandle.get<String>("taskId")

    private val _date = SavedFormField(savedStateHandle, KEY_DATE, System.currentTimeMillis())
    val date: StateFlow<Long> = _date.flow

    // Selection holder for the contributed person picker field.
    val extensionSelection = ActivitySelection()

    private val _notes = SavedFormField(savedStateHandle, KEY_NOTES, "")
    val notes: StateFlow<String> = _notes.flow

    private val _yieldKg = SavedFormField(savedStateHandle, KEY_YIELD_KG, "")
    val yieldKg: StateFlow<String> = _yieldKg.flow

    // build49 — selectable yield unit + inventory-item unit lookup for row prefill (owner feedback 2026-08-07).
    private val _yieldUnit = SavedFormField(savedStateHandle, KEY_YIELD_UNIT, "kg")
    val yieldUnit: StateFlow<String> = _yieldUnit.flow
    private val inventoryUnitByAsset = mutableMapOf<String, String>()

    // build56 — optional harvest-to-inventory credit (docs/02 §5); credits only when the
    // yield unit matches the target item's stock unit (RecordHarvestUseCase semantics).
    private val _harvestToInventoryId = MutableStateFlow(
        savedStateHandle.get<String>(KEY_HARVEST_TO)?.takeIf { it.isNotEmpty() }
    )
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

    // Exact sentence for the two outcomes that must not read as a completed sale:
    // a held sale recorded anyway, and a helper's sale that waits for the owner.
    private val _saveNoticeRes = MutableStateFlow<Int?>(null)
    val saveNoticeRes: StateFlow<Int?> = _saveNoticeRes.asStateFlow()

    // In-flight guard: a double tap on Save must not insert two activities (double stock
    // deduction / double harvest credit / double SALE headcount).
    private val _saving = MutableStateFlow(false)
    val saving: StateFlow<Boolean> = _saving.asStateFlow()

    private val _saveFailed = MutableStateFlow(false)
    val saveFailed: StateFlow<Boolean> = _saveFailed.asStateFlow()

    // A specific reason beside the generic failure, so a lost record is explained.
    private val _saveErrorRes = MutableStateFlow<Int?>(null)
    val saveErrorRes: StateFlow<Int?> = _saveErrorRes.asStateFlow()

    // treatment hold draft. The days field always starts empty: the farmer types the
    // days from the label and the app never fills them in.
    private val _holdProduct = SavedFormField(savedStateHandle, KEY_HOLD_PRODUCT, "")
    val holdProduct: StateFlow<String> = _holdProduct.flow
    private val _holdReason = SavedFormField(savedStateHandle, KEY_HOLD_REASON, "")
    val holdReason: StateFlow<String> = _holdReason.flow
    private val _holdOutput = SavedFormField(savedStateHandle, KEY_HOLD_OUTPUT, HoldRules.OUTPUT_TYPES.first())
    val holdOutput: StateFlow<String> = _holdOutput.flow
    private val _holdDays = SavedFormField(savedStateHandle, KEY_HOLD_DAYS, "")
    val holdDays: StateFlow<String> = _holdDays.flow
    private val _holdSource = SavedFormField(savedStateHandle, KEY_HOLD_SOURCE, "")
    val holdSource: StateFlow<String> = _holdSource.flow
    private val _holdNote = SavedFormField(savedStateHandle, KEY_HOLD_NOTE, "")
    val holdNote: StateFlow<String> = _holdNote.flow
    private val _holdExisting = MutableStateFlow<List<HoldView>>(emptyList())
    val holdExisting: StateFlow<List<HoldView>> = _holdExisting.asStateFlow()
    private val _holdWarning = MutableStateFlow<HoldGate?>(null)
    val holdWarning: StateFlow<HoldGate?> = _holdWarning.asStateFlow()
    private val _holdErrorRes = MutableStateFlow<Int?>(null)
    val holdErrorRes: StateFlow<Int?> = _holdErrorRes.asStateFlow()

    // Set by "Record anyway" for exactly one save.
    private var holdWarningOk = false
    private var draftHoldId: String? = null

    // weighing sample draft: number of animals + total weight -> average + growth line.
    private val _weighCount = SavedFormField(savedStateHandle, KEY_WEIGH_COUNT, "")
    val weighCount: StateFlow<String> = _weighCount.flow
    private val _weighTotal = SavedFormField(savedStateHandle, KEY_WEIGH_TOTAL, "")
    val weighTotal: StateFlow<String> = _weighTotal.flow
    private val _weighUnit = SavedFormField(savedStateHandle, KEY_WEIGH_UNIT, "")
    val weighUnit: StateFlow<String> = _weighUnit.flow
    private val _weighExisting = MutableStateFlow<List<WeighSample>>(emptyList())
    val weighExisting: StateFlow<List<WeighSample>> = _weighExisting.asStateFlow()
    private val _weighErrorRes = MutableStateFlow<Int?>(null)
    val weighErrorRes: StateFlow<Int?> = _weighErrorRes.asStateFlow()
    private var draftWeighId: String? = null

    // build61 — SPOILAGE (amount spoiled), PURCHASE (money paid) and SALE quantity fields.
    private val _amountText = SavedFormField(savedStateHandle, KEY_AMOUNT, "")
    val amountText: StateFlow<String> = _amountText.flow
    private val _amountUnit = SavedFormField(savedStateHandle, KEY_AMOUNT_UNIT, "")
    val amountUnit: StateFlow<String> = _amountUnit.flow

    // sale money is separate from the quantity/head count and is always THB.
    private val _saleMoneyText = SavedFormField(savedStateHandle, KEY_SALE_MONEY, "")
    val saleMoneyText: StateFlow<String> = _saleMoneyText.flow
    private val _oversellAsk = MutableStateFlow<OversellAsk?>(null)
    val oversellAsk: StateFlow<OversellAsk?> = _oversellAsk.asStateFlow()
    private var oversellConfirmed = false
    private var pendingOversellPersonId: String? = null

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
        // Route prefill only on first creation: a restored form keeps the farmer's choice.
        if (savedStateHandle.get<String>(KEY_TYPE) == null) {
            savedStateHandle.get<String>("activityType")?.let { raw ->
                runCatching { enumValueOf<ActivityType>(raw) }.getOrNull()?.let { setType(it) }
            }
        }
        viewModelScope.launch {
            assetRepository.getActive().collect { assets ->
                _assets.value = assets
                _inventoryAssets.value = assets.filter { it.type == AssetType.INVENTORY_ITEM }
                syncSaleUnitForCurrentAsset()
            }
        }
        viewModelScope.launch {
            runCatching { inventoryDetailsDao.getAllDetails() }.onSuccess { details ->
                inventoryUnitByAsset.putAll(details.associate { it.assetId to it.unit })
                syncSaleUnitForCurrentAsset()
            }
        }
        viewModelScope.launch {
            activityDao.countByType().collect { counts ->
                _usageCounts.value = counts.associate { it.activityType to it.count }
            }
        }
        // the holds of the chosen item, read from the phone only (no signal needed).
        viewModelScope.launch {
            _assetId.collectLatest { id ->
                if (id == null) {
                    _holdExisting.value = emptyList()
                } else {
                    treatmentHoldRepository.observeForAsset(id).collect { rows ->
                        val today = FarmDay.todayIso()
                        _holdExisting.value = rows.map { HoldStatusRules.view(it, today) }
                    }
                }
            }
        }
        // previous weighings of the chosen item for the growth line (offline first).
        viewModelScope.launch {
            _assetId.collectLatest { id ->
                if (id == null) {
                    _weighExisting.value = emptyList()
                } else {
                    weighSampleRepository.observeForAsset(id).collect { rows ->
                        _weighExisting.value = rows
                    }
                }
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

    fun setType(value: ActivityType) {
        _type.value = value
        savedStateHandle[KEY_TYPE] = value.name
        // only a purchase amount is money in the amount field. A sale
        // keeps its quantity/head count here and takes money in its own field;
        // every type change resets the unit, so money never leaks into a record.
        _amountUnit.value = if (value == ActivityType.PURCHASE) CURRENCY_CODE else ""
        if (value != ActivityType.SALE) _saleMoneyText.value = ""
        _oversellAsk.value = null
        oversellConfirmed = false
        pendingOversellPersonId = null
        if (value == ActivityType.SALE || value == ActivityType.PURCHASE) syncSaleUnitForCurrentAsset()
    }
    private fun syncSaleUnitForCurrentAsset() {
        if (_type.value != ActivityType.SALE) return
        val id = _assetId.value ?: return
        val asset = _assets.value.firstOrNull { it.id == id } ?: return
        _amountUnit.value = when (asset.type) {
            AssetType.INVENTORY_ITEM -> inventoryUnitByAsset[id].orEmpty()
            AssetType.ANIMAL -> "heads"
            else -> "piece"
        }
    }
    fun clearType() {
        _type.value = null
        savedStateHandle[KEY_TYPE] = ""
    }
    fun setAssetId(value: String?) {
        _assetId.value = value
        savedStateHandle[KEY_ASSET_ID] = value.orEmpty()
        syncSaleUnitForCurrentAsset()
    }
    fun setDate(value: Long) { _date.value = value }
    fun setNotes(value: String) { _notes.value = value }
    fun setYieldKg(value: String) { _yieldKg.value = value.filter { it.isDigit() || it == '.' } }
    fun setYieldUnit(value: String) { _yieldUnit.value = value }
    fun setAmountText(value: String) { _amountText.value = value.filter { it.isDigit() || it == '.' } }
    fun setAmountUnit(value: String) { _amountUnit.value = value }
    fun setSaleMoneyText(value: String) { _saleMoneyText.value = value.filter { it.isDigit() || it == '.' } }

    /** after the farmer confirms an oversell, save once with the confirmation. */
    fun confirmOversell(personId: String?) {
        _oversellAsk.value = null
        oversellConfirmed = true
        save(personId ?: pendingOversellPersonId)
    }

    /** cancelling the oversell question writes nothing and changes no stock. */
    fun dismissOversell() {
        _oversellAsk.value = null
        oversellConfirmed = false
        pendingOversellPersonId = null
        holdWarningOk = false
    }

    fun setHoldProduct(value: String) { _holdProduct.value = value }
    fun setHoldReason(value: String) { _holdReason.value = value }
    fun setHoldOutput(value: String) { _holdOutput.value = value }
    fun setHoldDays(value: String) { _holdDays.value = value.filter { it.isDigit() }.take(5) }
    fun setHoldSource(value: String) { _holdSource.value = value }
    fun setHoldNote(value: String) { _holdNote.value = value }

    fun setWeighCount(value: String) { _weighCount.value = value.filter { it.isDigit() }.take(10) }
    fun setWeighTotal(value: String) {
        val clean = value.filter { c -> c.isDigit() || c == '.' }
        val firstDot = clean.indexOf('.')
        val single = if (firstDot < 0) clean
        else clean.substring(0, firstDot + 1) + clean.substring(firstDot + 1).replace(".", "")
        _weighTotal.value = single.take(16)
    }
    fun setWeighUnit(value: String) { _weighUnit.value = value.take(WeighRules.MAX_UNIT) }

    fun dismissHoldWarning() { _holdWarning.value = null }

    /** "Record anyway": the warning was read; this one save goes through. */
    fun recordAnyway(personId: String?) {
        _holdWarning.value = null
        holdWarningOk = true
        save(personId)
    }

    /** A phone may make a Hub hold longer; releasing is done on the Hub. */
    fun extendHold(holdId: String, newReleaseDateIso: String) {
        viewModelScope.launch {
            when (val result = treatmentHoldRepository.extend(holdId, newReleaseDateIso)) {
                is HoldSaveResult.Failed -> _holdErrorRes.value = holdErrorRes(result.error)
                is HoldSaveResult.Saved -> _holdErrorRes.value = null
            }
        }
    }

    /** Medicine records may carry a hold; sale, harvest and slaughter are warned against one. */
    private fun holdApplies(type: ActivityType): Boolean =
        type == ActivityType.VACCINATE || type == ActivityType.HEALTH_CHECK

    private fun holdWatched(type: ActivityType): Boolean =
        type == ActivityType.SALE || type == ActivityType.HARVEST || type == ActivityType.BUTCHER

    private fun holdDraftHasContent(): Boolean =
        _holdProduct.value.isNotBlank() || _holdDays.value.isNotBlank() ||
            _holdSource.value.isNotBlank() || _holdReason.value.isNotBlank()

    fun setHarvestToInventoryId(id: String?) {
        _harvestToInventoryId.value = id
        savedStateHandle[KEY_HARVEST_TO] = id.orEmpty()
        if (id != null) inventoryUnitByAsset[id]?.takeIf { it.isNotBlank() }?.let { _yieldUnit.value = it }
    }

    // remember the last prefill target so turning the device (which re-runs the
    // screen's LaunchedEffect) never overwrites a number the farmer already typed.
    private var prefilledAmountKey: String? = null

    /**
     * set the physical unit for the activity type and prefill the last amount used
     * for this type at this place (or blank -> shown as 0), never a hard-coded 5.
     */
    fun prefillRecordAmount(type: ActivityType?, assetId: String?) {
        val key = "${type?.name.orEmpty()}:${assetId.orEmpty()}"
        if (key == prefilledAmountKey) return
        prefilledAmountKey = key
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

    // One id per form draft: a retry after a failed save must not store the record twice.
    // A new id is made only after a save succeeds or the form is cleared.
    private var draftActivityId: String? = null

    private fun failSave(errorRes: Int) {
        _saveErrorRes.value = errorRes
        _saveFailed.value = true
        holdWarningOk = false
        oversellConfirmed = false
        pendingOversellPersonId = null
    }

    fun save(personId: String?) {
        if (_saving.value || !canSave()) return
        val assetId = _assetId.value!!
        val type = _type.value!!
        val activityDate = _date.value
        _saveFailed.value = false
        _saveErrorRes.value = null
        _holdErrorRes.value = null
        _weighErrorRes.value = null
        _saveNoticeRes.value = null
        _saving.value = true
        val activityId = draftActivityId ?: UUID.randomUUID().toString().also { draftActivityId = it }
        viewModelScope.launch {
            try {
                // a sale, harvest or slaughter is warned while a hold exists.
                // The holds are on the phone, so this works with no signal and with no Hub.
                // "Record anyway" keeps an incident record but defers the sold/harvested
                // stock and animal changes until the hold is reviewed/allowed.
                var holdRecordOnly = false
                if (holdWatched(type)) {
                    val gate = HoldGateRules.gate(treatmentHoldRepository.blockingForAsset(assetId))
                    if (gate != null) {
                        if (!holdWarningOk) {
                            _holdWarning.value = gate
                            return@launch
                        }
                        holdRecordOnly = true
                    }
                }
                val pairedHelper = runCatching {
                    database.syncKvDao().get(PairingRepository.KEY_HUB_ROLE)
                }.getOrNull() == "worker"
                // validate the hold draft before any write; the hold and the record
                // then commit together or not at all.
                val treatedIso = FarmDay.dayOf(activityDate)
                // a weighing is a weigh_sample (animals + total -> average), not a
                // generic activity log, so it syncs once as one weigh_sample op. Photos,
                // location and inventory are hidden for WEIGHT on both screens; the note
                // travels in the sample. Close a linked task if this form was opened from one.
                if (type == ActivityType.WEIGHT) {
                    val weighId = draftWeighId ?: UUID.randomUUID().toString().also { draftWeighId = it }
                    val draft = WeighDraft(
                        id = weighId,
                        assetId = assetId,
                        dayIso = treatedIso,
                        sampleCountText = _weighCount.value,
                        totalWeightText = _weighTotal.value,
                        unit = _weighUnit.value,
                        note = _notes.value.trim().ifBlank { null }
                    )
                    when (val result = weighSampleRepository.save(draft)) {
                        is WeighSaveResult.Failed -> {
                            _weighErrorRes.value = weighErrorRes(result.error)
                            _saveFailed.value = true
                            return@launch
                        }
                        is WeighSaveResult.Saved -> {
                            _weighErrorRes.value = null
                            draftWeighId = null
                            closeOriginatingTask(personId)
                            _saved.value = true
                            return@launch
                        }
                    }
                }
                val holdDraft = if (holdApplies(type) && holdDraftHasContent()) {
                    val (release, daysError) = HoldRules.releaseDateFromDays(treatedIso, _holdDays.value)
                    if (daysError != null) {
                        _holdErrorRes.value = holdErrorRes(daysError)
                        failSave(R.string.activity_save_error)
                        return@launch
                    }
                    HoldDraft(
                        id = draftHoldId ?: UUID.randomUUID().toString().also { draftHoldId = it },
                        assetId = assetId,
                        productName = _holdProduct.value,
                        reason = _holdReason.value.trim().ifBlank { _notes.value.trim() },
                        outputType = _holdOutput.value,
                        treatedOn = treatedIso,
                        releaseDate = release,
                        releaseSource = _holdSource.value,
                        note = _holdNote.value
                    )
                } else null
                val spec = recordAmountSpec(type)
                val harvestTargetId = _harvestToInventoryId.value
                val harvestTargetUnit = harvestTargetId?.let { inventoryDetailsDao.getById(it)?.unit }?.trim().orEmpty()
                val enteredUnit = _yieldUnit.value.trim().ifBlank { "kg" }
                if (type == ActivityType.HARVEST && harvestTargetId != null) {
                    // Never rewrite the number into another unit: 10 lb is not 10 kg.
                    if (harvestTargetUnit.isBlank()) {
                        failSave(R.string.activity_save_harvest_target_missing)
                        return@launch
                    }
                    if (!enteredUnit.equals(harvestTargetUnit, ignoreCase = true)) {
                        failSave(R.string.activity_save_harvest_unit_mismatch)
                        return@launch
                    }
                    if ((_yieldKg.value.toDoubleOrNull() ?: 0.0) <= 0.0) {
                        failSave(R.string.activity_save_harvest_amount)
                        return@launch
                    }
                }
                // sale quantity and sale money are separate fields. A sale bigger
                // than what is on hand asks first; it never silently cuts stock to zero.
                var saleQuantity: Double? = null
                var saleUnit: String? = null
                var saleMoney: Double? = null
                var allowOversell = false
                if (type == ActivityType.SALE) {
                    val qty = _amountText.value.toDoubleOrNull()?.takeIf { it > 0.0 }
                    if (qty == null) {
                        failSave(R.string.activity_save_sale_quantity)
                        return@launch
                    }
                    val money = parseMoneyToSatang(_saleMoneyText.value)
                    if (money == null) {
                        failSave(R.string.activity_save_sale_money)
                        return@launch
                    }
                    val unitIn = _amountUnit.value.trim()
                    val asset = _assets.value.firstOrNull { it.id == assetId }
                    when (asset?.type) {
                        AssetType.INVENTORY_ITEM -> {
                            val details = inventoryDetailsDao.getById(assetId)
                            val stockUnit = details?.unit?.trim().orEmpty()
                            if (details == null || stockUnit.isBlank()) {
                                failSave(R.string.activity_save_sale_stock_missing)
                                return@launch
                            }
                            if (!unitIn.equals(stockUnit, ignoreCase = true)) {
                                failSave(R.string.activity_save_sale_unit_mismatch)
                                return@launch
                            }
                            if (qty > details.quantity + 1e-9 && !oversellConfirmed) {
                                pendingOversellPersonId = personId
                                _oversellAsk.value = OversellAsk(OversellKind.STOCK, details.quantity, qty, stockUnit)
                                return@launch
                            }
                            saleQuantity = qty
                            saleUnit = stockUnit
                            allowOversell = oversellConfirmed
                        }
                        AssetType.ANIMAL -> {
                            val details = animalDetailsDao.getById(assetId)
                            if (details == null) {
                                failSave(R.string.activity_save_sale_animal_missing)
                                return@launch
                            }
                            if (details.isGroup) {
                                if (qty % 1.0 != 0.0) {
                                    failSave(R.string.activity_save_sale_whole_heads)
                                    return@launch
                                }
                                val heads = qty.toInt()
                                if (heads > details.groupCount && !oversellConfirmed) {
                                    pendingOversellPersonId = personId
                                    _oversellAsk.value = OversellAsk(
                                        OversellKind.HEADS, details.groupCount.toDouble(), qty, ""
                                    )
                                    return@launch
                                }
                                saleQuantity = qty
                                saleUnit = unitIn.ifBlank { "heads" }
                                allowOversell = oversellConfirmed
                            } else {
                                if (qty != 1.0) {
                                    failSave(R.string.activity_save_sale_one_animal)
                                    return@launch
                                }
                                saleQuantity = 1.0
                                saleUnit = unitIn.ifBlank { "heads" }
                                allowOversell = false
                            }
                        }
                        else -> {
                            saleQuantity = qty
                            saleUnit = unitIn.ifBlank { "piece" }
                            allowOversell = false
                        }
                    }
                    saleMoney = money
                }
                val activity = ActivityEntity(
                    id = activityId,
                    assetId = assetId,
                    activityType = type,
                    workerId = personId,
                    startedAt = activityDate,
                    notes = _notes.value.trim().ifBlank { null },
                    latitude = _gpsLatitude.value,
                    longitude = _gpsLongitude.value
                )
                val quantities = buildList {
                    if (type == ActivityType.HARVEST) {
                        _yieldKg.value.toDoubleOrNull()?.takeIf { it > 0 }?.let {
                            add(ActivityQuantityEntity(activityId = activity.id, measure = "WEIGHT", value = it, unit = enteredUnit))
                        }
                    } else if (type == ActivityType.SALE) {
                        // the quantity/head count keeps its unit; money is its own
                        // AMOUNT row in THB so the Hub posts the cash entry to the satang.
                        add(
                            ActivityQuantityEntity(
                                activityId = activity.id,
                                measure = "QUANTITY",
                                value = saleQuantity!!,
                                unit = saleUnit!!
                            )
                        )
                        add(
                            ActivityQuantityEntity(
                                activityId = activity.id,
                                measure = "AMOUNT",
                                value = saleMoney!!,
                                unit = CURRENCY_CODE
                            )
                        )
                    } else if (type == ActivityType.SPOILAGE || type == ActivityType.PURCHASE) {
                        // these types use their own amount field; never also save the
                        // stepper value as a second AMOUNT row.
                        _amountText.value.toDoubleOrNull()?.takeIf { it > 0 }?.let {
                            add(ActivityQuantityEntity(activityId = activity.id, measure = "AMOUNT", value = it, unit = _amountUnit.value))
                        }
                    } else if (spec != null) {
                        // physical unit per type; no amount rows for check/fix/note/plant.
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
                // activity, stock use, harvest credit, lifecycle/status and outbox rows
                // commit together or roll back together (no split half-written records).
                // A retry of a form whose record already committed (the bookkeeping after it
                // failed) must not run stock and lifecycle effects a second time.
                val alreadyStored = activityDao.getByIdOnce(activityId) != null
                if (!alreadyStored) database.withTransaction {
                    storeActivityUseCase(
                        activity = activity,
                        quantities = quantities,
                        // Feed or supplies used up are gone whatever happens to the sale, so they
                        // are kept even when a hold makes the sale itself wait for the owner.
                        inventoryUsed = inventoryUsed,
                        relatedAssets = listOf(ActivityRelatedAssetEntity(activityId = activity.id, assetId = assetId))
                    )
                    // docs/02 §5 — credit the yield into the chosen stock item (unit-exact).
                    if (type == ActivityType.HARVEST && harvestTargetId != null && quantities.isNotEmpty() && !holdRecordOnly) {
                        recordHarvestUseCase(
                            harvestedToInventoryId = harvestTargetId,
                            quantities = quantities
                        )
                    }
                    // build61 — BREEDING/BIRTH/SPOILAGE/SALE lifecycle side effects
                    // (gestation-based expected birth, birth date, stock deduction, SOLD status).
                    // a held sale recorded as an incident must not reduce stock or mark
                    // an animal/group SOLD locally; keep the record for Hub review instead.
                    if (!holdRecordOnly) {
                        activityLifecycleUseCase(
                            type = type,
                            assetId = assetId,
                            quantity = when (type) {
                                ActivityType.SPOILAGE -> _amountText.value.toDoubleOrNull()
                                ActivityType.SALE -> saleQuantity
                                else -> null
                            },
                            quantityUnit = when (type) {
                                ActivityType.SPOILAGE -> _amountUnit.value
                                ActivityType.SALE -> saleUnit
                                else -> null
                            },
                            activityDateMs = activityDate,
                            allowOversell = allowOversell,
                            throwOnError = true
                        )
                    }
                    // saving a feed started from a task closes that task in the same
                    // transaction as the record.
                    closeOriginatingTask(personId)
                    // the hold is stored and queued in the same transaction as the record.
                    if (holdDraft != null) {
                        when (val result = treatmentHoldRepository.save(holdDraft)) {
                            is HoldSaveResult.Failed -> throw HoldSaveException(result.error)
                            is HoldSaveResult.Saved -> Unit
                        }
                    }
                }
                if (alreadyStored) closeOriginatingTask(personId)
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
                val noticeRes = when {
                    type == ActivityType.SALE && holdRecordOnly -> R.string.record_saved_hold_review
                    type == ActivityType.SALE && pairedHelper -> R.string.record_saved_owner_wait
                    else -> null
                }
                // The record is committed. Remembering the last amount or offering undo can
                // still fail (disk, closed db): that is logged, never shown as "save failed",
                // or the farmer taps again and the harvest or sale is stored twice.
                try {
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
                    undoManager.offer(activity.id, noticeRes)
                } catch (e: Exception) {
                    Timber.e(e, "Activity %s is saved; its bookkeeping failed", activity.id)
                }
                draftActivityId = null
                holdWarningOk = false
                oversellConfirmed = false
                pendingOversellPersonId = null
                _oversellAsk.value = null
                _saveNoticeRes.value = noticeRes
                _saved.value = true
            } catch (e: HoldSaveException) {
                _holdErrorRes.value = holdErrorRes(e.error)
                _saveFailed.value = true
                holdWarningOk = false
                oversellConfirmed = false
                pendingOversellPersonId = null
            } catch (_: Exception) {
                _saveFailed.value = true
                holdWarningOk = false
                oversellConfirmed = false
                pendingOversellPersonId = null
            } finally {
                _saving.value = false
            }
        }
    }

    // Closes the task that opened this record flow, if any. Idempotent: an already completed
    // or cancelled task is left untouched, so a retry never ticks twice.
    private suspend fun closeOriginatingTask(personId: String?) {
        val id = taskId ?: return
        val task = taskRepository.getByIdOnce(id) ?: return
        if (task.status == TaskStatus.COMPLETED || task.status == TaskStatus.CANCELLED) return
        taskRepository.markCompleted(id, completedByWorkerId = personId)
    }

    // build64 — the Add tab now lives inside a persistent HorizontalPager (Screen.TabHost), so
    // this VM survives page swipes instead of being recreated per visit. Consuming the saved
    // flag right after navigation keeps the saved→onSaved LaunchedEffect from re-firing (which
    // would bounce the user back to the Dashboard page) and resets the form for the next entry.
    fun consumeSaved() {
        _saved.value = false
        _saveFailed.value = false
        _saveNoticeRes.value = null
        draftActivityId = null
        _type.value = null
        savedStateHandle[KEY_TYPE] = ""
        _assetId.value = null
        savedStateHandle[KEY_ASSET_ID] = ""
        _date.value = System.currentTimeMillis()
        extensionSelection.personId = null
        _notes.value = ""
        _yieldKg.value = ""
        _yieldUnit.value = "kg"
        _saveErrorRes.value = null
        _harvestToInventoryId.value = null
        savedStateHandle[KEY_HARVEST_TO] = ""
        prefilledAmountKey = null
        _inventoryRows.value = emptyList()
        _amountText.value = ""
        _amountUnit.value = ""
        _saleMoneyText.value = ""
        _oversellAsk.value = null
        oversellConfirmed = false
        pendingOversellPersonId = null
        _holdProduct.value = ""
        _holdReason.value = ""
        _holdDays.value = ""
        _holdSource.value = ""
        _holdNote.value = ""
        _holdErrorRes.value = null
        _holdWarning.value = null
        holdWarningOk = false
        draftHoldId = null
        _weighCount.value = ""
        _weighTotal.value = ""
        _weighUnit.value = ""
        _weighErrorRes.value = null
        draftWeighId = null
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