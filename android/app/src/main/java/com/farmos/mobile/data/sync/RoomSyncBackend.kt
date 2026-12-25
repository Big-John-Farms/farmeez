package com.farmos.mobile.data.sync

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.room.withTransaction
import app.farmeez.model.SyncPullChange
import app.farmeez.sync.PendingSyncOp
import app.farmeez.sync.PreparedPhotoUpload
import app.farmeez.sync.SyncBackend
import app.farmeez.sync.SyncConnection
import app.farmeez.sync.SyncStatus
import app.farmeez.sync.HubJson
import com.farmos.mobile.data.local.FarmDatabase
import com.farmos.mobile.data.local.entity.SyncKvEntity
import com.farmos.mobile.data.prefs.UserPrefsRepository
import com.farmos.mobile.extension.SyncPreflightEntry
import com.farmos.mobile.extension.SyncRowHandler
import com.farmos.mobile.data.media.PhotoStorageManager
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

/** Room/Android implementation of the pure-Kotlin sync engine backend. */
class RoomSyncBackend(
    private val database: FarmDatabase,
    private val pairingRepository: PairingRepository,
    private val photoStorage: PhotoStorageManager,
    private val prefsRepository: UserPrefsRepository,
    private val context: Context,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val rowHandlers: @JvmSuppressWildcards Set<SyncRowHandler> = emptySet(),
    private val preflightEntries: @JvmSuppressWildcards Set<SyncPreflightEntry> = emptySet()
) : SyncBackend {

    override suspend fun connection(): SyncConnection? {
        val hub = pairingRepository.storedHub() ?: return null
        val api = pairingRepository.storedHubApi() ?: return null
        return SyncConnection(
            hubUrl = hub.hubUrl,
            hubId = hub.hubId,
            deviceId = hub.deviceId,
            hubName = hub.hubName,
            api = api
        )
    }

    override suspend fun isUnpairedByHub(): Boolean =
        database.syncKvDao().get(KEY_SYNC_STATE) == "UNPAIRED_BY_HUB"

    override suspend fun networkAllowed(): Boolean {
        // in-app demo mode is offline-only; never reach a Hub or production service.
        if (prefsRepository.prefs.first().demoMode) return false
        val wifiOnly = prefsRepository.prefs.first().hubWifiOnly
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return false
        if (wifiOnly && !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)) return false
        return true
    }

    override suspend fun waitingCount(): Int = database.syncOutboxDao().count("PENDING")

    override suspend fun failedCount(): Int = database.syncOutboxDao().count("FAILED")

    override suspend fun lastSyncAt(): Long? = database.syncKvDao().get(KEY_LAST_SYNC)?.toLongOrNull()

    override suspend fun lastError(): String? = database.syncKvDao().get(KEY_LAST_ERROR)

    override suspend fun saveStatus(status: SyncStatus) {
        database.withTransaction {
            if (status.lastSyncAt != null) {
                put(KEY_LAST_SYNC, status.lastSyncAt.toString())
            }
            val err = status.lastError
            if (err != null) {
                put(KEY_LAST_ERROR, err)
            } else {
                database.syncKvDao().remove(KEY_LAST_ERROR)
            }
            put(KEY_SYNC_STATE, status.state.name)
        }
    }

    override suspend fun pendingOps(): List<PendingSyncOp> =
        database.syncOutboxDao().byState("PENDING").map { row ->
            PendingSyncOp(
                opId = row.opId,
                entity = row.entity,
                entityId = row.entityId,
                action = row.action,
                payloadJson = row.payloadJson,
                changed = parseChanged(row.changedJson),
                baseRev = row.baseRev,
                createdAt = row.createdAt,
                attempts = row.attempts
            )
        }

    private fun parseChanged(json: String): List<String> =
        runCatching {
            (HubJson.parseToJsonElement(json) as? JsonArray)?.mapNotNull { it.jsonPrimitive.content } ?: emptyList()
        }.getOrDefault(emptyList())

    override suspend fun markOpsTried(opIds: List<String>, at: Long) {
        if (opIds.isNotEmpty()) database.syncOutboxDao().markTried(opIds, at)
    }

    override suspend fun applyPushSuccess(
        opIds: List<String>,
        entity: String,
        entityId: String,
        action: String,
        status: String,
        rev: Long?,
        record: JsonObject?
    ) {
        database.withTransaction {
            val remaining = database.syncOutboxDao().pendingFor(entity, entityId)
                .filter { it.opId !in opIds }
                .flatMap { parseChanged(it.changedJson) }
                .toSet()
            PullMapper.applyPushRecord(
                db = database,
                entity = entity,
                entityId = entityId,
                action = action,
                record = record,
                pending = remaining,
                rev = rev,
                now = clock(),
                authoritative = status == "rejected"
            )
            rowHandlers.filter { entity in it.entities }.forEach { handler ->
                runCatching {
                    handler.onPushRecord(entity, entityId, action, record, remaining, rev, clock())
                }
            }
            opIds.forEach { id -> database.syncOutboxDao().setState(id, "SENT", null) }
        }
    }

    override suspend fun markOpsFailed(opIds: List<String>, error: String) {
        database.withTransaction {
            opIds.forEach { id -> database.syncOutboxDao().setState(id, "FAILED", error.take(500)) }
        }
    }

    override suspend fun refreshBaseRevs(entity: String, entityId: String, rev: Long) {
        database.syncOutboxDao().refreshBaseRevs(entity, entityId, rev)
    }

    override suspend fun beforePush() {
        preflightEntries.forEach { entry -> runCatching { entry.beforePush() } }
    }

    override suspend fun photosToUpload(): List<String> =
        database.photoDao().getLocalUnuploaded().map { it.id }

    override suspend fun preparePhotoUpload(photoId: String): PreparedPhotoUpload? {
        val photo = database.photoDao().getById(photoId) ?: return null
        val prepared = photoStorage.prepareForUpload(photo.localUri) ?: return null
        return PreparedPhotoUpload(
            bytes = prepared.bytes,
            sha256 = prepared.sha256,
            takenAt = photo.takenAt,
            latitude = photo.latitude,
            longitude = photo.longitude
        )
    }

    override suspend fun markPhotoUploaded(photoId: String, sha256: String) {
        database.photoDao().markUploaded(photoId, sha256)
    }

    override suspend fun cursor(): Long =
        database.syncKvDao().get(KEY_CURSOR)?.toLongOrNull() ?: 0L

    override suspend fun syncEpoch(): String? =
        database.syncKvDao().get(PairingRepository.KEY_EPOCH)?.takeIf { it.isNotBlank() }

    override suspend fun storeSyncEpoch(epoch: String?) {
        if (!epoch.isNullOrBlank()) put(PairingRepository.KEY_EPOCH, epoch)
    }

    override suspend fun onSyncEpochChanged(epoch: String?) {
        database.withTransaction {
            if (!epoch.isNullOrBlank()) {
                put(PairingRepository.KEY_EPOCH, epoch)
            } else {
                database.syncKvDao().remove(PairingRepository.KEY_EPOCH)
            }
            database.syncKvDao().remove(KEY_CURSOR)
            database.assetDao().clearRevs()
            database.activityDao().clearRevs()
            database.taskDao().clearRevs()
            database.photoDao().clearRevs()
            database.treatmentHoldDao().clearRevs()
            database.extRowDao().clearRevs(com.farmos.mobile.data.weigh.WeighWire.ENTITY)
            // Re-offer what the old Hub already acknowledged: its new epoch knows nothing
            // of those rows, and uploaded photos of that epoch must upload again.
            database.syncOutboxDao().reopenSent()
            database.syncOutboxDao().clearPendingBaseRevs()
            database.photoDao().reofferUploaded()
            put(PairingRepository.KEY_FIRST_SYNC_PROMPT, "1")
        }
    }

    override suspend fun applyPullPage(changes: List<SyncPullChange>, nextSince: Long) {
        database.withTransaction {
            database.openHelper.writableDatabase.execSQL("PRAGMA defer_foreign_keys = ON")
            val ordered = changes.sortedBy { entityOrder(it.entity) }
            for (change in ordered) {
                val pending = database.syncOutboxDao().pendingFor(change.entity, change.id)
                    .flatMap { parseChanged(it.changedJson) }
                    .toSet()
                PullMapper.applyPullChange(
                    db = database,
                    entity = change.entity,
                    id = change.id,
                    rev = change.rev,
                    deleted = change.deleted,
                    data = change.data,
                    pending = pending,
                    now = clock()
                )
                rowHandlers.filter { change.entity in it.entities }.forEach { handler ->
                    runCatching {
                        handler.onPull(
                            change.entity, change.id, change.rev, change.deleted,
                            change.data, pending, clock()
                        )
                    }
                }
            }
            put(KEY_CURSOR, nextSince.toString())
        }
    }

    private fun entityOrder(entity: String): Int = when (entity) {
        "area" -> 0
        "user" -> 1
        "asset" -> 2
        "log", "log_supersede" -> 3
        "task" -> 4
        "photo" -> 5
        else -> 6
    }

    override suspend fun onDeviceRevoked() {
        pairingRepository.markRevokedByHub()
    }

    override suspend fun pruneSent(before: Long) {
        database.syncOutboxDao().pruneSent(before)
    }

    private suspend fun put(key: String, value: String) {
        database.syncKvDao().put(SyncKvEntity(key, value))
    }

    companion object {
        const val KEY_CURSOR = "cursor"
        const val KEY_LAST_SYNC = "last_sync_at"
        const val KEY_LAST_ERROR = "last_error"
        const val KEY_SYNC_STATE = "sync_state"
    }
}
