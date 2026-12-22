package com.farmos.mobile.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

// Pulled Hub areas (read-only cache on the phone).
@Entity(tableName = "hub_areas")
data class HubAreaEntity(
    @PrimaryKey val id: String,
    val name: String,
    val nameTh: String? = null,
    val kind: String? = null,
    val active: Boolean,
    val rev: Long
)
