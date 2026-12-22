package com.farmos.mobile.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

// docs/01 sync v5 (plan 5.6) — local outbox; written in the same transaction as the change.
@Entity(
    tableName = "sync_outbox",
    indices = [
        Index(value = ["state", "createdAt"], name = "index_sync_outbox_state_createdAt"),
        Index(value = ["entity", "entityId"], name = "index_sync_outbox_entity_entityId")
    ]
)
data class SyncOutboxEntity(
    @PrimaryKey val opId: String,
    val entity: String,
    val entityId: String,
    val action: String,
    val payloadJson: String,
    @ColumnInfo(defaultValue = "[]") val changedJson: String = "[]",
    val baseRev: Long? = null,
    val createdAt: Long,
    @ColumnInfo(defaultValue = "0") val attempts: Int = 0,
    @ColumnInfo(defaultValue = "0") val lastTriedAt: Long = 0L,
    val lastError: String? = null,
    @ColumnInfo(defaultValue = "PENDING") val state: String = "PENDING" // PENDING|SENT|FAILED
)
