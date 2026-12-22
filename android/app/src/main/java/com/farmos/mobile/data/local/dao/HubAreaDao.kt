package com.farmos.mobile.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.farmos.mobile.data.local.entity.HubAreaEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface HubAreaDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(area: HubAreaEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertAll(areas: List<HubAreaEntity>)
    @Query("SELECT * FROM hub_areas WHERE active = 1 ORDER BY name ASC") fun getActive(): Flow<List<HubAreaEntity>>
    @Query("SELECT * FROM hub_areas ORDER BY name ASC") suspend fun getAll(): List<HubAreaEntity>
    @Query("SELECT * FROM hub_areas WHERE id = :id LIMIT 1") suspend fun getById(id: String): HubAreaEntity?
    @Query("DELETE FROM hub_areas WHERE id = :id") suspend fun delete(id: String)
}
