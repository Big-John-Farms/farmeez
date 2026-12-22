package com.farmos.mobile.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.farmos.mobile.data.local.entity.WeatherCacheEntity

// docs/01 §8 — weather cache is written by the fetcher and read by the Step 20 alert worker;
// raw payload stays JSON (external cache, not queried business data).
@Dao
interface WeatherCacheDao {
    @Query("SELECT * FROM weather_cache ORDER BY fetchedAt DESC LIMIT 1")
    suspend fun getLatest(): WeatherCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: WeatherCacheEntity)

    // The cache table only needs recent history for the alert worker — prune older rows so
    // the table stays bounded (each fetch appends a row; nothing pruned it before).
    @Query("DELETE FROM weather_cache WHERE fetchedAt < :cutoff")
    suspend fun deleteOlderThan(cutoff: Long)
}
