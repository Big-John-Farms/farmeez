package com.farmos.mobile.data.local.entity

// docs/01 §1 — notification category; maps 1:1 from ReminderType plus system alerts.
// build61 adds TASK_UPCOMING (3-day lookahead, all workers) and BIRTH_EXPECTED/EXPIRY_REMINDER.
enum class NotificationType {
    TASK_DUE, TASK_UPCOMING, TASK_OVERDUE, MAINTENANCE_DUE, HARVEST_REMINDER,
    VACCINATION_REMINDER, BIRTH_EXPECTED, EXPIRY_REMINDER, LOW_INVENTORY,
    WEATHER_ALERT, BACKUP_REMINDER, PHONE_BACKUP_REMINDER, AI_INSIGHT
}
