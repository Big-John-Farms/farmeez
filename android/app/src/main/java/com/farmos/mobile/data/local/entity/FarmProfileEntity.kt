package com.farmos.mobile.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

// docs/01 §6 — single-row table (v1 is one farm). Multi-farm remains a Future Module (Doc 06)
// without a schema change — just start allowing >1 row and add a farmId FK to AssetEntity later.
@Entity(tableName = "farm_profile")
data class FarmProfileEntity(
    @PrimaryKey val id: Int = 1,
    val name: String,
    val ownerName: String,
    val phone: String? = null,
    val email: String? = null,
    val address: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)
