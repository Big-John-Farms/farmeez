package com.farmos.mobile.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

// docs/01 §6 — immutable audit trail of business-record changes.
@Entity(tableName = "audit_log", indices = [Index("tableName"), Index("recordId"), Index("timestamp")])
data class AuditLogEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val tableName: String,
    val recordId: String,
    val action: AuditAction,
    val beforeJson: String? = null,
    val afterJson: String? = null,
    val workerId: String? = null,
    val timestamp: Long = System.currentTimeMillis()
)
