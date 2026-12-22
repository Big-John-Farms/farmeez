package com.farmos.mobile.data.local.relation

import androidx.room.Embedded
import androidx.room.Relation
import com.farmos.mobile.data.local.entity.AnimalDetailsEntity
import com.farmos.mobile.data.local.entity.AssetEntity

// docs/01 §7 — ANIMAL asset + its 1:1 typed detail row.
data class AssetWithAnimalDetails(
    @Embedded val asset: AssetEntity,
    @Relation(parentColumn = "id", entityColumn = "assetId") val details: AnimalDetailsEntity?
)
