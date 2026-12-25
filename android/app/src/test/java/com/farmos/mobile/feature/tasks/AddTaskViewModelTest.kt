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

    private fun runOnIdle() {
        Thread.sleep(50)
    }
}
