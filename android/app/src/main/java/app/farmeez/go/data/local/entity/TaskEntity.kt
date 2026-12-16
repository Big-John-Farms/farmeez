package app.farmeez.go.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

// docs/01 §5 — tasks; lifecycle via status (CANCELLED/COMPLETED) — no isArchived column.
@Entity(
    tableName = "tasks",
    foreignKeys = [
        ForeignKey(AssetEntity::class, ["id"], ["assetId"], onDelete = ForeignKey.SET_NULL),
        ForeignKey(WorkerEntity::class, ["id"], ["assignedWorkerId"], onDelete = ForeignKey.SET_NULL)
    ],
    indices = [Index("assetId"), Index("assignedWorkerId"), Index("dueDate"), Index("status")]
)
data class TaskEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val title: String,
    val description: String? = null,
    val assetId: String? = null,
    val priority: TaskPriority = TaskPriority.NORMAL,
    val status: TaskStatus = TaskStatus.OPEN,
    val assignedWorkerId: String? = null,
    val dueDate: Long? = null,
    val reminderDate: Long? = null,
    val completedAt: Long? = null,
    val completedByWorkerId: String? = null,
    val notes: String? = null
)
