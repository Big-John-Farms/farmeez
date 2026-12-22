package com.farmos.mobile.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.farmos.mobile.data.local.entity.FieldDetailsEntity

// docs/01 §8 — child row owned by its AssetEntity; lifecycle (incl. delete) is the asset's.
@Dao
interface FieldDetailsDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insert(details: FieldDetailsEntity)
    @Update suspend fun update(details: FieldDetailsEntity)
    @Query("SELECT * FROM field_details WHERE assetId = :assetId LIMIT 1")
    suspend fun getById(assetId: String): FieldDetailsEntity?
}
