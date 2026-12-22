package com.farmos.mobile.data.local.entity

import androidx.room.Entity

/**
 * Generic row store for entities contributed by optional extensions
 * (extension-synced records and local upload queues). Core never interprets
 * the JSON payload; extension code reads and writes rows for its own entity
 * names, and pulled Hub rows are stored through the sync row hook.
 */
@Entity(tableName = "ext_rows", primaryKeys = ["entity", "id"])
data class ExtRowEntity(
    val entity: String,
    val id: String,
    val dataJson: String,
    val rev: Long? = null,
    val state: String = "LOCAL",
    val updatedAt: Long = 0L
)
