package com.farmos.mobile.g27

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
import com.farmos.mobile.data.SeedDataInitializer
import com.farmos.mobile.data.local.FarmDatabase
import com.farmos.mobile.data.local.entity.SyncKvEntity
import com.farmos.mobile.data.prefs.UserPrefsRepository
import com.farmos.mobile.data.sync.PairingError
import com.farmos.mobile.data.sync.PairingFailure
import com.farmos.mobile.data.sync.PairingRepository
import com.farmos.mobile.data.sync.PreparedPairing
import com.farmos.mobile.data.sync.RootCaFetcher
import com.farmos.mobile.data.sync.TokenStore
import com.farmos.mobile.data.weather.WeatherRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonArray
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
 * G27 proof (SRP A2.8, A2.9, B2.9-p, q). Weather comes only from the farm's own sensors
 * through the Hub (DATA_SOURCES.md uses no external weather or tile provider), the demo
 * farm is a labeled week of work, demo mode makes zero network calls, cannot pair, and a
 * saved opening balance never survives a Hub change.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class G27WeatherMapsDemoTest {
    private lateinit var db: FarmDatabase
    private lateinit var prefs: UserPrefsRepository
    private lateinit var pairing: PairingRepository
    private lateinit var context: android.content.Context
    private var calls = 0
    private var caFetches = 0
    private val caDer: ByteArray = okhttp3.tls.HeldCertificate.Builder()
        .certificateAuthority(0)
        .commonName("Farmeez G27 Test Root")
        .build().certificate.encoded

    private class FakeTokens : TokenStore {
        override suspend fun saveToken(token: String) = Unit
        override suspend fun loadToken(): String? = "tok"
        override suspend fun clearToken() = Unit
    }

    /** Network double: every method fails the test if demo mode lets a call through. */
    private inner class ExplodingHub : HubApi {
        private fun boom(): Nothing {
            calls++
            throw AssertionError("network call reached the Hub")
        }

        override suspend fun hubInfo(): HubInfo = boom()
        override suspend fun pairComplete(request: PairCompleteRequest): PairCompleteResponse = boom()
        override suspend fun push(request: SyncPushRequest): SyncPushResponse = boom()
        override suspend fun pull(since: Long, limit: Int): SyncPullResponse = boom()
        override suspend fun uploadPhoto(photo: PhotoUpload) = boom()
        override suspend fun downloadPhoto(photoId: String, thumb: Boolean): ByteArray = boom()
        override suspend fun hubGet(path: String): JsonElement = boom()
    }

    private inner class SensorHub : HubApi {
        override suspend fun hubInfo(): HubInfo = HubInfo("h1", "Hub", "1", 1)
        override suspend fun pairComplete(request: PairCompleteRequest): PairCompleteResponse = error("unused")
        override suspend fun push(request: SyncPushRequest): SyncPushResponse = error("unused")
        override suspend fun pull(since: Long, limit: Int): SyncPullResponse = error("unused")
        override suspend fun uploadPhoto(photo: PhotoUpload) = Unit
        override suspend fun downloadPhoto(photoId: String, thumb: Boolean): ByteArray = ByteArray(0)
        override suspend fun hubGet(path: String): JsonElement {
            assertEquals("/api/sensors/latest", path)
            return buildJsonArray {
                add(buildJsonObject { put("point", "temp2_c"); put("value", 31.5) })
                add(buildJsonObject { put("point", "humidity_pct"); put("value", 68.0) })
                add(buildJsonObject { put("point", "wind_ms"); put("value", 3.5) })
                add(buildJsonObject { put("point", "rain_mm"); put("value", 1.25) })
                add(buildJsonObject { put("point", "ph"); put("value", 6.8) })
            }
        }
    }

    @Before
    fun setUp() = runBlocking {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("weather_cache", android.content.Context.MODE_PRIVATE)
            .edit().clear().commit()
        db = Room.inMemoryDatabaseBuilder(context, FarmDatabase::class.java)
            .allowMainThreadQueries().build()
        prefs = UserPrefsRepository(context)
        prefs.setDemoMode(false)
        pairing = PairingRepository(db, FakeTokens(), prefs)
        pairing.caFetcher = object : RootCaFetcher {
            override suspend fun fetch(hubUrl: String): ByteArray {
                caFetches++
                return caDer
            }
        }
        calls = 0
        caFetches = 0
    }

    @After
    fun tearDown() = runBlocking {
        prefs.setDemoMode(false)
        db.close()
    }

    private suspend fun storedHub(hubId: String = "h1") {
        db.syncKvDao().put(SyncKvEntity(PairingRepository.KEY_DEVICE_ID, "d1"))
        db.syncKvDao().put(SyncKvEntity(PairingRepository.KEY_HUB_ID, hubId))
        db.syncKvDao().put(SyncKvEntity(PairingRepository.KEY_HUB_URL, "https://hub.test"))
        db.syncKvDao().put(SyncKvEntity(PairingRepository.KEY_HUB_CA, "AQID"))
    }

    private fun weather() = WeatherRepository(context, db.weatherCacheDao(), pairing, prefs)

    @Test
    fun `demo mode makes zero network calls even with a stored Hub`() = runBlocking {
        storedHub()
        prefs.setDemoMode(true)
        pairing.apiFactory = { _, _, _ -> ExplodingHub() }

        assertNull(weather().fetch(13.9, 100.5))
        assertNull(pairing.storedHubApi())
        assertEquals("no Hub call may leave the phone in demo mode", 0, calls)
    }

    @Test
    fun `pairing is refused in demo mode before any address or certificate work`() = runBlocking {
        prefs.setDemoMode(true)
        pairing.apiFactory = { _, _, _ -> ExplodingHub() }

        val qr = runCatching { pairing.prepareFromQr("farmeez://pair?d=not-even-valid") }
        val qrError = qr.exceptionOrNull()
        assertTrue(qrError is PairingFailure)
        assertEquals(PairingError.DEMO_ACTIVE, (qrError as PairingFailure).reason)

        val manual = runCatching { pairing.prepareManual("https://hub.test") }
        assertEquals(PairingError.DEMO_ACTIVE, (manual.exceptionOrNull() as PairingFailure).reason)

        assertEquals("nothing may be fetched while demo is on", 0, caFetches)
        assertEquals(0, calls)

        // Leaving demo lifts the block; the same address is then fetched normally.
        prefs.setDemoMode(false)
        pairing.prepareManual("https://hub.test")
        assertEquals(1, caFetches)
    }

    @Test
    fun `weather comes from Hub sensors and never from a web weather service`() = runBlocking {
        storedHub()
        pairing.apiFactory = { _, _, _ -> SensorHub() }

        val snapshot = weather().fetch(13.9, 100.5)
        assertNotNull(snapshot)
        assertEquals(31.5, snapshot!!.tempC!!, 0.001)
        assertEquals(68, snapshot.humidityPct)
        assertEquals(3.5, snapshot.windKph!!, 0.001)
        assertEquals(1.25, snapshot.precipMm!!, 0.001)
        assertTrue("sensor readings have no forecast days", snapshot.daily.isEmpty())

        // Saved for the offline card and one cache row for the alert worker.
        assertNotNull(weather().cached())
        assertNotNull(db.weatherCacheDao().getLatest())
    }

    @Test
    fun `demo farm is a labeled week of work and resets to the same week`() = runBlocking {
        val seeder = SeedDataInitializer(
            db, db.assetDao(), db.plantDetailsDao(), db.animalDetailsDao(),
            db.equipmentDetailsDao(), db.inventoryDetailsDao(), db.fieldDetailsDao(), db.taskDao()
        )
        assertTrue(seeder.seedDemo())
        val week = db.taskDao().getAllTasks()
        assertEquals(9, week.size)
        val days = week.mapNotNull { it.dueDate }.sorted()
        val spanDays = (days.last() - days.first()) / (24 * 60 * 60 * 1000)
        assertEquals("work spans Monday-to-Sunday style week", 6, spanDays)
        assertTrue("every sample task says it is a sample", week.all { it.description == "Sample task from the demo farm." })
        assertTrue(week.any { it.status == com.farmos.mobile.data.local.entity.TaskStatus.COMPLETED })
        assertTrue(week.any { it.status == com.farmos.mobile.data.local.entity.TaskStatus.OPEN })

        seeder.resetDemo()
        assertEquals(9, db.taskDao().getAllTasks().size)
        seeder.clearDemoData()
        assertEquals(0, db.taskDao().getAllTasks().size)
        assertEquals(0, db.assetDao().count())
    }

    private inner class PairingHub : HubApi {
        override suspend fun hubInfo(): HubInfo = HubInfo("h1", "Hub", "1", 1)
        override suspend fun pairComplete(request: PairCompleteRequest): PairCompleteResponse =
            PairCompleteResponse(
                token = "tok",
                deviceId = "d1",
                user = app.farmeez.model.PairUser(id = "u1", username = "farmowner", displayName = "Somchai", role = "owner"),
                hubId = "h1"
            )
        override suspend fun push(request: SyncPushRequest): SyncPushResponse = error("unused")
        override suspend fun pull(since: Long, limit: Int): SyncPullResponse = error("unused")
        override suspend fun uploadPhoto(photo: PhotoUpload) = Unit
        override suspend fun downloadPhoto(photoId: String, thumb: Boolean): ByteArray = ByteArray(0)
    }

    @Test
    fun `saved opening balance is dropped only when the Hub changes`() = runBlocking {
        pairing.apiFactory = { _, _, _ -> PairingHub() }
        val prepared = PreparedPairing(
            hubUrl = "https://hub.test",
            hubId = "h1",
            hubName = "Hub",
            caDer = caDer,
            code = "ABCD2345"
        )

        // Same Hub: the cached opening balance stays.
        storedHub("h1")
        db.syncKvDao().put(SyncKvEntity(PairingRepository.KEY_OPENING_BALANCE, "500.00"))
        pairing.pair(prepared, username = "farmowner", password = "test-pw")
        assertEquals("500.00", db.syncKvDao().get(PairingRepository.KEY_OPENING_BALANCE))

        // Different Hub: the old farm's opening money must not carry over.
        storedHub("other-hub")
        db.syncKvDao().put(SyncKvEntity(PairingRepository.KEY_OPENING_BALANCE, "500.00"))
        pairing.pair(prepared, username = "farmowner", password = "test-pw")
        assertNull(db.syncKvDao().get(PairingRepository.KEY_OPENING_BALANCE))
    }

    @Test
    fun `demo flag is read from the saved preferences`() = runBlocking {
        assertFalse(pairing.demoActive())
        prefs.setDemoMode(true)
        assertTrue(pairing.demoActive())
        assertTrue(prefs.prefs.first().demoMode)
    }
}
