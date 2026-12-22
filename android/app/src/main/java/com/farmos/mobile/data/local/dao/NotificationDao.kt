package com.farmos.mobile.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.farmos.mobile.data.local.entity.NotificationEntity
import com.farmos.mobile.data.local.entity.NotificationType
import kotlinx.coroutines.flow.Flow

// docs/01 §8 — locally generated notifications, newest first.
@Dao
interface NotificationDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insert(notification: NotificationEntity)
    @Update suspend fun update(notification: NotificationEntity)
    @Query("SELECT * FROM notifications ORDER BY createdAt DESC")
    fun getAll(): Flow<List<NotificationEntity>>
    @Query("SELECT * FROM notifications WHERE isRead = 0 ORDER BY createdAt DESC")
    fun getUnread(): Flow<List<NotificationEntity>>
    @Query("UPDATE notifications SET isRead = 1 WHERE id = :id")
    suspend fun markRead(id: String)
    @Query("UPDATE notifications SET isRead = 1 WHERE isRead = 0")
    suspend fun markAllRead()

    // docs/02 §12 — per-day dedup key for the WorkManager periodic check (same type + same
    // related entity posted today = skip, so the 15-min worker never spams).
    @Query(
        "SELECT COUNT(*) FROM notifications WHERE type = :type " +
            "AND ((relatedAssetId IS NULL AND :assetId IS NULL) OR relatedAssetId = :assetId) " +
            "AND ((relatedTaskId IS NULL AND :taskId IS NULL) OR relatedTaskId = :taskId) " +
            "AND createdAt >= :since"
    )
    suspend fun countRecent(type: NotificationType, assetId: String?, taskId: String?, since: Long): Int

    // docs/02 §12 — atomic dedup: check + insert in one Room transaction so two workers
    // firing at the same moment (initial check + periodic first run) can't both insert.
    // Room serializes @Transaction calls per database, closing the check-then-insert race.
    @Transaction
    suspend fun insertIfNotPostedToday(notification: NotificationEntity, since: Long): Boolean {
        val recent = countRecent(
            notification.type,
            notification.relatedAssetId,
            notification.relatedTaskId,
            since
        )
        if (recent > 0) return false
        insert(notification)
        return true
    }
}
