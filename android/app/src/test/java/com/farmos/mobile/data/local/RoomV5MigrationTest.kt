package com.farmos.mobile.data.local

import android.content.Context
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import app.farmeez.model.wholeFarmAssetId
import com.farmos.mobile.data.local.dao.HubAreaDao
import com.farmos.mobile.data.local.dao.HubUserDao
import com.farmos.mobile.data.local.dao.SyncKvDao
import com.farmos.mobile.data.local.dao.SyncOutboxDao
import com.farmos.mobile.data.local.entity.ActivityType
import com.farmos.mobile.data.local.entity.AssetType
import com.farmos.mobile.data.local.entity.DatabaseConverters
import com.farmos.mobile.data.local.entity.HubAreaEntity
import com.farmos.mobile.data.local.entity.HubUserEntity
import com.farmos.mobile.data.local.entity.SyncKvEntity
import com.farmos.mobile.data.local.entity.SyncOutboxEntity
import com.farmos.mobile.data.local.entity.TaskStatus
import com.farmos.mobile.data.local.entity.TreatmentHoldEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Before
import org.junit.Test
import org.junit.Assume
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RoomV5MigrationTest {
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

    @Test
    fun migrate4to5_keepsAllRows_andEveryDaoQueries() {
        runBlocking {
        val dbName = "migration-v5-test"
        helper.createDatabase(dbName, 4).use { db ->
            db.execSQL("INSERT INTO workers (id, name, active) VALUES ('w1', 'Worker', 1)")
            db.execSQL("INSERT INTO assets (id, type, name, qrCodeId, status, isArchived, isSynced, createdAt, updatedAt) VALUES ('a1', 'PLANT', 'Mango', 'CODE1', 'HEALTHY', 0, 0, 100, 200)")
            db.execSQL("INSERT INTO plant_details (assetId, species, yieldTotal) VALUES ('a1', 'Mango', 0)")
            db.execSQL("INSERT INTO animal_details (assetId, species, isGroup, groupCount) VALUES ('a1', 'Cow', 0, 1)")
            db.execSQL("INSERT INTO equipment_details (assetId, equipmentType, runningHours) VALUES ('a1', 'Pump', 0)")
            db.execSQL("INSERT INTO inventory_details (assetId, category, quantity, unit, minimumStock) VALUES ('a1', 'Feed', 10, 'kg', 2)")
            db.execSQL("INSERT INTO field_details (assetId, areaValue, areaUnit) VALUES ('a1', 2.5, 'rai')")
            db.execSQL("INSERT INTO activities (id, assetId, activityType, workerId, startedAt, isSuperseded, isSynced, createdAt) VALUES ('act1', 'a1', 'PLANT', 'w1', 300, 0, 0, 300)")
            db.execSQL("INSERT INTO activity_related_assets (activityId, assetId) VALUES ('act1', 'a1')")
            db.execSQL("INSERT INTO activity_inventory_usage (id, activityId, inventoryAssetId, quantityUsed, unit) VALUES ('u1', 'act1', 'a1', 1.5, 'kg')")
            db.execSQL("INSERT INTO activity_quantities (id, activityId, measure, value, unit) VALUES ('q1', 'act1', 'WEIGHT', 2.0, 'kg')")
            db.execSQL("INSERT INTO tasks (id, title, priority, status, dueDate, completedAt) VALUES ('t1', 'Feed fish', 'NORMAL', 'COMPLETED', 500, 600)")
            db.execSQL("INSERT INTO tasks (id, title, priority, status, dueDate) VALUES ('t2', 'Future task', 'NORMAL', 'OPEN', 9999999999999)")
            db.execSQL("INSERT INTO photos (id, assetId, localUri, takenAt) VALUES ('p1', 'a1', 'file:///p1.jpg', 400)")
            db.execSQL("INSERT INTO documents (id, assetId, filename, storedPath, docType, sizeBytes, addedAt) VALUES ('d1', 'a1', 'x.pdf', '/x', 'RECEIPT', 10, 400)")
            db.execSQL("INSERT INTO reminders (id, type, assetId, dueDate, isCompleted) VALUES ('r1', 'CUSTOM', 'a1', 700, 0)")
            db.execSQL("INSERT INTO notifications (id, title, body, type, isRead, createdAt) VALUES ('n1', 'Hi', 'Body', 'TASK_DUE', 0, 400)")
            db.execSQL("INSERT INTO farm_profile (id, name, ownerName, createdAt, updatedAt) VALUES (1, 'Farm', 'Owner', 1, 1)")
            db.execSQL("INSERT INTO weather_cache (id, latitude, longitude, fetchedAt, expiresAt, payloadJson) VALUES ('wx', 13.0, 100.0, 1, 2, '{}')")
            db.execSQL("INSERT INTO audit_log (id, tableName, recordId, action, timestamp) VALUES ('al1', 'assets', 'a1', 'UPDATE', 400)")
            assertTrue(db.isOpen)
        }

        assertEquals(FARM_DATABASE_VERSION, FarmDatabase.ALL_MIGRATIONS.maxOf { it.endVersion })
        assertEquals(FARM_DATABASE_VERSION, FarmDatabase.ALL_MIGRATIONS.last().endVersion)
        assertEquals(11, FARM_DATABASE_VERSION) // activity_related_assets assetId index bumped 10 -> 11
        val before = System.currentTimeMillis()
        helper.runMigrationsAndValidate(
            dbName, FARM_DATABASE_VERSION, true,
            *FarmDatabase.ALL_MIGRATIONS
        ).close()
        val after = System.currentTimeMillis()

        val context: Context = ApplicationProvider.getApplicationContext()
        val room = Room.databaseBuilder(context, FarmDatabase::class.java, dbName)
            .addMigrations(*FarmDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        try {
            val asset = room.assetDao().getByIdOnce("a1")
            assertNotNull(asset)
            assertEquals("Mango", asset!!.name)
            assertNull(asset.rev)
            assertNull(asset.nameTh)
            assertEquals("PLANT", asset.type.name)
            room.extRowDao().byEntity("ext_sample")
            room.assetDao().getAll().first()
            room.assetDao().getActive().first()
            room.assetDao().getActiveByType(AssetType.PLANT).first()
            room.assetDao().getByQrCode("CODE1")
            room.assetDao().count()
            room.assetDao().getById("a1").first()
            room.assetDao().search("Mango").first()
            room.assetDao().countActiveByType()
            room.assetDao().countActiveByTypeFlow().first()
            room.assetDao().getPlantWithDetails("a1").first()
            room.assetDao().getAnimalWithDetails("a1").first()
            room.assetDao().getEquipmentWithDetails("a1").first()
            room.assetDao().getInventoryWithDetails("a1").first()
            room.assetDao().getFieldWithDetails("a1").first()
            room.assetDao().getAssetWithHistory("a1").first()

            room.plantDetailsDao().getById("a1")
            room.animalDetailsDao().getById("a1")
            room.equipmentDetailsDao().getById("a1")
            room.inventoryDetailsDao().getById("a1")
            room.fieldDetailsDao().getById("a1")

            val activity = room.activityDao().getUnsynced().single()
            assertEquals("act1", activity.id)
            assertNull(activity.rev)
            assertNull(activity.createdByUserId)
            assertEquals(ActivityType.PLANT, activity.activityType)
            room.activityDao().getForAsset("a1").first()
            room.activityDao().getAll().first()
            room.activityDao().countByType().first()
            room.activityDao().getBetween(0, 1000).first()
            room.activityDao().getHarvestBetween(0, 1000)
            room.activityDao().getExpenseActivities(0, 1000)

            val task = room.taskDao().getByIdOnce("t1")!!
            assertEquals(600L, task.updatedAt) // backfilled from completedAt
            val futureTask = room.taskDao().getByIdOnce("t2")!!
            assertTrue("future dueDate must be capped at now", futureTask.updatedAt in before..after)
            assertNull(task.rev)
            assertNull(task.startedAt)
            assertNull(task.assigneeUserId)
            room.taskDao().getAll().first()
            room.taskDao().getById("t1").first()
            room.taskDao().getByStatus(TaskStatus.COMPLETED).first()
            room.taskDao().getToday(0, 1000).first()
            room.taskDao().getUpcoming(0).first()
            room.taskDao().getOverdue(1000).first()
            room.taskDao().getDueBetween(0, 1000).first()
            room.taskDao().getByDateRange(0, 1000).first()
            room.taskDao().getUrgentActive().first()
            room.taskDao().getByAsset("a1").first()
            room.taskDao().search("Feed").first()
            room.taskDao().getAllTasks()

            val photo = room.photoDao().getById("p1")!!
            assertEquals("LOCAL", photo.remoteState)
            assertNull(photo.rev)
            assertNull(photo.sha256)
            room.photoDao().getByAsset("a1").first()
            room.photoDao().getByActivity("act1").first()
            room.documentDao().getById("d1")
            room.documentDao().getByAsset("a1").first()
            room.documentDao().getByActivity("act1").first()
            room.reminderDao().getById("r1")
            room.reminderDao().getUpcoming(0).first()
            room.reminderDao().getByAsset("a1").first()
            room.notificationDao().getAll().first()
            room.notificationDao().getUnread().first()
            room.farmProfileDao().getProfile()
            room.farmProfileDao().getProfileFlow().first()
            room.weatherCacheDao()
            room.workerDao().getById("w1")
            assertNull(room.workerDao().getById("w1")!!.hubUserId)
            assertNull(room.workerDao().getById("w1")!!.nickname)
            room.workerDao().getActive().first()
            room.workerDao().getAllWorkers()

            // New sync tables/DAOs.
            val outbox: SyncOutboxDao = room.syncOutboxDao()
            outbox.insert(
                SyncOutboxEntity(
                    opId = "zzz-parent", entity = "asset", entityId = "a1", action = "upsert",
                    payloadJson = "{}", changedJson = "[\"name\"]", baseRev = null, createdAt = 10
                )
            )
            outbox.insert(
                SyncOutboxEntity(
                    opId = "aaa-child", entity = "log", entityId = "l1", action = "upsert",
                    payloadJson = "{}", changedJson = "[]", baseRev = 3_000_000_000L, createdAt = 10
                )
            )
            // Same createdAt: insertion (rowid) order must put the parent first, not the UUID sort.
            assertEquals(listOf("zzz-parent", "aaa-child"), outbox.byState("PENDING").map { it.opId })
            assertEquals(listOf("zzz-parent", "aaa-child"), outbox.getAll().map { it.opId })
            assertEquals(3_000_000_000L, outbox.getAll().last().baseRev)
            assertEquals(listOf("zzz-parent", "aaa-child"), outbox.pendingFlow().first().map { it.opId })
            // Duplicate op ids abort instead of silently replacing a pending op.
            val dup = runCatching {
                outbox.insert(
                    SyncOutboxEntity(
                        opId = "zzz-parent", entity = "asset", entityId = "a1", action = "upsert",
                        payloadJson = "{}", changedJson = "[]", createdAt = 99
                    )
                )
            }
            assertTrue(dup.isFailure)
            assertEquals(2, outbox.count("PENDING"))
            outbox.mark("zzz-parent", "SENT")
            assertEquals(1, outbox.count("SENT"))
            outbox.pruneSent(Long.MAX_VALUE)
            val kv: SyncKvDao = room.syncKvDao()
            kv.put(SyncKvEntity("cursor", "7"))
            assertEquals("7", kv.get("cursor"))
            kv.getAll()
            val areas: HubAreaDao = room.hubAreaDao()
            areas.upsert(HubAreaEntity("ar1", "Field", null, "field", true, 3))
            assertEquals("Field", areas.getById("ar1")!!.name)
            areas.getActive().first()
            areas.getAll()
            val users: HubUserDao = room.hubUserDao()
            users.upsert(HubUserEntity("u1", "Somchai", "owner", 2))
            assertEquals("Somchai", users.getById("u1")!!.displayName)
            assertNull(users.getById("u1")!!.nickname)
            users.getAll()
        } finally {
            room.close()
        }
        }
    }

    @Test
    fun migrate7to8_addsNicknameColumnsAndKeepsRows() {
        runBlocking {
            val dbName = "migration-v8-test"
            helper.createDatabase(dbName, 7).use { db ->
                db.execSQL("INSERT INTO workers (id, name, active, hubUserId) VALUES ('w1', 'Khun Somchai Jaidee', 1, NULL)")
                db.execSQL("INSERT INTO hub_users (id, displayName, role, rev) VALUES ('u1', 'Malee Wong', 'worker', 2)")
            }
            helper.runMigrationsAndValidate(
                dbName, FARM_DATABASE_VERSION, true,
                FarmDatabase.MIGRATION_7_8, FarmDatabase.MIGRATION_8_9, FarmDatabase.MIGRATION_9_10, FarmDatabase.MIGRATION_10_11
            ).close()
            val context: Context = ApplicationProvider.getApplicationContext()
            val room = Room.databaseBuilder(context, FarmDatabase::class.java, dbName)
                .addMigrations(*FarmDatabase.ALL_MIGRATIONS)
                .allowMainThreadQueries()
                .build()
            try {
                val worker = room.workerDao().getById("w1")!!
                assertEquals("Khun Somchai Jaidee", worker.name)
                assertNull(worker.nickname)
                room.workerDao().update(worker.copy(nickname = "Somchai"))
                assertEquals("Somchai", room.workerDao().getById("w1")!!.nickname)
                val user = room.hubUserDao().getById("u1")!!
                assertEquals("Malee Wong", user.displayName)
                assertNull(user.nickname)
                room.hubUserDao().upsert(user.copy(nickname = "Malee"))
                assertEquals("Malee", room.hubUserDao().getById("u1")!!.nickname)
            } finally {
                room.close()
            }
        }
    }

    @Test
    fun migrate8to9_addsTreatmentHoldsTableAndKeepsRows() {
        runBlocking {
            val dbName = "migration-v9-test"
            helper.createDatabase(dbName, 8).use { db ->
                db.execSQL("INSERT INTO assets (id, type, name, status, isArchived, isSynced, createdAt, updatedAt) VALUES ('keep-a', 'ANIMAL', 'Moo Moo', 'HEALTHY', 0, 0, 1, 1)")
                db.execSQL("INSERT INTO activities (id, assetId, activityType, startedAt, isSuperseded, isSynced, createdAt) VALUES ('keep-act', 'keep-a', 'VACCINATE', 1, 0, 0, 1)")
            }
            helper.runMigrationsAndValidate(
                dbName, FARM_DATABASE_VERSION, true, FarmDatabase.MIGRATION_8_9, FarmDatabase.MIGRATION_9_10, FarmDatabase.MIGRATION_10_11
            ).close()
            val context: Context = ApplicationProvider.getApplicationContext()
            val room = Room.databaseBuilder(context, FarmDatabase::class.java, dbName)
                .addMigrations(*FarmDatabase.ALL_MIGRATIONS)
                .allowMainThreadQueries()
                .build()
            try {
                assertEquals("Moo Moo", room.assetDao().getByIdOnce("keep-a")?.name)
                assertEquals("keep-act", room.activityDao().getByIdOnce("keep-act")?.id)
                val hold = TreatmentHoldEntity(
                    id = "h1", assetId = "keep-a", productName = "Oxytetracycline",
                    reason = "Wound", outputType = "meat", treatedOn = "2026-12-20",
                    releaseDate = "2027-01-03", releaseSource = "Product label"
                )
                room.treatmentHoldDao().insert(hold)
                assertEquals(hold, room.treatmentHoldDao().getById("h1"))
                room.treatmentHoldDao().observeAll().first()
            } finally {
                room.close()
            }
        }
    }

    @Test
    fun migrate10to11_addsRelatedAssetIndexAndKeepsRows() {
        runBlocking {
            val dbName = "migration-v11-test"
            helper.createDatabase(dbName, 10).use { db ->
                db.execSQL("INSERT INTO assets (id, type, name, status, isArchived, isSynced, createdAt, updatedAt) VALUES ('keep-a', 'ANIMAL', 'Moo Moo', 'HEALTHY', 0, 0, 1, 1)")
                db.execSQL("INSERT INTO activities (id, assetId, activityType, startedAt, isSuperseded, isSynced, createdAt) VALUES ('keep-act', 'keep-a', 'VACCINATE', 1, 0, 0, 1)")
                db.execSQL("INSERT INTO activity_related_assets (activityId, assetId) VALUES ('keep-act', 'keep-a')")
            }
            helper.runMigrationsAndValidate(
                dbName, FARM_DATABASE_VERSION, true, FarmDatabase.MIGRATION_10_11
            ).close()
            val context: Context = ApplicationProvider.getApplicationContext()
            val room = Room.databaseBuilder(context, FarmDatabase::class.java, dbName)
                .addMigrations(*FarmDatabase.ALL_MIGRATIONS)
                .allowMainThreadQueries()
                .build()
            try {
                assertEquals("Moo Moo", room.assetDao().getByIdOnce("keep-a")?.name)
                assertEquals("keep-act", room.activityDao().getByIdOnce("keep-act")?.id)
            } finally {
                room.close()
            }
            val db = android.database.sqlite.SQLiteDatabase.openDatabase(
                context.getDatabasePath(dbName).absolutePath, null,
                android.database.sqlite.SQLiteDatabase.OPEN_READWRITE
            )
            db.use {
                it.rawQuery("SELECT count(*) FROM activity_related_assets WHERE activityId='keep-act' AND assetId='keep-a'", null).use { c ->
                    assertTrue(c.moveToFirst())
                    assertEquals(1, c.getInt(0))
                }
                it.rawQuery("SELECT count(*) FROM sqlite_master WHERE type='index' AND name='index_activity_related_assets_assetId'", null).use { c ->
                    assertTrue(c.moveToFirst())
                    assertEquals(1, c.getInt(0))
                }
                assertEquals(FARM_DATABASE_VERSION, it.version)
            }
        }
    }

    @Test
    fun enumConvertersRoundTripNewActivityTypes() {
        val c = DatabaseConverters()
        for (type in listOf(ActivityType.DEATH, ActivityType.MOVEMENT, ActivityType.HARVEST)) {
            assertEquals(type.name, c.fromActivityType(type))
            assertEquals(type, c.toActivityType(type.name))
        }
    }

    @Test
    fun wholeFarmPlaceholderMatchesHubUuid5() {
        // Computed with Python uuid.uuid5(uuid.NAMESPACE_URL, "farmeez:test-hub:whole-farm").
        assertEquals("509597f1-5155-513f-bbe6-2cc25940143b", wholeFarmAssetId("test-hub"))
        val asset = wholeFarmPlaceholderAsset("test-hub")
        assertEquals(AssetType.LOCATION, asset.type)
        assertEquals("ทั้งฟาร์ม / Whole farm", asset.name)
    }
}
