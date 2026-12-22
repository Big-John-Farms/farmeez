package com.farmos.mobile.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

// docs/01 §3 — 1:1 typed detail row for an ANIMAL asset; lifecycle owned by the asset (FK CASCADE).
@Entity(
    tableName = "animal_details",
    foreignKeys = [ForeignKey(AssetEntity::class, ["id"], ["assetId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("assetId", unique = true)]
)
data class AnimalDetailsEntity(
    @PrimaryKey val assetId: String,
    val species: String,
    val breed: String? = null,
    val isGroup: Boolean = false,
    val groupCount: Int = 1,
    val birthDate: Long? = null,
    val purchaseDate: Long? = null,
    val weightKg: Double? = null,
    val health: String? = null,
    val expectedBirthDate: Long? = null,
    val expectedButcherDate: Long? = null,
    val careScheduleEn: String? = null,
    val careScheduleTh: String? = null
)
