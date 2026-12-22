package com.farmos.mobile.data.domain

import androidx.room.withTransaction
import com.farmos.mobile.data.local.FarmDatabase
import com.farmos.mobile.data.local.dao.InventoryDetailsDao
import com.farmos.mobile.data.local.entity.ActivityQuantityEntity
import com.farmos.mobile.data.sync.NoopSyncRecorder
import com.farmos.mobile.data.sync.SyncRecorder

// docs/02 §5 — harvest stock credit (build56, previously deferred QA): after a HARVEST is
// stored by StoreActivityUseCase, credit the yield into the chosen inventory item. The credit
// is unit-exact: only quantity rows whose unit matches the inventory item's unit (case-
// insensitive) move stock — a "bags" row never inflates a "kg" bin, and a harvest with no
// matching unit simply leaves the item untouched.
class RecordHarvestUseCase(
    private val inventoryDetailsDao: InventoryDetailsDao,
    private val database: FarmDatabase?,
    private val syncRecorder: SyncRecorder
) {
    // Kept for unit tests that supply a fake DAO without a Room database.
    constructor(inventoryDetailsDao: InventoryDetailsDao) : this(inventoryDetailsDao, null, NoopSyncRecorder)

    suspend operator fun invoke(
        harvestedToInventoryId: String,
        quantities: List<ActivityQuantityEntity>
    ) {
        val details = inventoryDetailsDao.getById(harvestedToInventoryId) ?: return
        val matching = quantities.filter {
            it.value > 0 && it.unit.equals(details.unit, ignoreCase = true)
        }
        if (matching.isEmpty()) return
        val work: suspend () -> Unit = {
            val before = syncRecorder.assetPayload(harvestedToInventoryId)
            matching.forEach {
                inventoryDetailsDao.adjustQuantity(harvestedToInventoryId, it.value)
            }
            syncRecorder.asset(harvestedToInventoryId, "upsert", before)
        }
        if (database != null) database.withTransaction { work() } else work()
    }
}