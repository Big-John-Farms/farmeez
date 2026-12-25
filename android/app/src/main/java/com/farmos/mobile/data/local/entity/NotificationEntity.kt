package com.farmos.mobile.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

// docs/01 §5 — locally generated notifications (in-app + status bar via WorkManager).
@Entity(
    tableName = "notifications",
    // G12b: the dedupe check filters type + relatedAssetId on every notification write.
    indices = [Index("createdAt"), Index("isRead"), Index("type", "relatedAssetId")]
)
data class NotificationEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val title: String,
    val body: String,
    val type: NotificationType,
    val isRead: Boolean = false,
    val relatedAssetId: String? = null,
    val relatedTaskId: String? = null,
    val createdAt: Long = System.currentTimeMillis()
)
