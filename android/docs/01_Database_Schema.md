# Document 01 — Database Schema (Resolved)

Engine: Room over SQLite. All primary keys are `String` UUIDs (Gemini pattern — offline-safe, doubles as QR-lookup key space). Soft delete only (`isArchived`), never hard delete, per ChatGPT Doc 02 rule §1. Activities are immutable — edits create a new row and mark the old one superseded, never `UPDATE` in place.

---

## 1. Enums & Type Converters

```kotlin
package app.farmeez.go.data.local.entity

enum class AssetType { FIELD, PLANT, ANIMAL, EQUIPMENT, BUILDING, INFRASTRUCTURE, INVENTORY_ITEM, LOCATION }

enum class AssetStatus { HEALTHY, ATTENTION, MAINTENANCE_DUE, ARCHIVED, SOLD, RETIRED }

enum class ActivityType {
    PLANT, HARVEST, WATER, FERTILIZE, SPRAY, PRUNE,
    FEED, VACCINATE, HEALTH_CHECK, HATCH, BUTCHER, WATER_CHANGE,
    CLEAN, MAINTENANCE, PURCHASE, INVENTORY_ADJUSTMENT, NOTE, INSPECTION
}

enum class TaskPriority { LOW, NORMAL, HIGH, URGENT }
enum class TaskStatus { OPEN, IN_PROGRESS, COMPLETED, CANCELLED }

enum class DocumentType { MANUAL, RECEIPT, CERTIFICATE, OTHER }
enum class ReminderType { TASK, MAINTENANCE, HARVEST, VACCINATION, INVENTORY_LOW, CUSTOM }
enum class NotificationType {
    TASK_DUE, TASK_OVERDUE, MAINTENANCE_DUE, HARVEST_REMINDER,
    VACCINATION_REMINDER, LOW_INVENTORY, WEATHER_ALERT, BACKUP_REMINDER, AI_INSIGHT
}
enum class AuditAction { CREATE, UPDATE, DELETE, RESTORE }

class DatabaseConverters {
    @androidx.room.TypeConverter fun fromAssetType(v: AssetType) = v.name
    @androidx.room.TypeConverter fun toAssetType(v: String) = enumValueOf<AssetType>(v)
    @androidx.room.TypeConverter fun fromAssetStatus(v: AssetStatus) = v.name
    @androidx.room.TypeConverter fun toAssetStatus(v: String) = enumValueOf<AssetStatus>(v)
    @androidx.room.TypeConverter fun fromActivityType(v: ActivityType) = v.name
    @androidx.room.TypeConverter fun toActivityType(v: String) = enumValueOf<ActivityType>(v)
    @androidx.room.TypeConverter fun fromTaskPriority(v: TaskPriority) = v.name
    @androidx.room.TypeConverter fun toTaskPriority(v: String) = enumValueOf<TaskPriority>(v)
    @androidx.room.TypeConverter fun fromTaskStatus(v: TaskStatus) = v.name
    @androidx.room.TypeConverter fun toTaskStatus(v: String) = enumValueOf<TaskStatus>(v)
    @androidx.room.TypeConverter fun fromDocType(v: DocumentType) = v.name
    @androidx.room.TypeConverter fun toDocType(v: String) = enumValueOf<DocumentType>(v)
    @androidx.room.TypeConverter fun fromReminderType(v: ReminderType) = v.name
    @androidx.room.TypeConverter fun toReminderType(v: String) = enumValueOf<ReminderType>(v)
    @androidx.room.TypeConverter fun fromNotifType(v: NotificationType) = v.name
    @androidx.room.TypeConverter fun toNotifType(v: String) = enumValueOf<NotificationType>(v)
    @androidx.room.TypeConverter fun fromAuditAction(v: AuditAction) = v.name
    @androidx.room.TypeConverter fun toAuditAction(v: String) = enumValueOf<AuditAction>(v)
}
```

---

## 2. Core Entity: `AssetEntity`

Single parent table for every physical thing on the farm. Every cross-cutting table (Activity, Photo, Document, Task, Reminder) has a **real** `@ForeignKey` to this table — this is the entire point of resolving conflict #2 in Document 00.

```kotlin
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
    val updatedAt: Long = System.currentTimeMillis()
)
```

