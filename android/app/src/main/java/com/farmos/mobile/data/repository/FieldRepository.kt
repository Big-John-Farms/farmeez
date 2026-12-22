package com.farmos.mobile.data.repository

import androidx.room.withTransaction
import com.farmos.mobile.data.local.FarmDatabase
import com.farmos.mobile.data.local.dao.AssetDao
import com.farmos.mobile.data.local.dao.FieldDetailsDao
import com.farmos.mobile.data.local.entity.AssetEntity
import com.farmos.mobile.data.local.entity.AssetType
import com.farmos.mobile.data.local.entity.FieldDetailsEntity
import com.farmos.mobile.data.local.relation.AssetWithFieldDetails
import com.farmos.mobile.data.local.relation.AssetWithHistory
import com.farmos.mobile.data.sync.SyncRecorder
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow

// docs/01 §10 — hides the hybrid schema (AssetEntity + detail row) from the ViewModel layer.
class FieldRepository @Inject constructor(
    private val assetDao: AssetDao,
    private val fieldDetailsDao: FieldDetailsDao,
    private val database: FarmDatabase,
    private val syncRecorder: SyncRecorder
) {
    fun getAll(): Flow<List<AssetWithFieldDetails>> =
        assetDao.getActiveWithFieldDetails(AssetType.FIELD)

    fun get(id: String): Flow<AssetWithFieldDetails> = assetDao.getFieldWithDetails(id)

    fun search(query: String): Flow<List<AssetEntity>> = assetDao.search(query)

    suspend fun insert(asset: AssetEntity, details: FieldDetailsEntity) = database.withTransaction {
        assetDao.insert(asset)
        fieldDetailsDao.insert(details)
        syncRecorder.asset(asset.id, "upsert")
    }

    suspend fun update(asset: AssetEntity, details: FieldDetailsEntity) = database.withTransaction {
        val before = syncRecorder.assetPayload(asset.id)
        assetDao.update(asset)
        fieldDetailsDao.update(details)
        syncRecorder.asset(asset.id, "upsert", before)
    }

    suspend fun softDelete(id: String) = database.withTransaction {
        val before = syncRecorder.assetPayload(id)
        assetDao.softDelete(id)
        syncRecorder.asset(id, "archive", before)
    }

    fun getHistory(id: String): Flow<AssetWithHistory> = assetDao.getAssetWithHistory(id)
}
