package com.farmos.mobile.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.farmos.mobile.data.local.entity.SyncKvEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SyncKvDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun put(entry: SyncKvEntity)
    @Query("SELECT value FROM sync_kv WHERE `key` = :key LIMIT 1") suspend fun get(key: String): String?
    @Query("SELECT * FROM sync_kv") suspend fun getAll(): List<SyncKvEntity>
    @Query("SELECT * FROM sync_kv") fun observeAll(): Flow<List<SyncKvEntity>>
    @Query("DELETE FROM sync_kv WHERE `key` = :key") suspend fun remove(key: String)
}
