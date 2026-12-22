package com.farmos.mobile.data.repository

import androidx.room.withTransaction
import com.farmos.mobile.data.local.FarmDatabase
import com.farmos.mobile.data.local.dao.ActivityDao
import com.farmos.mobile.data.local.entity.ActivityEntity
import com.farmos.mobile.data.local.entity.ActivityInventoryUsageEntity
import com.farmos.mobile.data.local.entity.ActivityQuantityEntity
import com.farmos.mobile.data.local.entity.ActivityRelatedAssetEntity
import com.farmos.mobile.data.local.relation.ActivityWithDetails
import com.farmos.mobile.data.sync.SyncRecorder
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow

// docs/01 §10 — activities are immutable; edits supersede the old row, never update in place.
class ActivityRepository @Inject constructor(
    private val activityDao: ActivityDao,
    private val database: FarmDatabase,
    private val syncRecorder: SyncRecorder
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
    ) = database.withTransaction {
        activityDao.insertFullActivity(activity, quantities, inventoryUsed, relatedAssets)
        syncRecorder.log(activity.id)
    }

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
            syncRecorder.logSupersede(newActivity.id)
        }
    }
}
