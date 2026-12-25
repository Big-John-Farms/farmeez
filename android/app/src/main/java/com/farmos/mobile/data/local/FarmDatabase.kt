package com.farmos.mobile.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.farmos.mobile.data.local.dao.ActivityDao
import com.farmos.mobile.data.local.dao.AnimalDetailsDao
import com.farmos.mobile.data.local.dao.AssetDao
import com.farmos.mobile.data.local.dao.DocumentDao
import com.farmos.mobile.data.local.dao.EquipmentDetailsDao
import com.farmos.mobile.data.local.dao.ExtRowDao
import com.farmos.mobile.data.local.dao.FarmProfileDao
import com.farmos.mobile.data.local.dao.FieldDetailsDao
import com.farmos.mobile.data.local.dao.InventoryDetailsDao
import com.farmos.mobile.data.local.dao.NotificationDao
import com.farmos.mobile.data.local.dao.PhotoDao
import com.farmos.mobile.data.local.dao.PlantDetailsDao
import com.farmos.mobile.data.local.dao.ReminderDao
import com.farmos.mobile.data.local.dao.TaskDao
import com.farmos.mobile.data.local.dao.TreatmentHoldDao
import com.farmos.mobile.data.local.dao.WorkerDao
import com.farmos.mobile.data.local.dao.HubAreaDao
import com.farmos.mobile.data.local.dao.HubUserDao
import com.farmos.mobile.data.local.dao.SyncKvDao
import com.farmos.mobile.data.local.dao.SyncOutboxDao
import com.farmos.mobile.data.local.dao.WeatherCacheDao
import com.farmos.mobile.data.local.entity.ActivityEntity
import com.farmos.mobile.data.local.entity.ActivityInventoryUsageEntity
import com.farmos.mobile.data.local.entity.ActivityQuantityEntity
import com.farmos.mobile.data.local.entity.ActivityRelatedAssetEntity
import com.farmos.mobile.data.local.entity.AnimalDetailsEntity
import com.farmos.mobile.data.local.entity.AssetEntity
import com.farmos.mobile.data.local.entity.AuditLogEntity
import com.farmos.mobile.data.local.entity.DatabaseConverters
import com.farmos.mobile.data.local.entity.DocumentEntity
import com.farmos.mobile.data.local.entity.EquipmentDetailsEntity
import com.farmos.mobile.data.local.entity.ExtRowEntity
import com.farmos.mobile.data.local.entity.FarmProfileEntity
import com.farmos.mobile.data.local.entity.FieldDetailsEntity
import com.farmos.mobile.data.local.entity.InventoryDetailsEntity
import com.farmos.mobile.data.local.entity.NotificationEntity
import com.farmos.mobile.data.local.entity.PhotoEntity
import com.farmos.mobile.data.local.entity.PlantDetailsEntity
import com.farmos.mobile.data.local.entity.ReminderEntity
import com.farmos.mobile.data.local.entity.TaskEntity
import com.farmos.mobile.data.local.entity.TreatmentHoldEntity
import com.farmos.mobile.data.local.entity.HubAreaEntity
import com.farmos.mobile.data.local.entity.HubUserEntity
import com.farmos.mobile.data.local.entity.SyncKvEntity
import com.farmos.mobile.data.local.entity.SyncOutboxEntity
import com.farmos.mobile.data.local.entity.WeatherCacheEntity
import com.farmos.mobile.data.local.entity.WorkerEntity

const val FARM_DATABASE_VERSION = 11

