package com.farmos.mobile.feature.activities

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.farmos.mobile.R
import com.farmos.mobile.data.ActivityPickerPreferences
import com.farmos.mobile.data.domain.ActivityLifecycleUseCase
import com.farmos.mobile.data.domain.RecordHarvestUseCase
import com.farmos.mobile.data.domain.RecordUndoManager
import com.farmos.mobile.data.domain.StoreActivityUseCase
import com.farmos.mobile.data.holds.TreatmentHoldRepository
import com.farmos.mobile.data.local.FarmDatabase
import com.farmos.mobile.data.local.entity.ActivityType
import com.farmos.mobile.data.local.entity.AnimalDetailsEntity
import com.farmos.mobile.data.local.entity.AssetEntity
import com.farmos.mobile.data.local.entity.AssetStatus
import com.farmos.mobile.data.local.entity.AssetType
import com.farmos.mobile.data.local.entity.SyncKvEntity
import com.farmos.mobile.data.local.entity.TaskEntity
import com.farmos.mobile.data.local.entity.TaskStatus
import com.farmos.mobile.data.media.PhotoStorageManager
import com.farmos.mobile.data.repository.ActivityRepository
import com.farmos.mobile.data.repository.AssetRepository
import com.farmos.mobile.data.repository.TaskRepository
import com.farmos.mobile.data.sync.RoomSyncRecorder
import com.farmos.mobile.data.weigh.WeighDraft
import com.farmos.mobile.data.weigh.WeighSampleRepository
import com.farmos.mobile.data.weigh.WeighSaveResult
import com.farmos.mobile.feature.weigh.WeighRules
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * G23 proof on the Weight form: 5 animals and 25 kg save a 5 kg average as one weigh_sample
 * op (no generic log), missing/zero numbers are refused, and earlier samples feed the line.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WeighRecordFlowTest {

    private lateinit var context: Context
    private lateinit var db: FarmDatabase
    private lateinit var repository: WeighSampleRepository
    private lateinit var vm: QuickLogViewModel

    private val animal = AssetEntity(
        id = "animal-1", type = AssetType.ANIMAL, name = "Moo Moo", status = AssetStatus.HEALTHY
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, FarmDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        runBlocking {
            db.syncKvDao().put(SyncKvEntity("device_id", "d1"))
            db.assetDao().insert(animal)
            db.animalDetailsDao().insert(AnimalDetailsEntity(animal.id, species = "Bos", isGroup = true, groupCount = 5))
        }
        repository = WeighSampleRepository(db, RoomSyncRecorder(db))
        vm = newViewModel()
        waitFor { vm.assets.value.any { it.id == animal.id } }
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    private fun newViewModel(savedState: SavedStateHandle = SavedStateHandle()): QuickLogViewModel {
        val assetRepo = AssetRepository(db.assetDao(), db, RoomSyncRecorder(db))
        val activityRepo = ActivityRepository(db.activityDao(), db, RoomSyncRecorder(db))
        val invDao = db.inventoryDetailsDao()
        return QuickLogViewModel(
            context = context,
            storeActivityUseCase = StoreActivityUseCase(activityRepo, invDao, db, RoomSyncRecorder(db)),
            recordHarvestUseCase = RecordHarvestUseCase(invDao, db, RoomSyncRecorder(db)),
            activityLifecycleUseCase = ActivityLifecycleUseCase(
                db.assetDao(), db.animalDetailsDao(), invDao, db, RoomSyncRecorder(db)
            ),
            photoDao = db.photoDao(),
            database = db,
            syncRecorder = RoomSyncRecorder(db),
            photoStorage = PhotoStorageManager(context),
            activityDao = db.activityDao(),
            inventoryDetailsDao = invDao,
            animalDetailsDao = db.animalDetailsDao(),
            pickerPrefs = ActivityPickerPreferences(context),
            undoManager = RecordUndoManager(db.activityDao(), db.photoDao(), PhotoStorageManager(context), db),
            treatmentHoldRepository = TreatmentHoldRepository(db, RoomSyncRecorder(db)),
            weighSampleRepository = repository,
            assetRepository = assetRepo,
            taskRepository = TaskRepository(db.taskDao(), db, RoomSyncRecorder(db)),
            savedStateHandle = savedState
        )
    }

    private fun waitFor(timeoutMs: Long = 5_000, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (!condition()) {
            if (System.currentTimeMillis() > end) throw AssertionError("condition not met in ${timeoutMs}ms")
            Thread.sleep(10)
        }
    }

    private fun localDay(millis: Long = System.currentTimeMillis()): String =
        java.time.Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate().toString()

    @Test
    fun fiveAnimalsAt25kgSaveOneWeighSampleAndOneOp() = runBlocking {
        val zone = ZoneId.systemDefault()
        val chosen = LocalDate.now(zone).atStartOfDay(zone).toInstant().toEpochMilli()
        vm.setType(ActivityType.WEIGHT)
        vm.setAssetId(animal.id)
        vm.setDate(chosen)
        vm.setWeighCount("5")
        vm.setWeighTotal("25")
        vm.setNotes("after feed")
        // Unit has no default and is required by the Hub contract.
        assertEquals("", vm.weighUnit.value)
        vm.save(null)
        waitFor { vm.saveFailed.value }
        assertEquals(R.string.weigh_error_unit_missing, vm.weighErrorRes.value)
        assertTrue(repository.getAllOnce().isEmpty())
        assertTrue(db.syncOutboxDao().getAll().isEmpty())

        vm.setWeighUnit("kg")
        vm.save(null)
        waitFor { vm.saved.value || vm.saveFailed.value }
        assertFalse("save failed", vm.saveFailed.value)
        assertTrue(vm.saved.value)

        val sample = repository.getAllOnce().single()
        assertEquals(animal.id, sample.assetId)
        assertEquals(localDay(chosen), sample.day)
        assertEquals(5, sample.sampleCount)
        assertEquals("25.000", WeighRules.formatWire(sample.totalWeight))
        assertEquals("5.000", WeighRules.formatWire(sample.avgWeight))
        assertEquals("kg", sample.unit)
        assertEquals("after feed", sample.note)
        assertEquals("a weighing is not a generic activity log", 0, db.activityDao().getAllOnce().size)

        val ops = db.syncOutboxDao().getAll()
        assertEquals(1, ops.size)
        assertEquals("weigh_sample", ops[0].entity)
        assertEquals("upsert", ops[0].action)
        assertTrue(ops[0].payloadJson.contains("\"avgWeight\":\"5.000\""))
        assertTrue(ops[0].payloadJson.contains("\"sampleCount\":5"))

        vm.consumeSaved()
        assertEquals("", vm.weighCount.value)
        assertEquals("", vm.weighTotal.value)
        assertEquals("", vm.weighUnit.value)
        assertNull(vm.weighErrorRes.value)
    }

    @Test
    fun missingOrZeroCountAndWeightAreRefused() = runBlocking {
        vm.setType(ActivityType.WEIGHT)
        vm.setAssetId(animal.id)

        vm.save(null)
        waitFor { vm.saveFailed.value }
        assertEquals(R.string.weigh_error_count_missing, vm.weighErrorRes.value)
        assertTrue(db.extRowDao().byEntity("weigh_sample").isEmpty())

        vm.setWeighCount("5")
        vm.save(null)
        waitFor { vm.saveFailed.value && vm.weighErrorRes.value == R.string.weigh_error_total_missing }
        assertEquals(R.string.weigh_error_total_missing, vm.weighErrorRes.value)

        vm.setWeighTotal("0")
        vm.save(null)
        waitFor { vm.saveFailed.value && vm.weighErrorRes.value == R.string.weigh_error_total }
        assertEquals(R.string.weigh_error_total, vm.weighErrorRes.value)

        vm.setWeighTotal("25")
        vm.setWeighCount("0")
        vm.save(null)
        waitFor { vm.saveFailed.value && vm.weighErrorRes.value == R.string.weigh_error_count }
        assertEquals(R.string.weigh_error_count, vm.weighErrorRes.value)

        assertFalse(vm.saved.value)
        assertTrue(repository.getAllOnce().isEmpty())
        assertTrue(db.syncOutboxDao().getAll().isEmpty())
    }

    @Test
    fun earlierSamplesLoadForTheGrowthLine() = runBlocking {
        assertEquals(
            WeighSaveResult.Saved("w1"),
            repository.save(WeighDraft("w1", animal.id, "2026-12-01", "5", "20", "kg", null))
        )
        assertEquals(
            WeighSaveResult.Saved("w2"),
            repository.save(WeighDraft("w2", animal.id, "2026-12-15", "5", "25", "kg", null))
        )
        vm.setType(ActivityType.WEIGHT)
        vm.setAssetId(animal.id)
        waitFor { vm.weighExisting.value.size == 2 }

        val line = WeighRules.growthLine(vm.weighExisting.value)
        assertEquals(listOf("2026-12-01", "2026-12-15"), line.map { it.day })
        assertEquals(listOf("4.000", "5.000"), line.map { WeighRules.formatWire(it.avgWeight) })
        assertEquals("+1", WeighRules.formatDelta(WeighRules.growthDelta(vm.weighExisting.value)!!))
        // Live preview for the next batch: 5 animals, 25 kg -> 5 kg average.
        assertEquals("5", WeighRules.formatDisplay(WeighRules.previewAverage("25", "5")!!))
    }

    @Test
    fun theUnitIsFreeTextAndSavedAsTyped() = runBlocking {
        vm.setType(ActivityType.WEIGHT)
        vm.setAssetId(animal.id)
        vm.setWeighCount("2")
        vm.setWeighTotal("10.5")
        vm.setWeighUnit("lb")
        vm.save(null)
        waitFor { vm.saved.value || vm.saveFailed.value }
        assertFalse("custom unit should save", vm.saveFailed.value)
        val sample = repository.getAllOnce().single()
        assertEquals("lb", sample.unit)
        assertEquals("5.250", WeighRules.formatWire(sample.avgWeight))
        assertTrue(db.syncOutboxDao().getAll().single().payloadJson.contains("\"unit\":\"lb\""))
    }

    @Test
    fun weighingClosesTheOriginatingTask() = runBlocking {
        db.taskDao().insert(
            TaskEntity(id = "task-1", title = "Weigh the calf", assetId = animal.id, status = TaskStatus.OPEN)
        )
        val taskVm = newViewModel(SavedStateHandle(mapOf("taskId" to "task-1")))
        waitFor { taskVm.assets.value.any { it.id == animal.id } }
        taskVm.setType(ActivityType.WEIGHT)
        taskVm.setAssetId(animal.id)
        taskVm.setWeighCount("5")
        taskVm.setWeighTotal("25")
        taskVm.setWeighUnit("kg")
        taskVm.save(null)
        waitFor { taskVm.saved.value || taskVm.saveFailed.value }
        assertFalse(taskVm.saveFailed.value)
        assertEquals(TaskStatus.COMPLETED, db.taskDao().getByIdOnce("task-1")!!.status)
    }
}
