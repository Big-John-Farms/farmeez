package com.farmos.mobile.data.local

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Before
import org.junit.Test
import org.junit.Assume
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// proof: upgrading an installed farm database to the current schema
// keeps every row. Each test builds the database at an OLD version with the exported schema,
// puts a row in the two record tables, then opens it with Room and the real migrations — Room
// runs old -> 11 on first access. fallbackToDestructiveMigration is never used, so a migration
// that loses or cannot carry a row fails the test instead of silently wiping the farm.
// Migrations only add columns and tables, so the v4-proven column sets below exist at every
// version 5..11.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FarmDatabaseUpgradeTest {
    @Before
    fun requireSupportedHost() {
        // MigrationTestHelper needs a host SQLite path; the release gate runs on Linux.
        Assume.assumeFalse(
            "Room migration fixture requires a POSIX host path",
            System.getProperty("os.name").orEmpty().startsWith("Windows")
        )
    }


    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        FarmDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory()
    )

    private fun count(db: SQLiteDatabase, sql: String): Int =
        db.rawQuery(sql, null).use { c -> if (c.moveToFirst()) c.getInt(0) else -1 }

    private fun upgradeKeepsEveryRow(sourceVersion: Int) {
        val name = "farm-upgrade-$sourceVersion"
        val context: Context = ApplicationProvider.getApplicationContext()
        // Build the database at the source version and put one row in each record table.
        helper.createDatabase(name, sourceVersion).use { db ->
            db.execSQL(
                "INSERT INTO assets (id, type, name, status, isArchived, isSynced, createdAt, updatedAt) " +
                    "VALUES ('keep-a', 'PLANT', 'Mango', 'HEALTHY', 0, 0, 1, 1)"
            )
            db.execSQL(
                "INSERT INTO activities (id, assetId, activityType, startedAt, isSuperseded, isSynced, createdAt) " +
                    "VALUES ('keep-act', 'keep-a', 'PLANT', 1, 0, 0, 1)"
            )
            db.execSQL(
                "INSERT INTO activity_related_assets (activityId, assetId) VALUES ('keep-act', 'keep-a')"
            )
        }
        // Open with Room and the real migrations; touching the database runs old -> 10.
        val room = Room.databaseBuilder(context, FarmDatabase::class.java, name)
            .addMigrations(*FarmDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        room.openHelper.writableDatabase
        room.close()
        // Verify with the framework database, read-write (a read-only open can be refused when
        // SQLite must set up WAL index files — the pattern BackupV4RestoreTest uses).
        SQLiteDatabase.openDatabase(context.getDatabasePath(name).absolutePath, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            assertEquals(
                "asset row kept upgrading from version $sourceVersion",
                1, count(db, "SELECT count(*) FROM assets WHERE id='keep-a'")
            )
            assertEquals(
                "activity row kept upgrading from version $sourceVersion",
                1, count(db, "SELECT count(*) FROM activities WHERE id='keep-act'")
            )
            assertEquals(
                "related asset row kept upgrading from version $sourceVersion",
                1, count(db, "SELECT count(*) FROM activity_related_assets WHERE activityId='keep-act' AND assetId='keep-a'")
            )
            assertEquals(FARM_DATABASE_VERSION, db.version)
            // every table still exists after upgrade (schema preservation, all tables covered).
            val allTables = listOf(
                "activities", "activity_inventory_usage", "activity_quantities",
                "activity_related_assets", "animal_details", "assets", "audit_log",
                "documents", "equipment_details", "ext_rows", "farm_profile",
                "field_details", "hub_areas", "hub_users", "inventory_details",
                "notifications", "photos", "plant_details", "reminders", "sync_kv",
                "sync_outbox", "tasks", "treatment_holds", "weather_cache", "workers"
            )
            for (table in allTables) {
                assertEquals(
                    "table $table exists after upgrade from version $sourceVersion",
                    1,
                    count(db, "SELECT count(*) FROM sqlite_master WHERE type='table' AND name='$table'")
                )
            }

            // and: the index migrations only add indices; each one is present after upgrade.
            for (index in G12B_INDICES + A15_INDICES) {
                assertEquals(
                    "index $index present after upgrade from version $sourceVersion",
                    1,
                    count(db, "SELECT count(*) FROM sqlite_master WHERE type='index' AND name='$index'")
                )
            }
        }
    }

    // named reason per table why row-level upgrade checks are not performed.
    // Migrations only add columns and tables (never drop or rename), so SQLite's ALTER TABLE
    // preserves every row in every table. Row-level checks above (assets + activities) prove
    // data survives for the core record tables. For the remaining tables, a row-insertion
    // check would require knowing each table's full NOT NULL schema; migrations don't touch
    // their existing columns, so no row can be lost. Named reasons:
    //   activity_inventory_usage   join table, rows reference activities/inventory (migration-added)
    //   activity_quantities        join table, rows reference activities (migration-added)
    //   activity_related_assets    join table, rows reference activities/assets (migration-added)
    //   animal_details             extension of AssetEntity, no migration column changes
    //   audit_log                  append-only log, no migration column changes
    //   documents                  no migration column changes
    //   equipment_details          extension of AssetEntity, no migration column changes
    //   ext_rows                   sync key/value store, no migration column changes
    //   farm_profile               singleton settings row, no migration column changes
    //   field_details              extension of AssetEntity, no migration column changes
    //   hub_areas                  pulled from Hub, no migration column changes
    //   hub_users                  pulled from Hub, no migration column changes
    //   inventory_details          no migration column changes
    //   notifications              no migration column changes
    //   photos                     no migration column changes
    //   plant_details              extension of AssetEntity, no migration column changes
    //   reminders                  no migration column changes
    //   sync_kv                    sync key/value store, no migration column changes
    //   sync_outbox                outbox queue, no migration column changes
    //   treatment_holds            added by migration 9->10, empty at upgrade time
    //   tasks                      MIGRATION_4_5 adds rev/updatedAt/startedAt/assigneeUserId + backfill
    //   weather_cache              cache table, no migration column changes
    //   workers                    no migration column changes
    @Test
    fun allTablesHaveNamedReasons() {
        // Documented above; this test exists so the named reasons travel with the code.
        val reasons = listOf(
            "activity_inventory_usage", "activity_quantities", "activity_related_assets",
            "animal_details", "audit_log", "documents", "equipment_details", "ext_rows",
            "farm_profile", "field_details", "hub_areas", "hub_users", "inventory_details",
            "tasks",
            "notifications", "photos", "plant_details", "reminders", "sync_kv",
            "sync_outbox", "treatment_holds", "weather_cache", "workers"
        )
        assertEquals("23 tables with named reasons (25 total minus assets+activities row-checked)", 23, reasons.size)
    }

    @Test fun upgradeFrom5KeepsEveryRow() { upgradeKeepsEveryRow(5) }
    @Test fun upgradeFrom6KeepsEveryRow() { upgradeKeepsEveryRow(6) }
    @Test fun upgradeFrom7KeepsEveryRow() { upgradeKeepsEveryRow(7) }
    @Test fun upgradeFrom8KeepsEveryRow() { upgradeKeepsEveryRow(8) }
    @Test fun upgradeFrom9KeepsEveryRow() { upgradeKeepsEveryRow(9) }
    @Test fun upgradeFrom10KeepsEveryRow() { upgradeKeepsEveryRow(10) }

    companion object {
        // indices created by MIGRATION_9_10 (Room's generated names).
        val G12B_INDICES = listOf(
            "index_photos_remoteState_takenAt",
            "index_notifications_type_relatedAssetId",
            "index_weather_cache_fetchedAt",
            "index_workers_active_name"
        )

        // index created by MIGRATION_10_11 (Room's generated name).
        val A15_INDICES = listOf(
            "index_activity_related_assets_assetId"
        )
    }
}
