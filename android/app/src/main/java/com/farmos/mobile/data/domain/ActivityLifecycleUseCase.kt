package com.farmos.mobile.data.domain

import androidx.room.withTransaction
import com.farmos.mobile.data.local.FarmDatabase
import com.farmos.mobile.data.local.dao.AnimalDetailsDao
import com.farmos.mobile.data.local.dao.AssetDao
import com.farmos.mobile.data.local.dao.InventoryDetailsDao
import com.farmos.mobile.data.local.entity.ActivityType
import com.farmos.mobile.data.local.entity.AssetStatus
import com.farmos.mobile.data.species.SpeciesCareCatalog
import com.farmos.mobile.data.sync.SyncRecorder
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
    private val inventoryDetailsDao: InventoryDetailsDao,
    private val database: FarmDatabase,
    private val syncRecorder: SyncRecorder
) {
    suspend operator fun invoke(
        type: ActivityType,
        assetId: String,
        quantity: Double? = null,
        quantityUnit: String? = null,
        activityDateMs: Long = System.currentTimeMillis(),
        throwOnError: Boolean = false
    ) {
        try {
            when (type) {
                ActivityType.BREEDING -> applyBreeding(assetId, activityDateMs, throwOnError)
                ActivityType.BIRTH -> applyBirth(assetId, activityDateMs, throwOnError)
                ActivityType.SPOILAGE -> quantity?.let {
                    applySpoilage(assetId, it, quantityUnit, throwOnError)
                }
                ActivityType.SALE -> applySale(assetId, quantity, throwOnError)
                else -> Unit
            }
        } catch (e: Exception) {
            // A5: callers that wrap activity + stock + lifecycle in one transaction pass
            // throwOnError=true so the whole business event rolls back together. Legacy
            // direct callers keep logging without crashing.
            Timber.e(e, "activity side-effect failed type=%s asset=%s", type, assetId)
            if (throwOnError) throw e
        }
    }

    private fun missingDetails(what: String, throwOnError: Boolean) {
        // A partial business event (activity saved, side effect skipped) is worse than a
        // clear failure: callers in a transaction ask to roll back.
        if (throwOnError) throw IllegalStateException("$what details are missing")
        Timber.w("activity side-effect skipped: %s details are missing", what)
    }

    private suspend fun applyBreeding(assetId: String, activityDateMs: Long, throwOnError: Boolean) {
        val details = animalDetailsDao.getById(assetId)
        if (details == null) return missingDetails("animal", throwOnError)
        val gestation = SpeciesCareCatalog.match(details.species)?.gestationDays
            ?: DEFAULT_GESTATION_DAYS
        // Gestation runs from the LOGGED date, not "now" — backdated breeding entries are a
        // primary use of the wizard's date picker.
        val due = Instant.ofEpochMilli(activityDateMs)
            .atZone(ZoneId.systemDefault()).toLocalDate()
            .plus(gestation.toLong(), ChronoUnit.DAYS)
        database.withTransaction {
            val before = syncRecorder.assetPayload(assetId)
            animalDetailsDao.update(
                details.copy(expectedBirthDate = due.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli())
            )
            syncRecorder.asset(assetId, "upsert", before)
        }
    }

    private suspend fun applyBirth(assetId: String, activityDateMs: Long, throwOnError: Boolean) {
        val details = animalDetailsDao.getById(assetId)
        if (details == null) return missingDetails("animal", throwOnError)
        // A backdated birth keeps the logged day, not "now".
        val born = activityDateMs
        database.withTransaction {
            val before = syncRecorder.assetPayload(assetId)
            animalDetailsDao.update(details.copy(birthDate = born, expectedBirthDate = null))
            syncRecorder.asset(assetId, "upsert", before)
        }
    }

    private suspend fun applySpoilage(assetId: String, quantity: Double, quantityUnit: String?, throwOnError: Boolean) {
        val details = inventoryDetailsDao.getById(assetId)
        if (details == null) return missingDetails("inventory", throwOnError)
        // Unit-exact like RecordHarvestUseCase: "5 tons" against a kg bin must not remove 5 kg.
        val stockUnit = details.unit.trim().lowercase()
        val loggedUnit = quantityUnit?.trim()?.lowercase().orEmpty()
        if (stockUnit.isNotEmpty() && stockUnit != loggedUnit) {
            // A blank unit is not "matches": it would deduct the raw number from the stock unit.
            val why = "SPOILAGE unit ${loggedUnit.ifBlank { "(none)" }} does not match stock $stockUnit"
            if (throwOnError) throw IllegalArgumentException(why)
            Timber.w("asset=%s %s — stock NOT deducted", assetId, why)
            return
        }
        database.withTransaction {
            val before = syncRecorder.assetPayload(assetId)
            inventoryDetailsDao.adjustQuantity(assetId, -quantity)
            syncRecorder.asset(assetId, "upsert", before)
        }
    }

    private suspend fun applySale(assetId: String, quantity: Double?, throwOnError: Boolean) {
        // A sale needs a real, positive, whole number of heads; never invent 1.
        val heads = quantity?.takeIf { it > 0 && it % 1.0 == 0.0 }?.toInt()
        if (heads == null) {
            val why = "SALE needs a positive whole number of animals (got ${quantity ?: "none"})"
            if (throwOnError) throw IllegalArgumentException(why)
            Timber.w("asset=%s %s", assetId, why)
            return
        }
        val details = animalDetailsDao.getById(assetId)
        if (details == null) return missingDetails("animal", throwOnError)
        if (details.isGroup) {
            // Read and write inside one transaction so a sync cannot overwrite the count.
            database.withTransaction {
                val fresh = animalDetailsDao.getById(assetId) ?: return@withTransaction
                val remainingBefore = fresh.groupCount
                if (remainingBefore <= 0) return@withTransaction
                val remaining = (remainingBefore - heads).coerceAtLeast(0)
                val before = syncRecorder.assetPayload(assetId)
                animalDetailsDao.update(fresh.copy(groupCount = remaining))
                syncRecorder.asset(assetId, "upsert", before)
            }
            val after = animalDetailsDao.getById(assetId)
            if ((after?.groupCount ?: 1) == 0) markSold(assetId)
            return
        }
        markSold(assetId)
    }

    private suspend fun markSold(assetId: String) {
        val asset = assetDao.getByIdOnce(assetId) ?: return
        if (asset.status != AssetStatus.SOLD) {
            database.withTransaction {
                val before = syncRecorder.assetPayload(assetId)
                assetDao.update(asset.copy(status = AssetStatus.SOLD))
                syncRecorder.asset(assetId, "upsert", before)
            }
        }
    }

    private companion object {
        const val DEFAULT_GESTATION_DAYS = 100
    }
}
