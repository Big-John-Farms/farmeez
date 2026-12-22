package com.farmos.mobile.data.local.entity

import androidx.room.TypeConverter
import kotlin.reflect.KClass

// docs/01 §1 — Room TypeConverters; enums persist as their .name string.
// Reads are tolerant: an enum constant renamed/removed in a future release must not crash
// every query touching the column — it degrades to the first constant (logged) instead.
class DatabaseConverters {
    @TypeConverter fun fromAssetType(v: AssetType) = v.name
    @TypeConverter fun toAssetType(v: String) = decode(AssetType::class, v)
    @TypeConverter fun fromAssetStatus(v: AssetStatus) = v.name
    @TypeConverter fun toAssetStatus(v: String) = decode(AssetStatus::class, v)
    @TypeConverter fun fromActivityType(v: ActivityType) = v.name
    @TypeConverter fun toActivityType(v: String) = decode(ActivityType::class, v)
    @TypeConverter fun fromTaskPriority(v: TaskPriority) = v.name
    @TypeConverter fun toTaskPriority(v: String) = decode(TaskPriority::class, v)
    @TypeConverter fun fromTaskStatus(v: TaskStatus) = v.name
    @TypeConverter fun toTaskStatus(v: String) = decode(TaskStatus::class, v)
    @TypeConverter fun fromDocType(v: DocumentType) = v.name
    @TypeConverter fun toDocType(v: String) = decode(DocumentType::class, v)
    @TypeConverter fun fromReminderType(v: ReminderType) = v.name
    @TypeConverter fun toReminderType(v: String) = decode(ReminderType::class, v)
    @TypeConverter fun fromNotifType(v: NotificationType) = v.name
    @TypeConverter fun toNotifType(v: String) = decode(NotificationType::class, v)
    @TypeConverter fun fromAuditAction(v: AuditAction) = v.name
    @TypeConverter fun toAuditAction(v: String) = decode(AuditAction::class, v)

    private inline fun <reified E : Enum<E>> decode(clazz: KClass<E>, value: String): E =
        enumValues<E>().firstOrNull { it.name == value } ?: run {
            android.util.Log.w("DatabaseConverters", "Unknown ${clazz.simpleName} '$value' in DB — using first constant")
            enumValues<E>().first()
        }
}
