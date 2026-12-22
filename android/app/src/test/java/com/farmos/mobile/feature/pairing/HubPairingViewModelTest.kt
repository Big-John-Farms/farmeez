package com.farmos.mobile.feature.pairing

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
import app.farmeez.sync.HubApiException
import app.farmeez.sync.PhotoUpload
import app.farmeez.sync.sha256Hex
import com.farmos.mobile.data.local.FarmDatabase
import com.farmos.mobile.data.sync.PairingError
import com.farmos.mobile.data.sync.PairingRepository
import com.farmos.mobile.data.sync.RootCaFetcher
import com.farmos.mobile.data.sync.TokenStore
import java.util.Base64
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import okhttp3.tls.HeldCertificate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HubPairingViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private lateinit var db: FarmDatabase
    private lateinit var repo: PairingRepository
    private lateinit var fakeHub: FakeHubApi
    private val caDer: ByteArray = HeldCertificate.Builder()
        .certificateAuthority(0)
        .commonName("Farmeez Test Root")
        .build().certificate.encoded

    private class FakeTokenStore : TokenStore {
        var token: String? = null
        override suspend fun saveToken(token: String) { this.token = token }
        override suspend fun loadToken(): String? = token
        override suspend fun clearToken() { token = null }
    }

    private inner class FakeHubApi : HubApi {
        var failPair: Boolean = false

        override suspend fun hubInfo(): HubInfo = HubInfo(
            hubId = "h1", name = "Test Hub", version = "0.2", api = 1, capabilities = listOf("sync")
        )

        override suspend fun pairComplete(request: PairCompleteRequest): PairCompleteResponse {
            if (failPair) throw HubApiException(401, "unauthorized", "bad pairing code")
            return PairCompleteResponse(
                token = "secret" + "-token",
                deviceId = "device-1",
                user = PairUser(
                    id = "u1",
                    username = request.username ?: "somchai",
                    displayName = "Somchai Jaidee",
                    role = "worker"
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
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), FarmDatabase::class.java)
            .allowMainThreadQueries().build()
        repo = PairingRepository(db, FakeTokenStore())
        repo.caFetcher = object : RootCaFetcher {
            override suspend fun fetch(hubUrl: String): ByteArray = caDer
        }
        fakeHub = FakeHubApi()
        repo.apiFactory = { _, _, _ -> fakeHub }
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    private fun qr(u: String? = null, p: Int? = null): String {
        val extra = buildString {
            if (u != null) append(",\"u\":\"$u\"")
            if (p != null) append(",\"p\":$p")
        }
        val json = """{"v":1,"hub":"https://hub.test","hid":"h1","ca":"${sha256Hex(caDer)}","pc":"ABCD2345"$extra}"""
        return "farmeez://pair?d=" + Base64.getUrlEncoder().withoutPadding().encodeToString(json.toByteArray())
    }

    private suspend fun HubPairingViewModel.awaitState(
        predicate: (HubPairingUiState) -> Boolean
    ): HubPairingUiState =
        withTimeout(5_000) { uiState.filter(predicate).first() }

    @Test
    fun `single scan qr shows loading then pairs directly with no sign in step`() = runBlocking {
        val vm = HubPairingViewModel(repo)
        vm.onQrCode(qr(u = "Somchai", p = 1))
        val state = vm.awaitState { it is HubPairingUiState.Success } as HubPairingUiState.Success
        assertEquals("Test Hub", state.hubName)
        assertEquals("somchai", state.username)
        assertEquals("Somchai", state.displayName)
        assertEquals("worker", state.role)
    }

    @Test
    fun `single scan shows loading while connecting`() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        repo.caFetcher = object : RootCaFetcher {
            override suspend fun fetch(hubUrl: String): ByteArray {
                gate.await()
                return caDer
            }
        }
        val vm = HubPairingViewModel(repo)
        vm.onQrCode(qr(u = "Somchai", p = 1))
        val loading = vm.uiState.value
        assertTrue(loading is HubPairingUiState.Scan && loading.loading)
        gate.complete(Unit)
        val state = vm.awaitState { it is HubPairingUiState.Success } as HubPairingUiState.Success
        assertEquals("Somchai", state.displayName)
    }

    @Test
    fun `normal qr code still opens the sign in step`() = runBlocking {
        val vm = HubPairingViewModel(repo)
        vm.onQrCode(qr())
        val state = vm.awaitState { it is HubPairingUiState.SignIn } as HubPairingUiState.SignIn
        assertEquals("Test Hub", state.hubName)
        assertFalse(state.loading)
    }

    @Test
    fun `single scan failure returns to scan with mapped error`() = runBlocking {
        fakeHub.failPair = true
        val vm = HubPairingViewModel(repo)
        vm.onQrCode(qr(u = "Somchai", p = 1))
        val state = vm.awaitState {
            it is HubPairingUiState.Scan && !it.loading && it.error != null
        } as HubPairingUiState.Scan
        assertEquals(PairingError.UNAUTHORIZED, state.error)
    }
}
