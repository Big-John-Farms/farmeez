package com.farmos.mobile.data.sync

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.farmeez.model.HubInfo
import app.farmeez.model.PairCompleteRequest
import app.farmeez.model.PairCompleteResponse
import app.farmeez.model.SyncPullResponse
import app.farmeez.model.SyncPushRequest
import app.farmeez.model.SyncPushResponse
import app.farmeez.sync.HubApi
import app.farmeez.sync.PhotoUpload
import com.farmos.mobile.data.local.FarmDatabase
import com.farmos.mobile.data.local.entity.SyncKvEntity
import com.farmos.mobile.feature.money.MoneyViewModel
import java.time.LocalDate
import java.util.Base64
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** M2.5 core cash offline store, row handler and idempotent bill upload. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CashOfflineCoreTest {
    private lateinit var db: FarmDatabase
    private lateinit var store: CashRowStore
    private var enqueued = 0

    private class FakeTokens : TokenStore {
        override suspend fun saveToken(token: String) = Unit
        override suspend fun loadToken(): String? = "tok"
        override suspend fun clearToken() = Unit
    }

    private class FakeHub : HubApi {
        var photoUploads = 0
        var failNext = false
        var overviewResponse: JsonObject? = null
        override suspend fun hubInfo(): HubInfo = error("unused")
        override suspend fun pairComplete(request: PairCompleteRequest): PairCompleteResponse = error("unused")
        override suspend fun push(request: SyncPushRequest): SyncPushResponse = error("unused")
        override suspend fun pull(since: Long, limit: Int): SyncPullResponse = error("unused")
        override suspend fun uploadPhoto(photo: PhotoUpload) {
            if (failNext) {
                failNext = false
                throw java.io.IOException("offline")
            }
            photoUploads++
        }
        override suspend fun downloadPhoto(photoId: String, thumb: Boolean): ByteArray = byteArrayOf()
        override suspend fun hubUploadFile(
            path: String, bytes: ByteArray, filename: String, fields: Map<String, String>
        ): JsonElement = JsonObject(emptyMap())

        override suspend fun hubGet(path: String): JsonElement =
            if (path == "/api/money/overview" && overviewResponse != null) overviewResponse!!
            else throw java.io.IOException("offline")
    }

    @Before
    fun setUp() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), FarmDatabase::class.java)
            .allowMainThreadQueries().build()
        db.syncKvDao().put(SyncKvEntity("device_id", "dev1"))
        db.syncKvDao().put(SyncKvEntity("hub_url", "https://hub.test"))
        db.syncKvDao().put(SyncKvEntity("hub_id", "h1"))
        db.syncKvDao().put(SyncKvEntity("hub_ca_der", Base64.getEncoder().encodeToString(byteArrayOf(1, 2))))
        db.syncKvDao().put(SyncKvEntity("hub_user_role", "owner"))
        store = CashRowStore(db, SyncEnqueuer { enqueued++ }, ApplicationProvider.getApplicationContext())
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun cashEntryWritesLocalRowAndOutboxOpAtomically() = runBlocking {
        store.record(CashRowStore.ENTITY_CASH, "c1", buildJsonObject {
            put("day", JsonPrimitive("2026-12-17"))
            put("direction", JsonPrimitive("out"))
            put("amount", JsonPrimitive("300"))
            put("category", JsonPrimitive("feed"))
        })
        val ops = db.syncOutboxDao().getAll()
        assertEquals(listOf("cash_entry"), ops.map { it.entity })
        assertEquals(1, ops.count { it.state == "PENDING" })
        assertTrue(ops[0].payloadJson.contains("\"id\":\"c1\""))
        assertEquals(1, store.listJson(CashRowStore.ENTITY_CASH).size)
        assertEquals(1, enqueued)
    }

    @Test
    fun unpairedPhoneKeepsLocalCashWithoutOutbox() = runBlocking {
        db.syncKvDao().remove("device_id")
        store.record(CashRowStore.ENTITY_CASH, "c2", buildJsonObject {
            put("day", JsonPrimitive("2026-12-17"))
            put("direction", JsonPrimitive("in"))
            put("amount", JsonPrimitive("50"))
            put("category", JsonPrimitive("other"))
        })
        assertTrue(db.syncOutboxDao().getAll().isEmpty())
        assertEquals(1, store.listJson(CashRowStore.ENTITY_CASH).size)
    }

    @Test
    fun handlerClaimsCashEntryAndMergesPullRows() = runBlocking {
        store.record(CashRowStore.ENTITY_CASH, "c1", buildJsonObject {
            put("day", JsonPrimitive("2026-12-17"))
            put("direction", JsonPrimitive("out"))
            put("amount", JsonPrimitive("300"))
            put("category", JsonPrimitive("feed"))
        })
        val handler = CashSyncRowHandler(db)
        assertEquals(setOf("cash_entry"), handler.entities)
        handler.onPull(
            "cash_entry", "c1", 9, false,
            buildJsonObject {
                put("id", JsonPrimitive("c1"))
                put("day", JsonPrimitive("2026-12-17"))
                put("direction", JsonPrimitive("out"))
                put("amount", JsonPrimitive("350"))
                put("category", JsonPrimitive("feed"))
                put("note", JsonPrimitive("hub note"))
            },
            pending = setOf("amount"), now = 100
        )
        val row = store.getJson(CashRowStore.ENTITY_CASH, "c1")!!
        assertEquals("300", row["amount"]?.jsonPrimitive?.content)
        assertEquals("hub note", row["note"]?.jsonPrimitive?.content)
        assertEquals(9L, db.extRowDao().get("cash_entry", "c1")!!.rev)

        handler.onPushRecord(
            "cash_entry", "local-1", "upsert",
            buildJsonObject {
                put("id", JsonPrimitive("hub-1"))
                put("day", JsonPrimitive("2026-12-17"))
                put("direction", JsonPrimitive("in"))
                put("amount", JsonPrimitive("50"))
                put("category", JsonPrimitive("other"))
            },
            pending = emptySet(), rev = 11, now = 200
        )
        assertNull(store.getJson(CashRowStore.ENTITY_CASH, "local-1"))
        assertEquals("in", store.getJson(CashRowStore.ENTITY_CASH, "hub-1")!!["direction"]?.jsonPrimitive?.content)
    }

    @Test
    fun uploadPreflightRetriesBillPhotoWithSameClientId() = runBlocking {
        val fake = FakeHub()
        val repo = PairingRepository(db, FakeTokens())
        repo.apiFactory = { _, _, _ -> fake }
        val preflight = UploadPreflight(db, repo)
        store.queueUpload("photo", "bill-1", "bill.jpg", byteArrayOf(1, 2, 3), emptyMap())
        fake.failNext = true
        preflight.beforePush()
        assertEquals(0, fake.photoUploads)
        assertEquals("PENDING", db.extRowDao().get("pending_upload", "bill-1")!!.state)
        preflight.beforePush()
        assertEquals(1, fake.photoUploads)
        assertEquals("UPLOADED", db.extRowDao().get("pending_upload", "bill-1")!!.state)
        preflight.beforePush()
        assertEquals(1, fake.photoUploads)
    }
    @Test
    fun offlineOverviewWeekTotalsOnlyCountThisWeek() = runBlocking {
        val today = LocalDate.now()
        val lastMonth = today.minusMonths(1) // always outside the current Monday..Sunday week
        suspend fun add(id: String, day: LocalDate, direction: String, amount: String) {
            store.record(CashRowStore.ENTITY_CASH, id, buildJsonObject {
                put("day", JsonPrimitive(day.toString()))
                put("direction", JsonPrimitive(direction))
                put("amount", JsonPrimitive(amount))
                put("category", JsonPrimitive("other"))
            })
        }
        add("today-in", today, "in", "100")
        add("today-out", today, "out", "20")
        add("old-in", lastMonth, "in", "300")
        add("future-out", today.plusDays(1), "out", "30")
        add("future-in", today.plusDays(1), "in", "50")
        add("next-month-in", today.plusMonths(1), "in", "999")
        val repo = PairingRepository(db, FakeTokens())
        val vm = MoneyViewModel(repo, store, db.syncKvDao())
        val ov = vm.overview()
        assertEquals(380.0, ov.cashOnHand, 0.001)
        assertEquals(100.0, ov.weekIn, 0.001)
        assertEquals(20.0, ov.weekOut, 0.001)
    }

    @Test
    fun workerAndUnknownRoleCannotReadOrWriteCashOffline() = runBlocking {
        store.record(CashRowStore.ENTITY_CASH, "cached", buildJsonObject {
            put("day", JsonPrimitive(LocalDate.now().toString()))
            put("direction", JsonPrimitive("in"))
            put("amount", JsonPrimitive("500"))
            put("category", JsonPrimitive("other"))
        })
        db.syncKvDao().put(SyncKvEntity("hub_user_role", "worker"))
        val repo = PairingRepository(db, FakeTokens())
        val vm = MoneyViewModel(repo, store, db.syncKvDao())
        val blocked = vm.overview()
        assertEquals(0.0, blocked.cashOnHand, 0.001)
        assertTrue(vm.cashEntries().isEmpty())
        assertTrue(vm.cashRows().isEmpty())
        assertTrue(vm.categories(true).isEmpty())
        val opsBefore = db.syncOutboxDao().getAll().size
        vm.addCashEntry("out", "50", "other", "should not queue", null)
        assertEquals(opsBefore, db.syncOutboxDao().getAll().size)
        assertEquals(1, store.listJson(CashRowStore.ENTITY_CASH).size)

        // Unknown/missing role fails closed too (startup or corrupt pairing row).
        db.syncKvDao().remove("hub_user_role")
        assertEquals(0.0, vm.overview().cashOnHand, 0.001)
        assertTrue(vm.cashEntries().isEmpty())
    }


    @Test
    fun offlineOverviewIncludesCachedOpeningBalanceAndExactDecimals() = runBlocking {
        // Pairing metadata needed for an online call once.
        db.syncKvDao().put(SyncKvEntity("hub_url", "https://hub.test"))
        db.syncKvDao().put(SyncKvEntity("hub_id", "h1"))
        db.syncKvDao().put(SyncKvEntity("device_id", "dev1"))
        db.syncKvDao().put(SyncKvEntity("hub_ca_der", Base64.getEncoder().encodeToString(byteArrayOf(1, 2))))
        db.syncKvDao().put(SyncKvEntity("hub_user_role", "owner"))
        store.record(CashRowStore.ENTITY_CASH, "o1", buildJsonObject {
            put("day", JsonPrimitive(LocalDate.now().toString()))
            put("direction", JsonPrimitive("out"))
            put("amount", JsonPrimitive("0.30"))
            put("category", JsonPrimitive("other"))
        })
        store.record(CashRowStore.ENTITY_CASH, "i1", buildJsonObject {
            put("day", JsonPrimitive(LocalDate.now().toString()))
            put("direction", JsonPrimitive("in"))
            put("amount", JsonPrimitive("0.10"))
            put("category", JsonPrimitive("other"))
        })
        val fake = FakeHub()
        fake.overviewResponse = buildJsonObject {
            put("cash_on_hand", JsonPrimitive("100.80"))
            put("opening_balance", JsonPrimitive("101.00"))
            put("this_week", buildJsonObject {
                put("in", JsonPrimitive("0.10"))
                put("out", JsonPrimitive("0.30"))
            })
        }
        val repo = PairingRepository(db, FakeTokens())
        repo.apiFactory = { _, _, _ -> fake }
        val vm = MoneyViewModel(repo, store, db.syncKvDao())
        assertEquals(100.80, vm.overview().cashOnHand, 0.0001)
        // Offline now includes the cached opening balance and computes exact cents.
        fake.overviewResponse = null
        val offline = vm.overview()
        assertEquals(100.80, offline.cashOnHand, 0.0001)
        assertEquals(0.10, offline.weekIn, 0.0001)
        assertEquals(0.30, offline.weekOut, 0.0001)
    }
}
