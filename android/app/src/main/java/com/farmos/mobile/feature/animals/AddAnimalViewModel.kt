package com.farmos.mobile.feature.animals

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.farmos.mobile.data.local.entity.AnimalDetailsEntity
import com.farmos.mobile.data.local.entity.AssetEntity
import com.farmos.mobile.data.local.entity.AssetStatus
import com.farmos.mobile.data.local.entity.AssetType
import com.farmos.mobile.data.local.relation.AssetWithFieldDetails
import com.farmos.mobile.data.repository.AnimalRepository
import com.farmos.mobile.data.repository.FieldRepository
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

// docs/02 §6 — Add Animal form: Individual or Group (isGroup/groupCount) → Species → Breed → Save.
// build61 — species autocomplete from the care catalog; matching species attach the
// bilingual husbandry snapshot and auto-set the expected butcher date (birth + grow-out).
@HiltViewModel
class AddAnimalViewModel @Inject constructor(
    private val animalRepository: AnimalRepository,
    fieldRepository: FieldRepository
) : ViewModel() {

    val fields: StateFlow<List<AssetWithFieldDetails>> = fieldRepository.getAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _name = MutableStateFlow("")
    val name: StateFlow<String> = _name.asStateFlow()
    private val _isGroup = MutableStateFlow(false)
    val isGroup: StateFlow<Boolean> = _isGroup.asStateFlow()
    private val _groupCount = MutableStateFlow("1")
    val groupCount: StateFlow<String> = _groupCount.asStateFlow()
    private val _species = MutableStateFlow("")
    val species: StateFlow<String> = _species.asStateFlow()
    private val _breed = MutableStateFlow("")
    val breed: StateFlow<String> = _breed.asStateFlow()
    private val _fieldId = MutableStateFlow<String?>(null)
    val fieldId: StateFlow<String?> = _fieldId.asStateFlow()
    private val _birthDate = MutableStateFlow<Long?>(null)
    val birthDate: StateFlow<Long?> = _birthDate.asStateFlow()
    private val _purchaseDate = MutableStateFlow<Long?>(null)
    val purchaseDate: StateFlow<Long?> = _purchaseDate.asStateFlow()
    private val _weightKg = MutableStateFlow("")
    val weightKg: StateFlow<String> = _weightKg.asStateFlow()
    private val _expectedButcherDate = MutableStateFlow<Long?>(null)
    val expectedButcherDate: StateFlow<Long?> = _expectedButcherDate.asStateFlow()
    private val _care = MutableStateFlow<SpeciesCare?>(null)
    val care: StateFlow<SpeciesCare?> = _care.asStateFlow()

    private val _saved = MutableStateFlow(false)
    val saved: StateFlow<Boolean> = _saved.asStateFlow()

    fun setName(value: String) { _name.value = value }
    fun setIsGroup(value: Boolean) { _isGroup.value = value }
    fun setGroupCount(value: String) { _groupCount.value = value.filter { it.isDigit() } }
    fun setBreed(value: String) { _breed.value = value }
    fun setFieldId(value: String?) { _fieldId.value = value }
    fun setBirthDate(value: Long?) {
        _birthDate.value = value
        recomputeButcherDate()
    }
    fun setPurchaseDate(value: Long?) { _purchaseDate.value = value }
    fun setWeightKg(value: String) { _weightKg.value = value.filter { it.isDigit() || it == '.' } }
    fun setExpectedButcherDate(value: Long?) { _expectedButcherDate.value = value }

    fun setSpecies(value: String) {
        _species.value = value
        val matched = SpeciesCareCatalog.match(value)
        _care.value = matched
        if (matched != null) recomputeButcherDate()
    }

    private fun recomputeButcherDate() {
        val care = _care.value ?: return
        if (care.growingDays <= 0) return
        val base = _birthDate.value ?: System.currentTimeMillis()
        _expectedButcherDate.value = Instant.ofEpochMilli(base)
            .atZone(ZoneId.systemDefault()).toLocalDate()
            .plus(care.growingDays.toLong(), ChronoUnit.DAYS)
            .atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
    }

    fun canSave(): Boolean = _name.value.isNotBlank() && _species.value.isNotBlank()

    fun save() {
        if (!canSave()) return
        val parsedCount = _groupCount.value.toIntOrNull()?.coerceAtLeast(1) ?: 1
        val parsedWeight = _weightKg.value.toDoubleOrNull()
        val asset = AssetEntity(
            type = AssetType.ANIMAL,
            name = _name.value.trim(),
            qrCodeId = QRGenerator.newCode(),
            status = AssetStatus.HEALTHY,
            parentAssetId = _fieldId.value
        )
        val care = _care.value
        val details = AnimalDetailsEntity(
            assetId = asset.id,
            species = _species.value.trim(),
            breed = _breed.value.trim().ifBlank { null },
            isGroup = _isGroup.value,
            groupCount = if (_isGroup.value) parsedCount else 1,
            birthDate = _birthDate.value,
            purchaseDate = _purchaseDate.value,
            weightKg = parsedWeight,
            expectedButcherDate = _expectedButcherDate.value,
            careScheduleEn = care?.careEn,
            careScheduleTh = care?.careTh
        )
        viewModelScope.launch {
            animalRepository.insert(asset, details)
            _saved.value = true
        }
    }
}