## 3. Per-Type Detail Tables (1:1 with `AssetEntity`)

Only created for types that need typed columns beyond the base table. Building/Location/Infrastructure use the base table alone in v1.

```kotlin
@Entity(
    tableName = "plant_details",
    foreignKeys = [ForeignKey(AssetEntity::class, ["id"], ["assetId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("assetId", unique = true)]
)
data class PlantDetailsEntity(
    @PrimaryKey val assetId: String,
    val species: String,
    val variety: String? = null,
    val plantDate: Long? = null,
    val expectedHarvestDate: Long? = null,
    val lastHarvestDate: Long? = null,
    val health: String? = null,
    val yieldTotal: Double = 0.0,
    val yieldUnit: String? = null
)

@Entity(
    tableName = "animal_details",
    foreignKeys = [ForeignKey(AssetEntity::class, ["id"], ["assetId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("assetId", unique = true)]
)
data class AnimalDetailsEntity(
    @PrimaryKey val assetId: String,
    val species: String,
    val breed: String? = null,
    val isGroup: Boolean = false,
    val groupCount: Int = 1,
    val birthDate: Long? = null,
    val purchaseDate: Long? = null,
    val weightKg: Double? = null,
    val health: String? = null
)

@Entity(
    tableName = "equipment_details",
    foreignKeys = [ForeignKey(AssetEntity::class, ["id"], ["assetId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("assetId", unique = true)]
)
data class EquipmentDetailsEntity(
    @PrimaryKey val assetId: String,
    val equipmentType: String,
    val brand: String? = null,
    val model: String? = null,
    val serial: String? = null,
    val purchaseDate: Long? = null,
    val runningHours: Double = 0.0,
    val fuelType: String? = null,
    val serviceIntervalDays: Int? = null,
    val serviceIntervalHours: Int? = null,
    val nextServiceDate: Long? = null
)

@Entity(
    tableName = "inventory_details",
    foreignKeys = [ForeignKey(AssetEntity::class, ["id"], ["assetId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("assetId", unique = true)]
)
data class InventoryDetailsEntity(
    @PrimaryKey val assetId: String,
    val category: String,
    val quantity: Double,
    val unit: String,
    val minimumStock: Double = 0.0,
    val supplier: String? = null,
    val unitCost: Double? = null
)

@Entity(
    tableName = "field_details",
    foreignKeys = [ForeignKey(AssetEntity::class, ["id"], ["assetId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("assetId", unique = true)]
)
data class FieldDetailsEntity(
    @PrimaryKey val assetId: String,
    val areaValue: Double,
    val areaUnit: String,          // "sqm" | "rai" | "ngan" | "sqwa" — see 04_Technical doc, ThaiFarmUnitConverter
    val polygonJson: String? = null // GeoJSON-style polygon; genuinely variable-shape geometry, JSON is appropriate here
)
```

## 4. Activity (the merged ChatGPT "Activity" / Gemini "Log")

```kotlin
@Entity(
    tableName = "activities",
    foreignKeys = [
        ForeignKey(AssetEntity::class, ["id"], ["assetId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(WorkerEntity::class, ["id"], ["workerId"], onDelete = ForeignKey.SET_NULL)
    ],
    indices = [Index("assetId"), Index("workerId"), Index("startedAt"), Index("supersedesActivityId")]
)
data class ActivityEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val assetId: String,                  // primary related asset — required
    val activityType: ActivityType,
    val workerId: String? = null,
    val startedAt: Long = System.currentTimeMillis(),
    val finishedAt: Long? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val notes: String? = null,
    val supersedesActivityId: String? = null,  // audit chain — editing creates a new row pointing back
    val isSuperseded: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

// Resolves conflict #9 — ERD claims M:N Activity<->Asset, LogEntity only supported 1:N.
@Entity(
    tableName = "activity_related_assets",
    primaryKeys = ["activityId", "assetId"],
    foreignKeys = [
        ForeignKey(ActivityEntity::class, ["id"], ["activityId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(AssetEntity::class, ["id"], ["assetId"], onDelete = ForeignKey.CASCADE)
    ]
)
data class ActivityRelatedAssetEntity(val activityId: String, val assetId: String)

// Inventory consumed by an activity — real join table, not a JSON blob.
@Entity(
    tableName = "activity_inventory_usage",
    foreignKeys = [
        ForeignKey(ActivityEntity::class, ["id"], ["activityId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(AssetEntity::class, ["id"], ["inventoryAssetId"], onDelete = ForeignKey.RESTRICT)
    ],
    indices = [Index("activityId"), Index("inventoryAssetId")]
)
data class ActivityInventoryUsageEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val activityId: String,
    val inventoryAssetId: String,
    val quantityUsed: Double
)

// Multiple typed measurements per activity (harvest weight AND count, etc.) — Gemini's QuantityEntity idea, generalized to Activity.
@Entity(
    tableName = "activity_quantities",
    foreignKeys = [ForeignKey(ActivityEntity::class, ["id"], ["activityId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("activityId")]
)
data class ActivityQuantityEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val activityId: String,
    val measure: String,   // "WEIGHT" | "AREA" | "VOLUME" | "COUNT"
    val value: Double,
    val unit: String
)
```

