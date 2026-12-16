package app.farmeez.go.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import app.farmeez.go.data.local.dao.ActivityDao
import app.farmeez.go.data.local.dao.AnimalDetailsDao
import app.farmeez.go.data.local.dao.AssetDao
import app.farmeez.go.data.local.dao.DocumentDao
import app.farmeez.go.data.local.dao.EquipmentDetailsDao
import app.farmeez.go.data.local.dao.FarmProfileDao
import app.farmeez.go.data.local.dao.FieldDetailsDao
import app.farmeez.go.data.local.dao.InventoryDetailsDao
import app.farmeez.go.data.local.dao.NotificationDao
import app.farmeez.go.data.local.dao.PhotoDao
import app.farmeez.go.data.local.dao.PlantDetailsDao
import app.farmeez.go.data.local.dao.ReminderDao
import app.farmeez.go.data.local.dao.TaskDao
import app.farmeez.go.data.local.dao.WorkerDao
import app.farmeez.go.data.local.dao.WeatherCacheDao
import app.farmeez.go.data.local.entity.ActivityEntity
import app.farmeez.go.data.local.entity.ActivityInventoryUsageEntity
import app.farmeez.go.data.local.entity.ActivityQuantityEntity
import app.farmeez.go.data.local.entity.ActivityRelatedAssetEntity
import app.farmeez.go.data.local.entity.AnimalDetailsEntity
import app.farmeez.go.data.local.entity.AssetEntity
import app.farmeez.go.data.local.entity.AuditLogEntity
import app.farmeez.go.data.local.entity.DatabaseConverters
import app.farmeez.go.data.local.entity.DocumentEntity
import app.farmeez.go.data.local.entity.EquipmentDetailsEntity
import app.farmeez.go.data.local.entity.FarmProfileEntity
import app.farmeez.go.data.local.entity.FieldDetailsEntity
import app.farmeez.go.data.local.entity.InventoryDetailsEntity
import app.farmeez.go.data.local.entity.NotificationEntity
import app.farmeez.go.data.local.entity.PhotoEntity
import app.farmeez.go.data.local.entity.PlantDetailsEntity
import app.farmeez.go.data.local.entity.ReminderEntity
import app.farmeez.go.data.local.entity.TaskEntity
import app.farmeez.go.data.local.entity.WeatherCacheEntity
import app.farmeez.go.data.local.entity.WorkerEntity

// docs/01 §9 — 19 entities, v2. Migrations from v1 onward per ChatGPT's versioning rule; never
// fallbackToDestructiveMigration() in release — a farmer's only copy of their data lives here.
@Database(
    entities = [
        AssetEntity::class, PlantDetailsEntity::class, AnimalDetailsEntity::class,
        EquipmentDetailsEntity::class, InventoryDetailsEntity::class, FieldDetailsEntity::class,
        ActivityEntity::class, ActivityRelatedAssetEntity::class, ActivityInventoryUsageEntity::class,
        ActivityQuantityEntity::class, TaskEntity::class, WorkerEntity::class,
        PhotoEntity::class, DocumentEntity::class, ReminderEntity::class, NotificationEntity::class,
        FarmProfileEntity::class, WeatherCacheEntity::class, AuditLogEntity::class
    ],
    version = 4,
    exportSchema = true
)
@TypeConverters(DatabaseConverters::class)
abstract class FarmDatabase : RoomDatabase() {
    abstract fun assetDao(): AssetDao
    abstract fun activityDao(): ActivityDao
    abstract fun plantDetailsDao(): PlantDetailsDao
    abstract fun animalDetailsDao(): AnimalDetailsDao
    abstract fun equipmentDetailsDao(): EquipmentDetailsDao
    abstract fun inventoryDetailsDao(): InventoryDetailsDao
    abstract fun fieldDetailsDao(): FieldDetailsDao
    abstract fun workerDao(): WorkerDao
    abstract fun taskDao(): TaskDao
    abstract fun photoDao(): PhotoDao
    abstract fun documentDao(): DocumentDao
    abstract fun reminderDao(): ReminderDao
    abstract fun notificationDao(): NotificationDao
    abstract fun farmProfileDao(): FarmProfileDao
    abstract fun weatherCacheDao(): WeatherCacheDao

    companion object {
        // build49 — activity_inventory_usage gains a unit column (round-2 owner feedback:
        // "quantity used should be quantified — kg, mg, ml, L, piece, etc."). Existing rows
        // default to ''; the UI derives the item unit at display time when empty.
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE activity_inventory_usage ADD COLUMN unit TEXT NOT NULL DEFAULT ''"
                )
            }
        }

        // build61 — species care snapshots (plant/animal), expected birth/butcher dates
        // (animal), and inventory expiry (spoilage tracking). All nullable → no data rewrite.
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE plant_details ADD COLUMN careScheduleEn TEXT")
                db.execSQL("ALTER TABLE plant_details ADD COLUMN careScheduleTh TEXT")
                db.execSQL("ALTER TABLE animal_details ADD COLUMN expectedBirthDate INTEGER")
                db.execSQL("ALTER TABLE animal_details ADD COLUMN expectedButcherDate INTEGER")
                db.execSQL("ALTER TABLE animal_details ADD COLUMN careScheduleEn TEXT")
                db.execSQL("ALTER TABLE animal_details ADD COLUMN careScheduleTh TEXT")
                db.execSQL("ALTER TABLE inventory_details ADD COLUMN expiryDate INTEGER")
            }
        }

        // build63 — richer worker record: photo (app-private path), personal-data notes,
        // pay structure (payType code + THB rate). All nullable → no data rewrite.
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE workers ADD COLUMN photo TEXT")
                db.execSQL("ALTER TABLE workers ADD COLUMN personalData TEXT")
                db.execSQL("ALTER TABLE workers ADD COLUMN payType TEXT")
                db.execSQL("ALTER TABLE workers ADD COLUMN payRate REAL")
            }
        }
    }
}
