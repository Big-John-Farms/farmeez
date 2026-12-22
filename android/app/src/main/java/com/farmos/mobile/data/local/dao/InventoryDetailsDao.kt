package com.farmos.mobile.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.farmos.mobile.data.local.entity.InventoryDetailsEntity
import com.farmos.mobile.data.local.relation.AssetWithInventoryDetails
import kotlinx.coroutines.flow.Flow

// docs/01 §8 — child row owned by its AssetEntity; lifecycle (incl. delete) is the asset's.
@Dao
interface InventoryDetailsDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insert(details: InventoryDetailsEntity)
    @Update suspend fun update(details: InventoryDetailsEntity)
    @Query("SELECT * FROM inventory_details WHERE assetId = :assetId LIMIT 1")
    suspend fun getById(assetId: String): InventoryDetailsEntity?

    // docs/01 §10 — ReportRepository low-stock alert (asset row + typed detail via @Relation).
    @Transaction
    @Query("SELECT a.* FROM assets a INNER JOIN inventory_details i ON i.assetId = a.id WHERE a.isArchived = 0 AND i.quantity <= i.minimumStock ORDER BY a.name")
    fun getLowStockAssets(): Flow<List<AssetWithInventoryDetails>>

    // docs/01 §10 — atomic stock delta (no read-modify-write race). Floor at zero: spoilage or
    // consumption larger than stock must not drive the quantity negative (the low-stock alert
    // would then fire forever).
    @Query("UPDATE inventory_details SET quantity = MAX(0, quantity + :delta) WHERE assetId = :assetId")
    suspend fun adjustQuantity(assetId: String, delta: Double)
    // build61 — expiry reminders (spoilage tracking): expiryDate within the window.
    @Query("SELECT * FROM inventory_details WHERE expiryDate IS NOT NULL AND expiryDate BETWEEN :now AND :horizon ORDER BY expiryDate")
    fun getExpiring(now: Long, horizon: Long): Flow<List<InventoryDetailsEntity>>

    // Step 21 — Reports (docs/02 §15): Inventory Levels/Usage snapshot (one-shot, not a Flow).
    @Query("SELECT * FROM inventory_details ORDER BY category, assetId")
    suspend fun getAllDetails(): List<InventoryDetailsEntity>
}
