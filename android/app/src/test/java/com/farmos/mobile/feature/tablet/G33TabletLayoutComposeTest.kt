package com.farmos.mobile.feature.tablet

import android.content.Context
import androidx.compose.material3.Text
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.farmos.mobile.data.domain.CompleteTaskUseCase
import com.farmos.mobile.data.local.FarmDatabase
import com.farmos.mobile.data.local.entity.TaskEntity
import com.farmos.mobile.data.local.entity.TaskStatus
import com.farmos.mobile.data.repository.TaskRepository
import com.farmos.mobile.data.sync.NoopSyncRecorder
import com.farmos.mobile.feature.record.RecordJobsViewModel
import com.farmos.mobile.feature.record.RecordWithJobsScreen
import com.farmos.mobile.feature.tasks.TaskDetailPane
import com.farmos.mobile.feature.tasks.TaskDetailPaneViewModel
import com.farmos.mobile.feature.tasks.TaskDetailUiState
import com.farmos.mobile.feature.tasks.TaskListScreen
import com.farmos.mobile.feature.tasks.TaskListUiState
import com.farmos.mobile.feature.tasks.TaskListViewModel
import com.farmos.mobile.data.repository.AssetRepository
import com.farmos.mobile.ui.layout.TWO_PANE_DETAIL_TAG
import com.farmos.mobile.ui.layout.TWO_PANE_LIST_TAG
import com.farmos.mobile.ui.theme.FarmTheme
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
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * SRP A3.3: tablet two-panel layouts at tablet widths in portrait and landscape, and the
 * single-panel phone fallback. The Pixel tablet is not touched; sizes come from Robolectric
 * configuration qualifiers (w1200dp-h1920dp-port and w1920dp-h1200dp-land).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class G33TabletLayoutComposeTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var db: FarmDatabase
    private lateinit var taskRepository: TaskRepository

    private val today: Long = run {
        val zone = ZoneId.systemDefault()
        LocalDate.now(zone).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, FarmDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        taskRepository = TaskRepository(db.taskDao(), db, NoopSyncRecorder)
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    private fun seedTodayTasks() = runBlocking {
        db.taskDao().insert(
            TaskEntity(id = "task-1", title = "Feed the pond", dueDate = today, status = TaskStatus.OPEN)
        )
    }

    private fun newTaskListViewModel(): TaskListViewModel =
        TaskListViewModel(
            taskRepository = taskRepository,
            completeTaskUseCase = CompleteTaskUseCase(taskRepository),
            syncKvDao = db.syncKvDao(),
            listFilters = emptySet()
        )

    private fun newRecordJobsViewModel(): RecordJobsViewModel =
        RecordJobsViewModel(taskRepository)

    private fun waitFor(timeoutMs: Long = 5_000, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (!condition()) {
            if (System.currentTimeMillis() > end) throw AssertionError("condition not met in ${timeoutMs}ms")
            Thread.sleep(10)
        }
    }

    @Test
    @Config(sdk = [34], qualifiers = "w1200dp-h1920dp-port")
    fun tabletPortraitShowsJobListAndTaskDetailPanel() {
        seedTodayTasks()
        val vm = newTaskListViewModel()
        waitFor { (vm.uiState.value as? TaskListUiState.Success)?.today?.isNotEmpty() == true }

        composeRule.setContent {
            FarmTheme {
                TaskListScreen(
                    viewModel = vm,
                    detailContent = { taskId -> Text("Detail for $taskId") }
                )
            }
        }

        composeRule.onNodeWithTag(TWO_PANE_LIST_TAG).assertExists()
        composeRule.onNodeWithTag(TWO_PANE_DETAIL_TAG).assertExists()
        composeRule.onNodeWithText("Choose a job to see its details").assertExists()
        composeRule.onNodeWithText("Feed the pond").performClick()
        composeRule.onNodeWithText("Detail for task-1").assertExists()
        composeRule.onNodeWithTag(TWO_PANE_LIST_TAG).assertExists()
        composeRule.onNodeWithTag(TWO_PANE_DETAIL_TAG).assertExists()
    }

    @Test
    @Config(sdk = [34], qualifiers = "w1200dp-h1920dp-port")
    fun tabletPortraitShowsRealTaskDetailPaneBesideList() {
        seedTodayTasks()
        val listVm = newTaskListViewModel()
        waitFor { (listVm.uiState.value as? TaskListUiState.Success)?.today?.isNotEmpty() == true }
        val paneVm = TaskDetailPaneViewModel(
            taskRepository = taskRepository,
            completeTaskUseCase = CompleteTaskUseCase(taskRepository),
            assetRepository = AssetRepository(db.assetDao(), db, NoopSyncRecorder)
        )

        composeRule.setContent {
            FarmTheme {
                TaskListScreen(
                    viewModel = listVm,
                    detailContent = { taskId -> TaskDetailPane(taskId = taskId, viewModel = paneVm) }
                )
            }
        }

        composeRule.onNodeWithText("Choose a job to see its details").assertExists()
        composeRule.onNodeWithText("Feed the pond").performClick()
        composeRule.waitUntil(5_000) { paneVm.uiState.value is TaskDetailUiState.Success }
        composeRule.onNodeWithText("Listen").assertExists()
        composeRule.onNodeWithTag(TWO_PANE_LIST_TAG).assertExists()
        composeRule.onNodeWithTag(TWO_PANE_DETAIL_TAG).assertExists()
    }

    @Test
    @Config(sdk = [34], qualifiers = "w1920dp-h1200dp-land")
    fun tabletLandscapeShowsJobListAndTaskDetailPanel() {
        seedTodayTasks()
        val vm = newTaskListViewModel()
        waitFor { (vm.uiState.value as? TaskListUiState.Success)?.today?.isNotEmpty() == true }

        composeRule.setContent {
            FarmTheme {
                TaskListScreen(
                    viewModel = vm,
                    detailContent = { taskId -> Text("Detail for $taskId") }
                )
            }
        }

        composeRule.onNodeWithTag(TWO_PANE_LIST_TAG).assertExists()
        composeRule.onNodeWithTag(TWO_PANE_DETAIL_TAG).assertExists()
        composeRule.onNodeWithText("Feed the pond").performClick()
        composeRule.onNodeWithText("Detail for task-1").assertExists()
    }

    @Test
    @Config(sdk = [34], qualifiers = "w1200dp-h1920dp-port")
    fun tabletPortraitShowsJobListAndRecordPanel() {
        seedTodayTasks()
        val vm = newRecordJobsViewModel()
        waitFor { vm.state.value.late.isNotEmpty() || vm.state.value.todo.isNotEmpty() }
        var opened: String? = null

        composeRule.setContent {
            FarmTheme {
                RecordWithJobsScreen(
                    onOpenTask = { opened = it },
                    viewModel = vm
                ) { Text("Record panel") }
            }
        }

        composeRule.onNodeWithTag(TWO_PANE_LIST_TAG).assertExists()
        composeRule.onNodeWithTag(TWO_PANE_DETAIL_TAG).assertExists()
        composeRule.onNodeWithText("Record panel").assertExists()
        composeRule.onNodeWithText("Feed the pond").performClick()
        assertEquals("task-1", opened)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w1920dp-h1200dp-land")
    fun tabletLandscapeShowsJobListAndRecordPanel() {
        seedTodayTasks()
        val vm = newRecordJobsViewModel()
        waitFor { vm.state.value.late.isNotEmpty() || vm.state.value.todo.isNotEmpty() }

        composeRule.setContent {
            FarmTheme {
                RecordWithJobsScreen(
                    onOpenTask = {},
                    viewModel = vm
                ) { Text("Record panel") }
            }
        }

        composeRule.onNodeWithTag(TWO_PANE_LIST_TAG).assertExists()
        composeRule.onNodeWithTag(TWO_PANE_DETAIL_TAG).assertExists()
        composeRule.onNodeWithText("Record panel").assertExists()
        composeRule.onNodeWithText("Feed the pond").assertExists()
    }

    @Test
    @Config(sdk = [34], qualifiers = "w411dp-h891dp-port")
    fun phoneKeepsSinglePanelAndNavigation() {
        seedTodayTasks()
        val vm = newTaskListViewModel()
        waitFor { (vm.uiState.value as? TaskListUiState.Success)?.today?.isNotEmpty() == true }
        var opened: String? = null

        composeRule.setContent {
            FarmTheme {
                TaskListScreen(
                    viewModel = vm,
                    onOpenTask = { opened = it },
                    detailContent = { taskId -> Text("Detail for $taskId") }
                )
            }
        }

        composeRule.onNodeWithTag(TWO_PANE_LIST_TAG).assertExists()
        composeRule.onNodeWithTag(TWO_PANE_DETAIL_TAG).assertDoesNotExist()
        composeRule.onNodeWithText("Choose a job to see its details").assertDoesNotExist()
        composeRule.onNodeWithText("Feed the pond").performClick()
        assertEquals("task-1", opened)
        composeRule.onNodeWithText("Detail for task-1").assertDoesNotExist()
    }

    @Test
    @Config(sdk = [34], qualifiers = "w411dp-h891dp-port")
    fun phoneRecordKeepsRecordPanelOnly() {
        seedTodayTasks()
        val vm = newRecordJobsViewModel()
        waitFor { vm.state.value.late.isNotEmpty() || vm.state.value.todo.isNotEmpty() }

        composeRule.setContent {
            FarmTheme {
                RecordWithJobsScreen(onOpenTask = {}, viewModel = vm) { Text("Record panel") }
            }
        }

        composeRule.onNodeWithText("Record panel").assertExists()
        composeRule.onNodeWithTag(TWO_PANE_DETAIL_TAG).assertDoesNotExist()
        composeRule.onNodeWithText("Feed the pond").assertDoesNotExist()
    }
}
