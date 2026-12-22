package com.farmos.mobile.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.farmos.mobile.data.local.entity.WorkerEntity
import kotlinx.coroutines.flow.Flow

// docs/01 §8 — soft-deactivate via `active` (no isArchived column on workers).
@Dao
interface WorkerDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insert(worker: WorkerEntity)
    @Update suspend fun update(worker: WorkerEntity)
    @Query("SELECT * FROM workers WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): WorkerEntity?
    @Query("SELECT * FROM workers WHERE active = 1 ORDER BY name ASC")
    fun getActive(): Flow<List<WorkerEntity>>
    @Query("SELECT * FROM workers WHERE name LIKE '%' || :query || '%' AND active = 1")
    fun search(query: String): Flow<List<WorkerEntity>>
    @Query("UPDATE workers SET active = 0 WHERE id = :id")
    suspend fun softDeactivate(id: String)
    // Step 21 — Reports (docs/02 §15): Worker Activity name lookup (one-shot, not a Flow).
    @Query("SELECT * FROM workers")
    suspend fun getAllWorkers(): List<WorkerEntity>
}