// docs/01 §9 — 25 entities at version 11. Migrations from v1 onward per ChatGPT's versioning rule; never
// fallbackToDestructiveMigration() in release — a farmer's only copy of their data lives here.
@Database(
    entities = [
        AssetEntity::class, PlantDetailsEntity::class, AnimalDetailsEntity::class,
        EquipmentDetailsEntity::class, InventoryDetailsEntity::class, FieldDetailsEntity::class,
        ActivityEntity::class, ActivityRelatedAssetEntity::class, ActivityInventoryUsageEntity::class,
        ActivityQuantityEntity::class, TaskEntity::class, WorkerEntity::class,
        PhotoEntity::class, DocumentEntity::class, ReminderEntity::class, NotificationEntity::class,
        FarmProfileEntity::class, WeatherCacheEntity::class, AuditLogEntity::class,
        SyncOutboxEntity::class, SyncKvEntity::class, HubAreaEntity::class, HubUserEntity::class,
        ExtRowEntity::class, TreatmentHoldEntity::class
    ],
    version = FARM_DATABASE_VERSION,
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
    abstract fun syncOutboxDao(): SyncOutboxDao
    abstract fun syncKvDao(): SyncKvDao
    abstract fun hubAreaDao(): HubAreaDao
    abstract fun hubUserDao(): HubUserDao
    abstract fun extRowDao(): ExtRowDao
    abstract fun treatmentHoldDao(): TreatmentHoldDao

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

        // build66 / plan 5.6 — sync columns (nullable where adding to existing tables), outbox,
        // sync_kv, pulled Hub areas/users. Additive only; existing rows keep their data.
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE assets ADD COLUMN rev INTEGER")
                db.execSQL("ALTER TABLE assets ADD COLUMN nameTh TEXT")
                db.execSQL("ALTER TABLE assets ADD COLUMN hubAreaId TEXT")
                db.execSQL("ALTER TABLE assets ADD COLUMN deletedAt INTEGER")
                db.execSQL("ALTER TABLE activities ADD COLUMN rev INTEGER")
                db.execSQL("ALTER TABLE activities ADD COLUMN createdByUserId TEXT")
                db.execSQL("ALTER TABLE tasks ADD COLUMN rev INTEGER")
                db.execSQL("ALTER TABLE tasks ADD COLUMN updatedAt INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE tasks ADD COLUMN startedAt INTEGER")
                db.execSQL("ALTER TABLE tasks ADD COLUMN assigneeUserId TEXT")
                db.execSQL("ALTER TABLE photos ADD COLUMN rev INTEGER")
                db.execSQL("ALTER TABLE photos ADD COLUMN remoteState TEXT NOT NULL DEFAULT 'LOCAL'")
                db.execSQL("ALTER TABLE photos ADD COLUMN sha256 TEXT")
                db.execSQL("ALTER TABLE workers ADD COLUMN hubUserId TEXT")
                val backfillNow = System.currentTimeMillis()
                db.execSQL(
                    "UPDATE tasks SET updatedAt = MIN(COALESCE(completedAt, dueDate, ?), ?) WHERE updatedAt = 0",
                    arrayOf(backfillNow, backfillNow)
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `sync_outbox` (" +
                        "`opId` TEXT NOT NULL, `entity` TEXT NOT NULL, `entityId` TEXT NOT NULL, " +
                        "`action` TEXT NOT NULL, `payloadJson` TEXT NOT NULL, " +
                        "`changedJson` TEXT NOT NULL DEFAULT '[]', `baseRev` INTEGER, " +
                        "`createdAt` INTEGER NOT NULL, `attempts` INTEGER NOT NULL DEFAULT 0, " +
                        "`lastError` TEXT, `state` TEXT NOT NULL DEFAULT 'PENDING', PRIMARY KEY(`opId`))"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_sync_outbox_state_createdAt` ON `sync_outbox` (`state`, `createdAt`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_sync_outbox_entity_entityId` ON `sync_outbox` (`entity`, `entityId`)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `sync_kv` (`key` TEXT NOT NULL, `value` TEXT NOT NULL, PRIMARY KEY(`key`))"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `hub_areas` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, " +
                        "`nameTh` TEXT, `kind` TEXT, `active` INTEGER NOT NULL, `rev` INTEGER NOT NULL, PRIMARY KEY(`id`))"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `hub_users` (`id` TEXT NOT NULL, `displayName` TEXT NOT NULL, " +
                        "`role` TEXT NOT NULL, `rev` INTEGER NOT NULL, PRIMARY KEY(`id`))"
                )
            }
        }

        // build67 / audit — outbox stores the last attempt time (tried ops are never coalesced
        // into new edits). Additive column with default 0; existing rows keep their state.
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE sync_outbox ADD COLUMN lastTriedAt INTEGER NOT NULL DEFAULT 0")
            }
        }

        // generic extension row store (extension-synced rows + local upload queue).
        // Additive table only; existing rows untouched.
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `ext_rows` (" +
                        "`entity` TEXT NOT NULL, `id` TEXT NOT NULL, `dataJson` TEXT NOT NULL, " +
                        "`rev` INTEGER, `state` TEXT NOT NULL DEFAULT 'LOCAL', " +
                        "`updatedAt` INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(`entity`, `id`))"
                )
            }
        }

        // Display nicknames for workers and pulled Hub users. Additive nullable
        // columns; full names remain stored for records and exports.
        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE workers ADD COLUMN nickname TEXT")
                db.execSQL("ALTER TABLE hub_users ADD COLUMN nickname TEXT")
            }
        }

        // treatment holds ("do not sell until") synced with the Hub. Additive table
        // only; existing rows untouched.
        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `treatment_holds` (" +
                        "`id` TEXT NOT NULL, `assetId` TEXT NOT NULL, `productName` TEXT NOT NULL, " +
                        "`reason` TEXT NOT NULL, `outputType` TEXT NOT NULL, `treatedOn` TEXT NOT NULL, " +
                        "`releaseDate` TEXT, `releaseSource` TEXT NOT NULL, `note` TEXT, " +
                        "`releasedAt` TEXT, `rev` INTEGER, " +
                        "`createdAt` INTEGER NOT NULL DEFAULT 0, `updatedAt` INTEGER NOT NULL DEFAULT 0, " +
                        "`deletedAt` INTEGER, PRIMARY KEY(`id`))"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_treatment_holds_assetId` " +
                        "ON `treatment_holds` (`assetId`)"
                )
            }
        }

        // index audit — the hot queries below scanned whole tables:
        // photo upload sweep (remoteState + takenAt), notification dedupe (type + relatedAssetId),
        // weather cache newest/prune (fetchedAt), active worker list (active + name).
        // Additive only: CREATE INDEX leaves every row in place.
        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_photos_remoteState_takenAt` ON `photos` (`remoteState`, `takenAt`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_notifications_type_relatedAssetId` ON `notifications` (`type`, `relatedAssetId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_weather_cache_fetchedAt` ON `weather_cache` (`fetchedAt`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_workers_active_name` ON `workers` (`active`, `name`)")
            }
        }

        // activity_related_assets had no index starting with assetId, so lookups and
        // cascades by asset scanned the whole join table. Additive index only; rows untouched.
        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_activity_related_assets_assetId` ON `activity_related_assets` (`assetId`)")
            }
        }

        val ALL_MIGRATIONS: Array<Migration> = arrayOf(
            MIGRATION_1_2,
            MIGRATION_2_3,
            MIGRATION_3_4,
            MIGRATION_4_5,
            MIGRATION_5_6,
            MIGRATION_6_7,
            MIGRATION_7_8,
            MIGRATION_8_9,
            MIGRATION_9_10,
            MIGRATION_10_11
        )

    }
}
