package com.farmos.mobile.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import com.farmos.mobile.data.local.entity.ActivityEntity
import com.farmos.mobile.data.local.entity.ActivityInventoryUsageEntity
import com.farmos.mobile.data.local.entity.ActivityQuantityEntity
import com.farmos.mobile.data.local.entity.ActivityRelatedAssetEntity
import com.farmos.mobile.data.local.relation.ActivityWithDetails
import kotlinx.coroutines.flow.Flow

// docs/01 §8 — activities are immutable; edits insert a new row and supersede the old one.
@Dao
interface ActivityDao {
    @Insert suspend fun insert(activity: ActivityEntity)
    @Insert suspend fun insertQuantities(q: List<ActivityQuantityEntity>)
    @Insert suspend fun insertInventoryUsage(u: List<ActivityInventoryUsageEntity>)
    @Insert suspend fun insertRelatedAssets(r: List<ActivityRelatedAssetEntity>)

    @Transaction
    suspend fun insertFullActivity(
        activity: ActivityEntity,
        quantities: List<ActivityQuantityEntity> = emptyList(),
        inventoryUsed: List<ActivityInventoryUsageEntity> = emptyList(),
        relatedAssets: List<ActivityRelatedAssetEntity> = emptyList()
    ) {
        insert(activity)
        if (quantities.isNotEmpty()) insertQuantities(quantities)
        if (inventoryUsed.isNotEmpty()) insertInventoryUsage(inventoryUsed)
        if (relatedAssets.isNotEmpty()) insertRelatedAssets(relatedAssets)
    }

    // Immutable edit: never UPDATE — insert a new row, mark the old superseded.
    @Query("UPDATE activities SET isSuperseded = 1 WHERE id = :oldId")
    suspend fun markSuperseded(oldId: String)

    @Transaction @Query("SELECT * FROM activities WHERE assetId = :assetId AND isSuperseded = 0 ORDER BY startedAt DESC")
    fun getForAsset(assetId: String): Flow<List<ActivityWithDetails>>

    // docs/01 §10 — ReportRepository "today's work" window query.
    @Transaction @Query("SELECT * FROM activities WHERE startedAt >= :start AND startedAt < :end AND isSuperseded = 0 ORDER BY startedAt DESC")
    fun getBetween(start: Long, end: Long): Flow<List<ActivityWithDetails>>

    // Step 17 — global timeline (docs/03 §4 Activity Log); superseded audit rows stay hidden.
    @Transaction @Query("SELECT * FROM activities WHERE isSuperseded = 0 ORDER BY startedAt DESC")
    fun getAll(): Flow<List<ActivityWithDetails>>

    @Query("SELECT * FROM activities WHERE isSynced = 0")
    suspend fun getUnsynced(): List<ActivityEntity>

    @Query("SELECT * FROM activities WHERE id = :id LIMIT 1")
    suspend fun getByIdOnce(id: String): ActivityEntity?

    // B6: undo immediately after recording removes the row and its child rows.
    @Query("DELETE FROM activities WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM activity_quantities WHERE activityId = :activityId")
    suspend fun deleteQuantitiesFor(activityId: String)

    @Query("DELETE FROM activity_inventory_usage WHERE activityId = :activityId")
    suspend fun deleteInventoryUsageFor(activityId: String)

    @Query("DELETE FROM activity_related_assets WHERE activityId = :activityId")
    suspend fun deleteRelatedAssetsFor(activityId: String)

    @Query("SELECT * FROM activities ORDER BY startedAt ASC")
    suspend fun getAllOnce(): List<ActivityEntity>

    @Query("SELECT COUNT(*) FROM activities WHERE rev IS NULL")
    suspend fun countUnsynced(): Int
    @Query("SELECT COUNT(*) FROM activities WHERE rev IS NULL")
    fun countUnsyncedFlow(): Flow<Int>
    @Query("SELECT COUNT(*) FROM activities")
    fun countAllFlow(): Flow<Int>

    @Query("UPDATE activities SET rev = :rev WHERE id = :id")
    suspend fun updateRev(id: String, rev: Long?)

    @Query("UPDATE activities SET isSuperseded = :superseded WHERE id = :id")
    suspend fun setSuperseded(id: String, superseded: Boolean)

    @Query("UPDATE activities SET rev = NULL")
    suspend fun clearRevs()

    @Query("SELECT * FROM activity_quantities WHERE activityId = :activityId ORDER BY id")
    suspend fun getQuantitiesFor(activityId: String): List<ActivityQuantityEntity>

    @Query("SELECT * FROM activity_inventory_usage WHERE activityId = :activityId ORDER BY id")
    suspend fun getInventoryUsageFor(activityId: String): List<ActivityInventoryUsageEntity>

    @Query("SELECT * FROM activity_related_assets WHERE activityId = :activityId ORDER BY assetId")
    suspend fun getRelatedAssetsFor(activityId: String): List<ActivityRelatedAssetEntity>

    // Add-tab picker ranking: per-type usage counts, live (Room re-emits on every insert).
    @Query("SELECT activityType, COUNT(*) AS count FROM activities WHERE isSuperseded = 0 GROUP BY activityType")
    fun countByType(): Flow<List<ActivityTypeCount>>

    // Step 21 — Reports (docs/02 §15): harvest-only window with quantities for the
    // Harvest Summary; superseded audit rows stay hidden.
    @Transaction @Query("SELECT * FROM activities WHERE activityType = 'HARVEST' AND startedAt >= :start AND startedAt < :end AND isSuperseded = 0 ORDER BY startedAt ASC")
    suspend fun getHarvestBetween(start: Long, end: Long): List<ActivityWithDetails>

    // Step 21 — Reports (docs/02 §15): expense rows = PURCHASE (inventory restock) + FUEL
    // (equipment fuel) activities in the window.
    @Transaction @Query("SELECT * FROM activities WHERE activityType IN ('PURCHASE', 'FUEL') AND startedAt >= :start AND startedAt < :end AND isSuperseded = 0 ORDER BY startedAt ASC")
    suspend fun getExpenseActivities(start: Long, end: Long): List<ActivityWithDetails>
}
