package app.farmeez.go.data.repository

import androidx.room.withTransaction
import app.farmeez.go.data.local.FarmDatabase
import app.farmeez.go.data.local.dao.AssetDao
import app.farmeez.go.data.local.dao.InventoryDetailsDao
import app.farmeez.go.data.local.entity.AssetEntity
import app.farmeez.go.data.local.entity.AssetType
import app.farmeez.go.data.local.entity.InventoryDetailsEntity
import app.farmeez.go.data.local.relation.AssetWithHistory
import app.farmeez.go.data.local.relation.AssetWithInventoryDetails
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow

// docs/01 §10 — hides the hybrid schema (AssetEntity + detail row) from the ViewModel layer.
class InventoryRepository @Inject constructor(
    private val assetDao: AssetDao,
    private val inventoryDetailsDao: InventoryDetailsDao,
    private val database: FarmDatabase
) {
    fun getAll(): Flow<List<AssetWithInventoryDetails>> =
        assetDao.getActiveWithInventoryDetails(AssetType.INVENTORY_ITEM)

    fun get(id: String): Flow<AssetWithInventoryDetails> = assetDao.getInventoryWithDetails(id)

    fun search(query: String): Flow<List<AssetEntity>> = assetDao.search(query)

    fun getLowStock(): Flow<List<AssetWithInventoryDetails>> = inventoryDetailsDao.getLowStockAssets()

    suspend fun consume(assetId: String, quantity: Double) =
        inventoryDetailsDao.adjustQuantity(assetId, -quantity)

    suspend fun restock(assetId: String, quantity: Double) =
        inventoryDetailsDao.adjustQuantity(assetId, quantity)

    suspend fun adjust(assetId: String, delta: Double) =
        inventoryDetailsDao.adjustQuantity(assetId, delta)

    suspend fun insert(asset: AssetEntity, details: InventoryDetailsEntity) = database.withTransaction {
        assetDao.insert(asset)
        inventoryDetailsDao.insert(details)
    }

    suspend fun update(asset: AssetEntity, details: InventoryDetailsEntity) = database.withTransaction {
        assetDao.update(asset)
        inventoryDetailsDao.update(details)
    }

    suspend fun softDelete(id: String) = assetDao.softDelete(id)

    fun getHistory(id: String): Flow<AssetWithHistory> = assetDao.getAssetWithHistory(id)
}
