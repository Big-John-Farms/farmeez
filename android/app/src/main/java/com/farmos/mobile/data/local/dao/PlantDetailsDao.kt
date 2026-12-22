package com.farmos.mobile.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.farmos.mobile.data.local.entity.PlantDetailsEntity
import com.farmos.mobile.data.local.relation.AssetWithPlantDetails
import kotlinx.coroutines.flow.Flow

// docs/01 §8 — child row owned by its AssetEntity; lifecycle (incl. delete) is the asset's.
@Dao
interface PlantDetailsDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insert(details: PlantDetailsEntity)
    @Update suspend fun update(details: PlantDetailsEntity)
    @Query("SELECT * FROM plant_details WHERE assetId = :assetId LIMIT 1")
    suspend fun getById(assetId: String): PlantDetailsEntity?

    // docs/02 §12 — NotificationCheckWorker harvest-due window (asset row + typed detail via
    // @Relation); RETIRED plants (butchered/removed) never fire reminders.
    @Transaction
    @Query("SELECT a.* FROM assets a INNER JOIN plant_details p ON p.assetId = a.id WHERE a.isArchived = 0 AND a.status != 'RETIRED' AND p.expectedHarvestDate IS NOT NULL AND p.expectedHarvestDate BETWEEN :now AND :horizon ORDER BY p.expectedHarvestDate ASC")
    fun getHarvestDue(now: Long, horizon: Long): Flow<List<AssetWithPlantDetails>>
}
