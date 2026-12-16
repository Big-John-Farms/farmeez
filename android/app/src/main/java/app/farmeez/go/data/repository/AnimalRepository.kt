package app.farmeez.go.data.repository

import androidx.room.withTransaction
import app.farmeez.go.data.local.FarmDatabase
import app.farmeez.go.data.local.dao.AnimalDetailsDao
import app.farmeez.go.data.local.dao.AssetDao
import app.farmeez.go.data.local.entity.AnimalDetailsEntity
import app.farmeez.go.data.local.entity.AssetEntity
import app.farmeez.go.data.local.entity.AssetStatus
import app.farmeez.go.data.local.entity.AssetType
import app.farmeez.go.data.local.relation.AssetWithAnimalDetails
import app.farmeez.go.data.local.relation.AssetWithHistory
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow

// docs/01 §10 — hides the hybrid schema (AssetEntity + detail row) from the ViewModel layer.
class AnimalRepository @Inject constructor(
    private val assetDao: AssetDao,
    private val animalDetailsDao: AnimalDetailsDao,
    private val database: FarmDatabase
) {
    fun getAll(): Flow<List<AssetWithAnimalDetails>> =
        assetDao.getActiveWithAnimalDetails(AssetType.ANIMAL)

    fun get(id: String): Flow<AssetWithAnimalDetails> = assetDao.getAnimalWithDetails(id)

    fun search(query: String): Flow<List<AssetEntity>> = assetDao.search(query)

    suspend fun insert(asset: AssetEntity, details: AnimalDetailsEntity) = database.withTransaction {
        assetDao.insert(asset)
        animalDetailsDao.insert(details)
    }

    suspend fun update(asset: AssetEntity, details: AnimalDetailsEntity) = database.withTransaction {
        assetDao.update(asset)
        animalDetailsDao.update(details)
    }

    suspend fun softDelete(id: String) = assetDao.softDelete(id)

    // docs/02 §6 — Butcher quick action: mark RETIRED, retain activity history.
    suspend fun setStatus(id: String, status: AssetStatus) = assetDao.updateStatus(id, status)

    fun getHistory(id: String): Flow<AssetWithHistory> = assetDao.getAssetWithHistory(id)
}
