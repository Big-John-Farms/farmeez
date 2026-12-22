package com.farmos.mobile.data.local.entity

// docs/01 §1 — audit log action for the immutable audit trail.
enum class AuditAction { CREATE, UPDATE, DELETE, RESTORE }
