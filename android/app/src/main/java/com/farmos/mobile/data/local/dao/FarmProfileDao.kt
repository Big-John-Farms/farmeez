package com.farmos.mobile.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.farmos.mobile.data.local.entity.FarmProfileEntity
import kotlinx.coroutines.flow.Flow

// docs/01 §8 — single-row table (v1 is one farm, PK id = 1).
@Dao
interface FarmProfileDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(profile: FarmProfileEntity)
    @Query("SELECT * FROM farm_profile WHERE id = 1 LIMIT 1")
    suspend fun getProfile(): FarmProfileEntity?
    @Query("SELECT * FROM farm_profile WHERE id = 1 LIMIT 1")
    fun getProfileFlow(): Flow<FarmProfileEntity?>
}
