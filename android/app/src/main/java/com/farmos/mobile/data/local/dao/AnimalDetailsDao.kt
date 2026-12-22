package com.farmos.mobile.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.farmos.mobile.data.local.entity.AnimalDetailsEntity
import kotlinx.coroutines.flow.Flow

// docs/01 §8 — child row owned by its AssetEntity; lifecycle (incl. delete) is the asset's.
@Dao
interface AnimalDetailsDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insert(details: AnimalDetailsEntity)
    @Update suspend fun update(details: AnimalDetailsEntity)
    @Query("SELECT * FROM animal_details WHERE assetId = :assetId LIMIT 1")
    suspend fun getById(assetId: String): AnimalDetailsEntity?
    // build61 — expected-birth reminder window (BREEDING side effect sets expectedBirthDate).
    @Query("SELECT d.* FROM animal_details d INNER JOIN assets a ON a.id = d.assetId WHERE a.isArchived = 0 AND d.expectedBirthDate IS NOT NULL AND d.expectedBirthDate BETWEEN :now AND :horizon")
    fun getExpectedBirthDue(now: Long, horizon: Long): Flow<List<AnimalDetailsEntity>>
}
