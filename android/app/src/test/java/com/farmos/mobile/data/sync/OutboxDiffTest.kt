package com.farmos.mobile.data.sync

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.farmos.mobile.data.domain.CompleteTaskUseCase
import com.farmos.mobile.data.local.FarmDatabase
import com.farmos.mobile.data.local.entity.AnimalDetailsEntity
import com.farmos.mobile.data.local.entity.AssetEntity
import com.farmos.mobile.data.local.entity.AssetStatus
import com.farmos.mobile.data.local.entity.AssetType
import com.farmos.mobile.data.local.entity.EquipmentDetailsEntity
import com.farmos.mobile.data.local.entity.InventoryDetailsEntity
import com.farmos.mobile.data.local.entity.PlantDetailsEntity
import com.farmos.mobile.data.local.entity.SyncKvEntity
import com.farmos.mobile.data.local.entity.SyncOutboxEntity
import com.farmos.mobile.data.local.entity.TaskEntity
import com.farmos.mobile.data.local.entity.WorkerEntity
import com.farmos.mobile.data.repository.AnimalRepository
import com.farmos.mobile.data.repository.AssetRepository
import com.farmos.mobile.data.repository.EquipmentRepository
import com.farmos.mobile.data.repository.InventoryRepository
import com.farmos.mobile.data.repository.PlantRepository
import com.farmos.mobile.data.repository.TaskRepository
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OutboxDiffTest {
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
    fun tearDown() = db.close()

    private fun asset(id: String, type: AssetType, name: String = "A", rev: Long? = null, status: AssetStatus = AssetStatus.HEALTHY) =
        AssetEntity(id = id, type = type, name = name, qrCodeId = "C" + id.takeLast(4), status = status, rev = rev)

    private suspend fun rowsSince(before: Int): List<SyncOutboxEntity> =
        db.syncOutboxDao().getAll().drop(before)

    private fun SyncOutboxEntity.changed(): List<String> = changedJson.removeSurrounding("[", "]")
        .split(",").map { it.trim().trim('"') }.filter { it.isNotEmpty() }

    @Test
    fun baseRevDefaultsToLocalRowRevAndIsNullForNewRows() = runBlocking {
        val repo = AssetRepository(db.assetDao(), db, recorder)
        repo.insert(asset("new", AssetType.BUILDING, "Shed"))
        val insertRow = db.syncOutboxDao().getAll().single()
        assertEquals(null, insertRow.baseRev)

        db.assetDao().insert(asset("synced", AssetType.BUILDING, "Old", rev = 7))
        val before = db.syncOutboxDao().getAll().size
        repo.update(asset("synced", AssetType.BUILDING, "New", rev = 7))
        val row = rowsSince(before).single()
        assertEquals(7L, row.baseRev)
    }

    @Test
    fun changedDiffOnlyIncludesActualBaseAndDetailChanges() = runBlocking {
        val assetRepo = AssetRepository(db.assetDao(), db, recorder)
        val invRepo = InventoryRepository(db.assetDao(), db.inventoryDetailsDao(), db, recorder)
        val animalRepo = AnimalRepository(db.assetDao(), db.animalDetailsDao(), db, recorder)
        val equipRepo = EquipmentRepository(db.assetDao(), db.equipmentDetailsDao(), db, recorder)
        val plantRepo = PlantRepository(db.assetDao(), db.plantDetailsDao(), db, recorder)

        // Name-only edit through the UpdateWithDetails callback must not list unchanged details.
        invRepo.insert(asset("inv", AssetType.INVENTORY_ITEM, "Feed"), InventoryDetailsEntity("inv", category = "Feed", quantity = 10.0, unit = "kg"))
        var before = db.syncOutboxDao().getAll().size
        assetRepo.updateWithDetails(db.assetDao().getByIdOnce("inv")!!.copy(name = "Feed 2")) {
            db.inventoryDetailsDao().update(InventoryDetailsEntity("inv", category = "Feed", quantity = 10.0, unit = "kg"))
        }
        var row = rowsSince(before).single()
        assertEquals(listOf("name"), row.changed())
        assertFalse(row.payloadJson.contains("details.quantity\",\"changed"))

        // Fields that the old hand-written lists missed are diffed from the payloads.
        animalRepo.insert(asset("an", AssetType.ANIMAL, "Cow"), AnimalDetailsEntity("an", species = "Bos", isGroup = true, groupCount = 3, weightKg = 100.0))
        before = db.syncOutboxDao().getAll().size
        animalRepo.update(
            db.assetDao().getByIdOnce("an")!!,
            AnimalDetailsEntity("an", species = "Bos", isGroup = true, groupCount = 4, weightKg = 120.0)
        )
        row = rowsSince(before).single()
        assertEquals(setOf("details.groupCount", "details.weightKg"), row.changed().toSet())

        equipRepo.insert(asset("eq", AssetType.EQUIPMENT, "Pump"), EquipmentDetailsEntity("eq", equipmentType = "Pump", fuelType = "Diesel"))
        before = db.syncOutboxDao().getAll().size
        equipRepo.update(db.assetDao().getByIdOnce("eq")!!, EquipmentDetailsEntity("eq", equipmentType = "Pump", fuelType = "Electric"))
        row = rowsSince(before).single()
        assertEquals(setOf("details.fuelType"), row.changed().toSet())

        plantRepo.insert(asset("pl", AssetType.PLANT, "Mango"), PlantDetailsEntity("pl", species = "Mangifera", plantDate = 1000L))
        before = db.syncOutboxDao().getAll().size
        plantRepo.update(db.assetDao().getByIdOnce("pl")!!, PlantDetailsEntity("pl", species = "Mangifera", plantDate = 2000L))
        row = rowsSince(before).single()
        assertEquals(setOf("details.plantDate"), row.changed().toSet())

        before = db.syncOutboxDao().getAll().size
        invRepo.update(db.assetDao().getByIdOnce("inv")!!, InventoryDetailsEntity("inv", category = "Feed", quantity = 10.0, unit = "kg", expiryDate = 55L))
        row = rowsSince(before).single()
        assertEquals(setOf("details.expiryDate"), row.changed().toSet())
    }

    @Test
    fun taskSendsLocalDateAndKeepsAssigneeUserIdNullForLocalWorkers() = runBlocking {
        val taskRepo = TaskRepository(db.taskDao(), db, recorder)
        db.workerDao().insert(WorkerEntity(id = "local-worker-id", name = "Local"))
        taskRepo.insert(TaskEntity(id = "t-local", title = "Feed", assignedWorkerId = "local-worker-id", dueDate = null))
        val row = db.syncOutboxDao().getAll().single()
        val expectedToday = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        assertTrue(row.payloadJson.contains("\"dueDate\":$expectedToday"))
        assertTrue(row.payloadJson.contains("\"assignedWorkerId\":\"local-worker-id\""))
        assertTrue(row.payloadJson.contains("\"assigneeUserId\":null"))
        assertTrue(row.changed().contains("dueDate"))
    }

    @Test
    fun taskCompletionSendsOnlyTypedNoteAndRecordsOnce() = runBlocking {
        val taskRepo = TaskRepository(db.taskDao(), db, recorder)
        val complete = CompleteTaskUseCase(taskRepo)
        taskRepo.insert(TaskEntity(id = "t-note", title = "Net", notes = "Use the small net", dueDate = 1000L))
        var before = db.syncOutboxDao().getAll().size
        complete("t-note", completedByWorkerId = "w1", completionNote = "All done")
        var newRows = rowsSince(before)
        assertEquals(1, newRows.size)
        var row = newRows.single()
        assertEquals("task", row.entity)
        assertEquals("complete", row.action)
        assertTrue(row.payloadJson.contains("\"notes\":\"All done\""))
        assertTrue(row.payloadJson.contains("\"completedAt\":"))
        assertFalse(row.payloadJson.contains("Use the small net"))
        assertTrue(row.changed().containsAll(listOf("status", "completedAt", "completedByWorkerId", "notes")))
        assertTrue(db.taskDao().getByIdOnce("t-note")!!.notes!!.contains("Use the small net"))
        assertTrue(db.taskDao().getByIdOnce("t-note")!!.notes!!.contains("All done"))

        taskRepo.insert(TaskEntity(id = "t-plain", title = "Weed", notes = "Existing", dueDate = 1000L))
        before = db.syncOutboxDao().getAll().size
        complete("t-plain")
        row = rowsSince(before).single()
        assertEquals("complete", row.action)
        assertFalse(row.payloadJson.contains("notes"))
        assertTrue(row.payloadJson.contains("\"completedAt\":"))
        assertFalse(row.changed().contains("notes"))

        // Offline start sends startedAt (not a future or missing time).
        taskRepo.insert(TaskEntity(id = "t-start", title = "Start", dueDate = 1000L))
        before = db.syncOutboxDao().getAll().size
        taskRepo.start("t-start")
        row = rowsSince(before).single()
        assertEquals("start", row.action)
        val startedAt = db.taskDao().getByIdOnce("t-start")!!.startedAt
        assertTrue(startedAt != null)
        assertTrue(row.payloadJson.contains("\"startedAt\":$startedAt"))
        assertTrue(row.changed().contains("startedAt"))
    }
}