## 5. Task, Worker, Photo, Document, Reminder, Notification

```kotlin
@Entity(tableName = "workers")
data class WorkerEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val name: String,
    val phone: String? = null,
    val role: String? = null,
    val active: Boolean = true
)

@Entity(
    tableName = "tasks",
    foreignKeys = [
        ForeignKey(AssetEntity::class, ["id"], ["assetId"], onDelete = ForeignKey.SET_NULL),
        ForeignKey(WorkerEntity::class, ["id"], ["assignedWorkerId"], onDelete = ForeignKey.SET_NULL)
    ],
    indices = [Index("assetId"), Index("assignedWorkerId"), Index("dueDate"), Index("status")]
)
data class TaskEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val title: String,
    val description: String? = null,
    val assetId: String? = null,
    val priority: TaskPriority = TaskPriority.NORMAL,
    val status: TaskStatus = TaskStatus.OPEN,
    val assignedWorkerId: String? = null,
    val dueDate: Long? = null,
    val reminderDate: Long? = null,
    val completedAt: Long? = null,
    val completedByWorkerId: String? = null,
    val notes: String? = null
)

// Photo/Document attach to EITHER an asset OR an activity — exactly one populated. Two real nullable FKs,
// not a polymorphic assetType+assetId pair, so cascade delete stays a DB guarantee.
@Entity(
    tableName = "photos",
    foreignKeys = [
        ForeignKey(AssetEntity::class, ["id"], ["assetId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(ActivityEntity::class, ["id"], ["activityId"], onDelete = ForeignKey.CASCADE)
    ],
    indices = [Index("assetId"), Index("activityId")]
)
data class PhotoEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val assetId: String? = null,
    val activityId: String? = null,
    val localUri: String,
    val thumbnailUri: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val takenAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "documents",
    foreignKeys = [
        ForeignKey(AssetEntity::class, ["id"], ["assetId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(ActivityEntity::class, ["id"], ["activityId"], onDelete = ForeignKey.CASCADE)
    ],
    indices = [Index("assetId"), Index("activityId")]
)
data class DocumentEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val assetId: String? = null,
    val activityId: String? = null,
    val filename: String,
    val storedPath: String,
    val docType: DocumentType = DocumentType.OTHER,
    val sizeBytes: Long = 0,
    val addedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "reminders",
    foreignKeys = [ForeignKey(AssetEntity::class, ["id"], ["assetId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("assetId"), Index("dueDate")]
)
data class ReminderEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val type: ReminderType,
    val assetId: String? = null,
    val dueDate: Long,
    val repeatRuleDays: Int? = null,   // null = one-off
    val isCompleted: Boolean = false
)

@Entity(tableName = "notifications", indices = [Index("createdAt"), Index("isRead")])
data class NotificationEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val title: String,
    val body: String,
    val type: NotificationType,
    val isRead: Boolean = false,
    val relatedAssetId: String? = null,
    val relatedTaskId: String? = null,
    val createdAt: Long = System.currentTimeMillis()
)
```

## 6. Farm Profile, Settings, Weather Cache, Audit Log

