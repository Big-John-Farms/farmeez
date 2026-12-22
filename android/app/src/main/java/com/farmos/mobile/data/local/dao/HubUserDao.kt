package com.farmos.mobile.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.farmos.mobile.data.local.entity.HubUserEntity

@Dao
interface HubUserDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(user: HubUserEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertAll(users: List<HubUserEntity>)
    @Query("SELECT * FROM hub_users ORDER BY displayName ASC") suspend fun getAll(): List<HubUserEntity>
    @Query("SELECT * FROM hub_users WHERE id = :id LIMIT 1") suspend fun getById(id: String): HubUserEntity?
    @Query("DELETE FROM hub_users WHERE id = :id") suspend fun delete(id: String)
}
