package com.farmos.mobile.data.repository

import androidx.room.withTransaction
import com.farmos.mobile.data.local.FarmDatabase
import com.farmos.mobile.data.local.dao.AssetDao
import com.farmos.mobile.data.local.dao.EquipmentDetailsDao
import com.farmos.mobile.data.local.entity.AssetEntity
import com.farmos.mobile.data.local.entity.AssetType
import com.farmos.mobile.data.local.entity.EquipmentDetailsEntity
import com.farmos.mobile.data.local.relation.AssetWithEquipmentDetails
import com.farmos.mobile.data.local.relation.AssetWithHistory
import com.farmos.mobile.data.sync.SyncRecorder
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow

// docs/01 §10 — hides the hybrid schema (AssetEntity + detail row) from the ViewModel layer.
class EquipmentRepository @Inject constructor(
    private val assetDao: AssetDao,
    private val equipmentDetailsDao: EquipmentDetailsDao,
    private val database: FarmDatabase,
    private val syncRecorder: SyncRecorder
) {
    fun getAll(): Flow<List<AssetWithEquipmentDetails>> =
        assetDao.getActiveWithEquipmentDetails(AssetType.EQUIPMENT)

    fun get(id: String): Flow<AssetWithEquipmentDetails> = assetDao.getEquipmentWithDetails(id)

    fun search(query: String): Flow<List<AssetEntity>> = assetDao.search(query)

    suspend fun insert(asset: AssetEntity, details: EquipmentDetailsEntity) = database.withTransaction {
        assetDao.insert(asset)
        equipmentDetailsDao.insert(details)
        syncRecorder.asset(asset.id, "upsert")
    }

    suspend fun update(asset: AssetEntity, details: EquipmentDetailsEntity) = database.withTransaction {
        val before = syncRecorder.assetPayload(asset.id)
        assetDao.update(asset)
        equipmentDetailsDao.update(details)
        syncRecorder.asset(asset.id, "upsert", before)
    }

    suspend fun softDelete(id: String) = database.withTransaction {
        val before = syncRecorder.assetPayload(id)
        assetDao.softDelete(id)
        syncRecorder.asset(id, "archive", before)
    }

    // docs/02 §7 — Service quick action: add running hours and set nextServiceDate.
    suspend fun recordService(assetId: String, hours: Double, nextServiceDate: Long?) = database.withTransaction {
        val before = syncRecorder.assetPayload(assetId)
        equipmentDetailsDao.recordService(assetId, hours, nextServiceDate)
        syncRecorder.asset(assetId, "upsert", before)
    }

    fun getHistory(id: String): Flow<AssetWithHistory> = assetDao.getAssetWithHistory(id)
}
