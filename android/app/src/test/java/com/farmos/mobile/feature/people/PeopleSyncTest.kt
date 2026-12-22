package com.farmos.mobile.feature.people

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.farmos.mobile.data.local.FarmDatabase
import com.farmos.mobile.data.local.entity.TaskEntity
import com.farmos.mobile.data.local.entity.WorkerEntity
import com.farmos.mobile.data.repository.WorkerRepository
import com.farmos.mobile.feature.workers.WorkersNavEntry
import com.farmos.mobile.di.CorePeopleModule
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** G7: assignee enrichment to Hub ids + worker-phone task list filtering. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TeamSyncTest {
    private lateinit var db: FarmDatabase
    private lateinit var workers: WorkerRepository

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), FarmDatabase::class.java)
            .allowMainThreadQueries().build()
        workers = WorkerRepository(db.workerDao())
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun enricherResolvesLinkedWorkerToHubUserId() = runBlocking {
        db.workerDao().insert(WorkerEntity(id = "w1", name = "One", hubUserId = "hub-9"))
        db.workerDao().insert(WorkerEntity(id = "w2", name = "Two"))

        val enricher = TaskPayloadEnricher(workers)
        val linked = enricher.enrich(
            "task",
            JsonObject(mapOf("assignedWorkerId" to JsonPrimitive("w1")))
        )
        assertEquals(JsonPrimitive("hub-9"), linked["assigneeUserId"])

        val unlinked = enricher.enrich(
            "task",
            JsonObject(mapOf("assignedWorkerId" to JsonPrimitive("w2")))
        )
        assertEquals(kotlinx.serialization.json.JsonNull, unlinked["assigneeUserId"])

        val otherEntity = enricher.enrich(
            "asset",
            JsonObject(mapOf("assignedWorkerId" to JsonPrimitive("w1")))
        )
        assertTrue("assigneeUserId" !in otherEntity)
    }

    @Test
    fun workerFilterKeepsOwnAndUnassignedOnly() {
        val mine = TaskEntity(id = "t1", title = "Mine", assigneeUserId = "hub-9")
        val theirs = TaskEntity(id = "t2", title = "Theirs", assigneeUserId = "hub-7")
        val free = TaskEntity(id = "t3", title = "Free")
        val localOnly = TaskEntity(id = "t4", title = "Local", assignedWorkerId = "w1")
        val all = listOf(mine, theirs, free, localOnly)

        val asWorker = TaskListFilter.filter(all, pairedRole = "worker", pairedUserId = "hub-9")
        assertEquals(listOf("t1", "t3", "t4"), asWorker.map { it.id })

        val asOwner = TaskListFilter.filter(all, pairedRole = "owner", pairedUserId = "hub-9")
        assertEquals(all, asOwner)

        val unpaired = TaskListFilter.filter(all, pairedRole = "worker", pairedUserId = null)
        assertEquals(listOf("t3", "t4"), unpaired.map { it.id })
    }

    @Test
    fun pinLoginAndCoreProvidersAreWired() {
        assertEquals("pin", PinLoginField.key)
        assertEquals("team-workers", WorkersNavEntry.route)
        assertEquals("team-workers", CorePeopleModule.coreWorkersNavEntry().route)
        assertTrue(CorePeopleModule.coreTaskListFilter() === TaskListFilter)
        assertTrue(CorePeopleModule.corePinLoginField() === PinLoginField)
    }
}
