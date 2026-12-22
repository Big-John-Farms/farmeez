package com.farmos.mobile.data.sync

import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import com.farmos.mobile.data.domain.ActivityLifecycleUseCase
import com.farmos.mobile.data.domain.CompleteTaskUseCase
import com.farmos.mobile.data.domain.RecordHarvestUseCase
import com.farmos.mobile.data.domain.StoreActivityUseCase
import com.farmos.mobile.data.local.FarmDatabase
import com.farmos.mobile.data.local.entity.ActivityEntity
import com.farmos.mobile.data.local.entity.ActivityInventoryUsageEntity
import com.farmos.mobile.data.local.entity.ActivityQuantityEntity
import com.farmos.mobile.data.local.entity.ActivityRelatedAssetEntity
import com.farmos.mobile.data.local.entity.ActivityType
import com.farmos.mobile.data.local.entity.AnimalDetailsEntity
import com.farmos.mobile.data.local.entity.AssetEntity
import com.farmos.mobile.data.local.entity.AssetStatus
import com.farmos.mobile.data.local.entity.AssetType
import com.farmos.mobile.data.local.entity.EquipmentDetailsEntity
import com.farmos.mobile.data.local.entity.FieldDetailsEntity
import com.farmos.mobile.data.local.entity.InventoryDetailsEntity
import com.farmos.mobile.data.local.entity.PhotoEntity
import com.farmos.mobile.data.local.entity.PlantDetailsEntity
import com.farmos.mobile.data.local.entity.SyncKvEntity
import com.farmos.mobile.data.local.entity.SyncOutboxEntity
import com.farmos.mobile.data.local.entity.TaskEntity
import com.farmos.mobile.data.local.entity.TaskStatus
import com.farmos.mobile.data.repository.ActivityRepository
import com.farmos.mobile.data.repository.AnimalRepository
import com.farmos.mobile.data.repository.AssetRepository
import com.farmos.mobile.data.repository.EquipmentRepository
import com.farmos.mobile.data.repository.FieldRepository
import com.farmos.mobile.data.repository.InventoryRepository
import com.farmos.mobile.data.repository.PlantRepository
import com.farmos.mobile.data.repository.TaskRepository
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OutboxRecordingTest {
    private lateinit var db: FarmDatabase
    private lateinit var recorder: SyncRecorder

    @Before
    fun setUp() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), FarmDatabase::class.java)
            .allowMainThreadQueries().build()
        recorder = RoomSyncRecorder(db)
        db.syncKvDao().put(SyncKvEntity("device_id", "test-device"))
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun asset(id: String = "a1", type: AssetType = AssetType.PLANT, name: String = "Mango") =
        AssetEntity(id = id, type = type, name = name, qrCodeId = "C" + id.takeLast(4), status = AssetStatus.HEALTHY)

    private suspend fun one(block: suspend () -> Unit): SyncOutboxEntity {
        val before = db.syncOutboxDao().getAll().size
        block()
        val all = db.syncOutboxDao().getAll()
        assertEquals("expected exactly one new outbox row", before + 1, all.size)
        return all.last()
    }

    private fun SyncOutboxEntity.changed(): List<String> = changedJson.removeSurrounding("[", "]")
        .split(",").map { it.trim().trim('"') }.filter { it.isNotEmpty() }

    @Test
    fun repositoriesRecordOneOutboxRowPerWrite() = runBlocking {
        val assetRepo = AssetRepository(db.assetDao(), db, recorder)
        val plantRepo = PlantRepository(db.assetDao(), db.plantDetailsDao(), db, recorder)
        val animalRepo = AnimalRepository(db.assetDao(), db.animalDetailsDao(), db, recorder)
        val equipRepo = EquipmentRepository(db.assetDao(), db.equipmentDetailsDao(), db, recorder)
        val fieldRepo = FieldRepository(db.assetDao(), db.fieldDetailsDao(), db, recorder)
        val invRepo = InventoryRepository(db.assetDao(), db.inventoryDetailsDao(), db, recorder)

        // AssetRepository insert/update/archive/updateWithDetails.
        var row = one { assetRepo.insert(asset("a-simple", AssetType.BUILDING, "Shed")) }
        assertEquals("asset", row.entity)
        assertEquals("upsert", row.action)
        assertTrue(row.changed().contains("name"))
        assertTrue(row.payloadJson.contains("\"type\":\"BUILDING\""))
        row = one { assetRepo.update(assetRepo.getByIdOnce("a-simple")!!.copy(name = "Shed 2")) }
        assertEquals(listOf("name"), row.changed())
        row = one { assetRepo.archive("a-simple") }
        assertEquals("archive", row.action)
        assertTrue(row.payloadJson.contains("\"isArchived\":true"))
        plantRepo.insert(asset("a-plant"), PlantDetailsEntity("a-plant", species = "Mangifera", variety = "Nam"))
        row = one {
            assetRepo.updateWithDetails(assetRepo.getByIdOnce("a-plant")!!.copy(name = "Plant X")) {
                db.plantDetailsDao().update(PlantDetailsEntity("a-plant", species = "Mangifera", variety = "Y"))
            }
        }
        assertEquals(setOf("name", "details.variety"), row.changed().toSet())

        // PlantRepository insert/update/softDelete.
        row = one { plantRepo.insert(asset("p1"), PlantDetailsEntity("p1", species = "Rice", variety = "Jasmine")) }
        assertEquals("asset", row.entity)
        assertTrue(row.changed().contains("details.species"))
        row = one { plantRepo.update(assetRepo.getByIdOnce("p1")!!.copy(name = "Rice 2"), PlantDetailsEntity("p1", species = "Rice", variety = "X")) }
        assertTrue(row.changed().containsAll(listOf("name", "details.variety")))
        row = one { plantRepo.softDelete("p1") }
        assertEquals("archive", row.action)

        // AnimalRepository insert/update/setStatus/softDelete.
        row = one { animalRepo.insert(asset("an1", AssetType.ANIMAL, "Cow"), AnimalDetailsEntity("an1", species = "Bos", breed = "Thai")) }
        assertTrue(row.changed().contains("details.species"))
        row = one { animalRepo.update(assetRepo.getByIdOnce("an1")!!.copy(name = "Cow 2"), AnimalDetailsEntity("an1", species = "Bos", breed = "Angus")) }
        assertTrue(row.changed().contains("details.breed"))
        row = one { animalRepo.setStatus("an1", AssetStatus.SOLD) }
        assertEquals(listOf("status"), row.changed())
        row = one { animalRepo.softDelete("an1") }
        assertEquals("archive", row.action)

        // EquipmentRepository insert/update/recordService/softDelete.
        row = one { equipRepo.insert(asset("eq1", AssetType.EQUIPMENT, "Pump"), EquipmentDetailsEntity("eq1", equipmentType = "Pump", brand = "Honda")) }
        assertTrue(row.changed().contains("details.brand"))
        row = one { equipRepo.update(assetRepo.getByIdOnce("eq1")!!.copy(name = "Pump 2"), EquipmentDetailsEntity("eq1", equipmentType = "Pump", brand = "Kubota")) }
        assertTrue(row.changed().contains("details.brand"))
        row = one { equipRepo.recordService("eq1", 10.0, 123456L) }
        assertTrue(row.changed().contains("details.runningHours"))
        row = one { equipRepo.softDelete("eq1") }
        assertEquals("archive", row.action)

        // FieldRepository insert/update/softDelete.
        row = one { fieldRepo.insert(asset("f1", AssetType.FIELD, "Field"), FieldDetailsEntity("f1", areaValue = 2.0, areaUnit = "rai")) }
        assertTrue(row.changed().contains("details.areaValue"))
        row = one { fieldRepo.update(assetRepo.getByIdOnce("f1")!!, FieldDetailsEntity("f1", areaValue = 3.0, areaUnit = "rai")) }
        assertTrue(row.changed().contains("details.areaValue"))
        row = one { fieldRepo.softDelete("f1") }
        assertEquals("archive", row.action)

        // InventoryRepository insert/update/consume/restock/adjust/softDelete.
        row = one { invRepo.insert(asset("i1", AssetType.INVENTORY_ITEM, "Feed"), InventoryDetailsEntity("i1", category = "Feed", quantity = 10.0, unit = "kg")) }
        assertTrue(row.changed().contains("details.quantity"))
        row = one { invRepo.update(assetRepo.getByIdOnce("i1")!!, InventoryDetailsEntity("i1", category = "Feed 2", quantity = 10.0, unit = "kg")) }
        assertTrue(row.changed().contains("details.category"))
        row = one { invRepo.consume("i1", 2.0) }
        assertEquals(listOf("details.quantity"), row.changed())
        row = one { invRepo.restock("i1", 5.0) }
        assertEquals(listOf("details.quantity"), row.changed())
        row = one { invRepo.adjust("i1", 1.0) }
        assertEquals(listOf("details.quantity"), row.changed())
        row = one { invRepo.softDelete("i1") }
        assertEquals("archive", row.action)
    }

    @Test
    fun activityAndTaskUsecasesRecordOutbox() = runBlocking {
        val assetRepo = AssetRepository(db.assetDao(), db, recorder)
        assetRepo.insert(asset("act-asset", AssetType.ANIMAL, "Cow"))
        assetRepo.insert(asset("inv", AssetType.INVENTORY_ITEM, "Feed"))
        db.inventoryDetailsDao().insert(InventoryDetailsEntity("inv", category = "Feed", quantity = 20.0, unit = "kg"))
        db.animalDetailsDao().insert(AnimalDetailsEntity("act-asset", species = "Bos", isGroup = true, groupCount = 3))
        val activityRepo = ActivityRepository(db.activityDao(), db, recorder)
        val store = StoreActivityUseCase(activityRepo, db.inventoryDetailsDao(), db, recorder)
        val harvest = RecordHarvestUseCase(db.inventoryDetailsDao(), db, recorder)
        val lifecycle = ActivityLifecycleUseCase(db.assetDao(), db.animalDetailsDao(), db.inventoryDetailsDao(), db, recorder)
        val taskRepo = TaskRepository(db.taskDao(), db, recorder)
        val complete = CompleteTaskUseCase(taskRepo)

        val activity = ActivityEntity(id = "log1", assetId = "act-asset", activityType = ActivityType.FEED)
        val qty = ActivityQuantityEntity(id = "q1", activityId = "log1", measure = "WEIGHT", value = 2.0, unit = "kg")
        val usage = ActivityInventoryUsageEntity(id = "u1", activityId = "log1", inventoryAssetId = "inv", quantityUsed = 3.0, unit = "kg")
        val related = ActivityRelatedAssetEntity("log1", "inv")
        val before = db.syncOutboxDao().getAll().size
        store(activity, listOf(qty), listOf(usage), listOf(related))
        val after = db.syncOutboxDao().getAll()
        assertEquals(before + 2, after.size) // log op + inventory asset details.quantity op
        val logRow = after[before]
        assertEquals("log", logRow.entity)
        assertEquals("upsert", logRow.action)
        assertTrue(logRow.payloadJson.contains("\"activityType\":\"FEED\""))
        assertEquals("asset", after[before + 1].entity)
        assertEquals(listOf("details.quantity"), after[before + 1].changed())

        val supersede = one {
            activityRepo.supersede(
                "log1",
                ActivityEntity(id = "log2", assetId = "act-asset", activityType = ActivityType.NOTE, supersedesActivityId = "log1")
            )
        }
        assertEquals("log_supersede", supersede.entity)
        assertTrue(supersede.payloadJson.contains("\"supersedesActivityId\":\"log1\""))

        val harvestRow = one { harvest("inv", listOf(ActivityQuantityEntity(id = "q2", activityId = "log2", measure = "WEIGHT", value = 4.0, unit = "kg"))) }
        assertEquals("asset", harvestRow.entity)
        assertEquals(listOf("details.quantity"), harvestRow.changed())

        val breedingRow = one { lifecycle(ActivityType.BREEDING, "act-asset") }
        assertTrue(breedingRow.changed().contains("details.expectedBirthDate"))
        val spoilRow = one { lifecycle(ActivityType.SPOILAGE, "inv", quantity = 1.0, quantityUnit = "kg") }
        assertEquals(listOf("details.quantity"), spoilRow.changed())
        val saleRow = one { lifecycle(ActivityType.SALE, "act-asset", quantity = 1.0) }
        assertEquals(listOf("details.groupCount"), saleRow.changed())

        // TaskRepository insert/update/complete/start/cancel.
        val task = TaskEntity(id = "t1", title = "Feed fish", dueDate = 1000L)
        var taskRow = one { taskRepo.insert(task) }
        assertEquals("task", taskRow.entity)
        assertEquals("upsert", taskRow.action)
        assertTrue(taskRow.changed().contains("title"))
        taskRow = one { taskRepo.update(task.copy(title = "Feed fish 2")) }
        assertEquals(listOf("title"), taskRow.changed())
        taskRow = one { taskRepo.start("t1") }
        assertEquals("start", taskRow.action)
        taskRow = one { taskRepo.markCompleted("t1", completedByWorkerId = "w1") }
        assertEquals("complete", taskRow.action)
        assertTrue(taskRow.changed().contains("status"))
        val task2 = TaskEntity(id = "t2", title = "Weed")
        taskRepo.insert(task2)
        taskRow = one { taskRepo.cancel("t2") }
        assertEquals("cancel", taskRow.action)
        val task3 = TaskEntity(id = "t3", title = "Water")
        taskRepo.insert(task3)
        taskRow = one { complete("t3") }
        assertEquals("complete", taskRow.action)

        // Photo link row.
        val photo = PhotoEntity(id = "ph1", assetId = "act-asset", localUri = "/tmp/ph1.jpg")
        val photoRow = one {
            db.withTransaction {
                db.photoDao().insert(photo)
                recorder.photo(photo)
            }
        }
        assertEquals("photo_link", photoRow.entity)
        assertEquals("upsert", photoRow.action)
        assertTrue(photoRow.payloadJson.contains("\"photo_id\":\"ph1\""))
    }

    @Test
    fun failedTransactionWritesNoOutboxAndUnpairedIsNoop() = runBlocking {
        val assetRepo = AssetRepository(db.assetDao(), db, recorder)
        val before = db.syncOutboxDao().getAll().size
        val failed = runCatching {
            db.withTransaction {
                db.assetDao().insert(asset("rollback"))
                recorder.asset("rollback", "upsert", null)
                error("boom")
            }
        }
        assertTrue(failed.isFailure)
        assertEquals(before, db.syncOutboxDao().getAll().size)
        assertEquals(null, db.assetDao().getByIdOnce("rollback"))

        val unpaired = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), FarmDatabase::class.java)
            .allowMainThreadQueries().build()
        try {
            val repo = AssetRepository(unpaired.assetDao(), unpaired, RoomSyncRecorder(unpaired))
            repo.insert(asset("no-pair", AssetType.BUILDING, "Shed"))
            assertTrue(unpaired.syncOutboxDao().getAll().isEmpty())
            assertEquals("Shed", unpaired.assetDao().getByIdOnce("no-pair")?.name)
        } finally {
            unpaired.close()
        }
    }
}
