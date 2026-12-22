package com.farmos.mobile.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

// docs/01 §3 — 1:1 typed detail row for a PLANT asset; lifecycle owned by the asset (FK CASCADE).
@Entity(
    tableName = "plant_details",
    foreignKeys = [ForeignKey(AssetEntity::class, ["id"], ["assetId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("assetId", unique = true)]
)
data class PlantDetailsEntity(
    @PrimaryKey val assetId: String,
    val species: String,
    val variety: String? = null,
    val plantDate: Long? = null,
    val expectedHarvestDate: Long? = null,
    val lastHarvestDate: Long? = null,
    val health: String? = null,
    val yieldTotal: Double = 0.0,
    val yieldUnit: String? = null,
    val careScheduleEn: String? = null,
    val careScheduleTh: String? = null
)
