package app.farmeez.go.data.repository

import androidx.room.withTransaction
import app.farmeez.go.data.local.FarmDatabase
import app.farmeez.go.data.local.dao.AssetDao
import app.farmeez.go.data.local.dao.EquipmentDetailsDao
import app.farmeez.go.data.local.entity.AssetEntity
import app.farmeez.go.data.local.entity.AssetType
import app.farmeez.go.data.local.entity.EquipmentDetailsEntity
import app.farmeez.go.data.local.relation.AssetWithEquipmentDetails
import app.farmeez.go.data.local.relation.AssetWithHistory
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow

// docs/01 §10 — hides the hybrid schema (AssetEntity + detail row) from the ViewModel layer.
class EquipmentRepository @Inject constructor(
    private val assetDao: AssetDao,
    private val equipmentDetailsDao: EquipmentDetailsDao,
    private val database: FarmDatabase
) {
    fun getAll(): Flow<List<AssetWithEquipmentDetails>> =
        assetDao.getActiveWithEquipmentDetails(AssetType.EQUIPMENT)

    fun get(id: String): Flow<AssetWithEquipmentDetails> = assetDao.getEquipmentWithDetails(id)

    fun search(query: String): Flow<List<AssetEntity>> = assetDao.search(query)

    suspend fun insert(asset: AssetEntity, details: EquipmentDetailsEntity) = database.withTransaction {
        assetDao.insert(asset)
        equipmentDetailsDao.insert(details)
    }

    suspend fun update(asset: AssetEntity, details: EquipmentDetailsEntity) = database.withTransaction {
        assetDao.update(asset)
        equipmentDetailsDao.update(details)
    }

    suspend fun softDelete(id: String) = assetDao.softDelete(id)

    // docs/02 §7 — Service quick action: add running hours and set nextServiceDate.
    suspend fun recordService(assetId: String, hours: Double, nextServiceDate: Long?) =
        equipmentDetailsDao.recordService(assetId, hours, nextServiceDate)

    fun getHistory(id: String): Flow<AssetWithHistory> = assetDao.getAssetWithHistory(id)
}
