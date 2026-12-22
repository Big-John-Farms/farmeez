package com.farmos.mobile.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

// docs/01 §5 — recurring or one-off reminders feeding the notification pipeline.
@Entity(
    tableName = "reminders",
    foreignKeys = [ForeignKey(AssetEntity::class, ["id"], ["assetId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("assetId"), Index("dueDate")]
)
data class ReminderEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val type: ReminderType,
    val assetId: String? = null,
    val dueDate: Long,
    val repeatRuleDays: Int? = null,   // null = one-off
    val isCompleted: Boolean = false
)
