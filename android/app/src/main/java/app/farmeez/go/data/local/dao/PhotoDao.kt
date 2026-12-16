package app.farmeez.go.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import app.farmeez.go.data.local.entity.PhotoEntity
import kotlinx.coroutines.flow.Flow

// docs/01 §8 — no delete in v1 (soft-delete-only rule; entity FKs already cascade from asset/activity).
@Dao
interface PhotoDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insert(photo: PhotoEntity)
    @Query("SELECT * FROM photos WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): PhotoEntity?
    @Query("SELECT * FROM photos WHERE assetId = :assetId ORDER BY takenAt DESC")
    fun getByAsset(assetId: String): Flow<List<PhotoEntity>>
    @Query("SELECT * FROM photos WHERE activityId = :activityId ORDER BY takenAt DESC")
    fun getByActivity(activityId: String): Flow<List<PhotoEntity>>
}
