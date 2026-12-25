package com.farmos.mobile.feature.tasks

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.farmos.mobile.data.local.FarmDatabase
import com.farmos.mobile.data.local.entity.AssetEntity
import com.farmos.mobile.data.local.entity.AssetType
import com.farmos.mobile.data.local.entity.TaskEntity
import com.farmos.mobile.data.local.entity.TaskStatus
import com.farmos.mobile.data.local.entity.WorkerEntity
import com.farmos.mobile.data.repository.AssetRepository
import com.farmos.mobile.data.repository.TaskRepository
import com.farmos.mobile.data.sync.NoopSyncRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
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

/**
 * G39 regression test: AddTaskViewModel.loadForEdit() must not overwrite a due date the
 * farmer typed while the stored task loads (due-date race).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AddTaskViewModelTest {

    private lateinit var context: Context
    private lateinit var db: FarmDatabase
    private lateinit var vm: AddTaskViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, FarmDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    /**
     * Regression test for the due-date race: when editing a task, if the farmer types a
     * due date while loadForEdit() is still fetching the stored task, the loaded value
     * must not overwrite the typed value.
     */
    @Test
    fun loadForEditDoesNotOverwriteTypedDueDate() = runBlocking {
        // Insert a stored task with a due date in the past.
        val storedDue = System.currentTimeMillis() - 86_400_000L // yesterday
        val task = TaskEntity(
            id = "task-1", title = "Edit me", dueDate = storedDue, status = TaskStatus.OPEN
        )
        db.taskDao().insert(task)

        // Editing mode: the VM will call loadForEdit() asynchronously.
        vm = AddTaskViewModel(
            taskRepository = TaskRepository(db.taskDao(), db, NoopSyncRecorder),
            savedStateHandle = SavedStateHandle(mapOf("taskId" to task.id)),
            assetRepository = AssetRepository(db.assetDao(), db, NoopSyncRecorder)
        )

        // Simulate the farmer typing a new due date while the load is in flight.
        val typedDue = System.currentTimeMillis() + 86_400_000L // tomorrow
        vm.setDueDate(typedDue)

        // Let the async loadForEdit() coroutine complete.
        runOnIdle()

        // The typed value must survive; the stored task's due date must not overwrite it.
        assertEquals(typedDue, vm.dueDate.value)
        assertEquals(true, vm.dueDateUserSet.value)
    }

    /**
     * When the user has not typed a due date, loadForEdit() should prefill from the stored task.
     */
    @Test
    fun loadForEditPrefillsDueDateWhenNotTyped() = runBlocking {
        val storedDue = System.currentTimeMillis() - 86_400_000L // yesterday
        val task = TaskEntity(
            id = "task-2", title = "Edit me", dueDate = storedDue, status = TaskStatus.OPEN
        )
        db.taskDao().insert(task)

        vm = AddTaskViewModel(
            taskRepository = TaskRepository(db.taskDao(), db, NoopSyncRecorder),
            savedStateHandle = SavedStateHandle(mapOf("taskId" to task.id)),
            assetRepository = AssetRepository(db.assetDao(), db, NoopSyncRecorder)
        )

        // No setDueDate() call — the user hasn't typed anything.
        runOnIdle()

        // loadForEdit() should prefill from the stored task.
        assertEquals(storedDue, vm.dueDate.value)
        assertEquals(false, vm.dueDateUserSet.value)
    }

    /**
     * G42 regression: typing a title or description while loadForEdit() is still
     * fetching the stored task must not be overwritten by the stored values.
     */
    @Test
    fun loadForEditDoesNotOverwriteTypedTitleAndDescription() = runBlocking {
        val task = TaskEntity(
            id = "task-g42-1",
            title = "Stored title",
            description = "Stored description",
            status = TaskStatus.OPEN
        )
        db.taskDao().insert(task)

        vm = AddTaskViewModel(
            taskRepository = TaskRepository(db.taskDao(), db, NoopSyncRecorder),
            savedStateHandle = SavedStateHandle(mapOf("taskId" to task.id)),
            assetRepository = AssetRepository(db.assetDao(), db, NoopSyncRecorder)
        )

        // Farmer edits while the stored task is loading.
        vm.setTitle("Typed title")
        vm.setDescription("Typed description")
        runOnIdle()

        assertEquals("Typed title", vm.title.value)
        assertEquals("Typed description", vm.description.value)
        assertEquals(true, vm.titleUserSet.value)
        assertEquals(true, vm.descriptionUserSet.value)
    }

    @Test
    fun loadForEditPrefillsTitleAndDescriptionWhenUntyped() = runBlocking {
        val task = TaskEntity(
            id = "task-g42-2",
            title = "Stored title",
            description = "Stored description",
            status = TaskStatus.OPEN
        )
        db.taskDao().insert(task)

        vm = AddTaskViewModel(
            taskRepository = TaskRepository(db.taskDao(), db, NoopSyncRecorder),
            savedStateHandle = SavedStateHandle(mapOf("taskId" to task.id)),
            assetRepository = AssetRepository(db.assetDao(), db, NoopSyncRecorder)
        )

        runOnIdle()

        assertEquals("Stored title", vm.title.value)
        assertEquals("Stored description", vm.description.value)
        assertEquals(false, vm.titleUserSet.value)
        assertEquals(false, vm.descriptionUserSet.value)
    }

    /**
     * G42 regression: changes to the contributed selection (assignment and
     * reminder) while loadForEdit() is loading are kept.
     */
    @Test
    fun loadForEditDoesNotOverwriteChangedExtensionSelection() = runBlocking {
        val storedReminder = System.currentTimeMillis() - 86_400_000L
        db.workerDao().insert(WorkerEntity(id = "worker-stored", name = "Stored Worker"))
        val task = TaskEntity(
            id = "task-g42-3",
            title = "Stored title",
            assignedWorkerId = "worker-stored",
            reminderDate = storedReminder,
            status = TaskStatus.OPEN
        )
        db.taskDao().insert(task)

        vm = AddTaskViewModel(
            taskRepository = TaskRepository(db.taskDao(), db, NoopSyncRecorder),
            savedStateHandle = SavedStateHandle(mapOf("taskId" to task.id)),
            assetRepository = AssetRepository(db.assetDao(), db, NoopSyncRecorder)
        )

        val typedReminder = System.currentTimeMillis() + 86_400_000L
        vm.extensionSelection.assignedId = "worker-typed"
        vm.extensionSelection.reminderOn = true
        vm.extensionSelection.reminderAt = typedReminder
        runOnIdle()

        assertEquals("worker-typed", vm.extensionSelection.assignedId)
        assertEquals(true, vm.extensionSelection.reminderOn)
        assertEquals(typedReminder, vm.extensionSelection.reminderAt)
    }

    @Test
    fun loadForEditPrefillsExtensionSelectionWhenUnchanged() = runBlocking {
        val storedReminder = System.currentTimeMillis() - 86_400_000L
        db.workerDao().insert(WorkerEntity(id = "worker-stored", name = "Stored Worker"))
        val task = TaskEntity(
            id = "task-g42-4",
            title = "Stored title",
            assignedWorkerId = "worker-stored",
            reminderDate = storedReminder,
            status = TaskStatus.OPEN
        )
        db.taskDao().insert(task)

        vm = AddTaskViewModel(
            taskRepository = TaskRepository(db.taskDao(), db, NoopSyncRecorder),
            savedStateHandle = SavedStateHandle(mapOf("taskId" to task.id)),
            assetRepository = AssetRepository(db.assetDao(), db, NoopSyncRecorder)
        )

        runOnIdle()

        assertEquals("worker-stored", vm.extensionSelection.assignedId)
        assertEquals(true, vm.extensionSelection.reminderOn)
        assertEquals(storedReminder, vm.extensionSelection.reminderAt)
    }

    private fun runOnIdle() {
        Thread.sleep(50)
    }
}
