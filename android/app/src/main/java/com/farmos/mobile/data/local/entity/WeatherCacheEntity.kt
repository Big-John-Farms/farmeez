package com.farmos.mobile.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

// docs/01 §6 — raw cached API response; fine as JSON, it's an external cache, not queried business data.
@Entity(
    tableName = "weather_cache",
    // G12b: newest-cache lookup and the expiry prune both go by fetchedAt.
    indices = [Index("fetchedAt")]
)
data class WeatherCacheEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val latitude: Double,
    val longitude: Double,
    val fetchedAt: Long,
    val expiresAt: Long,
    val payloadJson: String
)