```kotlin
// Single-row table (v1 is one farm). Future Modules need no schema change —
// just start allowing >1 row and add a farmId FK to AssetEntity later.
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

@Entity(tableName = "weather_cache")
data class WeatherCacheEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val latitude: Double,
    val longitude: Double,
    val fetchedAt: Long,
    val expiresAt: Long,
    val payloadJson: String   // raw cached API response — fine as JSON, it's an external cache, not queried business data
)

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
```

Settings (language, theme, units, notifications, backup, `aiEnabled`, mapType, `paddyTangToKg`) live in **Jetpack DataStore**, not Room — this matches the original tech stack choice and is correct: they're single-value app preferences, not relational records.

---

## 7. `@Relation` Aggregates (Room best practice, per Gemini's `LogWithDetails` pattern)

```kotlin
data class AssetWithPlantDetails(
    @Embedded val asset: AssetEntity,
    @Relation(parentColumn = "id", entityColumn = "assetId") val details: PlantDetailsEntity?
)
data class AssetWithAnimalDetails(
    @Embedded val asset: AssetEntity,
    @Relation(parentColumn = "id", entityColumn = "assetId") val details: AnimalDetailsEntity?
)
data class AssetWithEquipmentDetails(
    @Embedded val asset: AssetEntity,
    @Relation(parentColumn = "id", entityColumn = "assetId") val details: EquipmentDetailsEntity?
)
data class AssetWithInventoryDetails(
    @Embedded val asset: AssetEntity,
    @Relation(parentColumn = "id", entityColumn = "assetId") val details: InventoryDetailsEntity?
)
data class AssetWithFieldDetails(
    @Embedded val asset: AssetEntity,
    @Relation(parentColumn = "id", entityColumn = "assetId") val details: FieldDetailsEntity?
)

data class ActivityWithDetails(
    @Embedded val activity: ActivityEntity,
    @Relation(parentColumn = "id", entityColumn = "activityId") val photos: List<PhotoEntity>,
    @Relation(parentColumn = "id", entityColumn = "activityId") val quantities: List<ActivityQuantityEntity>,
    @Relation(parentColumn = "id", entityColumn = "activityId") val inventoryUsed: List<ActivityInventoryUsageEntity>
)

data class AssetWithHistory(
    @Embedded val asset: AssetEntity,
    @Relation(parentColumn = "id", entityColumn = "assetId") val activities: List<ActivityEntity>,
    @Relation(parentColumn = "id", entityColumn = "assetId") val photos: List<PhotoEntity>,
    @Relation(parentColumn = "id", entityColumn = "assetId") val documents: List<DocumentEntity>
)
```

---

## 8. DAOs

Full reference implementation for the two highest-traffic DAOs; every other DAO follows the same CRUD + search shape.

```kotlin
@Dao
interface AssetDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insert(asset: AssetEntity)
    @Update suspend fun update(asset: AssetEntity)

    @Query("SELECT * FROM assets WHERE isArchived = 0 AND type = :type ORDER BY name ASC")
    fun getActiveByType(type: AssetType): Flow<List<AssetEntity>>

    @Query("SELECT * FROM assets WHERE qrCodeId = :qrCode LIMIT 1")
    suspend fun getByQrCode(qrCode: String): AssetEntity?

    @Query("SELECT * FROM assets WHERE id = :id LIMIT 1")
    fun getById(id: String): Flow<AssetEntity?>

    @Query("SELECT * FROM assets WHERE name LIKE '%' || :query || '%' AND isArchived = 0")
    fun search(query: String): Flow<List<AssetEntity>>

    @Transaction @Query("SELECT * FROM assets WHERE id = :id")
    fun getPlantWithDetails(id: String): Flow<AssetWithPlantDetails>

    @Transaction @Query("SELECT * FROM assets WHERE id = :id")
    fun getAssetWithHistory(id: String): Flow<AssetWithHistory>

    @Query("UPDATE assets SET isArchived = 1, updatedAt = :now WHERE id = :id")
    suspend fun softDelete(id: String, now: Long = System.currentTimeMillis())
}

@Dao
interface ActivityDao {
    @Insert suspend fun insert(activity: ActivityEntity)
    @Insert suspend fun insertQuantities(q: List<ActivityQuantityEntity>)
    @Insert suspend fun insertInventoryUsage(u: List<ActivityInventoryUsageEntity>)
    @Insert suspend fun insertRelatedAssets(r: List<ActivityRelatedAssetEntity>)

    @Transaction
    suspend fun insertFullActivity(
        activity: ActivityEntity,
        quantities: List<ActivityQuantityEntity> = emptyList(),
        inventoryUsed: List<ActivityInventoryUsageEntity> = emptyList(),
        relatedAssets: List<ActivityRelatedAssetEntity> = emptyList()
    ) {
        insert(activity)
        if (quantities.isNotEmpty()) insertQuantities(quantities)
        if (inventoryUsed.isNotEmpty()) insertInventoryUsage(inventoryUsed)
        if (relatedAssets.isNotEmpty()) insertRelatedAssets(relatedAssets)
    }

    // Immutable edit: never UPDATE — insert a new row, mark the old superseded.
    @Query("UPDATE activities SET isSuperseded = 1 WHERE id = :oldId")
    suspend fun markSuperseded(oldId: String)

    @Transaction @Query("SELECT * FROM activities WHERE assetId = :assetId AND isSuperseded = 0 ORDER BY startedAt DESC")
    fun getForAsset(assetId: String): Flow<List<ActivityWithDetails>>

    @Query("SELECT * FROM activities WHERE isSynced = 0")
    suspend fun getUnsynced(): List<ActivityEntity>
}
```

