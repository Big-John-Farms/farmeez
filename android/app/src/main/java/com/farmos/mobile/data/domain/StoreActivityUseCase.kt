package com.farmos.mobile.data.domain

import androidx.room.withTransaction
import com.farmos.mobile.data.local.FarmDatabase
import com.farmos.mobile.data.local.entity.ActivityEntity
import com.farmos.mobile.data.local.entity.ActivityInventoryUsageEntity
import com.farmos.mobile.data.local.entity.ActivityQuantityEntity
import com.farmos.mobile.data.local.entity.ActivityRelatedAssetEntity
import com.farmos.mobile.data.local.dao.InventoryDetailsDao
import com.farmos.mobile.data.repository.ActivityRepository
import com.farmos.mobile.data.sync.SyncRecorder
import javax.inject.Inject

// docs/01 §10 — generic activity recording: persists the activity row (plus quantities / related
// assets) and applies the stock deltas for every inventory item the activity consumed.
// Insert and deltas share one transaction: activities are immutable, so a partial write
// (activity recorded, stock not deducted) would be unrecoverable from the UI.
class StoreActivityUseCase @Inject constructor(
    private val activityRepository: ActivityRepository,
    private val inventoryDetailsDao: InventoryDetailsDao,
    private val database: FarmDatabase,
    private val syncRecorder: SyncRecorder
) {
    suspend operator fun invoke(
        activity: ActivityEntity,
        quantities: List<ActivityQuantityEntity> = emptyList(),
        inventoryUsed: List<ActivityInventoryUsageEntity> = emptyList(),
        relatedAssets: List<ActivityRelatedAssetEntity> = emptyList()
    ) {
        database.withTransaction {
            activityRepository.record(activity, quantities, inventoryUsed, relatedAssets)
            inventoryUsed.forEach {
                val before = syncRecorder.assetPayload(it.inventoryAssetId)
                inventoryDetailsDao.adjustQuantity(it.inventoryAssetId, -it.quantityUsed)
                syncRecorder.asset(it.inventoryAssetId, "upsert", before)
            }
        }
    }
}
