package com.farmos.mobile.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey

// docs/01 §4 — M:N Activity<->Asset join (resolves conflict #9: ERD claims M:N, LogEntity only 1:N).
@Entity(
    tableName = "activity_related_assets",
    primaryKeys = ["activityId", "assetId"],
    foreignKeys = [
        ForeignKey(ActivityEntity::class, ["id"], ["activityId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(AssetEntity::class, ["id"], ["assetId"], onDelete = ForeignKey.CASCADE)
    ]
)
data class ActivityRelatedAssetEntity(val activityId: String, val assetId: String)
