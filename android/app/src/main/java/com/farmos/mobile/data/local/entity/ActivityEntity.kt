package com.farmos.mobile.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

// docs/01 §4 — activities are immutable: edits create a new row and mark the old one superseded,
// never UPDATE in place. `isSynced` reserved for future cloud sync — always false in v1; added to
// satisfy ActivityDao.getUnsynced (docs/01 §8).
@Entity(
    tableName = "activities",
    foreignKeys = [
        ForeignKey(AssetEntity::class, ["id"], ["assetId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(WorkerEntity::class, ["id"], ["workerId"], onDelete = ForeignKey.SET_NULL)
    ],
    indices = [Index("assetId"), Index("workerId"), Index("startedAt"), Index("supersedesActivityId")]
)
data class ActivityEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val assetId: String,                  // primary related asset — required
    val activityType: ActivityType,
    val workerId: String? = null,
    val startedAt: Long = System.currentTimeMillis(),
    val finishedAt: Long? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val notes: String? = null,
    val supersedesActivityId: String? = null,  // audit chain — editing creates a new row pointing back
    val isSuperseded: Boolean = false,
    val isSynced: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val rev: Long? = null,
    val createdByUserId: String? = null
)
