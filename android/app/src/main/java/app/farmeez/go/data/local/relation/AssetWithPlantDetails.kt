package app.farmeez.go.data.local.relation

import androidx.room.Embedded
import androidx.room.Relation
import app.farmeez.go.data.local.entity.AssetEntity
import app.farmeez.go.data.local.entity.PlantDetailsEntity

// docs/01 §7 — PLANT asset + its 1:1 typed detail row.
data class AssetWithPlantDetails(
    @Embedded val asset: AssetEntity,
    @Relation(parentColumn = "id", entityColumn = "assetId") val details: PlantDetailsEntity?
)
