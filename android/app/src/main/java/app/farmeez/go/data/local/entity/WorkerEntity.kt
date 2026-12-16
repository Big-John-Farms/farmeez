package app.farmeez.go.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.util.UUID

// docs/01 §5 — farm labour/helpers; soft-deactivate via `active` (no isArchived column).
// build63 — richer worker record (owner QA): photo (app-private path), personal data notes,
// pay structure (payType code + rate in THB). All nullable → additive, no rewrite on upgrade.
@Entity(tableName = "workers")
data class WorkerEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val name: String,
    val phone: String? = null,
    val role: String? = null,
    val active: Boolean = true,
    val photo: String? = null,
    val personalData: String? = null,
    val payType: String? = null,
    val payRate: Double? = null
)
