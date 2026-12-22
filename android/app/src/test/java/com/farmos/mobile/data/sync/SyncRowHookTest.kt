package com.farmos.mobile.data.sync

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.farmeez.model.SyncPullChange
import com.farmos.mobile.data.local.FarmDatabase
import com.farmos.mobile.data.local.entity.SyncKvEntity
import com.farmos.mobile.data.prefs.UserPrefsRepository
import com.farmos.mobile.data.media.PhotoStorageManager
import com.farmos.mobile.extension.SyncPreflightEntry
import com.farmos.mobile.extension.SyncRowHandler
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** G8b core hooks: extension row handlers see pull/push rows; preflight runs before push. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SyncRowHookTest {
    private lateinit var db: FarmDatabase
    private val pulls = mutableListOf<Triple<String, String, Long>>()
    private val pushes = mutableListOf<Triple<String, String, String?>>()
    private var preflightRan = 0

    private inner class Handler : SyncRowHandler {
        override val entities = setOf("ext_sample", "cash_entry")
        override suspend fun onPull(
            entity: String, id: String, rev: Long, deleted: Boolean,
            data: JsonObject?, pending: Set<String>, now: Long
        ) {
            pulls += Triple(entity, id, rev)
        }
        override suspend fun onPushRecord(
            entity: String, id: String, action: String, record: JsonObject?,
            pending: Set<String>, rev: Long?, now: Long
        ) {
            pushes += Triple(entity, id, record?.get("status")?.toString())
        }
    }

    private inner class Preflight : SyncPreflightEntry {
        override suspend fun beforePush() { preflightRan++ }
    }

    private class FakeTokens : TokenStore {
        override suspend fun saveToken(token: String) = Unit
        override suspend fun loadToken(): String? = "tok"
        override suspend fun clearToken() = Unit
    }

    private fun backend(handlers: Set<SyncRowHandler>, preflight: Set<SyncPreflightEntry>): RoomSyncBackend {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        return RoomSyncBackend(
            database = db,
            pairingRepository = PairingRepository(db, FakeTokens()),
            photoStorage = PhotoStorageManager(context),
            prefsRepository = UserPrefsRepository(context),
            context = context,
            rowHandlers = handlers,
            preflightEntries = preflight
        )
    }

    @Before
    fun setUp() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), FarmDatabase::class.java)
            .allowMainThreadQueries().build()
        db.syncKvDao().put(SyncKvEntity("device_id", "d1"))
        db.syncKvDao().put(SyncKvEntity("hub_id", "h1"))
        db.syncKvDao().put(SyncKvEntity("hub_url", "https://hub.test"))
        db.syncKvDao().put(SyncKvEntity("hub_ca_der", "AQID"))
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun pullAndPushRowsReachExtensionHandlers() = runBlocking {
        val backend = backend(setOf(Handler()), emptySet())
        backend.applyPullPage(
            listOf(
                SyncPullChange("ext_sample", "a1", 5, false, buildJsonObject { put("status", "ok") }),
                SyncPullChange("asset", "x", 6, false, buildJsonObject { put("id", "x") })
            ),
            6
        )
        assertEquals(listOf(Triple("ext_sample", "a1", 5L)), pulls)

        backend.applyPushSuccess(
            listOf("op1"), "cash_entry", "c1", "upsert", "applied", 7,
            buildJsonObject { put("status", "applied") }
        )
        assertEquals(1, pushes.size)
        assertEquals("cash_entry", pushes[0].first)
    }

    @Test
    fun beforePushRunsPreflightEntries() = runBlocking {
        val backend = backend(emptySet(), setOf(Preflight()))
        backend.beforePush()
        assertEquals(1, preflightRan)
    }
}
