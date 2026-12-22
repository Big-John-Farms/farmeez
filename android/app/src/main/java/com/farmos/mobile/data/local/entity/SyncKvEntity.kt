package com.farmos.mobile.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

// Sync key-value store: cursor, hub_id, device_id, hub_url, token metadata, status.
@Entity(tableName = "sync_kv")
data class SyncKvEntity(
    @PrimaryKey val key: String,
    val value: String
)
