package app.farmeez.sync

import app.farmeez.model.SyncOp
import app.farmeez.model.SyncPullChange
import app.farmeez.model.SyncPushRequest
import java.io.IOException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/** UI/state snapshot for Hub sync (plan 5.7). */
enum class SyncState {
    NOT_PAIRED,
    IDLE,
    SYNCING,
    SYNCED,
    WAITING,
    WRONG_HUB,
    UNREACHABLE,
    UNPAIRED_BY_HUB
}

data class SyncStatus(
    val state: SyncState = SyncState.NOT_PAIRED,
    val waiting: Int = 0,
    val failed: Int = 0,
    val lastSyncAt: Long? = null,
    val lastError: String? = null,
    val hubId: String? = null,
    val hubName: String? = null,
    val everPaired: Boolean = false
)

data class SyncConnection(
    val hubUrl: String,
    val hubId: String,
    val deviceId: String,
    val hubName: String?,
    val api: HubApi
)

data class PreparedPhotoUpload(
    val bytes: ByteArray,
    val sha256: String,
    val takenAt: Long?,
    val latitude: Double?,
    val longitude: Double?
)

/** Android/storage side of the sync engine; tests supply an in-memory fake. */
interface SyncBackend {
    suspend fun connection(): SyncConnection?
    suspend fun isUnpairedByHub(): Boolean
    suspend fun networkAllowed(): Boolean
    suspend fun waitingCount(): Int
    suspend fun failedCount(): Int
    suspend fun lastSyncAt(): Long?
    suspend fun lastError(): String?
    suspend fun saveStatus(status: SyncStatus)

    suspend fun pendingOps(): List<PendingSyncOp>
    /** Count a send attempt + timestamp before the request leaves the phone. */
    suspend fun markOpsTried(opIds: List<String>, at: Long)
    suspend fun applyPushSuccess(
        opIds: List<String>,
        entity: String,
        entityId: String,
        action: String,
        status: String,
        rev: Long?,
        record: JsonObject?
    )
    suspend fun markOpsFailed(opIds: List<String>, error: String)
    suspend fun refreshBaseRevs(entity: String, entityId: String, rev: Long)

    /** Optional contributed work run once after photo upload and before the push loop. */
    suspend fun beforePush() {}

    suspend fun photosToUpload(): List<String>
    suspend fun preparePhotoUpload(photoId: String): PreparedPhotoUpload?
    suspend fun markPhotoUploaded(photoId: String, sha256: String)

    suspend fun cursor(): Long
    suspend fun applyPullPage(changes: List<SyncPullChange>, nextSince: Long)

    /** Restore generation stored from the Hub (T1/A4). Null until known. */
    suspend fun syncEpoch(): String? = null
    /** Remember the Hub's epoch without resetting anything (first time only). */
    suspend fun storeSyncEpoch(epoch: String?) {}
    /** Hub epoch changed (restore/replacement): keep local data, clear cursor/revs, re-offer. */
    suspend fun onSyncEpochChanged(epoch: String?) {}

    suspend fun onDeviceRevoked()
    suspend fun pruneSent(before: Long)
}

/**
 * Hub sync run sequence (plan 5.7 steps 1–7): connection/network gate, hub info check,
 * photo upload, coalesced push with unknown_ref retry, pull loop, status save.
 */
