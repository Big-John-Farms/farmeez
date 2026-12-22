package com.farmos.mobile.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.farmos.mobile.data.local.entity.DocumentEntity
import kotlinx.coroutines.flow.Flow

// docs/01 §8 — no delete in v1 (soft-delete-only rule; entity FKs already cascade from asset/activity).
@Dao
interface DocumentDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insert(document: DocumentEntity)
    @Query("SELECT * FROM documents WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): DocumentEntity?
    @Query("SELECT * FROM documents WHERE assetId = :assetId ORDER BY addedAt DESC")
    fun getByAsset(assetId: String): Flow<List<DocumentEntity>>
    @Query("SELECT * FROM documents WHERE activityId = :activityId ORDER BY addedAt DESC")
    fun getByActivity(activityId: String): Flow<List<DocumentEntity>>
}
