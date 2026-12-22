package com.farmos.mobile.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.farmos.mobile.data.local.entity.ReminderEntity
import kotlinx.coroutines.flow.Flow

// docs/01 §8 — feeds the notification pipeline (WorkManager step 20).
@Dao
interface ReminderDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insert(reminder: ReminderEntity)
    @Update suspend fun update(reminder: ReminderEntity)
    @Query("SELECT * FROM reminders WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ReminderEntity?
    @Query("SELECT * FROM reminders WHERE dueDate >= :now ORDER BY dueDate ASC")
    fun getUpcoming(now: Long = System.currentTimeMillis()): Flow<List<ReminderEntity>>
    @Query("SELECT * FROM reminders WHERE assetId = :assetId ORDER BY dueDate ASC")
    fun getByAsset(assetId: String): Flow<List<ReminderEntity>>
    @Query("UPDATE reminders SET isCompleted = 1 WHERE id = :id")
    suspend fun markCompleted(id: String)
}