class SyncEngine(
    private val backend: SyncBackend,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun run(): SyncStatus {
        val waiting = backend.waitingCount()
        val failed = backend.failedCount()
        val lastSync = backend.lastSyncAt()
        val conn = backend.connection()
        if (conn == null) {
            val state = if (backend.isUnpairedByHub()) SyncState.UNPAIRED_BY_HUB else SyncState.NOT_PAIRED
            val status = SyncStatus(
                state = state,
                waiting = waiting,
                failed = failed,
                lastSyncAt = lastSync,
                lastError = backend.lastError()
            )
            backend.saveStatus(status)
            return status
        }
        if (!backend.networkAllowed()) {
            return SyncStatus(
                state = if (waiting > 0) SyncState.WAITING else SyncState.IDLE,
                waiting = waiting,
                failed = failed,
                lastSyncAt = lastSync,
                lastError = backend.lastError(),
                hubId = conn.hubId,
                hubName = conn.hubName
            )
        }

        backend.saveStatus(
            SyncStatus(
                state = SyncState.SYNCING,
                waiting = waiting,
                failed = failed,
                lastSyncAt = lastSync,
                hubId = conn.hubId,
                hubName = conn.hubName
            )
        )

        var hubEpoch: String? = null
        return try {
            val info = conn.api.hubInfo()
            hubEpoch = info.syncEpoch
            if (info.hubId != conn.hubId) {
                val status = SyncStatus(
                    state = SyncState.WRONG_HUB,
                    waiting = waiting,
                    failed = failed,
                    lastSyncAt = lastSync,
                    lastError = "wrong_hub",
                    hubId = conn.hubId,
                    hubName = conn.hubName
                )
                backend.saveStatus(status)
                return status
            }
            val storedEpoch = backend.syncEpoch()
            if (info.syncEpoch != null) {
                if (storedEpoch == null) {
                    backend.storeSyncEpoch(info.syncEpoch)
                } else if (storedEpoch != info.syncEpoch) {
                    backend.onSyncEpochChanged(info.syncEpoch)
                    val status = SyncStatus(
                        state = SyncState.WAITING,
                        waiting = backend.waitingCount(),
                        failed = backend.failedCount(),
                        lastSyncAt = lastSync,
                        lastError = "sync_epoch_changed",
                        hubId = conn.hubId,
                        hubName = conn.hubName
                    )
                    backend.saveStatus(status)
                    return status
                }
            }

            uploadPhotos(conn)
            pushOutbox(conn)
            if (!pullChanges(conn)) {
                val status = SyncStatus(
                    state = SyncState.WAITING,
                    waiting = backend.waitingCount(),
                    failed = backend.failedCount(),
                    lastSyncAt = lastSync,
                    lastError = "sync_epoch_changed",
                    hubId = conn.hubId,
                    hubName = conn.hubName
                )
                backend.saveStatus(status)
                return status
            }

            val now = clock()
            backend.pruneSent(now - SENT_RETENTION_MS)
            val status = SyncStatus(
                state = SyncState.SYNCED,
                waiting = backend.waitingCount(),
                failed = backend.failedCount(),
                lastSyncAt = now,
                lastError = null,
                hubId = conn.hubId,
                hubName = conn.hubName
            )
            backend.saveStatus(status)
            status
        } catch (e: HubApiException) {
            if (e.code == "cursor_ahead") {
                backend.onSyncEpochChanged(hubEpoch)
                val status = SyncStatus(
                    state = SyncState.WAITING,
                    waiting = backend.waitingCount(),
                    failed = backend.failedCount(),
                    lastSyncAt = lastSync,
                    lastError = "cursor_ahead",
                    hubId = conn.hubId,
                    hubName = conn.hubName
                )
                backend.saveStatus(status)
                return status
            }
            if (e.code == "device_revoked" || e.status == 401) {
                backend.onDeviceRevoked()
                val status = SyncStatus(
                    state = SyncState.UNPAIRED_BY_HUB,
                    waiting = backend.waitingCount(),
                    failed = backend.failedCount(),
                    lastSyncAt = lastSync,
                    lastError = "device_revoked",
                    hubId = conn.hubId,
                    hubName = conn.hubName
                )
                backend.saveStatus(status)
                status
            } else {
                unreachable(conn, lastSync, e.message ?: "hub_error")
            }
        } catch (e: IOException) {
            unreachable(conn, lastSync, e.message ?: "unreachable")
        } catch (e: Exception) {
            unreachable(conn, lastSync, e.message ?: "sync_failed")
        }
    }

    private suspend fun unreachable(conn: SyncConnection, lastSync: Long?, message: String): SyncStatus {
        val status = SyncStatus(
            state = SyncState.UNREACHABLE,
            waiting = backend.waitingCount(),
            failed = backend.failedCount(),
            lastSyncAt = lastSync,
            lastError = message,
            hubId = conn.hubId,
            hubName = conn.hubName
        )
        backend.saveStatus(status)
        return status
    }

    private suspend fun uploadPhotos(conn: SyncConnection) {
        for (photoId in backend.photosToUpload()) {
            val prepared = backend.preparePhotoUpload(photoId) ?: continue
            conn.api.uploadPhoto(
                PhotoUpload(
                    id = photoId,
                    sha256 = prepared.sha256,
                    bytes = prepared.bytes,
                    takenAt = prepared.takenAt,
                    latitude = prepared.latitude,
                    longitude = prepared.longitude
                )
            )
            backend.markPhotoUploaded(photoId, prepared.sha256)
        }
        backend.beforePush()
    }

    private fun toSyncOp(op: PendingSyncOp, deviceId: String): SyncOp {
        val data = runCatching { json.parseToJsonElement(op.payloadJson).jsonObject }.getOrNull()
        return SyncOp(
            opId = op.opId,
            entity = op.entity,
            action = op.action,
            id = op.entityId,
            baseRev = op.baseRev,
            changed = op.changed,
            data = data
        )
    }

    private suspend fun pushOutbox(conn: SyncConnection) {
        var queue = coalescePendingOps(backend.pendingOps())
        val deferred = mutableListOf<PendingSyncOp>()
        var transientRetried = false
        while (queue.isNotEmpty()) {
            var current = queue
            deferred.clear()
            val transient = mutableSetOf<String>()
            var progress = false
            while (current.isNotEmpty()) {
                val batch = current.take(MAX_PUSH_OPS)
                current = current.drop(MAX_PUSH_OPS)
                backend.markOpsTried(batch.flatMap { it.sourceOpIds }, clock())
                val response = conn.api.push(
                    SyncPushRequest(
                        deviceId = conn.deviceId,
                        ops = batch.map { toSyncOp(it, conn.deviceId) }
                    )
                )
                val results = response.results.associateBy { it.opId }
                for (op in batch) {
                    val result = results[op.opId]
                    if (result == null) {
                        deferred.add(op)
                        continue
                    }
                    when (result.status) {
                        "applied", "duplicate", "conflict" -> {
                            backend.applyPushSuccess(
                                opIds = op.sourceOpIds,
                                entity = op.entity,
                                entityId = op.entityId,
                                action = op.action,
                                status = result.status,
                                rev = result.rev,
                                record = result.record
                            )
                            result.rev?.let { backend.refreshBaseRevs(op.entity, op.entityId, it) }
                            progress = true
                        }
                        "rejected" -> {
                            val code = result.error?.code
                            if (code == "unknown_ref" || code == "period_closed") {
                                deferred.add(op)
                                if (code == "period_closed") transient.add(op.opId)
                            } else {
                                // H15/G22: a refused hold or weighing may carry the stored Hub
                                // record so the phone shows the real state (for example a hold
                                // released on the Hub). Apply it without marking the op sent.
                                if (result.record != null) {
                                    backend.applyPushSuccess(
                                        opIds = emptyList(),
                                        entity = op.entity,
                                        entityId = op.entityId,
                                        action = op.action,
                                        status = result.status,
                                        rev = result.rev,
                                        record = result.record
                                    )
                                    result.rev?.let { backend.refreshBaseRevs(op.entity, op.entityId, it) }
                                }
                                backend.markOpsFailed(
                                    op.sourceOpIds,
                                    result.error?.let { "${it.code}: ${it.detail ?: ""}" } ?: "rejected"
                                )
                            }
                        }
                        else -> deferred.add(op)
                    }
                }
            }
            if (deferred.isEmpty()) break
            if (!progress) {
                // Without progress in this pass the deferred ops can never run
                // now; fail them, except transient rejections (e.g. period_closed),
                // which are retried on the next cycle.
                deferred.filterNot { it.opId in transient }.forEach {
                    backend.markOpsFailed(it.sourceOpIds, "unknown_ref: dependency was not applied")
                }
            }
            val retry = if (progress) deferred else deferred.filter { it.opId in transient }
            if (retry.isEmpty()) break
            // a transient rejection (period_closed) with no progress this
            // pass is retried at most once more inside this run; after that the
            // record stays pending and is pushed again on the next sync, once
            // the pay period has reopened. Without this bound a closed period
            // would loop forever inside one run.
            if (!progress && retry.all { it.opId in transient }) {
                if (transientRetried) break
                transientRetried = true
            }
            queue = retry.toList()
        }
    }

    private suspend fun pullChanges(conn: SyncConnection): Boolean {
        var restarts = 0
        while (true) {
            var since = backend.cursor()
            var pages = 0
            var restart = false
            while (true) {
                val page = conn.api.pull(since, PULL_LIMIT)
                val pageEpoch = page.syncEpoch
                if (pageEpoch != null) {
                    val stored = backend.syncEpoch()
                    if (stored == null) {
                        backend.storeSyncEpoch(pageEpoch)
                    } else if (stored != pageEpoch) {
                        // The epoch changed in the middle of this pull: earlier pages were
                        // applied from the old epoch. Reset and pull again from the
                        // beginning ONCE; a second change gives up (the next sync retries).
                        backend.onSyncEpochChanged(pageEpoch)
                        if (restarts >= 1) return false
                        restarts++
                        restart = true
                        break
                    }
                }
                backend.applyPullPage(page.changes, page.nextSince)
                if (!page.hasMore) break
                if (page.nextSince <= since && pages > 0) break
                since = page.nextSince
                pages++
                if (pages > MAX_PULL_PAGES) break
            }
            if (!restart) return true
        }
    }

    companion object {
        const val MAX_PUSH_OPS = 100
        const val PULL_LIMIT = 500
        const val MAX_PULL_PAGES = 10_000
        const val SENT_RETENTION_MS = 7L * 24 * 60 * 60 * 1000
    }
}
