package com.farmos.mobile.data.weigh

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.farmeez.model.SyncPullChange
import com.farmos.mobile.data.local.FarmDatabase
import com.farmos.mobile.data.local.entity.SyncKvEntity
import com.farmos.mobile.data.media.PhotoStorageManager
import com.farmos.mobile.data.prefs.UserPrefsRepository
import com.farmos.mobile.data.sync.PairingRepository
import com.farmos.mobile.data.sync.RoomSyncBackend
import com.farmos.mobile.data.sync.RoomSyncRecorder
import com.farmos.mobile.data.sync.TokenStore
import com.farmos.mobile.feature.weigh.WeighError
import com.farmos.mobile.feature.weigh.WeighRules
import java.math.BigDecimal
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * G23 proof (SRP A2.3): 5 animals and 25 kg give a 5 kg average, previous samples give the
 * growth line, offline saves queue one weigh_sample op, missing/zero count or weight is
 * refused, and the Hub weigh_sample record is applied back.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WeighSyncTest {
    private lateinit var context: android.content.Context
    private lateinit var db: FarmDatabase
    private lateinit var backend: RoomSyncBackend
    private lateinit var repository: WeighSampleRepository

    private class FakeTokens : TokenStore {
        override suspend fun saveToken(token: String) = Unit
        override suspend fun loadToken(): String? = "tok"
        override suspend fun clearToken() = Unit
    }

    @Before
    fun setUp() = runBlocking {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, FarmDatabase::class.java)
            .allowMainThreadQueries().build()
        db.syncKvDao().put(SyncKvEntity(PairingRepository.KEY_DEVICE_ID, "d1"))
        db.syncKvDao().put(SyncKvEntity(PairingRepository.KEY_HUB_ID, "h1"))
        db.syncKvDao().put(SyncKvEntity(PairingRepository.KEY_HUB_URL, "https://hub.test"))
        val pairing = PairingRepository(db, FakeTokens())
        backend = RoomSyncBackend(
            database = db,
            pairingRepository = pairing,
            photoStorage = PhotoStorageManager(context),
            prefsRepository = UserPrefsRepository(context),
            context = context
        )
        repository = WeighSampleRepository(db, RoomSyncRecorder(db))
    }

    @After
    fun tearDown() = db.close()

    private fun draft(
        id: String = "w1",
        assetId: String? = "animal-1",
        day: String = "2026-12-20",
        count: String = "5",
        total: String = "25",
        unit: String = "kg",
        note: String? = "morning"
    ) = WeighDraft(id, assetId, day, count, total, unit, note)

    private fun JsonObject.text(key: String): String? = this[key]?.let { element ->
        if (element is kotlinx.serialization.json.JsonPrimitive) element.content else null
    }

    private fun hubRecord(
        id: String = "w1",
        count: Int = 5,
        total: String = "25.000",
        avg: String = "5.000",
        day: String = "2026-12-20",
        unit: String = "kg"
    ) = buildJsonObject {
        put("id", id)
        put("assetId", "animal-1")
        put("day", day)
        put("sampleCount", count)
        put("totalWeight", total)
        put("avgWeight", avg)
        put("unit", unit)
        put("note", "morning")
        put("rev", 4)
    }

    @Test
    fun fiveAnimalsAt25kgSaveOffline_thenPayloadIsOneOp() = runBlocking {
        // Paired phone with no network: the save is local and queues exactly one op.
        UserPrefsRepository(context).setDemoMode(true)
        assertFalse(backend.networkAllowed())
        assertEquals(WeighSaveResult.Saved("w1"), repository.save(draft(), now = 1000L))

        val stored = repository.getById("w1")!!
        assertEquals(5, stored.sampleCount)
        assertEquals("25.000", WeighRules.formatWire(stored.totalWeight))
        assertEquals("5.000", WeighRules.formatWire(stored.avgWeight))
        assertEquals("kg", stored.unit)
        assertEquals("morning", stored.note)

        val ops = db.syncOutboxDao().getAll()
        assertEquals(1, ops.size)
        assertEquals("weigh_sample", ops[0].entity)
        assertEquals("upsert", ops[0].action)
        assertEquals("w1", ops[0].entityId)
        val payload = Json.parseToJsonElement(ops[0].payloadJson).jsonObject
        assertEquals("w1", payload.text("id"))
        assertEquals("animal-1", payload.text("assetId"))
        assertEquals("2026-12-20", payload.text("day"))
        assertEquals("5", payload.text("sampleCount"))
        assertEquals("25.000", payload.text("totalWeight"))
        assertEquals("5.000", payload.text("avgWeight"))
        assertEquals("kg", payload.text("unit"))
        assertEquals("morning", payload.text("note"))
        assertFalse(payload.containsKey("rev"))
        assertFalse(payload.containsKey("updatedAt"))
        assertFalse(payload.containsKey("createdAt"))
        assertTrue(ops[0].changedJson.contains("sampleCount"))
        assertTrue(ops[0].changedJson.contains("totalWeight"))
        assertTrue(ops[0].changedJson.contains("avgWeight"))

        // One sync answer applies the Hub record, marks the op sent and keeps one row/op.
        backend.applyPushSuccess(
            opIds = listOf(ops[0].opId),
            entity = "weigh_sample",
            entityId = "w1",
            action = "upsert",
            status = "applied",
            rev = 4,
            record = hubRecord()
        )
        assertEquals(0, db.syncOutboxDao().byState("PENDING").size)
        assertEquals(1, db.syncOutboxDao().byState("SENT").size)
        val synced = db.extRowDao().get("weigh_sample", "w1")!!
        assertEquals("SYNCED", synced.state)
        assertEquals(4L, synced.rev)
        assertEquals(1, repository.getAllOnce().size)
    }

    @Test
    fun validationRefusesMissingOrZeroCountAndWeight_andStoresNothing() = runBlocking {
        val cases = listOf(
            draft(assetId = " ") to WeighError.MISSING_ASSET,
            draft(count = "") to WeighError.MISSING_COUNT,
            draft(count = "0") to WeighError.BAD_COUNT,
            draft(total = "") to WeighError.MISSING_TOTAL,
            draft(total = "0") to WeighError.BAD_TOTAL,
            draft(unit = "") to WeighError.MISSING_UNIT,
            draft(day = "20 Dec") to WeighError.BAD_DAY,
            draft(total = "0.0004") to WeighError.TOTAL_TOO_SMALL
        )
        for ((invalid, expected) in cases) {
            assertEquals(
                WeighSaveResult.Failed(expected),
                repository.save(invalid)
            )
        }
        assertTrue(repository.getAllOnce().isEmpty())
        assertTrue(db.extRowDao().byEntity("weigh_sample").isEmpty())
        assertTrue(db.syncOutboxDao().getAll().isEmpty())
    }

    @Test
    fun retryStoresOneSampleAndOneOp_andDifferentDetailsAreRefused() = runBlocking {
        assertEquals(WeighSaveResult.Saved("w1"), repository.save(draft(), now = 1000L))
        assertEquals(WeighSaveResult.Saved("w1"), repository.save(draft(), now = 2000L))
        assertEquals(1, repository.getAllOnce().size)
        assertEquals(1, db.syncOutboxDao().getAll().size)

        assertEquals(
            WeighSaveResult.Failed(WeighError.ALREADY_EXISTS),
            repository.save(draft(total = "26"))
        )
        assertEquals(1, repository.getAllOnce().size)
        assertEquals(1, db.syncOutboxDao().getAll().size)
    }

    @Test
    fun growthLineUsesPreviousSamples_andTombstoneHidesTheDeletedOne() = runBlocking {
        backend.applyPullPage(
            listOf(
                SyncPullChange(
                    "weigh_sample", "w2", 6, false,
                    hubRecord(id = "w2", day = "2026-12-15", total = "25.000", avg = "5.000")
                ),
                SyncPullChange(
                    "weigh_sample", "w1", 5, false,
                    hubRecord(id = "w1", day = "2026-12-01", total = "20.000", avg = "4.000")
                )
            ),
            6
        )
        val samples = repository.getAllOnce()
        assertEquals(listOf("w1", "w2"), samples.map { it.id })
        val line = WeighRules.growthLine(samples)
        assertEquals(listOf("4.000", "5.000"), line.map { WeighRules.formatWire(it.avgWeight) })
        assertEquals(BigDecimal("1.000"), WeighRules.growthDelta(samples))

        // A tombstone stops the sample showing in the growth line but keeps the row state.
        val fresh = RoomSyncBackend(
            database = db,
            pairingRepository = PairingRepository(db, FakeTokens()),
            photoStorage = PhotoStorageManager(context),
            prefsRepository = UserPrefsRepository(context),
            context = context
        )
        fresh.applyPullPage(
            listOf(SyncPullChange("weigh_sample", "w1", 7, true, null)),
            7
        )
        assertEquals(listOf("w2"), repository.getAllOnce().map { it.id })
        assertEquals("DELETED", db.extRowDao().get("weigh_sample", "w1")!!.state)
    }

    @Test
    fun aRefusedWeighingShowsTheHubRecord() = runBlocking {
        repository.save(draft(day = "2026-12-20"))
        val op = db.syncOutboxDao().getAll().single()
        backend.applyPushSuccess(
            opIds = emptyList(),
            entity = "weigh_sample",
            entityId = "w1",
            action = "upsert",
            status = "rejected",
            rev = 9,
            record = hubRecord(day = "2026-12-21")
        )
        val row = repository.getById("w1")!!
        assertEquals("2026-12-21", row.day)
        assertEquals("5.000", WeighRules.formatWire(row.avgWeight))
        assertEquals(9L, db.extRowDao().get("weigh_sample", "w1")!!.rev)
        assertEquals(1, db.syncOutboxDao().getAll().size)
        assertNotNull(op)
    }

    @Test
    fun noHubAtAll_savesLocallyAndQueuesNothing() = runBlocking {
        db.syncKvDao().remove(PairingRepository.KEY_DEVICE_ID)
        UserPrefsRepository(context).setDemoMode(true)
        assertFalse(backend.networkAllowed())
        assertEquals(WeighSaveResult.Saved("w1"), repository.save(draft()))
        assertEquals(1, repository.getAllOnce().size)
        assertTrue(db.syncOutboxDao().getAll().isEmpty())
        assertNull(db.extRowDao().get("weigh_sample", "other"))
    }
}
