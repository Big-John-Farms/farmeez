package com.farmos.mobile.data.sync

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.farmeez.model.SyncPullChange
import app.farmeez.sync.HubApi
import app.farmeez.model.HubInfo
import app.farmeez.model.PairCompleteRequest
import app.farmeez.model.PairCompleteResponse
import app.farmeez.model.SyncPushRequest
import app.farmeez.model.SyncPushResponse
import app.farmeez.sync.PhotoUpload
import com.farmos.mobile.data.local.FarmDatabase
import com.farmos.mobile.data.local.entity.ActivityEntity
import com.farmos.mobile.data.local.entity.ActivityType
import com.farmos.mobile.data.local.entity.AssetEntity
import com.farmos.mobile.data.local.entity.AssetStatus
import com.farmos.mobile.data.local.entity.AssetType
import com.farmos.mobile.data.local.entity.PhotoEntity
import com.farmos.mobile.data.local.entity.PlantDetailsEntity
import com.farmos.mobile.data.local.entity.SyncKvEntity
import com.farmos.mobile.data.local.entity.SyncOutboxEntity
import com.farmos.mobile.data.local.entity.TaskEntity
import com.farmos.mobile.data.media.PhotoStorageManager
import com.farmos.mobile.data.prefs.UserPrefsRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SyncBackendTest {
    private lateinit var db: FarmDatabase
    private lateinit var backend: RoomSyncBackend
    private lateinit var firstSync: FirstSyncRepository

    private class FakeTokens : TokenStore {
        var token: String? = "tok"
        override suspend fun saveToken(token: String) { this.token = token }
        override suspend fun loadToken(): String? = token
        override suspend fun clearToken() { token = null }
    }

    private class FakeHub : HubApi {
        override suspend fun hubInfo(): HubInfo = HubInfo("h1", "Hub", "1", 1)
        override suspend fun pairComplete(request: PairCompleteRequest): PairCompleteResponse = error("unused")
        override suspend fun push(request: SyncPushRequest): SyncPushResponse = error("unused")
        override suspend fun pull(since: Long, limit: Int) = error("unused")
        override suspend fun uploadPhoto(photo: PhotoUpload) = Unit
        override suspend fun downloadPhoto(photoId: String, thumb: Boolean): ByteArray = ByteArray(0)
    }

    @Before
    fun setUp() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        db = Room.inMemoryDatabaseBuilder(context, FarmDatabase::class.java).allowMainThreadQueries().build()
        db.syncKvDao().put(SyncKvEntity(PairingRepository.KEY_DEVICE_ID, "d1"))
        db.syncKvDao().put(SyncKvEntity(PairingRepository.KEY_HUB_ID, "h1"))
        db.syncKvDao().put(SyncKvEntity(PairingRepository.KEY_HUB_URL, "https://hub.test"))
        db.syncKvDao().put(SyncKvEntity(PairingRepository.KEY_HUB_CA, "AQID"))
        val pairing = PairingRepository(db, FakeTokens())
        backend = RoomSyncBackend(
            database = db,
            pairingRepository = pairing,
            photoStorage = PhotoStorageManager(context),
            prefsRepository = UserPrefsRepository(context),
            context = context
        )
        firstSync = FirstSyncRepository(context, db, pairing)
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun `pull does not overwrite fields listed in pending ops and saves cursor`() = runBlocking {
        db.assetDao().insert(
            AssetEntity(id = "a1", type = AssetType.PLANT, name = "Local", qrCodeId = "C1", notes = "old", rev = 1)
        )
        db.plantDetailsDao().insert(PlantDetailsEntity("a1", species = "Old", variety = "Keep"))
        db.syncOutboxDao().insert(
            SyncOutboxEntity(
                opId = "op1", entity = "asset", entityId = "a1", action = "upsert", payloadJson = "{}",
                changedJson = "[\"name\",\"details.variety\"]", createdAt = 1
            )
        )
        val data = buildJsonObject {
            put("id", "a1")
            put("type", "PLANT")
            put("name", "Server")
            put("qrCodeId", "C1")
            put("status", "ATTENTION")
            put("notes", "server note")
            put("isArchived", false)
            put("createdAt", 100)
            putJsonObject("details") {
                put("species", "ServerSpecies")
                put("variety", "ServerVariety")
            }
        }
        backend.applyPullPage(listOf(SyncPullChange("asset", "a1", 5, false, data)), 5)
        val asset = db.assetDao().getByIdOnce("a1")!!
        assertEquals("Local", asset.name)
        assertEquals("server note", asset.notes)
        assertEquals(AssetStatus.ATTENTION, asset.status)
        assertEquals(5L, asset.rev)
        val details = db.plantDetailsDao().getById("a1")!!
        assertEquals("Keep", details.variety)
        assertEquals("ServerSpecies", details.species)
        assertEquals("5", db.syncKvDao().get(RoomSyncBackend.KEY_CURSOR))
    }

    @Test
    fun `pull inserts remote-only photo and user area rows`() = runBlocking {
        val photo = buildJsonObject {
            put("id", "ph1")
            put("sha256", "abc")
            put("latitude", 1.5)
            put("longitude", 2.5)
            put("takenAt", 1000)
        }
        val area = buildJsonObject { put("id", "ar1"); put("name", "North"); put("active", true) }
        val user = buildJsonObject {
            put("id", "u1"); put("displayName", "Somchai Smith"); put("role", "owner"); put("nickname", "Chai")
        }
        backend.applyPullPage(
            listOf(
                SyncPullChange("photo", "ph1", 4, false, photo),
                SyncPullChange("area", "ar1", 2, false, area),
                SyncPullChange("user", "u1", 3, false, user)
            ),
            4
        )
        val row = db.photoDao().getById("ph1")!!
        assertEquals("REMOTE_ONLY", row.remoteState)
        assertEquals("abc", row.sha256)
        assertEquals("North", db.hubAreaDao().getById("ar1")?.name)
        assertEquals("Somchai Smith", db.hubUserDao().getById("u1")?.displayName)
        assertEquals("Chai", db.hubUserDao().getById("u1")?.nickname)
        assertEquals(3L, db.hubUserDao().getById("u1")?.rev)
    }

    @Test
    fun `push success protects remaining pending fields and refreshes baseRev`() = runBlocking {
        db.taskDao().insert(TaskEntity(id = "t1", title = "LocalTitle", notes = "LocalNotes", dueDate = 1, rev = 1))
        db.syncOutboxDao().insertAll(
            listOf(
                SyncOutboxEntity(opId = "op1", entity = "task", entityId = "t1", action = "upsert", payloadJson = "{}", createdAt = 1),
                SyncOutboxEntity(
                    opId = "op2", entity = "task", entityId = "t1", action = "upsert", payloadJson = "{}",
                    changedJson = "[\"notes\"]", baseRev = 1, createdAt = 2
                )
            )
        )
        val record = buildJsonObject {
            put("id", "t1")
            put("title", "HubTitle")
            put("notes", "HubNotes")
            put("description", "HubDesc")
            put("status", "OPEN")
            put("priority", "NORMAL")
            put("dueDate", 1000)
        }
        backend.applyPushSuccess(listOf("op1"), "task", "t1", "upsert", "applied", 4, record)
        backend.refreshBaseRevs("task", "t1", 4)
        val task = db.taskDao().getByIdOnce("t1")!!
        assertEquals("HubTitle", task.title)
        assertEquals("LocalNotes", task.notes)
        assertEquals(4L, task.rev)
        assertEquals("SENT", db.syncOutboxDao().getById("op1")?.state)
        assertEquals("PENDING", db.syncOutboxDao().getById("op2")?.state)
        assertEquals(4L, db.syncOutboxDao().getById("op2")?.baseRev)
    }

    @Test
    fun `first sync prompt shows counts and uploadAll enqueues ops in FK order`() = runBlocking {
        db.syncKvDao().put(SyncKvEntity(PairingRepository.KEY_FIRST_SYNC_PROMPT, "1"))
        db.assetDao().insert(
            AssetEntity(id = "parent", type = AssetType.FIELD, name = "Field", qrCodeId = "C1", status = AssetStatus.HEALTHY)
        )
        db.assetDao().insert(
            AssetEntity(id = "child", type = AssetType.BUILDING, name = "Barn", qrCodeId = "C2", parentAssetId = "parent", status = AssetStatus.HEALTHY)
        )
        db.activityDao().insert(ActivityEntity(id = "log1", assetId = "child", activityType = ActivityType.NOTE))
        db.taskDao().insert(TaskEntity(id = "task1", title = "T", dueDate = 1000))
        db.photoDao().insert(PhotoEntity(id = "photo1", assetId = "child", localUri = "/tmp/p.jpg"))
        val prompt = firstSync.prompt.first()
        assertTrue(prompt.visible)
        assertEquals(2, prompt.items)
        assertEquals(1, prompt.activities)
        assertEquals(1, prompt.tasks)
        assertEquals(1, prompt.photos)
        firstSync.uploadAll()
        val ops = db.syncOutboxDao().getAll()
        assertEquals(listOf("asset", "asset", "log", "task", "photo_link"), ops.map { it.entity })
        assertEquals("parent", ops[0].entityId)
        assertEquals("child", ops[1].entityId)
        assertEquals("log1", ops[2].entityId)
        assertEquals("task1", ops[3].entityId)
        assertEquals("photo1", ops[4].entityId)
        assertEquals("0", db.syncKvDao().get(PairingRepository.KEY_FIRST_SYNC_PROMPT))
        assertFalse(firstSync.prompt.first().visible)
    }

    @Test
    fun `a hub switch drops an unsent delete and the first sync never offers it again`() = runBlocking {
        db.assetDao().insert(
            AssetEntity(id = "a1", type = AssetType.FIELD, name = "Field", qrCodeId = "C1", status = AssetStatus.HEALTHY)
        )
        db.syncOutboxDao().insert(SyncOutboxEntity(opId = "del1", entity = "asset", entityId = "gone", action = "delete", payloadJson = "{}", createdAt = 1))
        db.syncOutboxDao().insert(SyncOutboxEntity(opId = "up1", entity = "asset", entityId = "a1", action = "upsert", payloadJson = "{}", createdAt = 2))
        // What PairingRepository does when pairing to a different Hub.
        db.syncOutboxDao().clear()
        db.syncKvDao().put(SyncKvEntity(PairingRepository.KEY_FIRST_SYNC_PROMPT, "1"))
        firstSync.uploadAll()
        val ops = db.syncOutboxDao().getAll()
        assertEquals(listOf("upsert"), ops.map { it.action }) // live rows come back, deletions do not
        assertTrue(ops.none { it.entityId == "gone" })
    }

    @Test
    fun `uploadAll twice queues each row once`() = runBlocking {
        db.assetDao().insert(
            AssetEntity(id = "a1", type = AssetType.FIELD, name = "Field", qrCodeId = "C1", status = AssetStatus.HEALTHY)
        )
        db.taskDao().insert(TaskEntity(id = "task1", title = "T", dueDate = 1000))
        firstSync.uploadAll()
        firstSync.uploadAll()
        val pending = db.syncOutboxDao().byState("PENDING")
        assertEquals(listOf("a1", "task1"), pending.map { it.entityId })
    }

    @Test
    fun `legacy seed ids are renamed to fixed UUIDs everywhere`() = runBlocking {
        val old = "seed-field-north"
        db.assetDao().insert(
            AssetEntity(id = old, type = AssetType.FIELD, name = "North Field", qrCodeId = "FARM-2062E873", status = AssetStatus.HEALTHY)
        )
        db.activityDao().insert(ActivityEntity(id = "log1", assetId = old, activityType = ActivityType.NOTE))
        firstSync.uploadAll()
        val seeder = com.farmos.mobile.data.SeedDataInitializer(
            db, db.assetDao(), db.plantDetailsDao(), db.animalDetailsDao(),
            db.equipmentDetailsDao(), db.inventoryDetailsDao(), db.fieldDetailsDao(), db.taskDao()
        )
        seeder.seedIfEmpty()
        val newId = com.farmos.mobile.data.SeedDataInitializer.seedId(old)
        java.util.UUID.fromString(newId)
        assertEquals(null, db.assetDao().getByIdOnce(old))
        assertEquals("North Field", db.assetDao().getByIdOnce(newId)?.name)
        val ops = db.syncOutboxDao().byState("PENDING")
        assertEquals(listOf(newId, "log1"), ops.map { it.entityId })
        assertFalse(ops.any { it.payloadJson.contains(old) })
        assertTrue(ops[1].payloadJson.contains(newId))
    }

    @Test
    fun `seed records rejected for their old ids go back to waiting`() = runBlocking {
        val newId = com.farmos.mobile.data.SeedDataInitializer.seedId("seed-field-north")
        db.assetDao().insert(
            AssetEntity(id = newId, type = AssetType.FIELD, name = "North Field", qrCodeId = "Q", status = AssetStatus.HEALTHY)
        )
        db.activityDao().insert(ActivityEntity(id = "log1", assetId = newId, activityType = ActivityType.NOTE))
        db.taskDao().insert(TaskEntity(id = "task1", title = "T", dueDate = 1000))
        firstSync.uploadAll()
        val ops = db.syncOutboxDao().getAll()
        db.syncOutboxDao().setState(ops[0].opId, "FAILED", "invalid_op: invalid id")
        db.syncOutboxDao().setState(ops[1].opId, "FAILED", "invalid_data: invalid assetId")
        db.syncOutboxDao().setState(ops[2].opId, "FAILED", "invalid_data: invalid assetId")
        com.farmos.mobile.data.SeedDataInitializer.renameLegacySeedIds(db)
        val states = db.syncOutboxDao().getAll().associate { it.entityId to it.state }
        assertEquals("PENDING", states[newId])
        assertEquals("PENDING", states["log1"])
        assertEquals("FAILED", states["task1"])
    }

    @Test
    fun `seed-linked records marked sent but never saved on the Hub are sent again`() = runBlocking {
        val newId = com.farmos.mobile.data.SeedDataInitializer.seedId("seed-animal-moo-moo")
        db.assetDao().insert(
            AssetEntity(id = newId, type = AssetType.ANIMAL, name = "Moo Moo", qrCodeId = "Q", status = AssetStatus.HEALTHY, rev = 7)
        )
        db.activityDao().insert(ActivityEntity(id = "log1", assetId = newId, activityType = ActivityType.FEED))
        firstSync.uploadAll()
        db.syncOutboxDao().getAll().forEach { db.syncOutboxDao().setState(it.opId, "SENT") }
        com.farmos.mobile.data.SeedDataInitializer.renameLegacySeedIds(db)
        val states = db.syncOutboxDao().getAll().associate { it.entityId to it.state }
        assertEquals("SENT", states[newId])
        assertEquals("PENDING", states["log1"])
    }

    @Test
    fun `demo seed creates sample farm, resets and demo blocks sync`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val seeder = com.farmos.mobile.data.SeedDataInitializer(
            db, db.assetDao(), db.plantDetailsDao(), db.animalDetailsDao(),
            db.equipmentDetailsDao(), db.inventoryDetailsDao(), db.fieldDetailsDao(), db.taskDao()
        )
        seeder.seedDemo()
        assertEquals(5, db.assetDao().count())
        assertEquals(9, db.taskDao().getAllTasks().size)
        seeder.resetDemo()
        assertEquals(5, db.assetDao().count())
        assertEquals(9, db.taskDao().getAllTasks().size)
        val prefs = UserPrefsRepository(context)
        prefs.setDemoMode(true)
        val demoBackend = RoomSyncBackend(
            database = db,
            pairingRepository = PairingRepository(db, FakeTokens()),
            photoStorage = PhotoStorageManager(context),
            prefsRepository = prefs,
            context = context
        )
        assertFalse(demoBackend.networkAllowed())
        prefs.setDemoMode(false)
        seeder.clearDemoData()
        assertEquals(0, db.assetDao().count())
    }

    @Test
    fun `demo never starts over real data and leaves it on exit`() = runBlocking {
        db.assetDao().insert(
            AssetEntity(id = "real-1", type = AssetType.ANIMAL, name = "Real cow", status = AssetStatus.HEALTHY)
        )
        val seeder = com.farmos.mobile.data.SeedDataInitializer(
            db, db.assetDao(), db.plantDetailsDao(), db.animalDetailsDao(),
            db.equipmentDetailsDao(), db.inventoryDetailsDao(), db.fieldDetailsDao(), db.taskDao()
        )
        assertFalse("demo must not start over real data", seeder.seedDemo())
        seeder.clearDemoData()
        assertNotNull(db.assetDao().getByIdOnce("real-1"))
        assertEquals(1, db.assetDao().count())
    }

    @Test
    fun epochChangeReoffersSentOpsPendingBaseRevsAndUploadedPhotos() = runBlocking {
        db.syncKvDao().put(SyncKvEntity(PairingRepository.KEY_CURSOR, "42"))
        db.syncKvDao().put(SyncKvEntity(PairingRepository.KEY_EPOCH, "old-epoch"))
        db.syncOutboxDao().insertAll(
            listOf(
                SyncOutboxEntity(opId = "sent", entity = "log", entityId = "a1", action = "upsert", payloadJson = "{}", baseRev = 9, createdAt = 1, state = "SENT"),
                SyncOutboxEntity(opId = "pending", entity = "task", entityId = "t1", action = "upsert", payloadJson = "{}", baseRev = 7, createdAt = 2, state = "PENDING")
            )
        )
        db.photoDao().insert(PhotoEntity(id = "p1", localUri = "/tmp/p1.jpg", remoteState = "UPLOADED", sha256 = "abc"))

        backend.onSyncEpochChanged("new-epoch")

        assertEquals("new-epoch", db.syncKvDao().get(PairingRepository.KEY_EPOCH))
        assertEquals(null, db.syncKvDao().get(PairingRepository.KEY_CURSOR))
        assertEquals("PENDING", db.syncOutboxDao().getById("sent")!!.state)
        assertEquals(null, db.syncOutboxDao().getById("sent")!!.baseRev)
        assertEquals(null, db.syncOutboxDao().getById("pending")!!.baseRev)
        val photo = db.photoDao().getById("p1")!!
        assertEquals("LOCAL", photo.remoteState)
        assertEquals(null, photo.sha256)
        assertEquals("1", db.syncKvDao().get(PairingRepository.KEY_FIRST_SYNC_PROMPT))
    }
}
