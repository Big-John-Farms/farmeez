package com.farmos.mobile.data.repository

import com.farmos.mobile.data.local.dao.WorkerDao
import com.farmos.mobile.data.local.entity.WorkerEntity
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow

// docs/01 §10 — soft-deactivate via `active` flag.
class WorkerRepository @Inject constructor(
    private val workerDao: WorkerDao
) {
    fun getActive(): Flow<List<WorkerEntity>> = workerDao.getActive()

    suspend fun getById(id: String): WorkerEntity? = workerDao.getById(id)

    fun search(query: String): Flow<List<WorkerEntity>> = workerDao.search(query)

    suspend fun insert(worker: WorkerEntity) = workerDao.insert(worker)

    suspend fun update(worker: WorkerEntity) = workerDao.update(worker)

    suspend fun deactivate(id: String) = workerDao.softDeactivate(id)
}
