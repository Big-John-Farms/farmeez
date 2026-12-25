package com.farmos.mobile.data.domain

import androidx.room.withTransaction
import com.farmos.mobile.data.local.FarmDatabase
import com.farmos.mobile.data.local.dao.AnimalDetailsDao
import com.farmos.mobile.data.local.dao.AssetDao
import com.farmos.mobile.data.local.dao.InventoryDetailsDao
import com.farmos.mobile.data.local.entity.ActivityType
import com.farmos.mobile.data.local.entity.AssetStatus
import com.farmos.mobile.data.local.entity.AssetType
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
//  - SALE      → stock out (inventory), animal group shrinks, or asset.status = SOLD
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
        allowOversell: Boolean = false,
        throwOnError: Boolean = false
    ) {
        try {
            when (type) {
                ActivityType.BREEDING -> applyBreeding(assetId, activityDateMs, throwOnError)
                ActivityType.BIRTH -> applyBirth(assetId, activityDateMs, throwOnError)
                ActivityType.SPOILAGE -> quantity?.let {
                    applySpoilage(assetId, it, quantityUnit, throwOnError)
                }
                ActivityType.SALE -> applySale(assetId, quantity, quantityUnit, allowOversell, throwOnError)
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

    private suspend fun applySale(
        assetId: String,
        quantity: Double?,
        quantityUnit: String?,
        allowOversell: Boolean,
        throwOnError: Boolean
    ) {
        if (quantity == null || quantity <= 0.0) {
            val why = "SALE needs a positive amount (got ${quantity ?: "none"})"
            if (throwOnError) throw IllegalArgumentException(why)
            Timber.w("asset=%s %s", assetId, why)
            return
        }
        val asset = assetDao.getByIdOnce(assetId)
        if (asset == null) return missingDetails("asset", throwOnError)
        when (asset.type) {
            AssetType.INVENTORY_ITEM -> applySaleStock(assetId, quantity, quantityUnit, allowOversell, throwOnError)
            AssetType.ANIMAL -> applySaleAnimal(assetId, quantity, allowOversell, throwOnError)
            else -> markSold(assetId)
        }
    }

    private suspend fun applySaleStock(
        assetId: String,
        quantity: Double,
        quantityUnit: String?,
        allowOversell: Boolean,
        throwOnError: Boolean
    ) {
        val details = inventoryDetailsDao.getById(assetId) ?: return missingDetails("inventory", throwOnError)
        val stockUnit = details.unit.trim().lowercase()
        val loggedUnit = quantityUnit?.trim()?.lowercase().orEmpty()
        if (stockUnit.isNotEmpty() && stockUnit != loggedUnit) {
            val why = "SALE unit ${loggedUnit.ifBlank { "(none)" }} does not match stock $stockUnit"
            if (throwOnError) throw IllegalArgumentException(why)
            Timber.w("asset=%s %s — stock NOT deducted", assetId, why)
            return
        }
        database.withTransaction {
            val fresh = inventoryDetailsDao.getById(assetId) ?: return@withTransaction
            if (quantity > fresh.quantity + 1e-9 && !allowOversell) {
                throw IllegalArgumentException(
                    "SALE of $quantity exceeds stock ${fresh.quantity} ${fresh.unit}"
                )
            }
            val before = syncRecorder.assetPayload(assetId)
            // Floor at zero; oversell is allowed only after the caller asked and confirmed.
            inventoryDetailsDao.adjustQuantity(assetId, -quantity)
            syncRecorder.asset(assetId, "upsert", before)
        }
    }

    private suspend fun applySaleAnimal(
        assetId: String,
        quantity: Double,
        allowOversell: Boolean,
        throwOnError: Boolean
    ) {
        val details = animalDetailsDao.getById(assetId) ?: return missingDetails("animal", throwOnError)
        if (details.isGroup) {
            val heads = quantity.takeIf { it % 1.0 == 0.0 }?.toInt()
            if (heads == null) {
                val why = "SALE needs a whole number of animals (got $quantity)"
                if (throwOnError) throw IllegalArgumentException(why)
                Timber.w("asset=%s %s", assetId, why)
                return
            }
            // Read and write inside one transaction so a sync cannot overwrite the count.
            database.withTransaction {
                val fresh = animalDetailsDao.getById(assetId) ?: return@withTransaction
                val remainingBefore = fresh.groupCount
                if (heads > remainingBefore && !allowOversell) {
                    throw IllegalArgumentException(
                        "SALE of $heads animals exceeds group count $remainingBefore"
                    )
                }
                val remaining = (remainingBefore - heads).coerceAtLeast(0)
                val before = syncRecorder.assetPayload(assetId)
                animalDetailsDao.update(fresh.copy(groupCount = remaining))
                syncRecorder.asset(assetId, "upsert", before)
            }
            val after = animalDetailsDao.getById(assetId)
            if ((after?.groupCount ?: 1) == 0) markSold(assetId)
            return
        }
        if (quantity != 1.0) {
            val why = "SALE of one animal is one head (got $quantity)"
            if (throwOnError) throw IllegalArgumentException(why)
            Timber.w("asset=%s %s", assetId, why)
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
