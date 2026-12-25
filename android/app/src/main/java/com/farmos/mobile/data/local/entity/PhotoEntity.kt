package com.farmos.mobile.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

// docs/01 §5 — photo attaches to EITHER an asset OR an activity — exactly one populated.
// Two real nullable FKs, not a polymorphic assetType+assetId pair, so cascade delete stays a DB guarantee.
@Entity(
    tableName = "photos",
    foreignKeys = [
        ForeignKey(AssetEntity::class, ["id"], ["assetId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(ActivityEntity::class, ["id"], ["activityId"], onDelete = ForeignKey.CASCADE)
    ],
    // G12b: the upload sweep filters remoteState and orders by takenAt; both columns in one
    // index so it searches the few LOCAL photos instead of scanning every photo.
    indices = [Index("assetId"), Index("activityId"), Index("remoteState", "takenAt")]
)
data class PhotoEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val assetId: String? = null,
    val activityId: String? = null,
    val localUri: String,
    val thumbnailUri: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val takenAt: Long = System.currentTimeMillis(),
    val rev: Long? = null,
    @ColumnInfo(defaultValue = "LOCAL") val remoteState: String = "LOCAL", // LOCAL|UPLOADED|REMOTE_ONLY
    val sha256: String? = null
)
