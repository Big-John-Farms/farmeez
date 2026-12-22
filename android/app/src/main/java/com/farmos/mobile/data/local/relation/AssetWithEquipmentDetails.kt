package com.farmos.mobile.data.local.relation

import androidx.room.Embedded
import androidx.room.Relation
import com.farmos.mobile.data.local.entity.AssetEntity
import com.farmos.mobile.data.local.entity.EquipmentDetailsEntity

// docs/01 §7 — EQUIPMENT asset + its 1:1 typed detail row.
data class AssetWithEquipmentDetails(
    @Embedded val asset: AssetEntity,
    @Relation(parentColumn = "id", entityColumn = "assetId") val details: EquipmentDetailsEntity?
)
