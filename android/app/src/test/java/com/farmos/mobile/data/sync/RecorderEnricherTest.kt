package com.farmos.mobile.data.sync

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.farmeez.sync.PayloadEnricher
import com.farmos.mobile.data.local.FarmDatabase
import com.farmos.mobile.data.local.entity.SyncKvEntity
import com.farmos.mobile.data.local.entity.TaskEntity
import com.farmos.mobile.data.local.entity.WorkerEntity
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

/** G7 core hook: contributed payload enrichers run before diffing/recording. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RecorderEnricherTest {
    private lateinit var db: FarmDatabase

    /** Stands in for the extension enricher: resolves a local link to a Hub id. */
    private val fakeEnricher = PayloadEnricher { entity, payload: JsonObject ->
        if (entity == "task") {
            JsonObject(payload + ("assigneeUserId" to JsonPrimitive("hub-user-1")))
        } else {
            payload
        }
    }

    @Before
    fun setUp() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), FarmDatabase::class.java)
            .allowMainThreadQueries().build()
        db.syncKvDao().put(SyncKvEntity("device_id", "test-device"))
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun enrichedAssigneeLandsInPayloadAndChanged() = runBlocking {
        val recorder = RoomSyncRecorder(db, enrichers = setOf(fakeEnricher))
        db.workerDao().insert(WorkerEntity(id = "w1", name = "Worker One"))
        db.taskDao().insert(
            TaskEntity(id = "t1", title = "Feed", assignedWorkerId = "w1")
        )

        recorder.task("t1", "upsert", before = null)

        val ops = db.syncOutboxDao().getAll()
        assertEquals(1, ops.size)
        val op = ops.single()
        assertTrue(op.payloadJson.contains("\"assigneeUserId\":\"hub-user-1\""))
        assertTrue(op.changedJson.contains("assigneeUserId"))
    }

    @Test
    fun withoutEnrichersAssigneeStaysNull() = runBlocking {
        val recorder = RoomSyncRecorder(db)
        db.workerDao().insert(WorkerEntity(id = "w1", name = "Worker One"))
        db.taskDao().insert(
            TaskEntity(id = "t1", title = "Feed", assignedWorkerId = "w1")
        )

        recorder.task("t1", "upsert", before = null)

        val ops = db.syncOutboxDao().getAll()
        assertEquals(1, ops.size)
        assertTrue(ops.single().payloadJson.contains("\"assigneeUserId\":null"))
    }
}
