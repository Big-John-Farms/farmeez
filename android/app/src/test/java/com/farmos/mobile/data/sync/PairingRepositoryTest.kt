package com.farmos.mobile.data.sync

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.farmeez.model.HubInfo
import app.farmeez.model.PairCompleteRequest
import app.farmeez.model.PairCompleteResponse
import app.farmeez.model.PairUser
import app.farmeez.model.SyncPullResponse
import app.farmeez.model.SyncPushRequest
import app.farmeez.model.SyncPushResponse
import app.farmeez.sync.HubApi
import app.farmeez.sync.PhotoUpload
import app.farmeez.sync.sha256Hex
import com.farmos.mobile.data.local.FarmDatabase
import com.farmos.mobile.data.local.entity.AssetEntity
import com.farmos.mobile.data.local.entity.AssetStatus
import com.farmos.mobile.data.local.entity.AssetType
import com.farmos.mobile.data.local.entity.SyncKvEntity
import com.farmos.mobile.data.local.entity.SyncOutboxEntity
import java.io.IOException
import java.util.Base64
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.tls.HeldCertificate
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PairingRepositoryTest {
    private lateinit var db: FarmDatabase
    private lateinit var tokens: FakeTokenStore
    private lateinit var repo: PairingRepository
    private val caDer: ByteArray = HeldCertificate.Builder()
        .certificateAuthority(0)
        .commonName("Farmeez Test Root")
        .build().certificate.encoded
    private var lastRequest: PairCompleteRequest? = null

    private class FakeTokenStore : TokenStore {
        var token: String? = null
        override suspend fun saveToken(token: String) { this.token = token }
        override suspend fun loadToken(): String? = token
        override suspend fun clearToken() { token = null }
    }

    private inner class FakeHubApi : HubApi {
        override suspend fun hubInfo(): HubInfo = HubInfo(
            hubId = "h1", name = "Test Hub", version = "0.2", api = 1, capabilities = listOf("sync")
        )

        override suspend fun pairComplete(request: PairCompleteRequest): PairCompleteResponse {
            lastRequest = request
            return PairCompleteResponse(
                token = "secret" + "-token",
                deviceId = "device-1",
                user = PairUser(
                    id = "u1",
                    username = request.username ?: "somchai",
                    displayName = "Somchai",
                    role = "owner"
                ),
                hubId = "h1"
            )
        }

        override suspend fun push(request: SyncPushRequest): SyncPushResponse = error("not used")
        override suspend fun pull(since: Long, limit: Int): SyncPullResponse = error("not used")
        override suspend fun uploadPhoto(photo: PhotoUpload) = error("not used")
        override suspend fun downloadPhoto(photoId: String, thumb: Boolean): ByteArray = error("not used")
    }

    @Before
    fun setUp() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), FarmDatabase::class.java)
            .allowMainThreadQueries().build()
        tokens = FakeTokenStore()
        repo = PairingRepository(db, tokens)
        repo.caFetcher = object : RootCaFetcher {
            override suspend fun fetch(hubUrl: String): ByteArray = caDer
        }
        repo.apiFactory = { _, _, _ -> FakeHubApi() }
        lastRequest = null
    }

    @After
    fun tearDown() = db.close()

    private fun qr(
        hub: String = "https://hub.test",
        hid: String = "h1",
        ca: String = sha256Hex(caDer),
        code: String = "ABCD2345",
        u: String? = null,
        p: Int? = null
    ): String {
        val extra = buildString {
            if (u != null) append(",\"u\":\"$u\"")
            if (p != null) append(",\"p\":$p")
        }
        val json = """{"v":1,"hub":"$hub","hid":"$hid","ca":"$ca","pc":"$code"$extra}"""
        return "farmeez://pair?d=" + Base64.getUrlEncoder().withoutPadding().encodeToString(json.toByteArray())
    }

    private suspend fun pairOwner(prepared: PreparedPairing): PairingResult =
        repo.pair(prepared, username = "farmowner", password = "long" + "password")

    @Test
    fun `qr pairing verifies hash, checks hub id and stores encrypted token metadata`() = runBlocking {
        val prepared = repo.prepareFromQr(qr())
        assertEquals("h1", prepared.hubId)
        assertEquals("Test Hub", prepared.hubName)
        assertEquals("ABCD2345", prepared.code)
        assertFalse(prepared.singleScan)
        assertNull(prepared.targetName)
        val result = pairOwner(prepared)
        assertEquals("farmowner", result.username)
        assertEquals("Test Hub", result.hubName)
        assertEquals("secret-token", tokens.token)
        val status = repo.currentStatus()
        assertTrue(status.paired)
        assertEquals("Test Hub", status.hubName)
        assertEquals("https://hub.test", status.hubUrl)
        val stored = repo.storedHub()
        assertNotNull(stored)
        assertEquals("device-1", stored!!.deviceId)
        assertEquals("h1", stored.hubId)
        assertEquals("u1", db.syncKvDao().get("hub_user_id"))
        assertTrue(lastRequest!!.password == "longpassword")
    }

    @Test
    fun `one scan qr pairs without username or password`() = runBlocking {
        val prepared = repo.prepareFromQr(qr(u = "Somchai", p = 1))
        assertTrue(prepared.singleScan)
        assertEquals("Somchai", prepared.targetName)
        val result = repo.pair(prepared, username = "", password = null)
        assertNull(lastRequest!!.username)
        assertNull(lastRequest!!.password)
        assertEquals("somchai", result.username)
        assertEquals("Somchai", result.displayName)
        assertEquals("secret-token", tokens.token)
        assertTrue(repo.currentStatus().paired)
        assertEquals("somchai", db.syncKvDao().get(PairingRepository.KEY_HUB_USER))
        assertEquals("u1", db.syncKvDao().get(PairingRepository.KEY_HUB_USER_ID))
    }

    @Test
    fun `qr fingerprint mismatch stops before api calls`() = runBlocking {
        val failed = runCatching { repo.prepareFromQr(qr(ca = "0".repeat(64))) }
        val err = failed.exceptionOrNull()
        assertTrue(err is PairingFailure && (err as PairingFailure).reason == PairingError.MISMATCH)
        assertFalse(repo.currentStatus().paired)
    }

    @Test
    fun `bare host address gets https added and non-https schemes are refused`() = runBlocking {
        assertEquals("https://192.0.2.105:8080", repo.prepareManual("192.0.2.105:8080").hubUrl)
        assertEquals("https://hub.test", repo.prepareManual("  hub.test/  ").hubUrl)
        val failed = runCatching { repo.prepareManual("http://hub.test") }
        val err = failed.exceptionOrNull()
        assertTrue(err is PairingFailure && (err as PairingFailure).reason == PairingError.INVALID_ADDRESS)
        assertTrue(runCatching { repo.prepareManual("https://") }.exceptionOrNull() is PairingFailure)
    }

    @Test
    fun `manual flow shows grouped fingerprint and sends optional password plus extension fields`() = runBlocking {
        val fp = repo.prepareManual("https://hub.test/")
        assertEquals("https://hub.test", fp.hubUrl)
        assertTrue(fp.fingerprint.matches(Regex("[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}")))
        val prepared = repo.confirmManual(fp, "ABCD2345")
        val result = repo.pair(prepared, "worker1", password = null, extra = mapOf("credential" to "123412"))
        assertEquals("h1", prepared.hubId)
        assertEquals("worker1", result.username)
        assertNull(lastRequest!!.password)
        assertEquals("123412", lastRequest!!.extra["credential"])
    }

    @Test
    fun `blank password is omitted and unpair keeps data and cursor`() = runBlocking {
        db.syncKvDao().put(SyncKvEntity(PairingRepository.KEY_CURSOR, "42"))
        db.syncKvDao().put(SyncKvEntity(PairingRepository.KEY_HUB_ID, "h1"))
        val prepared = repo.prepareFromQr(qr())
        repo.pair(prepared, "farmowner", password = "")
        assertNull(lastRequest!!.password)
        assertEquals("42", db.syncKvDao().get(PairingRepository.KEY_CURSOR))
        repo.unpair()
        assertNull(tokens.token)
        assertFalse(repo.currentStatus().paired)
        assertNull(db.syncKvDao().get(PairingRepository.KEY_DEVICE_ID))
        assertEquals("42", db.syncKvDao().get(PairingRepository.KEY_CURSOR))
        assertFalse(repo.observeStatus().first().paired)
    }

    @Test
    fun `pairing a different hub resets cursor revs outbox and asks first sync`() = runBlocking {
        db.syncKvDao().put(SyncKvEntity(PairingRepository.KEY_CURSOR, "42"))
        db.syncKvDao().put(SyncKvEntity(PairingRepository.KEY_HUB_ID, "other-hub"))
        db.assetDao().insert(
            AssetEntity(id = "a1", type = AssetType.BUILDING, name = "Shed", qrCodeId = "C1", rev = 9, status = AssetStatus.HEALTHY)
        )
        db.syncOutboxDao().insert(
            SyncOutboxEntity(opId = "op1", entity = "asset", entityId = "a1", action = "upsert", payloadJson = "{}", createdAt = 1)
        )
        db.syncOutboxDao().insert(
            SyncOutboxEntity(opId = "del1", entity = "asset", entityId = "gone", action = "delete", payloadJson = "{}", createdAt = 2)
        )
        val prepared = repo.prepareFromQr(qr())
        repo.pair(prepared, "farmowner", password = "long" + "password")
        assertNull(db.syncKvDao().get(PairingRepository.KEY_CURSOR))
        assertNull(db.assetDao().getByIdOnce("a1")!!.rev)
        assertTrue(db.syncOutboxDao().getAll().isEmpty())
        assertEquals("1", db.syncKvDao().get(PairingRepository.KEY_FIRST_SYNC_PROMPT))
    }

    @Test
    fun `unsent count for a hub switch counts only unsent rows and only for another hub`() = runBlocking {
        db.syncOutboxDao().insert(SyncOutboxEntity(opId = "p1", entity = "asset", entityId = "a1", action = "upsert", payloadJson = "{}", createdAt = 1))
        db.syncOutboxDao().insert(SyncOutboxEntity(opId = "p2", entity = "asset", entityId = "a2", action = "delete", payloadJson = "{}", state = "FAILED", createdAt = 2))
        db.syncOutboxDao().insert(SyncOutboxEntity(opId = "s1", entity = "asset", entityId = "a3", action = "upsert", payloadJson = "{}", state = "SENT", createdAt = 3))
        // Never paired: no old Hub, so nothing of an old Hub can be dropped.
        assertEquals(0, repo.unsentCountForSwitch("h2"))
        db.syncKvDao().put(SyncKvEntity(PairingRepository.KEY_HUB_ID, "h1"))
        assertEquals(2, repo.unsentCountForSwitch("h2")) // pending + failed, not the sent one
        assertEquals(0, repo.unsentCountForSwitch("h1")) // same Hub: nothing is dropped
    }

    @Test
    fun `device revoked clears token and device but keeps data and cursor`() = runBlocking {
        db.syncKvDao().put(SyncKvEntity(PairingRepository.KEY_CURSOR, "42"))
        val prepared = repo.prepareFromQr(qr())
        repo.pair(prepared, "farmowner", password = "long" + "password")
        db.assetDao().insert(
            AssetEntity(id = "a1", type = AssetType.BUILDING, name = "Shed", qrCodeId = "C1", status = AssetStatus.HEALTHY)
        )
        repo.markRevokedByHub()
        assertNull(tokens.token)
        assertFalse(repo.currentStatus().paired)
        assertTrue(repo.currentStatus().unpairedByHub)
        assertNull(db.syncKvDao().get(PairingRepository.KEY_DEVICE_ID))
        assertEquals("42", db.syncKvDao().get(PairingRepository.KEY_CURSOR))
        assertEquals("Shed", db.assetDao().getByIdOnce("a1")?.name)
    }

    @Test
    fun `fetch failure maps to unreachable`() = runBlocking {
        repo.caFetcher = object : RootCaFetcher {
            override suspend fun fetch(hubUrl: String): ByteArray = throw IOException("offline")
        }
        val err = runCatching { repo.prepareFromQr(qr()) }.exceptionOrNull()
        assertTrue(err is PairingFailure && (err as PairingFailure).reason == PairingError.UNREACHABLE)
    }
}
