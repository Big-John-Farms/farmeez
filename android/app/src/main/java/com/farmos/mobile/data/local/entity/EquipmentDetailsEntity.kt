package com.farmos.mobile.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

// docs/01 §3 — 1:1 typed detail row for an EQUIPMENT asset; lifecycle owned by the asset (FK CASCADE).
@Entity(
    tableName = "equipment_details",
    foreignKeys = [ForeignKey(AssetEntity::class, ["id"], ["assetId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("assetId", unique = true)]
)
data class EquipmentDetailsEntity(
    @PrimaryKey val assetId: String,
    val equipmentType: String,
    val brand: String? = null,
    val model: String? = null,
    val serial: String? = null,
    val purchaseDate: Long? = null,
    val runningHours: Double = 0.0,
    val fuelType: String? = null,
    val serviceIntervalDays: Int? = null,
    val serviceIntervalHours: Int? = null,
    val nextServiceDate: Long? = null
)
