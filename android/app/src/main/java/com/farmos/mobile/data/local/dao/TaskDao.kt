package com.farmos.mobile.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.farmos.mobile.data.local.entity.TaskEntity
import com.farmos.mobile.data.local.entity.TaskStatus
import kotlinx.coroutines.flow.Flow

// docs/01 §8 — task lifecycle is via status (no isArchived column on tasks).
@Dao
interface TaskDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insert(task: TaskEntity)
    @Update suspend fun update(task: TaskEntity)
    @Query("SELECT * FROM tasks WHERE id = :id LIMIT 1")
    fun getById(id: String): Flow<TaskEntity?>
    @Query("SELECT * FROM tasks ORDER BY dueDate")
    fun getAll(): Flow<List<TaskEntity>>
    @Query("SELECT * FROM tasks WHERE status = :status ORDER BY dueDate")
    fun getByStatus(status: TaskStatus): Flow<List<TaskEntity>>
    @Query("SELECT * FROM tasks WHERE dueDate >= :startOfDay AND dueDate < :endOfDay AND status != 'COMPLETED' ORDER BY dueDate")
    fun getToday(startOfDay: Long, endOfDay: Long): Flow<List<TaskEntity>>
    @Query("SELECT * FROM tasks WHERE dueDate >= :from AND status != 'COMPLETED' AND status != 'CANCELLED' ORDER BY dueDate")
    fun getUpcoming(from: Long): Flow<List<TaskEntity>>
    @Query("SELECT * FROM tasks WHERE dueDate < :now AND status != 'COMPLETED' AND status != 'CANCELLED' ORDER BY dueDate")
    fun getOverdue(now: Long): Flow<List<TaskEntity>>
    @Query("SELECT * FROM tasks WHERE dueDate >= :from AND dueDate < :to AND status != 'COMPLETED' AND status != 'CANCELLED' ORDER BY dueDate")
    fun getDueBetween(from: Long, to: Long): Flow<List<TaskEntity>>
    @Query("SELECT * FROM tasks WHERE dueDate >= :from AND dueDate < :to AND status != 'CANCELLED' ORDER BY dueDate")
    fun getByDateRange(from: Long, to: Long): Flow<List<TaskEntity>>
    @Query("SELECT * FROM tasks WHERE priority = 'URGENT' AND status != 'COMPLETED' AND status != 'CANCELLED' ORDER BY dueDate")
    fun getUrgentActive(): Flow<List<TaskEntity>>
    @Query("SELECT * FROM tasks WHERE assetId = :assetId ORDER BY dueDate")
    fun getByAsset(assetId: String): Flow<List<TaskEntity>>
    @Query("SELECT * FROM tasks WHERE title LIKE '%' || :query || '%'")
    fun search(query: String): Flow<List<TaskEntity>>
    @Query("SELECT * FROM tasks WHERE id = :id LIMIT 1")
    suspend fun getByIdOnce(id: String): TaskEntity?

    @Query("SELECT COUNT(*) FROM tasks WHERE rev IS NULL")
    suspend fun countUnsynced(): Int
    @Query("SELECT COUNT(*) FROM tasks WHERE rev IS NULL")
    fun countUnsyncedFlow(): Flow<Int>
    @Query("SELECT COUNT(*) FROM tasks")
    fun countAllFlow(): Flow<Int>

    @Query("UPDATE tasks SET rev = NULL")
    suspend fun clearRevs()
    @Query("UPDATE tasks SET status = :status, completedAt = :completedAt, completedByWorkerId = :completedByWorkerId, updatedAt = :updatedAt WHERE id = :id")
    suspend fun markCompleted(
        id: String,
        status: TaskStatus = TaskStatus.COMPLETED,
        completedAt: Long = System.currentTimeMillis(),
        completedByWorkerId: String? = null,
        updatedAt: Long = System.currentTimeMillis()
    )
    // Step 21 — Reports (docs/02 §15): Task Completion snapshot (one-shot, not a Flow).
    @Query("SELECT * FROM tasks ORDER BY dueDate")
    suspend fun getAllTasks(): List<TaskEntity>
    @Query("DELETE FROM tasks WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<String>)
}
