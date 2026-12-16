package app.farmeez.go.data.repository

import app.farmeez.go.data.local.dao.AssetDao
import app.farmeez.go.data.local.entity.AssetEntity
import app.farmeez.go.data.local.entity.AssetType
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow

// Cross-type asset access (Step 16 task asset picker) — the per-type repos stay the
// primary path; this only serves UI that needs every live asset in one list.
class AssetRepository @Inject constructor(
    private val assetDao: AssetDao
) {
    fun getActive(): Flow<List<AssetEntity>> = assetDao.getActive()

    // Step 17 — full name lookup (incl. non-active assets) for the activity timeline.
    fun getAll(): Flow<List<AssetEntity>> = assetDao.getAll()

    // Get assets of one type (used for the hub lists of all 8 types, including the
    // base-table-only BUILDING/INFRASTRUCTURE/LOCATION — docs/01 §1 line 99).
    fun getActiveByType(type: AssetType): Flow<List<AssetEntity>> = assetDao.getActiveByType(type)

    fun getById(id: String): Flow<AssetEntity?> = assetDao.getById(id)

    // One-shot load for the edit screen (build56).
    suspend fun getByIdOnce(id: String): AssetEntity? = assetDao.getByIdOnce(id)

    suspend fun insert(asset: AssetEntity) = assetDao.insert(asset)

    // build56 — generic asset editing (name/notes + type-specific fields).
    suspend fun update(asset: AssetEntity) = assetDao.update(asset)

    // build56 — archive action (Edit screen); soft-delete semantics.
    suspend fun archive(id: String) = assetDao.archive(id)

    // Step 19 — QR scan match (docs/02 §3): exact qrCodeId lookup for the scanner flow.
    suspend fun getByQrCode(qrCode: String): AssetEntity? = assetDao.getByQrCode(qrCode)

    // Step 24 — global search (docs/02 §13).
    fun search(query: String): Flow<List<AssetEntity>> = assetDao.search(query)
}