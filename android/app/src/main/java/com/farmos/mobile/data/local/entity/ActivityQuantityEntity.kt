package com.farmos.mobile.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

// docs/01 §4 — multiple typed measurements per activity (harvest weight AND count, etc.) —
// Gemini's QuantityEntity idea, generalized to Activity.
@Entity(
    tableName = "activity_quantities",
    foreignKeys = [ForeignKey(ActivityEntity::class, ["id"], ["activityId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("activityId")]
)
data class ActivityQuantityEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val activityId: String,
    val measure: String,   // "WEIGHT" | "AREA" | "VOLUME" | "COUNT"
    val value: Double,
    val unit: String
)
