package app.farmeez.go.data.repository

import androidx.room.withTransaction
import app.farmeez.go.data.local.FarmDatabase
import app.farmeez.go.data.local.dao.AssetDao
import app.farmeez.go.data.local.dao.PlantDetailsDao
import app.farmeez.go.data.local.entity.AssetEntity
import app.farmeez.go.data.local.entity.AssetType
import app.farmeez.go.data.local.entity.PlantDetailsEntity
import app.farmeez.go.data.local.relation.AssetWithHistory
import app.farmeez.go.data.local.relation.AssetWithPlantDetails
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow

// docs/01 §10 — hides the hybrid schema (AssetEntity + detail row) from the ViewModel layer.
class PlantRepository @Inject constructor(
    private val assetDao: AssetDao,
    private val plantDetailsDao: PlantDetailsDao,
    private val database: FarmDatabase
) {
    fun getAll(): Flow<List<AssetWithPlantDetails>> =
        assetDao.getActiveWithPlantDetails(AssetType.PLANT)

    fun get(id: String): Flow<AssetWithPlantDetails> = assetDao.getPlantWithDetails(id)

    fun search(query: String): Flow<List<AssetEntity>> = assetDao.search(query)

    suspend fun insert(asset: AssetEntity, details: PlantDetailsEntity) = database.withTransaction {
        assetDao.insert(asset)
        plantDetailsDao.insert(details)
    }

    suspend fun update(asset: AssetEntity, details: PlantDetailsEntity) = database.withTransaction {
        assetDao.update(asset)
        plantDetailsDao.update(details)
    }

    suspend fun softDelete(id: String) = assetDao.softDelete(id)

    fun getHistory(id: String): Flow<AssetWithHistory> = assetDao.getAssetWithHistory(id)
}
