package app.farmeez.go.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

// docs/01 §5 — photo attaches to EITHER an asset OR an activity — exactly one populated.
// Two real nullable FKs, not a polymorphic assetType+assetId pair, so cascade delete stays a DB guarantee.
@Entity(
    tableName = "photos",
    foreignKeys = [
        ForeignKey(AssetEntity::class, ["id"], ["assetId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(ActivityEntity::class, ["id"], ["activityId"], onDelete = ForeignKey.CASCADE)
    ],
    indices = [Index("assetId"), Index("activityId")]
)
data class PhotoEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val assetId: String? = null,
    val activityId: String? = null,
    val localUri: String,
    val thumbnailUri: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val takenAt: Long = System.currentTimeMillis()
)
