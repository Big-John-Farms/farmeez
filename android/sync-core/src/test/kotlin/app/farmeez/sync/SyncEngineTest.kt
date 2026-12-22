package app.farmeez.sync

import app.farmeez.model.HubInfo
import app.farmeez.model.PairCompleteRequest
import app.farmeez.model.PairCompleteResponse
import app.farmeez.model.SyncOp
import app.farmeez.model.SyncOpError
import app.farmeez.model.SyncOpResult
import app.farmeez.model.SyncPullChange
import app.farmeez.model.SyncPullResponse
import app.farmeez.model.SyncPushRequest
import app.farmeez.model.SyncPushResponse
import java.io.IOException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncEngineTest {
    private class FakeHub : HubApi {
        var hubId = "h1"
        var syncEpoch: String? = "epoch-1"
        var infoCalls = 0
        var pushCalls = 0
        var pullCalls = 0
        var uploadCalls = 0
        var failPushWith: Exception? = null
        var pushResponses = ArrayDeque<SyncPushResponse>()
        var pullPages = ArrayDeque<SyncPullResponse>()
        var seenPushes = mutableListOf<SyncPushRequest>()
        var seenOps = mutableListOf<SyncOp>()
        var processed = mutableMapOf<String, JsonObject?>()
        var failAfterApply: Exception? = null
        var failPullWith: Exception? = null

        override suspend fun hubInfo(): HubInfo {
            infoCalls++
            return HubInfo(hubId = hubId, name = "Hub", version = "0.2", api = 1, syncEpoch = syncEpoch)
        }
        override suspend fun pairComplete(request: PairCompleteRequest): PairCompleteResponse = error("unused")
        override suspend fun push(request: SyncPushRequest): SyncPushResponse {
            pushCalls++
            seenPushes.add(request)
            seenOps.addAll(request.ops)
            failPushWith?.let { throw it }
            if (failAfterApply != null) {
                request.ops.forEach { if (it.opId !in processed) processed[it.opId] = it.data }
                val err = failAfterApply!!
                failAfterApply = null
                throw err
            }
            return if (pushResponses.isNotEmpty()) pushResponses.removeFirst()
            else SyncPushResponse(request.ops.map { op ->
                if (op.opId in processed) SyncOpResult(op.opId, "duplicate", 1L, null)
                else {
                    processed[op.opId] = op.data
                    SyncOpResult(op.opId, "applied", 1L, null)
                }
            })
        }
        override suspend fun pull(since: Long, limit: Int): SyncPullResponse {
            pullCalls++
            failPullWith?.let { throw it }
            return if (pullPages.isNotEmpty()) pullPages.removeFirst()
            else SyncPullResponse(emptyList(), since, false, "t")
        }
        override suspend fun uploadPhoto(photo: PhotoUpload) { uploadCalls++ }
        override suspend fun downloadPhoto(photoId: String, thumb: Boolean): ByteArray = ByteArray(0)
    }

    private class FakeBackend(val hub: FakeHub) : SyncBackend {
        var connection: SyncConnection? = SyncConnection("https://hub.test", "h1", "d1", "Hub", hub)
        var unpairedByHub = false
        var network = true
        var pending = mutableListOf<PendingSyncOp>()
        var failed = 0
        var lastSync: Long? = null
        var lastError: String? = null
        var savedStatus: SyncStatus? = null
        var photos = mutableListOf("ph1")
        var uploaded = mutableListOf<String>()
        var cursorValue = 0L
        var pulled = mutableListOf<SyncPullChange>()
        var applied = mutableListOf<String>()
        var failedOps = mutableListOf<String>()
        var refreshed = mutableListOf<Triple<String, String, Long>>()
        var revoked = false
        var prunedBefore = -1L
        var failOnPull: Exception? = null
        var storedEpoch: String? = null
        var epochChanges = mutableListOf<String?>()

        override suspend fun connection(): SyncConnection? = connection
        override suspend fun isUnpairedByHub(): Boolean = unpairedByHub
        override suspend fun networkAllowed(): Boolean = network
        override suspend fun waitingCount(): Int = pending.size
        override suspend fun failedCount(): Int = failed
        override suspend fun lastSyncAt(): Long? = lastSync
        override suspend fun lastError(): String? = lastError
        override suspend fun saveStatus(status: SyncStatus) { savedStatus = status }
        override suspend fun pendingOps(): List<PendingSyncOp> = pending.toList()
        override suspend fun markOpsTried(opIds: List<String>, at: Long) {
            pending.replaceAll { op ->
                if (op.opId in opIds) op.copy(attempts = op.attempts + 1) else op
            }
        }
        override suspend fun applyPushSuccess(
            opIds: List<String>, entity: String, entityId: String, action: String,
            status: String, rev: Long?, record: JsonObject?
        ) {
            applied.add("$entity:$entityId:$action")
            pending.removeAll { it.opId in opIds }
        }
        override suspend fun markOpsFailed(opIds: List<String>, error: String) {
            failed += opIds.size
            failedOps.addAll(opIds)
            pending.removeAll { it.opId in opIds }
        }
        override suspend fun refreshBaseRevs(entity: String, entityId: String, rev: Long) {
            refreshed.add(Triple(entity, entityId, rev))
        }
        override suspend fun photosToUpload(): List<String> = photos.toList()
        override suspend fun preparePhotoUpload(photoId: String): PreparedPhotoUpload =
            PreparedPhotoUpload("bytes".toByteArray(), "abc", null, null, null)
        override suspend fun markPhotoUploaded(photoId: String, sha256: String) {
            uploaded.add(photoId)
            photos.remove(photoId)
        }
        override suspend fun syncEpoch(): String? = storedEpoch
        override suspend fun storeSyncEpoch(epoch: String?) { storedEpoch = epoch }
        override suspend fun onSyncEpochChanged(epoch: String?) {
            storedEpoch = epoch
            epochChanges.add(epoch)
            cursorValue = 0L
            pulled.clear()
        }
        override suspend fun cursor(): Long = cursorValue
        override suspend fun applyPullPage(changes: List<SyncPullChange>, nextSince: Long) {
            pulled.addAll(changes)
            cursorValue = nextSince
        }
        override suspend fun onDeviceRevoked() { revoked = true; connection = null; unpairedByHub = true }
        override suspend fun pruneSent(before: Long) { prunedBefore = before }
    }

    private fun op(id: String = "op1", entity: String = "asset", entityId: String = "a1", action: String = "upsert",
                   payload: String = "{\"id\":\"a1\"}", changed: List<String> = listOf("name"), baseRev: Long? = null,
                   attempts: Int = 0, sourceOpIds: List<String> = listOf(id)) =
        PendingSyncOp(id, entity, entityId, action, payload, changed, baseRev, 0, attempts, sourceOpIds)

    private fun run(backend: FakeBackend, now: Long = 1000L): SyncStatus =
        runBlocking { SyncEngine(backend, clock = { now }).run() }

    @Test
    fun `happy path uploads photos, pushes coalesced ops, refreshes baseRev and pulls pages`() {
        val hub = FakeHub()
        val backend = FakeBackend(hub)
        backend.pending.add(op("op1", payload = "{\"id\":\"a1\",\"name\":\"first\"}", changed = listOf("name"), baseRev = 1))
        backend.pending.add(op("op2", payload = "{\"id\":\"a1\",\"name\":\"second\"}", changed = listOf("name", "notes")))
        hub.pullPages.add(SyncPullResponse(listOf(SyncPullChange("area", "ar1", 5, data = null)), 5, true, "t"))
        hub.pullPages.add(SyncPullResponse(listOf(SyncPullChange("asset", "a2", 6, data = null)), 6, false, "t"))

        val status = run(backend)

        assertEquals(SyncState.SYNCED, status.state)
        assertEquals(1000L, status.lastSyncAt)
        assertEquals(1, hub.uploadCalls)
        assertEquals(listOf("ph1"), backend.uploaded)
        assertEquals(1, hub.pushCalls)
        assertEquals(1, hub.seenOps.size)
        assertEquals("op1", hub.seenOps.single().opId)
        assertEquals(1L, hub.seenOps.single().baseRev)
        assertEquals(listOf("name", "notes"), hub.seenOps.single().changed)
        assertTrue(hub.seenOps.single().data!!.toString().contains("second"))
        assertEquals(listOf("asset:a1:upsert"), backend.applied)
        assertEquals(listOf(Triple("asset", "a1", 1L)), backend.refreshed)
        assertEquals(2, hub.pullCalls)
        assertEquals(2, backend.pulled.size)
        assertEquals(6L, backend.cursorValue)
        assertEquals(1000L - SyncEngine.SENT_RETENTION_MS, backend.prunedBefore)
        assertEquals(SyncState.SYNCED, backend.savedStatus!!.state)
    }

    @Test
    fun `lost push response then edit sends second edit as its own op and Hub holds it`() {
        val hub = FakeHub()
        val backend = FakeBackend(hub)
        backend.pending.add(op("op1", payload = "{\"id\":\"a1\",\"name\":\"first\"}", changed = listOf("name")))
        hub.failAfterApply = IOException("response lost")
        val first = run(backend)
        assertEquals(SyncState.UNREACHABLE, first.state)
        assertEquals(1, backend.pending.single().attempts)

        // User edits again while the first op is still pending.
        backend.pending.add(op("op2", payload = "{\"id\":\"a1\",\"name\":\"second\"}", changed = listOf("name")))
        backend.lastSync = null
        val second = run(backend)
        assertEquals(SyncState.SYNCED, second.state)
        assertEquals(2, hub.seenPushes.last().ops.size)
        assertEquals(listOf("op1", "op2"), hub.seenPushes.last().ops.map { it.opId })
        assertEquals("second", hub.processed["op2"]?.get("name")?.toString()?.trim('"'))
        // op1 result is not overwritten by the new payload
        assertEquals("first", hub.processed["op1"]?.get("name")?.toString()?.trim('"'))
    }

    @Test
    fun `not paired returns without network calls`() {
        val hub = FakeHub()
        val backend = FakeBackend(hub).apply { connection = null }
        val status = run(backend)
        assertEquals(SyncState.NOT_PAIRED, status.state)
        assertEquals(0, hub.infoCalls)
        assertFalse(backend.revoked)
    }

    @Test
    fun `network gate returns before hub info`() {
        val hub = FakeHub()
        val backend = FakeBackend(hub).apply { network = false; pending.add(op()) }
        val status = run(backend)
        assertEquals(SyncState.WAITING, status.state)
        assertEquals(0, hub.infoCalls)
    }

    @Test
    fun `wrong hub id stops before push or pull`() {
        val hub = FakeHub().apply { hubId = "other" }
        val backend = FakeBackend(hub)
        backend.pending.add(op())
        val status = run(backend)
        assertEquals(SyncState.WRONG_HUB, status.state)
        assertEquals(0, hub.pushCalls)
        assertEquals(0, hub.pullCalls)
    }

    @Test
    fun `rejected op is failed while others apply`() {
        val hub = FakeHub()
        val backend = FakeBackend(hub)
        backend.pending.add(op("op1"))
        backend.pending.add(op("op2", entityId = "a2"))
        hub.pushResponses.add(
            SyncPushResponse(
                listOf(
                    SyncOpResult("op1", "rejected", error = SyncOpError("invalid_data", "bad")),
                    SyncOpResult("op2", "applied", 2L, null)
                )
            )
        )
        val status = run(backend)
        assertEquals(SyncState.SYNCED, status.state)
        assertEquals(1, backend.failed)
        assertEquals(listOf("op1"), backend.failedOps)
        assertEquals(listOf("asset:a2:upsert"), backend.applied)
    }

    @Test
    fun `unknown_ref retries after rest of queue and applies when progress is made`() {
        val hub = FakeHub()
        val backend = FakeBackend(hub)
        backend.pending.add(op("op1", entity = "photo_link", entityId = "ph1"))
        backend.pending.add(op("op2", entity = "asset", entityId = "a1"))
        hub.pushResponses.add(
            SyncPushResponse(
                listOf(
                    SyncOpResult("op1", "rejected", error = SyncOpError("unknown_ref", "unknown asset")),
                    SyncOpResult("op2", "applied", 2L, null)
                )
            )
        )
        hub.pushResponses.add(SyncPushResponse(listOf(SyncOpResult("op1", "applied", 3L, null))))
        val status = run(backend)
        assertEquals(SyncState.SYNCED, status.state)
        assertEquals(2, hub.pushCalls)
        assertEquals(0, backend.failed)
        assertEquals(listOf("asset:a1:upsert", "photo_link:ph1:upsert"), backend.applied)
    }

    @Test
    fun `unknown_ref with no progress in a full pass is marked failed`() {
        val hub = FakeHub()
        val backend = FakeBackend(hub)
        backend.pending.add(op("op1", entity = "photo_link", entityId = "ph1"))
        hub.pushResponses.add(SyncPushResponse(listOf(SyncOpResult("op1", "rejected", error = SyncOpError("unknown_ref", "x")))))
        val status = run(backend)
        assertEquals(SyncState.SYNCED, status.state)
        assertEquals(1, hub.pushCalls)
        assertEquals(1, backend.failed)
        assertEquals(listOf("op1"), backend.failedOps)
    }

    @Test
    fun `device_revoked unpairs and keeps status`() {
        val hub = FakeHub()
        val backend = FakeBackend(hub)
        backend.pending.add(op())
        hub.failPushWith = HubApiException(401, "device_revoked", "revoked")
        val status = run(backend)
        assertEquals(SyncState.UNPAIRED_BY_HUB, status.state)
        assertTrue(backend.revoked)
        assertEquals(0, hub.pullCalls)
    }

    @Test
    fun `io error leaves ops pending and state unreachable`() {
        val hub = FakeHub()
        val backend = FakeBackend(hub)
        backend.pending.add(op())
        hub.failPushWith = IOException("offline")
        val status = run(backend)
        assertEquals(SyncState.UNREACHABLE, status.state)
        assertEquals(1, backend.pending.size)
        assertEquals(0, backend.failed)
        assertEquals("offline", backend.savedStatus!!.lastError)
    }

    @Test
    fun `epoch change resets cursor and re-offers local rows without pushing`() {
        val hub = FakeHub().apply { syncEpoch = "epoch-2" }
        val backend = FakeBackend(hub).apply {
            storedEpoch = "epoch-1"
            cursorValue = 42L
            pending.add(op())
        }
        val status = run(backend)
        assertEquals(SyncState.WAITING, status.state)
        assertEquals("sync_epoch_changed", status.lastError)
        assertEquals(listOf("epoch-2"), backend.epochChanges)
        assertEquals("epoch-2", backend.storedEpoch)
        assertEquals(0L, backend.cursorValue)
        assertEquals(0, hub.pushCalls)
        assertEquals(0, hub.pullCalls)
        assertEquals(1, backend.pending.size)
    }

    @Test
    fun `first epoch is adopted without reset and normal sync proceeds`() {
        val hub = FakeHub().apply { syncEpoch = "epoch-1" }
        val backend = FakeBackend(hub).apply { storedEpoch = null }
        val status = run(backend)
        assertEquals(SyncState.SYNCED, status.state)
        assertEquals("epoch-1", backend.storedEpoch)
        assertTrue(backend.epochChanges.isEmpty())
    }

    @Test
    fun `cursor ahead resets cursor and waits for next sync`() {
        val hub = FakeHub().apply {
            failPullWith = HubApiException(409, "cursor_ahead", "pull failed (409): cursor_ahead")
        }
        val backend = FakeBackend(hub).apply {
            storedEpoch = "epoch-1"
            cursorValue = 99L
        }
        val status = run(backend)
        assertEquals(SyncState.WAITING, status.state)
        assertEquals("cursor_ahead", status.lastError)
        assertEquals(listOf("epoch-1"), backend.epochChanges)
        assertEquals(0L, backend.cursorValue)
        assertEquals(0, hub.pullCalls - 1) // the failed pull was counted; no second pull happened
    }
}
