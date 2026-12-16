package app.farmeez.go.data.domain

import app.farmeez.go.data.local.dao.AnimalDetailsDao
import app.farmeez.go.data.local.dao.AssetDao
import app.farmeez.go.data.local.dao.InventoryDetailsDao
import app.farmeez.go.data.local.entity.ActivityType
import app.farmeez.go.data.local.entity.AssetStatus
import app.farmeez.go.data.species.SpeciesCareCatalog
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import timber.log.Timber

// build61 — per-type lifecycle side effects applied AFTER an activity row commits
// (mirrors RecordHarvestUseCase). Kept out of StoreActivityUseCase so the plain store
// path stays side-effect-free:
//  - BREEDING  → animal.expectedBirthDate = today + species gestation (default 100d)
//  - BIRTH     → animal.birthDate = today, expectedBirthDate = null
//  - SPOILAGE  → inventory.quantity -= spoiled amount
//  - SALE      → asset.status = SOLD (plants/animals/equipment); animal groups shrink
class ActivityLifecycleUseCase @Inject constructor(
    private val assetDao: AssetDao,
    private val animalDetailsDao: AnimalDetailsDao,
    private val inventoryDetailsDao: InventoryDetailsDao
) {
    suspend operator fun invoke(
        type: ActivityType,
        assetId: String,
        quantity: Double? = null,
        quantityUnit: String? = null,
        activityDateMs: Long = System.currentTimeMillis()
    ) {
        try {
            when (type) {
                ActivityType.BREEDING -> applyBreeding(assetId, activityDateMs)
                ActivityType.BIRTH -> applyBirth(assetId)
                ActivityType.SPOILAGE -> quantity?.let {
                    applySpoilage(assetId, it, quantityUnit)
                }
                ActivityType.SALE -> applySale(assetId, quantity)
                else -> Unit
            }
        } catch (e: Exception) {
            // The activity row is already committed — never roll it back on a side-effect miss.
            Timber.e(e, "activity side-effect failed type=%s asset=%s", type, assetId)
        }
    }

    private suspend fun applyBreeding(assetId: String, activityDateMs: Long) {
        val details = animalDetailsDao.getById(assetId) ?: return
        val gestation = SpeciesCareCatalog.match(details.species)?.gestationDays
            ?: DEFAULT_GESTATION_DAYS
        // Gestation runs from the LOGGED date, not "now" — backdated breeding entries are a
        // primary use of the wizard's date picker.
        val due = Instant.ofEpochMilli(activityDateMs)
            .atZone(ZoneId.systemDefault()).toLocalDate()
            .plus(gestation.toLong(), ChronoUnit.DAYS)
        animalDetailsDao.update(
            details.copy(expectedBirthDate = due.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli())
        )
    }

    private suspend fun applyBirth(assetId: String) {
        val details = animalDetailsDao.getById(assetId) ?: return
        val now = System.currentTimeMillis()
        animalDetailsDao.update(details.copy(birthDate = now, expectedBirthDate = null))
    }

    private suspend fun applySpoilage(assetId: String, quantity: Double, quantityUnit: String?) {
        val details = inventoryDetailsDao.getById(assetId) ?: return
        // Unit-exact like RecordHarvestUseCase: "5 tons" against a kg bin must not remove 5 kg.
        val stockUnit = details.unit.trim().lowercase()
        val loggedUnit = quantityUnit?.trim()?.lowercase().orEmpty()
        if (stockUnit.isNotEmpty() && loggedUnit.isNotEmpty() && stockUnit != loggedUnit) {
            Timber.w(
                "SPOILAGE unit mismatch asset=%s stock=%s logged=%s — stock NOT deducted",
                assetId, stockUnit, loggedUnit
            )
            return
        }
        inventoryDetailsDao.adjustQuantity(assetId, -quantity)
    }

    private suspend fun applySale(assetId: String, quantity: Double?) {
        // Group animals: shrink the headcount by the sold amount (floor at 0). Only mark the
        // asset SOLD when a non-group item is sold, or the last head of a group goes.
        val details = animalDetailsDao.getById(assetId)
        if (details != null && details.isGroup) {
            val remainingBefore = details.groupCount
            if (remainingBefore > 0) {
                val sold = quantity?.toInt()?.coerceAtLeast(1) ?: 1
                val remaining = (remainingBefore - sold).coerceAtLeast(0)
                animalDetailsDao.update(details.copy(groupCount = remaining))
                if (remaining == 0 && remainingBefore > 0) markSold(assetId)
            }
            return
        }
        markSold(assetId)
    }

    private suspend fun markSold(assetId: String) {
        val asset = assetDao.getByIdOnce(assetId) ?: return
        if (asset.status != AssetStatus.SOLD) {
            assetDao.update(asset.copy(status = AssetStatus.SOLD))
        }
    }

    private companion object {
        const val DEFAULT_GESTATION_DAYS = 100
    }
}
