package app.farmeez.go.data.repository

import app.farmeez.go.data.local.dao.TaskDao
import app.farmeez.go.data.local.entity.TaskEntity
import app.farmeez.go.data.local.entity.TaskStatus
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow

// docs/01 §10 — task lifecycle via status transitions (no isArchived on tasks).
class TaskRepository @Inject constructor(
    private val taskDao: TaskDao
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

    suspend fun insert(task: TaskEntity) = taskDao.insert(task)

    suspend fun update(task: TaskEntity) = taskDao.update(task)

    suspend fun markCompleted(id: String, status: TaskStatus = TaskStatus.COMPLETED, completedByWorkerId: String? = null) =
        taskDao.markCompleted(id, status, completedByWorkerId = completedByWorkerId)
}
