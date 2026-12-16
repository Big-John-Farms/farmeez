package app.farmeez.go.data.local.relation

import androidx.room.Embedded
import androidx.room.Relation
import app.farmeez.go.data.local.entity.ActivityEntity
import app.farmeez.go.data.local.entity.ActivityInventoryUsageEntity
import app.farmeez.go.data.local.entity.ActivityQuantityEntity
import app.farmeez.go.data.local.entity.PhotoEntity

// docs/01 §7 — an activity with everything it touched: photos, typed measurements, inventory used.
data class ActivityWithDetails(
    @Embedded val activity: ActivityEntity,
    @Relation(parentColumn = "id", entityColumn = "activityId") val photos: List<PhotoEntity>,
    @Relation(parentColumn = "id", entityColumn = "activityId") val quantities: List<ActivityQuantityEntity>,
    @Relation(parentColumn = "id", entityColumn = "activityId") val inventoryUsed: List<ActivityInventoryUsageEntity>
)
