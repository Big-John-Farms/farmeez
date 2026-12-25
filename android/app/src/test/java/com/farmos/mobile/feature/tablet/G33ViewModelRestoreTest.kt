package com.farmos.mobile.feature.tablet

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.farmos.mobile.data.ActivityPickerPreferences
import com.farmos.mobile.data.domain.ActivityLifecycleUseCase
import com.farmos.mobile.data.domain.RecordHarvestUseCase
import com.farmos.mobile.data.domain.RecordUndoManager
import com.farmos.mobile.data.domain.StoreActivityUseCase
import com.farmos.mobile.data.local.FarmDatabase
import com.farmos.mobile.data.local.entity.ActivityType
import com.farmos.mobile.data.local.entity.AssetEntity
import com.farmos.mobile.data.local.entity.AssetType
import com.farmos.mobile.data.local.entity.InventoryDetailsEntity
import com.farmos.mobile.data.local.entity.TaskEntity
import com.farmos.mobile.data.local.entity.TaskPriority
import com.farmos.mobile.data.local.entity.WorkerEntity
import com.farmos.mobile.data.media.PhotoStorageManager
import com.farmos.mobile.data.repository.ActivityRepository
import com.farmos.mobile.data.repository.AssetRepository
import com.farmos.mobile.data.repository.TaskRepository
import com.farmos.mobile.data.repository.WorkerRepository
import com.farmos.mobile.data.sync.NoopSyncRecorder
import com.farmos.mobile.feature.activities.QuickLogViewModel
import com.farmos.mobile.feature.tasks.AddTaskViewModel
import com.farmos.mobile.feature.workers.AddWorkerViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * SRP A3.3: "no typing lost when turned". ViewModel form fields are stored in
 * SavedStateHandle; recreating each ViewModel from a copy of the saved handle mirrors what
 * Android does on activity/configuration recreation and process death. Private
 * QuickLogViewModel/TaskRepository wiring mirrors the existing QuickLogRecordFlowTest.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class G33ViewModelRestoreTest {

    private lateinit var context: Context
    private lateinit var db: FarmDatabase

    private val animal = AssetEntity(id = "animal-1", type = AssetType.ANIMAL, name = "Moo Moo")
    private val feedBag = AssetEntity(id = "inv-1", type = AssetType.INVENTORY_ITEM, name = "Feed bag")

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("activity_picker", Context.MODE_PRIVATE).edit().clear().commit()
        db = Room.inMemoryDatabaseBuilder(context, FarmDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        runBlocking {
            db.assetDao().insert(animal)
            db.assetDao().insert(feedBag)
            db.inventoryDetailsDao().insert(
                InventoryDetailsEntity(
                    assetId = feedBag.id, category = "Feed", quantity = 100.0, unit = "bag", unitCost = 10.0
                )
            )
        }
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    private fun waitFor(timeoutMs: Long = 5_000, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (!condition()) {
            if (System.currentTimeMillis() > end) throw AssertionError("condition not met in ${timeoutMs}ms")
            Thread.sleep(10)
        }
    }

    /** What Android stores and hands back to a recreated screen. */
    private fun copyHandle(handle: SavedStateHandle): SavedStateHandle {
        val copy = SavedStateHandle()
        handle.keys().forEach { key -> handle.get<Any?>(key)?.let { copy[key] = it } }
        return copy
    }

    private fun newQuickLog(handle: SavedStateHandle): QuickLogViewModel {
        val assetRepo = AssetRepository(db.assetDao(), db, NoopSyncRecorder)
        val activityRepo = ActivityRepository(db.activityDao(), db, NoopSyncRecorder)
        val invDao = db.inventoryDetailsDao()
        val photoStorage = PhotoStorageManager(context)
        return QuickLogViewModel(
            context = context,
            storeActivityUseCase = StoreActivityUseCase(activityRepo, invDao, db, NoopSyncRecorder),
            recordHarvestUseCase = RecordHarvestUseCase(invDao, db, NoopSyncRecorder),
            activityLifecycleUseCase = ActivityLifecycleUseCase(
                db.assetDao(), db.animalDetailsDao(), invDao, db, NoopSyncRecorder
            ),
            photoDao = db.photoDao(),
            database = db,
            syncRecorder = NoopSyncRecorder,
            photoStorage = photoStorage,
            activityDao = db.activityDao(),
            inventoryDetailsDao = invDao,
            animalDetailsDao = db.animalDetailsDao(),
            pickerPrefs = ActivityPickerPreferences(context),
            undoManager = RecordUndoManager(db.activityDao(), db.photoDao(), photoStorage, db),
            treatmentHoldRepository = com.farmos.mobile.data.holds.TreatmentHoldRepository(db, NoopSyncRecorder),
            weighSampleRepository = com.farmos.mobile.data.weigh.WeighSampleRepository(db, NoopSyncRecorder),
            assetRepository = assetRepo,
            taskRepository = TaskRepository(db.taskDao(), db, NoopSyncRecorder),
            savedStateHandle = handle
        )
    }

    @Test
    fun quickLogTypedFieldsSurviveRecreationFromSavedState() {
        val handle = SavedStateHandle(mapOf("assetId" to animal.id))
        val vm = newQuickLog(handle)
        waitFor { vm.assets.value.size >= 2 }

        vm.setType(ActivityType.FEED)
        vm.setAssetId(animal.id)
        vm.setNotes("Fed two bags of pellets")
        vm.setYieldKg("12.5")
        vm.setHoldProduct("Oxytetracycline")
        vm.setHoldReason("Respiratory")
        vm.setHoldOutput("meat")
        vm.setHoldDays("7")
        vm.setHoldSource("label")
        vm.setHoldNote("from the blue bottle")
        vm.setWeighCount("5")
        vm.setWeighTotal("25")
        vm.setWeighUnit("kg")
        vm.setAmountText("3")
        vm.setAmountUnit("bag")
        vm.setSaleMoneyText("250")
        vm.setHarvestToInventoryId(feedBag.id)
        vm.setYieldUnit("kg")
        vm.setDate(1_800_000_000_000L)

        val restored = newQuickLog(copyHandle(handle))
        assertEquals("Fed two bags of pellets", restored.notes.value)
        assertEquals("12.5", restored.yieldKg.value)
        assertEquals("kg", restored.yieldUnit.value)
        assertEquals(ActivityType.FEED, restored.type.value)
        assertEquals(animal.id, restored.assetId.value)
        assertEquals("Oxytetracycline", restored.holdProduct.value)
        assertEquals("Respiratory", restored.holdReason.value)
        assertEquals("meat", restored.holdOutput.value)
        assertEquals("7", restored.holdDays.value)
        assertEquals("label", restored.holdSource.value)
        assertEquals("from the blue bottle", restored.holdNote.value)
        assertEquals("5", restored.weighCount.value)
        assertEquals("25", restored.weighTotal.value)
        assertEquals("kg", restored.weighUnit.value)
        assertEquals("3", restored.amountText.value)
        assertEquals("bag", restored.amountUnit.value)
        assertEquals("250", restored.saleMoneyText.value)
        assertEquals(feedBag.id, restored.harvestToInventoryId.value)
        assertEquals(1_800_000_000_000L, restored.date.value)
    }

    @Test
    fun typedRecordAmountIsNotOverwrittenWhenTheScreenComposesAgain() {
        val vm = newQuickLog(SavedStateHandle())
        waitFor { vm.assets.value.size >= 2 }

        vm.setType(ActivityType.FEED)
        vm.setAssetId(animal.id)
        vm.prefillRecordAmount(ActivityType.FEED, animal.id)
        vm.setYieldKg("7")
        // Turning the device re-runs the screen's LaunchedEffect with the same type/place.
        vm.prefillRecordAmount(ActivityType.FEED, animal.id)
        assertEquals("7", vm.yieldKg.value)

        // Switching place still prefills as before (blank when there is no last amount).
        vm.prefillRecordAmount(ActivityType.FEED, "other-animal")
        assertEquals("", vm.yieldKg.value)
    }

    @Test
    fun addTaskTypedFormSurvivesRecreationAndKeepsEditsOverStoredTask() {
        val taskRepository = TaskRepository(db.taskDao(), db, NoopSyncRecorder)
        runBlocking {
            db.taskDao().insert(TaskEntity(id = "task-edit", title = "Old stored title"))
        }
        val assetRepository = AssetRepository(db.assetDao(), db, NoopSyncRecorder)
        val handle = SavedStateHandle(mapOf("taskId" to "task-edit"))
        val vm = AddTaskViewModel(taskRepository, handle, assetRepository)
        waitFor { vm.title.value == "Old stored title" }

        vm.setTitle("New typed title")
        vm.setDescription("Typed description")
        vm.setPriority(TaskPriority.HIGH)
        vm.setAssetId(animal.id)
        vm.setDueDate(1_800_000_000_000L)

        val restored = AddTaskViewModel(taskRepository, copyHandle(handle), assetRepository)
        assertEquals("New typed title", restored.title.value)
        assertEquals("Typed description", restored.description.value)
        assertEquals(TaskPriority.HIGH, restored.priority.value)
        assertEquals(animal.id, restored.assetId.value)
        assertEquals(1_800_000_000_000L, restored.dueDate.value)
    }

    @Test
    fun workerEditorTypingSurvivesReloadOnTurnAndRecreation() {
        val workerRepository = WorkerRepository(db.workerDao())
        runBlocking {
            db.workerDao().insert(WorkerEntity(id = "worker-1", name = "Old worker name"))
        }
        val handle = SavedStateHandle()
        val vm = AddWorkerViewModel(workerRepository, context, handle)
        vm.load("worker-1")
        waitFor { vm.name.value == "Old worker name" }
        vm.setName("Typed new name")
        vm.setPhone("0812345678")

        // AddWorkerScreen re-runs load(workerId) when recomposed after turning.
        vm.load("worker-1")
        assertEquals("Typed new name", vm.name.value)
        assertEquals("0812345678", vm.phone.value)

        val restored = AddWorkerViewModel(workerRepository, context, copyHandle(handle))
        restored.load("worker-1")
        assertEquals("Typed new name", restored.name.value)
        assertEquals("0812345678", restored.phone.value)
    }
}
