package com.farmos.mobile.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

// docs/01 §4 — inventory consumed by an activity — real join table, not a JSON blob.
@Entity(
    tableName = "activity_inventory_usage",
    foreignKeys = [
        ForeignKey(ActivityEntity::class, ["id"], ["activityId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(AssetEntity::class, ["id"], ["inventoryAssetId"], onDelete = ForeignKey.RESTRICT)
    ],
    indices = [Index("activityId"), Index("inventoryAssetId")]
)
data class ActivityInventoryUsageEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val activityId: String,
    val inventoryAssetId: String,
    val quantityUsed: Double,
    // build49 — round-2 owner feedback: "quantity used should be quantified (kg, mg, ml, L,
    // piece, etc.)". Defaults to the inventory item's unit at entry time, persisted for history.
    val unit: String = ""
)
