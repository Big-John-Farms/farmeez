package com.farmos.mobile.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.farmos.mobile.data.local.entity.AssetEntity
import com.farmos.mobile.data.local.entity.AssetStatus
import com.farmos.mobile.data.local.entity.AssetType
import com.farmos.mobile.data.local.relation.AssetWithAnimalDetails
import com.farmos.mobile.data.local.relation.AssetWithEquipmentDetails
import com.farmos.mobile.data.local.relation.AssetWithFieldDetails
import com.farmos.mobile.data.local.relation.AssetWithHistory
import com.farmos.mobile.data.local.relation.AssetWithInventoryDetails
import com.farmos.mobile.data.local.relation.AssetWithPlantDetails
import kotlinx.coroutines.flow.Flow

// docs/01 §8 — highest-traffic DAO; full reference shape for every other DAO.
@Dao
interface AssetDao {
    @Query("DELETE FROM assets WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<String>)

    // No REPLACE here: children (activities/photos/tasks/details) CASCADE-delete on row
    // replacement, so a conflicting re-insert must abort loudly instead of wiping history.
    @Insert suspend fun insert(asset: AssetEntity)
    @Update suspend fun update(asset: AssetEntity)

    @Query("SELECT * FROM assets WHERE isArchived = 0 AND type = :type ORDER BY name ASC")
    fun getActiveByType(type: AssetType): Flow<List<AssetEntity>>

    // Step 16 — cross-type picker (task asset assignment); all live assets ordered by name.
    @Query("SELECT * FROM assets WHERE isArchived = 0 ORDER BY name ASC")
    fun getActive(): Flow<List<AssetEntity>>

    // Step 17 — global activity timeline asset-name lookup; includes non-active assets so
    // retired/butchered assets still show their names on historical activity rows.
    @Query("SELECT * FROM assets ORDER BY name ASC")
    fun getAll(): Flow<List<AssetEntity>>

    @Query("SELECT * FROM assets WHERE qrCodeId = :qrCode LIMIT 1")
    suspend fun getByQrCode(qrCode: String): AssetEntity?

    // First-launch seeding gate — seed only when the store is completely empty.
    @Query("SELECT COUNT(*) FROM assets")
    suspend fun count(): Int

    @Query("SELECT * FROM assets WHERE id = :id LIMIT 1")
    fun getById(id: String): Flow<AssetEntity?>

    @Query("SELECT * FROM assets WHERE id = :id LIMIT 1")
    suspend fun getByIdOnce(id: String): AssetEntity?

    // build56 — archive an asset (Edit screen action): flips isArchived so it leaves live
    // lists/reports but stays in backups; history rows are untouched (status semantic only).
    @Query("UPDATE assets SET isArchived = 1 WHERE id = :id")
    suspend fun archive(id: String)

    // Step 24 — global search (docs/02 §13): partial match on the asset name and its typed
    // detail fields (plant species/variety, animal species/breed, equipment brand/model/serial,
    // inventory category/supplier); qrCodeId is exact-only per spec.
    @Query(
        """
        SELECT DISTINCT a.* FROM assets a
        LEFT JOIN plant_details pd ON pd.assetId = a.id
        LEFT JOIN animal_details ad ON ad.assetId = a.id
        LEFT JOIN equipment_details ed ON ed.assetId = a.id
        LEFT JOIN inventory_details idt ON idt.assetId = a.id
        WHERE a.isArchived = 0 AND (
            a.name LIKE '%' || :query || '%'
            OR a.qrCodeId = :query
            OR pd.species LIKE '%' || :query || '%'
            OR pd.variety LIKE '%' || :query || '%'
            OR ad.species LIKE '%' || :query || '%'
            OR ad.breed LIKE '%' || :query || '%'
            OR ed.brand LIKE '%' || :query || '%'
            OR ed.model LIKE '%' || :query || '%'
            OR ed.serial LIKE '%' || :query || '%'
            OR idt.category LIKE '%' || :query || '%'
            OR idt.supplier LIKE '%' || :query || '%'
        )
        ORDER BY a.name ASC
        """
    )
    fun search(query: String): Flow<List<AssetEntity>>

    @Transaction @Query("SELECT * FROM assets WHERE id = :id")
    fun getPlantWithDetails(id: String): Flow<AssetWithPlantDetails>

    @Transaction @Query("SELECT * FROM assets WHERE id = :id")
    fun getAnimalWithDetails(id: String): Flow<AssetWithAnimalDetails>

    @Transaction @Query("SELECT * FROM assets WHERE id = :id")
    fun getEquipmentWithDetails(id: String): Flow<AssetWithEquipmentDetails>

    @Transaction @Query("SELECT * FROM assets WHERE id = :id")
    fun getInventoryWithDetails(id: String): Flow<AssetWithInventoryDetails>

    @Transaction @Query("SELECT * FROM assets WHERE id = :id")
    fun getFieldWithDetails(id: String): Flow<AssetWithFieldDetails>

    @Transaction @Query("SELECT * FROM assets WHERE id = :id")
    fun getAssetWithHistory(id: String): Flow<AssetWithHistory>

    // docs/01 §10 — repository getAll() needs typed relation lists.
    @Transaction @Query("SELECT * FROM assets WHERE isArchived = 0 AND type = :type ORDER BY name ASC")
    fun getActiveWithPlantDetails(type: AssetType): Flow<List<AssetWithPlantDetails>>

    @Transaction @Query("SELECT * FROM assets WHERE isArchived = 0 AND type = :type ORDER BY name ASC")
    fun getActiveWithAnimalDetails(type: AssetType): Flow<List<AssetWithAnimalDetails>>

    @Transaction @Query("SELECT * FROM assets WHERE isArchived = 0 AND type = :type ORDER BY name ASC")
    fun getActiveWithEquipmentDetails(type: AssetType): Flow<List<AssetWithEquipmentDetails>>

    @Transaction @Query("SELECT * FROM assets WHERE isArchived = 0 AND type = :type ORDER BY name ASC")
    fun getActiveWithInventoryDetails(type: AssetType): Flow<List<AssetWithInventoryDetails>>

    @Transaction @Query("SELECT * FROM assets WHERE isArchived = 0 AND type = :type ORDER BY name ASC")
    fun getActiveWithFieldDetails(type: AssetType): Flow<List<AssetWithFieldDetails>>

    // docs/01 §10 — ReportRepository aggregation projection.
    @Query("SELECT type, COUNT(*) AS count FROM assets WHERE isArchived = 0 GROUP BY type")
    suspend fun countActiveByType(): List<TypeCount>

    // docs/03 §7 — dashboard live counts: Flow re-emits on every assets-table change (Room invalidation).
    @Query("SELECT type, COUNT(*) AS count FROM assets WHERE isArchived = 0 GROUP BY type")
    fun countActiveByTypeFlow(): Flow<List<TypeCount>>

    @Query("UPDATE assets SET isArchived = 1, updatedAt = :now WHERE id = :id")
    suspend fun softDelete(id: String, now: Long = System.currentTimeMillis())

    // docs/02 §6 — Butcher quick action flips an animal to RETIRED (soft state change, history kept).
    @Query("UPDATE assets SET status = :status, updatedAt = :now WHERE id = :id")
    suspend fun updateStatus(id: String, status: AssetStatus, now: Long = System.currentTimeMillis())
    @Query("SELECT * FROM assets ORDER BY createdAt ASC")
    suspend fun getAllOnce(): List<AssetEntity>

    @Query("SELECT COUNT(*) FROM assets WHERE rev IS NULL")
    suspend fun countUnsynced(): Int
    @Query("SELECT COUNT(*) FROM assets WHERE rev IS NULL")
    fun countUnsyncedFlow(): Flow<Int>
    @Query("SELECT COUNT(*) FROM assets")
    fun countAllFlow(): Flow<Int>
    @Query("UPDATE assets SET rev = NULL")
    suspend fun clearRevs()
}
