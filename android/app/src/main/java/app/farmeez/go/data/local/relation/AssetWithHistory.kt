package app.farmeez.go.data.local.relation

import androidx.room.Embedded
import androidx.room.Relation
import app.farmeez.go.data.local.entity.ActivityEntity
import app.farmeez.go.data.local.entity.AssetEntity
import app.farmeez.go.data.local.entity.DocumentEntity
import app.farmeez.go.data.local.entity.PhotoEntity

// docs/01 §7 — an asset with its full history: activities, photos, documents.
data class AssetWithHistory(
    @Embedded val asset: AssetEntity,
    @Relation(parentColumn = "id", entityColumn = "assetId") val activities: List<ActivityEntity>,
    @Relation(parentColumn = "id", entityColumn = "assetId") val photos: List<PhotoEntity>,
    @Relation(parentColumn = "id", entityColumn = "assetId") val documents: List<DocumentEntity>
)
