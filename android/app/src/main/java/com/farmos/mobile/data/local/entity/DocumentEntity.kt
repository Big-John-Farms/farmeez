package com.farmos.mobile.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

// docs/01 §5 — document attaches to EITHER an asset OR an activity — exactly one populated.
@Entity(
    tableName = "documents",
    foreignKeys = [
        ForeignKey(AssetEntity::class, ["id"], ["assetId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(ActivityEntity::class, ["id"], ["activityId"], onDelete = ForeignKey.CASCADE)
    ],
    indices = [Index("assetId"), Index("activityId")]
)
data class DocumentEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val assetId: String? = null,
    val activityId: String? = null,
    val filename: String,
    val storedPath: String,
    val docType: DocumentType = DocumentType.OTHER,
    val sizeBytes: Long = 0,
    val addedAt: Long = System.currentTimeMillis()
)
