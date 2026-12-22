package com.farmos.mobile.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

// Pulled Hub users (brief: id, display name, role, rev; never passwords/PINs).
@Entity(tableName = "hub_users")
data class HubUserEntity(
    @PrimaryKey val id: String,
    val displayName: String,
    val role: String,
    val rev: Long,
    val nickname: String? = null
)
