package app.farmeez.go.data.repository

import androidx.room.withTransaction
import app.farmeez.go.data.local.FarmDatabase
import app.farmeez.go.data.local.dao.ActivityDao
import app.farmeez.go.data.local.entity.ActivityEntity
import app.farmeez.go.data.local.entity.ActivityInventoryUsageEntity
import app.farmeez.go.data.local.entity.ActivityQuantityEntity
import app.farmeez.go.data.local.entity.ActivityRelatedAssetEntity
import app.farmeez.go.data.local.relation.ActivityWithDetails
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow

// docs/01 §10 — activities are immutable; edits supersede the old row, never update in place.
class ActivityRepository @Inject constructor(
    private val activityDao: ActivityDao,
    private val database: FarmDatabase
) {
    fun getForAsset(assetId: String): Flow<List<ActivityWithDetails>> = activityDao.getForAsset(assetId)

    fun getBetween(start: Long, end: Long): Flow<List<ActivityWithDetails>> = activityDao.getBetween(start, end)

    // Step 17 — global timeline (docs/03 §4).
    fun getAll(): Flow<List<ActivityWithDetails>> = activityDao.getAll()

    suspend fun record(
        activity: ActivityEntity,
        quantities: List<ActivityQuantityEntity> = emptyList(),
        inventoryUsed: List<ActivityInventoryUsageEntity> = emptyList(),
        relatedAssets: List<ActivityRelatedAssetEntity> = emptyList()
    ) = activityDao.insertFullActivity(activity, quantities, inventoryUsed, relatedAssets)

    // Immutable edit: mark the old row superseded, then record the new one (which carries
    // supersedesActivityId = oldId).
    suspend fun supersede(
        oldId: String,
        newActivity: ActivityEntity,
        quantities: List<ActivityQuantityEntity> = emptyList(),
        inventoryUsed: List<ActivityInventoryUsageEntity> = emptyList(),
        relatedAssets: List<ActivityRelatedAssetEntity> = emptyList()
    ) {
        // Atomic: a crash between supersede and insert must never hide the old row without
        // a replacement (activities are immutable — this pair is the only "edit").
        database.withTransaction {
            activityDao.markSuperseded(oldId)
            activityDao.insertFullActivity(newActivity, quantities, inventoryUsed, relatedAssets)
        }
    }
}
