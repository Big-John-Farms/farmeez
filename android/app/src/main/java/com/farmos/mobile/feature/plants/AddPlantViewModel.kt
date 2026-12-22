package com.farmos.mobile.feature.plants

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.farmos.mobile.data.local.entity.AssetEntity
import com.farmos.mobile.data.local.entity.AssetStatus
import com.farmos.mobile.data.local.entity.AssetType
import com.farmos.mobile.data.local.entity.PlantDetailsEntity
import com.farmos.mobile.data.local.relation.AssetWithFieldDetails
import com.farmos.mobile.data.repository.FieldRepository
import com.farmos.mobile.data.repository.PlantRepository
import com.farmos.mobile.data.species.SpeciesCare
import com.farmos.mobile.data.species.SpeciesCareCatalog
import com.farmos.mobile.utils.QRGenerator
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

// docs/02 §4 — Add Plant form: Field (parent) → Species → Variety → Plant Date → Save.
// build61 — species autocomplete from the care catalog; matching species auto-fill the
// care snapshot (EN+TH) and a default expected harvest date (plantDate + growingDays),
// both editable before save.
@HiltViewModel
class AddPlantViewModel @Inject constructor(
    private val plantRepository: PlantRepository,
    fieldRepository: FieldRepository
) : ViewModel() {

    val fields: StateFlow<List<AssetWithFieldDetails>> = fieldRepository.getAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _name = MutableStateFlow("")
    val name: StateFlow<String> = _name.asStateFlow()
    private val _species = MutableStateFlow("")
    val species: StateFlow<String> = _species.asStateFlow()
    private val _variety = MutableStateFlow("")
    val variety: StateFlow<String> = _variety.asStateFlow()
    private val _fieldId = MutableStateFlow<String?>(null)
    val fieldId: StateFlow<String?> = _fieldId.asStateFlow()
    private val _plantDate = MutableStateFlow<Long?>(null)
    val plantDate: StateFlow<Long?> = _plantDate.asStateFlow()
    private val _expectedHarvestDate = MutableStateFlow<Long?>(null)
    val expectedHarvestDate: StateFlow<Long?> = _expectedHarvestDate.asStateFlow()
    private val _care = MutableStateFlow<SpeciesCare?>(null)
    val care: StateFlow<SpeciesCare?> = _care.asStateFlow()

    private val _saved = MutableStateFlow(false)
    val saved: StateFlow<Boolean> = _saved.asStateFlow()

    fun setName(value: String) { _name.value = value }
    fun setVariety(value: String) { _variety.value = value }
    fun setFieldId(value: String?) { _fieldId.value = value }
    fun setExpectedHarvestDate(value: Long?) { _expectedHarvestDate.value = value }

    // build61 — species entry drives the catalog match (autocomplete picks call this too).
    fun setSpecies(value: String) {
        _species.value = value
        val matched = SpeciesCareCatalog.match(value)
        _care.value = matched
        if (matched != null) {
            recomputeHarvestDate()
        }
    }

    fun setPlantDate(value: Long?) {
        _plantDate.value = value
        recomputeHarvestDate()
    }

    private fun recomputeHarvestDate() {
        val care = _care.value ?: return
        if (care.growingDays <= 0) return
        val base = _plantDate.value ?: System.currentTimeMillis()
        _expectedHarvestDate.value = Instant.ofEpochMilli(base)
            .atZone(ZoneId.systemDefault()).toLocalDate()
            .plus(care.growingDays.toLong(), ChronoUnit.DAYS)
            .atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
    }

    fun canSave(): Boolean = _name.value.isNotBlank() && _species.value.isNotBlank()

    fun save() {
        if (!canSave()) return
        val asset = AssetEntity(
            type = AssetType.PLANT,
            name = _name.value.trim(),
            qrCodeId = QRGenerator.newCode(),
            status = AssetStatus.HEALTHY,
            parentAssetId = _fieldId.value
        )
        val care = _care.value
        val details = PlantDetailsEntity(
            assetId = asset.id,
            species = _species.value.trim(),
            variety = _variety.value.trim().ifBlank { null },
            plantDate = _plantDate.value,
            expectedHarvestDate = _expectedHarvestDate.value,
            careScheduleEn = care?.careEn,
            careScheduleTh = care?.careTh
        )
        viewModelScope.launch {
            plantRepository.insert(asset, details)
            _saved.value = true
        }
    }
}
