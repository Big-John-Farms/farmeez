package com.farmos.mobile.data.sync

import app.farmeez.sync.SyncState
import app.farmeez.sync.SyncStatus
import com.farmos.mobile.data.local.FarmDatabase
import com.farmos.mobile.data.local.entity.SyncOutboxEntity
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first

/** Combines pairing status, outbox counts and sync_kv into one UI status flow. */
@Singleton
class SyncStatusRepository @Inject constructor(
    private val database: FarmDatabase,
    pairingRepository: PairingRepository
) {
    val status: Flow<SyncStatus> = combine(
        pairingRepository.observeStatus(),
        database.syncOutboxDao().pendingCountFlow(),
        database.syncOutboxDao().failedCountFlow(),
        database.syncKvDao().observeAll()
    ) { hub, waiting, failed, kv ->
        val map = kv.associate { it.key to it.value }
        val syncState = map[RoomSyncBackend.KEY_SYNC_STATE]
        val lastSync = map[RoomSyncBackend.KEY_LAST_SYNC]?.toLongOrNull()
        val lastError = map[RoomSyncBackend.KEY_LAST_ERROR]
        val state = when {
            !hub.paired && hub.unpairedByHub -> SyncState.UNPAIRED_BY_HUB
            !hub.paired -> SyncState.NOT_PAIRED
            syncState == SyncState.SYNCING.name -> SyncState.SYNCING
            syncState == SyncState.WRONG_HUB.name -> SyncState.WRONG_HUB
            syncState == SyncState.UNREACHABLE.name -> SyncState.UNREACHABLE
            waiting > 0 -> SyncState.WAITING
            syncState == SyncState.SYNCED.name -> SyncState.SYNCED
            else -> SyncState.IDLE
        }
        SyncStatus(
            state = state,
            waiting = waiting,
            failed = failed,
            lastSyncAt = lastSync,
            lastError = lastError,
            hubId = if (hub.paired) map[PairingRepository.KEY_HUB_ID] else null,
            hubName = if (hub.paired) hub.hubName else null,
            everPaired = hub.everPaired
        )
    }.distinctUntilChanged()

    val failedOps: Flow<List<SyncOutboxEntity>> = database.syncOutboxDao().failedFlow()

    suspend fun current(): SyncStatus = status.first()
}
