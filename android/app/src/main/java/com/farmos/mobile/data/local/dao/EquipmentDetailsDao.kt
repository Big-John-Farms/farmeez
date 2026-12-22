package com.farmos.mobile.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.farmos.mobile.data.local.entity.EquipmentDetailsEntity
import com.farmos.mobile.data.local.relation.AssetWithEquipmentDetails
import kotlinx.coroutines.flow.Flow

// docs/01 §8 — child row owned by its AssetEntity; lifecycle (incl. delete) is the asset's.
@Dao
interface EquipmentDetailsDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insert(details: EquipmentDetailsEntity)
    @Update suspend fun update(details: EquipmentDetailsEntity)
    @Query("SELECT * FROM equipment_details WHERE assetId = :assetId LIMIT 1")
    suspend fun getById(assetId: String): EquipmentDetailsEntity?

    // docs/01 §10 — ReportRepository maintenance-due window (asset row + typed detail via @Relation).
    @Transaction
    @Query("SELECT a.* FROM assets a INNER JOIN equipment_details e ON e.assetId = a.id WHERE a.isArchived = 0 AND e.nextServiceDate IS NOT NULL AND e.nextServiceDate <= :horizon ORDER BY e.nextServiceDate ASC")
    fun getMaintenanceDue(horizon: Long): Flow<List<AssetWithEquipmentDetails>>

    // docs/02 §7 — Service quick action: accumulate running hours, roll nextServiceDate forward.
    @Query("UPDATE equipment_details SET runningHours = runningHours + :hours, nextServiceDate = :nextServiceDate WHERE assetId = :assetId")
    suspend fun recordService(assetId: String, hours: Double, nextServiceDate: Long?)

    // Step 21 — Reports (docs/02 §15): Equipment Service snapshot (one-shot, not a Flow).
    @Query("SELECT * FROM equipment_details ORDER BY assetId")
    suspend fun getAllDetails(): List<EquipmentDetailsEntity>
}
