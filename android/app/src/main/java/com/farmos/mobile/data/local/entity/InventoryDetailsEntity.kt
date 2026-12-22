package com.farmos.mobile.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

// docs/01 §3 — 1:1 typed detail row for an INVENTORY_ITEM asset; lifecycle owned by the asset (FK CASCADE).
@Entity(
    tableName = "inventory_details",
    foreignKeys = [ForeignKey(AssetEntity::class, ["id"], ["assetId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("assetId", unique = true)]
)
data class InventoryDetailsEntity(
    @PrimaryKey val assetId: String,
    val category: String,
    val quantity: Double,
    val unit: String,
    val minimumStock: Double = 0.0,
    val supplier: String? = null,
    val unitCost: Double? = null,
    val expiryDate: Long? = null
)
