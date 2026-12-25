package com.farmos.mobile.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.farmos.mobile.data.local.entity.ExtRowEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ExtRowDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(row: ExtRowEntity)
    @Query("SELECT * FROM ext_rows WHERE entity = :entity AND id = :id LIMIT 1")
    suspend fun get(entity: String, id: String): ExtRowEntity?
    @Query("SELECT * FROM ext_rows WHERE entity = :entity ORDER BY updatedAt DESC")
    fun observeByEntity(entity: String): Flow<List<ExtRowEntity>>
    @Query("SELECT * FROM ext_rows WHERE entity = :entity ORDER BY updatedAt DESC")
    suspend fun byEntity(entity: String): List<ExtRowEntity>
    @Query("SELECT * FROM ext_rows WHERE entity = :entity AND state = :state ORDER BY updatedAt ASC")
    suspend fun byEntityState(entity: String, state: String): List<ExtRowEntity>
    @Query("DELETE FROM ext_rows WHERE entity = :entity AND id = :id")
    suspend fun delete(entity: String, id: String)
    @Query("UPDATE ext_rows SET rev = NULL WHERE entity = :entity")
    suspend fun clearRevs(entity: String)
}
