package app.farmeez.go.data.local.relation

import androidx.room.Embedded
import androidx.room.Relation
import app.farmeez.go.data.local.entity.AssetEntity
import app.farmeez.go.data.local.entity.InventoryDetailsEntity

// docs/01 §7 — INVENTORY_ITEM asset + its 1:1 typed detail row.
data class AssetWithInventoryDetails(
    @Embedded val asset: AssetEntity,
    @Relation(parentColumn = "id", entityColumn = "assetId") val details: InventoryDetailsEntity?
)
