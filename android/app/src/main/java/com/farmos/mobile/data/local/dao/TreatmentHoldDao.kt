package com.farmos.mobile.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.farmos.mobile.data.local.entity.TreatmentHoldEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface TreatmentHoldDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(hold: TreatmentHoldEntity)
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insert(hold: TreatmentHoldEntity)

    @Query("SELECT * FROM treatment_holds WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): TreatmentHoldEntity?

    @Query("SELECT * FROM treatment_holds WHERE assetId = :assetId AND releasedAt IS NULL AND deletedAt IS NULL ORDER BY treatedOn DESC, createdAt DESC")
    suspend fun blockingForAsset(assetId: String): List<TreatmentHoldEntity>

    @Query("SELECT * FROM treatment_holds WHERE assetId = :assetId ORDER BY treatedOn DESC, createdAt DESC")
    fun observeForAsset(assetId: String): Flow<List<TreatmentHoldEntity>>

    @Query("SELECT * FROM treatment_holds ORDER BY treatedOn DESC, createdAt DESC")
    fun observeAll(): Flow<List<TreatmentHoldEntity>>

    @Query("SELECT * FROM treatment_holds ORDER BY createdAt ASC")
    suspend fun getAllOnce(): List<TreatmentHoldEntity>

    @Query("UPDATE treatment_holds SET rev = NULL")
    suspend fun clearRevs()
}
