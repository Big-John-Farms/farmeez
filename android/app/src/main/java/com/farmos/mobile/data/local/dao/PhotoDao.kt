package com.farmos.mobile.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.farmos.mobile.data.local.entity.PhotoEntity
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

    @Query("SELECT * FROM photos WHERE activityId = :activityId")
    suspend fun getListForActivity(activityId: String): List<PhotoEntity>

    @Query("DELETE FROM photos WHERE activityId = :activityId")
    suspend fun deleteByActivityId(activityId: String)

    @Query("SELECT * FROM photos ORDER BY takenAt ASC")
    suspend fun getAllOnce(): List<PhotoEntity>

    @Query("SELECT * FROM photos WHERE remoteState = 'LOCAL' AND localUri != '' ORDER BY takenAt ASC")
    suspend fun getLocalUnuploaded(): List<PhotoEntity>

    @Query("SELECT COUNT(*) FROM photos WHERE rev IS NULL")
    suspend fun countUnsynced(): Int
    @Query("SELECT COUNT(*) FROM photos WHERE rev IS NULL")
    fun countUnsyncedFlow(): Flow<Int>

    @Query("SELECT COUNT(*) FROM photos")
    fun countAllFlow(): Flow<Int>

    @Query("UPDATE photos SET remoteState = 'UPLOADED', sha256 = :sha256 WHERE id = :id")
    suspend fun markUploaded(id: String, sha256: String)

    @Query("UPDATE photos SET rev = NULL")
    suspend fun clearRevs()

    @Query("UPDATE photos SET remoteState = 'LOCAL', sha256 = NULL WHERE remoteState = 'UPLOADED'")
    suspend fun reofferUploaded()
}
