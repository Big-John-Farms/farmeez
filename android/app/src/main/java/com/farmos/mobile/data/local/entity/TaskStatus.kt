package com.farmos.mobile.data.local.entity

// docs/01 §1 — task lifecycle; CANCELLED is the soft-delete equivalent for tasks.
enum class TaskStatus { OPEN, IN_PROGRESS, COMPLETED, CANCELLED }
