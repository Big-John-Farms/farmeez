package app.farmeez.go.data.domain

import androidx.room.withTransaction
import app.farmeez.go.data.local.FarmDatabase
import app.farmeez.go.data.local.entity.ActivityEntity
import app.farmeez.go.data.local.entity.ActivityInventoryUsageEntity
import app.farmeez.go.data.local.entity.ActivityQuantityEntity
import app.farmeez.go.data.local.entity.ActivityRelatedAssetEntity
import app.farmeez.go.data.local.dao.InventoryDetailsDao
import app.farmeez.go.data.repository.ActivityRepository
import javax.inject.Inject

// docs/01 §10 — generic activity recording: persists the activity row (plus quantities / related
// assets) and applies the stock deltas for every inventory item the activity consumed.
// Insert and deltas share one transaction: activities are immutable, so a partial write
// (activity recorded, stock not deducted) would be unrecoverable from the UI.
class StoreActivityUseCase @Inject constructor(
    private val activityRepository: ActivityRepository,
    private val inventoryDetailsDao: InventoryDetailsDao,
    private val database: FarmDatabase
) {
    suspend operator fun invoke(
        activity: ActivityEntity,
        quantities: List<ActivityQuantityEntity> = emptyList(),
        inventoryUsed: List<ActivityInventoryUsageEntity> = emptyList(),
        relatedAssets: List<ActivityRelatedAssetEntity> = emptyList()
    ) {
        database.withTransaction {
            activityRepository.record(activity, quantities, inventoryUsed, relatedAssets)
            inventoryUsed.forEach { inventoryDetailsDao.adjustQuantity(it.inventoryAssetId, -it.quantityUsed) }
        }
    }
}
