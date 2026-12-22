package com.farmos.mobile.data.repository

import androidx.room.withTransaction
import com.farmos.mobile.data.local.FarmDatabase
import com.farmos.mobile.data.local.dao.AssetDao
import com.farmos.mobile.data.local.dao.InventoryDetailsDao
import com.farmos.mobile.data.local.entity.AssetEntity
import com.farmos.mobile.data.local.entity.AssetType
import com.farmos.mobile.data.local.entity.InventoryDetailsEntity
import com.farmos.mobile.data.local.relation.AssetWithHistory
import com.farmos.mobile.data.local.relation.AssetWithInventoryDetails
import com.farmos.mobile.data.sync.SyncRecorder
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow

// docs/01 §10 — hides the hybrid schema (AssetEntity + detail row) from the ViewModel layer.
class InventoryRepository @Inject constructor(
    private val assetDao: AssetDao,
    private val inventoryDetailsDao: InventoryDetailsDao,
    private val database: FarmDatabase,
    private val syncRecorder: SyncRecorder
) {
    fun getAll(): Flow<List<AssetWithInventoryDetails>> =
        assetDao.getActiveWithInventoryDetails(AssetType.INVENTORY_ITEM)

    fun get(id: String): Flow<AssetWithInventoryDetails> = assetDao.getInventoryWithDetails(id)

    fun search(query: String): Flow<List<AssetEntity>> = assetDao.search(query)

    fun getLowStock(): Flow<List<AssetWithInventoryDetails>> = inventoryDetailsDao.getLowStockAssets()

    private suspend fun adjustAndRecord(assetId: String, delta: Double) = database.withTransaction {
        val before = syncRecorder.assetPayload(assetId)
        inventoryDetailsDao.adjustQuantity(assetId, delta)
        syncRecorder.asset(assetId, "upsert", before)
    }

    suspend fun consume(assetId: String, quantity: Double) = adjustAndRecord(assetId, -quantity)

    suspend fun restock(assetId: String, quantity: Double) = adjustAndRecord(assetId, quantity)

    suspend fun adjust(assetId: String, delta: Double) = adjustAndRecord(assetId, delta)

    suspend fun insert(asset: AssetEntity, details: InventoryDetailsEntity) = database.withTransaction {
        assetDao.insert(asset)
        inventoryDetailsDao.insert(details)
        syncRecorder.asset(asset.id, "upsert")
    }

    suspend fun update(asset: AssetEntity, details: InventoryDetailsEntity) = database.withTransaction {
        val before = syncRecorder.assetPayload(asset.id)
        assetDao.update(asset)
        inventoryDetailsDao.update(details)
        syncRecorder.asset(asset.id, "upsert", before)
    }

    suspend fun softDelete(id: String) = database.withTransaction {
        val before = syncRecorder.assetPayload(id)
        assetDao.softDelete(id)
        syncRecorder.asset(id, "archive", before)
    }

    fun getHistory(id: String): Flow<AssetWithHistory> = assetDao.getAssetWithHistory(id)
}
