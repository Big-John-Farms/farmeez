package app.farmeez.go.data.local.relation

import androidx.room.Embedded
import androidx.room.Relation
import app.farmeez.go.data.local.entity.AnimalDetailsEntity
import app.farmeez.go.data.local.entity.AssetEntity

// docs/01 §7 — ANIMAL asset + its 1:1 typed detail row.
data class AssetWithAnimalDetails(
    @Embedded val asset: AssetEntity,
    @Relation(parentColumn = "id", entityColumn = "assetId") val details: AnimalDetailsEntity?
)
