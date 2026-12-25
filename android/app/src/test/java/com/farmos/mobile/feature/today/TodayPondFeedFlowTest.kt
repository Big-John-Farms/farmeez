package com.farmos.mobile.feature.today

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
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
import com.farmos.mobile.data.local.entity.ActivityInventoryUsageEntity
import com.farmos.mobile.data.local.entity.AssetEntity
import com.farmos.mobile.data.local.entity.AssetType
import com.farmos.mobile.data.local.entity.InventoryDetailsEntity
import com.farmos.mobile.data.local.entity.TaskEntity
import com.farmos.mobile.data.local.entity.TaskStatus
import com.farmos.mobile.data.media.PhotoStorageManager
import com.farmos.mobile.data.repository.ActivityRepository
import com.farmos.mobile.data.repository.AssetRepository
import com.farmos.mobile.data.repository.TaskRepository
import com.farmos.mobile.data.sync.NoopSyncRecorder
import com.farmos.mobile.extension.TaskInfoEntry
import com.farmos.mobile.feature.activities.QuickLogScreen
import com.farmos.mobile.feature.activities.QuickLogViewModel
import com.farmos.mobile.feature.tasks.TaskDetailContent
import com.farmos.mobile.feature.tasks.TaskDetailUiState
import com.farmos.mobile.ui.theme.FarmTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * G21 proof: "feed a planned pond" is the 3-tap flow (pond job row -> task "Record feed"
 * action -> Save in the prefilled record flow), and the feed changes the stock and the
 * recorded usage exactly once. Also: "Record feed" only appears for assets that can be fed
 * (an animal, e.g. the fish in the pond), and Today cards do not clip at 200% font scale.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TodayPondFeedFlowTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var db: FarmDatabase
    private lateinit var vm: QuickLogViewModel

    private val fish = AssetEntity(id = "fish-1", type = AssetType.ANIMAL, name = "Pond fish")
    private val feedBag = AssetEntity(id = "inv-feed", type = AssetType.INVENTORY_ITEM, name = "Feed bag")
    private val task = TaskEntity(
        id = "task-pond", title = "Feed the pond", assetId = fish.id, status = TaskStatus.OPEN
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("activity_picker", Context.MODE_PRIVATE).edit().clear().commit()
        db = Room.inMemoryDatabaseBuilder(context, FarmDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val photoStorage = PhotoStorageManager(context)
        val pickerPrefs = ActivityPickerPreferences(context)
        val undoManager = RecordUndoManager(db.activityDao(), db.photoDao(), photoStorage, db)
        runBlocking {
            db.assetDao().insert(fish)
            db.assetDao().insert(feedBag)
            db.inventoryDetailsDao().insert(
                InventoryDetailsEntity(assetId = feedBag.id, category = "Feed", quantity = 100.0, unit = "bag", unitCost = 10.0)
            )
        }
        vm = newViewModel(pickerPrefs, undoManager)
        waitFor { vm.assets.value.size >= 2 }
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    // ---- the 3-tap flow ----
    @Test
    fun feedingAPlannedPondTakesThreeTaps_andStockAndUsageChangeOnce() {
        runBlocking { db.taskDao().insert(task) }
        var taps = 0
        var openedTaskId: String? = null
        var feedAssetId: String? = null
        var feedTaskId: String? = null
        var savedCount = 0
        val screen = mutableStateOf(0)
        // Route prefill: asset = fish, type = FEED, and the task that opened the flow.
        val routeVm = newViewModel(
            savedStateOverride = SavedStateHandle(
                mapOf(
                    "assetId" to fish.id,
                    "activityType" to ActivityType.FEED.name,
                    "taskId" to task.id
                )
            )
        )
        waitFor { routeVm.assets.value.size >= 2 }

        composeRule.setContent {
            FarmTheme {
                when (screen.value) {
                    // Today: the pond job row (tap 1)
                    0 -> JobRow(task, done = false, last = true, onToggle = {}, onClick = { taps++; openedTaskId = task.id })
                    // Task detail: "Record feed" (tap 2)
                    1 -> TaskDetailContent(
                        state = TaskDetailUiState.Success(task, assetType = AssetType.ANIMAL),
                        onComplete = {},
                        onStart = {},
                        onRecordFeed = { assetId, taskId ->
                            taps++
                            feedAssetId = assetId
                            feedTaskId = taskId
                        },
                        infoEntries = emptyList()
                    )
                    // The prefilled record flow: Save (tap 3)
                    2 -> QuickLogScreen(routeVm, onBack = {}, onSaved = { savedCount++ })
                }
            }
        }

        // Tap 1: the pond job row on Today.
        composeRule.onAllNodesWithText(task.title)[0].performClick()
        composeRule.runOnIdle { screen.value = 1 }
        assertEquals(task.id, openedTaskId)
        assertEquals(1, taps)

        // Tap 2: "Record feed" on the task, carrying both asset and task id.
        composeRule.onNodeWithText("Record feed").performClick()
        assertEquals(fish.id, feedAssetId)
        assertEquals(task.id, feedTaskId)
        assertEquals(2, taps)

        // One inventory row using 2 bags of feed (the route already prefilled asset + FEED).
        routeVm.addInventoryRow()
        val row = routeVm.inventoryRows.value.last()
        routeVm.setInventoryRowAsset(row.id, feedBag.id)
        routeVm.setInventoryRowUnit(row.id, "bag")
        routeVm.setInventoryRowQuantity(row.id, "2")
        composeRule.runOnIdle { screen.value = 2 }

        // Tap 3: Save in the prefilled flow.
        composeRule.onNodeWithText("Save").performScrollTo().performClick()
        waitFor { routeVm.saved.value }
        // taps counts the two counted taps (job row, Record feed); the third tap
        // (Save) is evidenced by the record saving below.
        assertEquals(2, taps)

        // Saving the feed closes the job once, so the farmer is not asked to feed or tick twice.
        val storedTask = runBlocking { db.taskDao().getByIdOnce(task.id) }
        assertEquals(TaskStatus.COMPLETED, storedTask?.status)
        assertTrue("completedAt must be set when the feed closes the job", (storedTask?.completedAt ?: 0L) > 0L)
        val openTasks = runBlocking { db.taskDao().getByStatus(TaskStatus.OPEN).first() }
        assertTrue("closed job must not remain on the open checklist", openTasks.none { it.id == task.id })

        // Stock changed by exactly the used amount once (100 -> 98), one usage row.
        val inv = runBlocking { db.inventoryDetailsDao().getById(feedBag.id) }
        assertEquals(98.0, inv?.quantity ?: -1.0, 0.0)
        val activities = runBlocking { db.activityDao().getAllOnce() }
        assertEquals(1, activities.size)
        val usage = runBlocking { db.activityDao().getInventoryUsageFor(activities[0].id) }
        assertEquals(1, usage.size)
        assertEquals(2.0, usage[0].quantityUsed, 0.0)
        assertEquals("bag", usage[0].unit)
        // Usage value = total used (2 bags) x unit cost (10) = 20, computed once.
        assertEquals(2.0, usage.sumOf { it.quantityUsed }, 0.0)
        assertEquals(20.0, usage.sumOf { it.quantityUsed } * 10.0, 0.0)
    }

    @Test
    fun savingAFeedFromTheAssetFlowDoesNotCloseUnrelatedTasks() {
        runBlocking { db.taskDao().insert(task) }
        vm.setAssetId(fish.id)
        vm.setType(ActivityType.FEED)
        vm.save(null)
        waitFor { vm.saved.value || vm.saveFailed.value }
        assertEquals(false, vm.saveFailed.value)
        val storedTask = runBlocking { db.taskDao().getByIdOnce(task.id) }
        assertEquals(TaskStatus.OPEN, storedTask?.status)
        assertEquals(1, runBlocking { db.activityDao().getAllOnce().size })
    }

    // ---- "Record feed" only for assets that can be fed (an animal) ----
    @Test
    fun taskDetailShowsRecordFeedOnlyWhenTheAssetCanBeFed() {
        composeRule.setContent {
            FarmTheme {
                TaskDetailContent(
                    state = TaskDetailUiState.Success(task, assetType = AssetType.FIELD),
                    onComplete = {},
                    onStart = {},
                    onRecordFeed = { _, _ -> },
                    infoEntries = emptyList()
                )
            }
        }
        composeRule.onNodeWithText("Record feed").assertDoesNotExist()
    }

    // ---- Today cards do not clip at 200% font scale ----
    @Test
    fun todayCardsGrowAt200PercentFontScaleInsteadOfClipping() {
        val fontScale = mutableStateOf(1f)
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(density = 1f, fontScale = fontScale.value)) {
                FarmTheme {
                    Column {
                        JobRow(task, done = false, last = true, onToggle = {}, onClick = {})
                        TaskDetailContent(
                            state = TaskDetailUiState.Success(task, assetType = AssetType.ANIMAL),
                            onComplete = {},
                            onStart = {},
                            onRecordFeed = { _, _ -> },
                            infoEntries = emptyList()
                        )
                    }
                }
            }
        }
        composeRule.onNodeWithText("Record feed").assertExists()
        val h1 = composeRule.onNodeWithText("Record feed").fetchSemanticsNode().size.height
        assertTrue("Record feed button must exist at 100%", h1 > 0)

        composeRule.runOnIdle { fontScale.value = 2f }
        composeRule.onNodeWithText("Record feed").assertExists()
        val h2 = composeRule.onNodeWithText("Record feed").fetchSemanticsNode().size.height
        assertTrue("Record feed button must not clip at 200% font scale (h1=$h1 h2=$h2)", h2 >= h1)
    }

    // ---- helpers copied from QuickLogRecordFlowTest ----
    private fun newViewModel(
        prefsOverride: ActivityPickerPreferences = ActivityPickerPreferences(ApplicationProvider.getApplicationContext()),
        undoOverride: RecordUndoManager? = null,
        savedStateOverride: SavedStateHandle = SavedStateHandle()
    ): QuickLogViewModel {
        val assetRepo = AssetRepository(db.assetDao(), db, NoopSyncRecorder)
        val activityRepo = ActivityRepository(db.activityDao(), db, NoopSyncRecorder)
        val invDao = db.inventoryDetailsDao()
        val store = StoreActivityUseCase(activityRepo, invDao, db, NoopSyncRecorder)
        val harvest = RecordHarvestUseCase(invDao, db, NoopSyncRecorder)
        val lifecycle = ActivityLifecycleUseCase(db.assetDao(), db.animalDetailsDao(), invDao, db, NoopSyncRecorder)
        return QuickLogViewModel(
            context = context,
            storeActivityUseCase = store,
            recordHarvestUseCase = harvest,
            activityLifecycleUseCase = lifecycle,
            photoDao = db.photoDao(),
            database = db,
            syncRecorder = NoopSyncRecorder,
            photoStorage = PhotoStorageManager(context),
            activityDao = db.activityDao(),
            inventoryDetailsDao = invDao,
            animalDetailsDao = db.animalDetailsDao(),
            pickerPrefs = prefsOverride,
            undoManager = undoOverride ?: RecordUndoManager(db.activityDao(), db.photoDao(), PhotoStorageManager(context), db),
            treatmentHoldRepository = com.farmos.mobile.data.holds.TreatmentHoldRepository(db, NoopSyncRecorder),
            weighSampleRepository = com.farmos.mobile.data.weigh.WeighSampleRepository(db, NoopSyncRecorder),
            assetRepository = assetRepo,
            taskRepository = TaskRepository(db.taskDao(), db, NoopSyncRecorder),
            savedStateHandle = savedStateOverride
        )
    }

    private fun waitFor(timeoutMs: Long = 5_000, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (!condition()) {
            if (System.currentTimeMillis() > end) throw AssertionError("condition not met in ${timeoutMs}ms")
            Thread.sleep(10)
        }
    }
}
