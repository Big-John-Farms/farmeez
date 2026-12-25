package com.farmos.mobile.data.holds

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.farmeez.model.SyncPullChange
import com.farmos.mobile.data.local.FarmDatabase
import com.farmos.mobile.data.local.entity.SyncKvEntity
import com.farmos.mobile.data.media.PhotoStorageManager
import com.farmos.mobile.data.prefs.UserPrefsRepository
import com.farmos.mobile.data.sync.PairingRepository
import com.farmos.mobile.data.sync.PayloadBuilders
import com.farmos.mobile.data.sync.RoomSyncBackend
import com.farmos.mobile.data.sync.RoomSyncRecorder
import com.farmos.mobile.data.sync.SyncRecorder
import com.farmos.mobile.data.sync.TokenStore
import com.farmos.mobile.feature.holds.HoldError
import com.farmos.mobile.feature.holds.HoldStatus
import com.farmos.mobile.feature.holds.HoldStatusRules
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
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
 * G22 proof (SRP A2.2): holds live in Room v9 and sync as treatment_hold; a phone can create
 * and lengthen one but never shorten, release or delete it; the warning works with no signal
 * and with no Hub; a retry stores one hold; the longer of two dates wins.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HoldSyncTest {
    private lateinit var db: FarmDatabase
    private lateinit var backend: RoomSyncBackend
    private lateinit var recorder: SyncRecorder
    private lateinit var repository: TreatmentHoldRepository

    private class FakeTokens : TokenStore {
        override suspend fun saveToken(token: String) = Unit
        override suspend fun loadToken(): String? = "tok"
        override suspend fun clearToken() = Unit
    }

    private fun hubHold(
        id: String = "hold-1",
        release: String? = "2027-01-10",
        releasedAt: String? = null,
        product: String = "Oxytetracycline"
    ): JsonObject = buildJsonObject {
        put("id", id)
        put("assetId", "animal-1")
        put("productName", product)
        put("reason", "Wound")
        put("treatedOn", "2026-12-20")
        put("outputType", "meat")
        put("releaseDate", release?.let { JsonPrimitive(it) } ?: kotlinx.serialization.json.JsonNull)
        put("releaseSource", "Product label")
        put("note", "note from hub")
        put("releasedAt", releasedAt?.let { JsonPrimitive(it) } ?: kotlinx.serialization.json.JsonNull)
        put("rev", 4)
    }

    private suspend fun pull(record: JsonObject, rev: Long = 4, deleted: Boolean = false) {
        backend.applyPullPage(
            listOf(SyncPullChange("treatment_hold", "hold-1", rev, deleted, if (deleted) null else record)),
            rev
        )
    }

    @Before
    fun setUp() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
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
        recorder = RoomSyncRecorder(db)
        repository = TreatmentHoldRepository(db, recorder)
    }

    @After
    fun tearDown() = db.close()

    private fun draft(
        id: String = "local-1",
        release: String? = "2027-01-10",
        product: String = "Oxytetracycline"
    ) = HoldDraft(
        id = id,
        assetId = "animal-1",
        productName = product,
        reason = "Wound",
        outputType = "meat",
        treatedOn = "2026-12-20",
        releaseDate = release,
        releaseSource = "Product label",
        note = null
    )

    @Test
    fun hubHoldIsStored_andTheLongerOfTwoDatesWins() = runBlocking {
        pull(hubHold(release = "2027-01-10"), rev = 4)
        assertEquals("2027-01-10", db.treatmentHoldDao().getById("hold-1")!!.releaseDate)
        pull(hubHold(release = "2027-01-20"), rev = 5)
        assertEquals("2027-01-20", db.treatmentHoldDao().getById("hold-1")!!.releaseDate)
        // A stale, shorter page never shortens the stored hold.
        pull(hubHold(release = "2027-01-10"), rev = 4)
        assertEquals("2027-01-20", db.treatmentHoldDao().getById("hold-1")!!.releaseDate)
    }

    @Test
    fun aHoldReleasedOnTheHubStopsTheWarning_andThePhoneCannotReleaseIt() = runBlocking {
        pull(hubHold())
        assertNotNull(HoldGateRules.gate(db.treatmentHoldDao().blockingForAsset("animal-1")))

        pull(hubHold(releasedAt = "2026-12-21T10:00:00Z"), rev = 6)
        val hold = db.treatmentHoldDao().getById("hold-1")!!
        assertEquals("2026-12-21T10:00:00Z", hold.releasedAt)
        assertTrue(db.treatmentHoldDao().blockingForAsset("animal-1").isEmpty())
        assertNull(HoldGateRules.gate(db.treatmentHoldDao().blockingForAsset("animal-1")))

        // No release path exists; making it longer is refused for a released hold.
        val result = repository.extend("hold-1", "2027-02-10")
        assertEquals(HoldSaveResult.Failed(HoldError.RELEASED), result)
        assertEquals("2027-01-10", db.treatmentHoldDao().getById("hold-1")!!.releaseDate)
        // The phone also never pushes the Hub-managed fields back.
        val payload = PayloadBuilders.treatmentHold(hold)
        assertFalse(payload.containsKey("releasedAt"))
        assertFalse(payload.containsKey("rev"))
    }

    @Test
    fun anUnknownDateStaysUnknown_andStillWarns() = runBlocking {
        pull(hubHold(release = null))
        val hold = db.treatmentHoldDao().getById("hold-1")!!
        assertNull(hold.releaseDate)
        val gate = HoldGateRules.gate(db.treatmentHoldDao().blockingForAsset("animal-1"))!!
        assertEquals(HoldGateKind.UNKNOWN_DATE, gate.kind)
        // "Not yet": the phone cannot add a date the Hub does not have.
        assertEquals(HoldSaveResult.Failed(HoldError.UNKNOWN_DATE), repository.extend("hold-1", "2027-01-20"))
        assertNull(db.treatmentHoldDao().getById("hold-1")!!.releaseDate)
        assertEquals(
            HoldStatus.UNKNOWN,
            HoldStatusRules.statusOf(hold.releasedAt, hold.releaseDate, "2026-12-23")
        )
    }

    @Test
    fun aDeletedHoldStopsTheWarning() = runBlocking {
        pull(hubHold())
        pull(hubHold(), rev = 7, deleted = true)
        assertNotNull(db.treatmentHoldDao().getById("hold-1")!!.deletedAt)
        assertNull(HoldGateRules.gate(db.treatmentHoldDao().blockingForAsset("animal-1")))
    }

    @Test
    fun retryStoresOneHoldAndOneOutboxOp() = runBlocking {
        val first = repository.save(draft())
        val second = repository.save(draft())
        assertEquals(HoldSaveResult.Saved("local-1"), first)
        assertEquals(HoldSaveResult.Saved("local-1"), second)
        assertEquals(1, db.treatmentHoldDao().getAllOnce().size)
        val ops = db.syncOutboxDao().getAll()
        assertEquals(1, ops.size)
        assertEquals("treatment_hold", ops[0].entity)
        assertEquals("upsert", ops[0].action)
        assertEquals("local-1", ops[0].entityId)
        assertTrue(ops[0].payloadJson.contains("\"assetId\":\"animal-1\""))
        assertTrue(ops[0].payloadJson.contains("\"releaseDate\":\"2027-01-10\""))
        assertFalse(ops[0].payloadJson.contains("releasedAt"))
        // A retry with other details is refused, never silently stored twice.
        assertEquals(
            HoldSaveResult.Failed(HoldError.ALREADY_EXISTS),
            repository.save(draft(product = "Other medicine"))
        )
    }

    @Test
    fun noHubAtAll_theSaleIsStillWarned_andNothingIsQueued() = runBlocking {
        // A phone that was never paired and is offline (airplane mode: the app is
        // offline-only, here through demo mode, so no network is allowed at all).
        db.syncKvDao().remove(PairingRepository.KEY_DEVICE_ID)
        UserPrefsRepository(ApplicationProvider.getApplicationContext()).setDemoMode(true)
        assertFalse(backend.networkAllowed())
        assertEquals(HoldSaveResult.Saved("local-1"), repository.save(draft()))
        assertTrue(db.syncOutboxDao().getAll().isEmpty())
        val gate = HoldGateRules.gate(db.treatmentHoldDao().blockingForAsset("animal-1"))!!
        assertEquals(HoldGateKind.BLOCKED, gate.kind)
        assertEquals("2027-01-10", gate.releaseDate)
    }

    @Test
    fun extendStoresTheLongerDateAndQueuesOneOp() = runBlocking {
        repository.save(draft())
        db.syncOutboxDao().getAll().forEach { db.syncOutboxDao().setState(it.opId, "SENT") }

        assertEquals(HoldSaveResult.Saved("local-1"), repository.extend("local-1", "2027-01-20"))
        assertEquals("2027-01-20", db.treatmentHoldDao().getById("local-1")!!.releaseDate)
        val pending = db.syncOutboxDao().byState("PENDING")
        assertEquals(1, pending.size)
        assertEquals("[\"releaseDate\"]", pending[0].changedJson)

        // Shorter is refused and stores nothing.
        assertEquals(HoldSaveResult.Failed(HoldError.SHORTEN), repository.extend("local-1", "2027-01-11"))
        assertEquals("2027-01-20", db.treatmentHoldDao().getById("local-1")!!.releaseDate)
        // The same date is a no-op: no second op.
        assertEquals(HoldSaveResult.Saved("local-1"), repository.extend("local-1", "2027-01-20"))
        assertEquals(1, db.syncOutboxDao().byState("PENDING").size)
    }

    @Test
    fun aRejectedHoldShowsTheHubRecord() = runBlocking {
        repository.save(draft(release = "2027-01-10"))
        // The Hub's hold is indefinite and was released there; the refusal carries the
        // stored record. The phone must show it exactly, not keep its own guess.
        backend.applyPushSuccess(
            opIds = emptyList(),
            entity = "treatment_hold",
            entityId = "local-1",
            action = "upsert",
            status = "rejected",
            rev = 9,
            record = hubHold(id = "local-1", release = null, releasedAt = "2026-12-21T10:00:00Z")
        )
        val hold = db.treatmentHoldDao().getById("local-1")!!
        assertNull(hold.releaseDate)
        assertEquals("2026-12-21T10:00:00Z", hold.releasedAt)
        assertEquals(9L, hold.rev)
        assertNull(HoldGateRules.gate(db.treatmentHoldDao().blockingForAsset("animal-1")))
    }

    @Test
    fun twoHolds_oneUnknown_showBothAndWarnAsUnknown() = runBlocking {
        pull(hubHold(id = "hold-1", release = "2027-01-10", product = "A"))
        backend.applyPullPage(
            listOf(
                SyncPullChange(
                    "treatment_hold", "hold-2", 5, false,
                    hubHold(id = "hold-2", release = null, product = "B")
                )
            ),
            5
        )
        val gate = HoldGateRules.gate(db.treatmentHoldDao().blockingForAsset("animal-1"))!!
        assertEquals(HoldGateKind.UNKNOWN_DATE, gate.kind)
        assertEquals(setOf("A", "B"), gate.products.toSet())
    }
}
