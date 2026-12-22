package com.farmos.mobile.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

// docs/01 §3 — 1:1 typed detail row for a FIELD asset; lifecycle owned by the asset (FK CASCADE).
@Entity(
    tableName = "field_details",
    foreignKeys = [ForeignKey(AssetEntity::class, ["id"], ["assetId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("assetId", unique = true)]
)
data class FieldDetailsEntity(
    @PrimaryKey val assetId: String,
    val areaValue: Double,
    val areaUnit: String,          // "sqm" | "rai" | "ngan" | "sqwa" — see 04_Technical doc, ThaiFarmUnitConverter
    val polygonJson: String? = null // GeoJSON-style polygon; genuinely variable-shape geometry, JSON is appropriate here
)
