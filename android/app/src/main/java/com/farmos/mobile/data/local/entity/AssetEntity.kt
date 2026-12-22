package com.farmos.mobile.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

// docs/01 §2 — single parent table for every physical thing on the farm. Every cross-cutting
// table (Activity, Photo, Document, Task, Reminder) has a real FK here — the point of resolving
// conflict #2 in Document 00. Soft delete only (isArchived), never hard delete.
@Entity(
    tableName = "assets",
    indices = [
        Index(value = ["qrCodeId"], unique = true),
        Index(value = ["type"]),
        Index(value = ["parentAssetId"]),
        Index(value = ["isArchived"])
    ],
    foreignKeys = [
        ForeignKey(
            entity = AssetEntity::class,
            parentColumns = ["id"],
            childColumns = ["parentAssetId"],
            onDelete = ForeignKey.SET_NULL
        )
    ]
)
data class AssetEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val type: AssetType,
    val name: String,
    val qrCodeId: String? = null,          // short public code e.g. "FARM-9F2C84E1"; regenerable, never the PK
    val status: AssetStatus = AssetStatus.HEALTHY,
    val parentAssetId: String? = null,      // e.g. a Plant's Field, an Animal's Location/Building
    val latitude: Double? = null,
    val longitude: Double? = null,
    val gpsAccuracyMeters: Float? = null,
    val notes: String? = null,
    val isArchived: Boolean = false,
    val isSynced: Boolean = false,          // reserved for future optional cloud sync — unused/always false in v1
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val rev: Long? = null,
    val nameTh: String? = null,
    val hubAreaId: String? = null,
    val deletedAt: Long? = null
)
