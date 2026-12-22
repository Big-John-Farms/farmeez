package com.farmos.mobile.data.repository

import androidx.room.withTransaction
import com.farmos.mobile.data.local.FarmDatabase
import com.farmos.mobile.data.local.dao.TaskDao
import com.farmos.mobile.data.local.entity.TaskEntity
import com.farmos.mobile.data.local.entity.TaskStatus
import com.farmos.mobile.data.sync.SyncRecorder
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow

// docs/01 §10 — task lifecycle via status transitions (no isArchived on tasks).
class TaskRepository @Inject constructor(
    private val taskDao: TaskDao,
    private val database: FarmDatabase,
    private val syncRecorder: SyncRecorder
) {
    fun getAll(): Flow<List<TaskEntity>> = taskDao.getAll()

    fun getById(id: String): Flow<TaskEntity?> = taskDao.getById(id)

    suspend fun getByIdOnce(id: String): TaskEntity? = taskDao.getByIdOnce(id)

    fun getByStatus(status: TaskStatus): Flow<List<TaskEntity>> = taskDao.getByStatus(status)

    fun getToday(startOfDay: Long, endOfDay: Long): Flow<List<TaskEntity>> =
        taskDao.getToday(startOfDay, endOfDay)

    fun getUpcoming(from: Long): Flow<List<TaskEntity>> = taskDao.getUpcoming(from)

    fun getOverdue(now: Long): Flow<List<TaskEntity>> = taskDao.getOverdue(now)

    // Step 23 — calendar month window (docs/03 §4 Calendar).
    fun getByDateRange(from: Long, to: Long): Flow<List<TaskEntity>> = taskDao.getByDateRange(from, to)

    fun getUrgentActive(): Flow<List<TaskEntity>> = taskDao.getUrgentActive()

    fun getByAsset(assetId: String): Flow<List<TaskEntity>> = taskDao.getByAsset(assetId)

    fun search(query: String): Flow<List<TaskEntity>> = taskDao.search(query)

    suspend fun insert(task: TaskEntity) = database.withTransaction {
        taskDao.insert(task)
        syncRecorder.task(task.id, "upsert")
    }

    suspend fun update(task: TaskEntity) = database.withTransaction {
        val before = syncRecorder.taskPayload(task.id)
        val updated = task.copy(updatedAt = System.currentTimeMillis())
        taskDao.update(updated)
        syncRecorder.task(task.id, "upsert", before)
    }

    suspend fun markCompleted(
        id: String,
        status: TaskStatus = TaskStatus.COMPLETED,
        completedByWorkerId: String? = null,
        completionNote: String? = null
    ) = database.withTransaction {
        val old = taskDao.getByIdOnce(id) ?: return@withTransaction
        if (old.status == TaskStatus.COMPLETED && status == TaskStatus.COMPLETED) return@withTransaction
        taskDao.markCompleted(id, status, completedByWorkerId = completedByWorkerId)
        val note = completionNote?.trim()?.takeIf { it.isNotEmpty() }
        if (note != null) {
            val updated = taskDao.getByIdOnce(id)
            if (updated != null) {
                val merged = if (old.notes.isNullOrBlank()) note else "${old.notes}\n$note"
                if (merged != updated.notes) {
                    taskDao.update(updated.copy(notes = merged, updatedAt = System.currentTimeMillis()))
                }
            }
        }
        syncRecorder.task(id, "complete", completionNote = note)
    }

    suspend fun start(id: String) = database.withTransaction {
        val old = taskDao.getByIdOnce(id) ?: return@withTransaction
        if (old.status == TaskStatus.COMPLETED) return@withTransaction
        val before = syncRecorder.taskPayload(id)
        val now = System.currentTimeMillis()
        taskDao.update(old.copy(status = TaskStatus.IN_PROGRESS, startedAt = old.startedAt ?: now, updatedAt = now))
        syncRecorder.task(id, "start", before)
    }

    suspend fun cancel(id: String) = database.withTransaction {
        val old = taskDao.getByIdOnce(id) ?: return@withTransaction
        val before = syncRecorder.taskPayload(id)
        taskDao.update(old.copy(status = TaskStatus.CANCELLED, updatedAt = System.currentTimeMillis()))
        syncRecorder.task(id, "cancel", before)
    }
}