Remaining DAOs (`TaskDao`, `WorkerDao`, `PhotoDao`, `DocumentDao`, `ReminderDao`, `NotificationDao`, `FarmProfileDao`, `PlantDetailsDao`, `AnimalDetailsDao`, `EquipmentDetailsDao`, `InventoryDetailsDao`, `FieldDetailsDao`) — standard `insert/update/softDelete/getById/getAll(Flow)/search` shape, one file each, generated per the micro-prompt workflow in Document 05.

---

## 9. `FarmDatabase`

```kotlin
@Database(
    entities = [
        AssetEntity::class, PlantDetailsEntity::class, AnimalDetailsEntity::class,
        EquipmentDetailsEntity::class, InventoryDetailsEntity::class, FieldDetailsEntity::class,
        ActivityEntity::class, ActivityRelatedAssetEntity::class, ActivityInventoryUsageEntity::class,
        ActivityQuantityEntity::class, TaskEntity::class, WorkerEntity::class,
        PhotoEntity::class, DocumentEntity::class, ReminderEntity::class, NotificationEntity::class,
        FarmProfileEntity::class, WeatherCacheEntity::class, AuditLogEntity::class
    ],
    version = 1,
    exportSchema = true
)
@TypeConverters(DatabaseConverters::class)
abstract class FarmDatabase : RoomDatabase() {
    abstract fun assetDao(): AssetDao
    abstract fun activityDao(): ActivityDao
    // ... one abstract fun per remaining DAO
}
```

Migrations: Room `Migration` objects from v1 onward, per ChatGPT's versioning rule. Never use `fallbackToDestructiveMigration()` in release builds — a farmer's only copy of their data lives on this table.

---

## 10. Repository Layer

One repository per user-facing concept, each wrapping `AssetDao` + its detail DAO so the ViewModel layer never sees the hybrid schema:

```
PlantRepository      → AssetDao (type=PLANT) + PlantDetailsDao
AnimalRepository     → AssetDao (type=ANIMAL) + AnimalDetailsDao
EquipmentRepository  → AssetDao (type=EQUIPMENT) + EquipmentDetailsDao
InventoryRepository  → AssetDao (type=INVENTORY_ITEM) + InventoryDetailsDao
FieldRepository      → AssetDao (type=FIELD) + FieldDetailsDao
ActivityRepository   → ActivityDao
TaskRepository       → TaskDao
WorkerRepository     → WorkerDao
ReportRepository     → read-only aggregation across the above + CSV/PDF export
BackupRepository     → ZIP export/import of the whole database + media folders
```

Standard methods per repository: `getAll() / get(id) / search(query) / insert() / update() / softDelete() / getHistory()` — unchanged from ChatGPT's `api.md`, just re-pointed at the resolved schema.

No REST API in v1 (unchanged from source docs — correct decision, kept as-is).
