package com.farmos.mobile.data.repository

import androidx.room.withTransaction
import com.farmos.mobile.data.local.FarmDatabase
import com.farmos.mobile.data.local.dao.AnimalDetailsDao
import com.farmos.mobile.data.local.dao.AssetDao
import com.farmos.mobile.data.local.entity.AnimalDetailsEntity
import com.farmos.mobile.data.local.entity.AssetEntity
import com.farmos.mobile.data.local.entity.AssetStatus
import com.farmos.mobile.data.local.entity.AssetType
import com.farmos.mobile.data.local.relation.AssetWithAnimalDetails
import com.farmos.mobile.data.local.relation.AssetWithHistory
import com.farmos.mobile.data.sync.SyncRecorder
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow

// docs/01 §10 — hides the hybrid schema (AssetEntity + detail row) from the ViewModel layer.
class AnimalRepository @Inject constructor(
    private val assetDao: AssetDao,
    private val animalDetailsDao: AnimalDetailsDao,
    private val database: FarmDatabase,
    private val syncRecorder: SyncRecorder
) {
    fun getAll(): Flow<List<AssetWithAnimalDetails>> =
        assetDao.getActiveWithAnimalDetails(AssetType.ANIMAL)

    fun get(id: String): Flow<AssetWithAnimalDetails> = assetDao.getAnimalWithDetails(id)

    fun search(query: String): Flow<List<AssetEntity>> = assetDao.search(query)

    suspend fun insert(asset: AssetEntity, details: AnimalDetailsEntity) = database.withTransaction {
        assetDao.insert(asset)
        animalDetailsDao.insert(details)
        syncRecorder.asset(asset.id, "upsert")
    }

    suspend fun update(asset: AssetEntity, details: AnimalDetailsEntity) = database.withTransaction {
        val before = syncRecorder.assetPayload(asset.id)
        assetDao.update(asset)
        animalDetailsDao.update(details)
        syncRecorder.asset(asset.id, "upsert", before)
    }

    suspend fun softDelete(id: String) = database.withTransaction {
        val before = syncRecorder.assetPayload(id)
        assetDao.softDelete(id)
        syncRecorder.asset(id, "archive", before)
    }

    // docs/02 §6 — Butcher quick action: mark RETIRED, retain activity history.
    suspend fun setStatus(id: String, status: AssetStatus) = database.withTransaction {
        val before = syncRecorder.assetPayload(id)
        assetDao.updateStatus(id, status)
        syncRecorder.asset(id, "upsert", before)
    }

    fun getHistory(id: String): Flow<AssetWithHistory> = assetDao.getAssetWithHistory(id)
}
