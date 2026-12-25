package com.farmos.mobile.data.sync

import android.content.Context
import androidx.room.withTransaction
import com.farmos.mobile.data.local.FarmDatabase
import com.farmos.mobile.data.local.entity.AssetEntity
import com.farmos.mobile.data.local.entity.SyncOutboxEntity
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

data class FirstSyncPrompt(
    val visible: Boolean = false,
    val items: Int = 0,
    val activities: Int = 0,
    val tasks: Int = 0,
    val photos: Int = 0
) {
    val total: Int get() = items + activities + tasks + photos
}

/** Plan 5.8 first-sync dialog state and full-phone upload enqueue. */
@Singleton
class FirstSyncRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: FarmDatabase,
    pairingRepository: PairingRepository
) {
    private val counts = combine(
        database.assetDao().countAllFlow(),
        database.activityDao().countAllFlow(),
        database.taskDao().countAllFlow(),
        database.photoDao().countAllFlow()
    ) { i, a, t, p -> intArrayOf(i, a, t, p) }

    private val flagged = database.syncKvDao().observeAll().map { rows ->
        rows.firstOrNull { it.key == PairingRepository.KEY_FIRST_SYNC_PROMPT }?.value == "1"
    }

    val prompt: Flow<FirstSyncPrompt> = combine(
        pairingRepository.observeStatus(),
        flagged,
        counts
    ) { hub, flag, c ->
        if (hub.paired && flag) {
            FirstSyncPrompt(
                visible = true,
                items = c[0],
                activities = c[1],
                tasks = c[2],
                photos = c[3]
            )
        } else {
            FirstSyncPrompt()
        }
    }.distinctUntilChanged()

    suspend fun clearPrompt() {
        database.syncKvDao().put(
            com.farmos.mobile.data.local.entity.SyncKvEntity(PairingRepository.KEY_FIRST_SYNC_PROMPT, "0")
        )
    }

    suspend fun notNow() = clearPrompt()

    /** Enqueue upserts for every local row in FK order: assets, logs, tasks, photo links. */
    suspend fun uploadAll() {
        val ops = mutableListOf<SyncOutboxEntity>()
        var seq = 0L
        val base = System.currentTimeMillis()
        fun add(entity: String, id: String, action: String, payload: kotlinx.serialization.json.JsonObject, baseRev: Long?, changed: List<String>? = null) {
            ops.add(
                SyncOutboxEntity(
                    opId = UUID.randomUUID().toString(),
                    entity = entity,
                    entityId = id,
                    action = action,
                    payloadJson = payload.toString(),
                    changedJson = app.farmeez.sync.changedJson(changed ?: PayloadBuilders.diffPayload(null, payload)),
                    baseRev = baseRev,
                    createdAt = base + seq++
                )
            )
        }
        val assets = orderAssets(database.assetDao().getAllOnce())
        for (asset in assets) {
            val payload = PayloadBuilders.asset(asset, database)
            add("asset", asset.id, "upsert", payload, asset.rev)
        }
        // G22: holds recorded on the phone before pairing travel after their items.
        for (hold in database.treatmentHoldDao().getAllOnce()) {
            if (hold.deletedAt != null) continue
            val payload = PayloadBuilders.treatmentHold(hold)
            add("treatment_hold", hold.id, "upsert", payload, hold.rev)
        }
        // G23: weighing samples recorded before pairing travel after their items.
        for (row in database.extRowDao().byEntity(com.farmos.mobile.data.weigh.WeighWire.ENTITY)) {
            val sample = com.farmos.mobile.data.weigh.WeighWire.parseStored(row.dataJson, row.state) ?: continue
            val payload = PayloadBuilders.weighSample(sample)
            add(com.farmos.mobile.data.weigh.WeighWire.ENTITY, sample.id, "upsert", payload, row.rev)
        }
        for (activity in database.activityDao().getAllOnce()) {
            val payload = PayloadBuilders.activity(
                activity = activity,
                quantities = database.activityDao().getQuantitiesFor(activity.id),
                inventoryUsed = database.activityDao().getInventoryUsageFor(activity.id),
                relatedAssets = database.activityDao().getRelatedAssetsFor(activity.id)
            )
            val entity = if (activity.supersedesActivityId != null) "log_supersede" else "log"
            add(entity, activity.id, "upsert", payload, activity.rev)
        }
        for (task in database.taskDao().getAllTasks()) {
            val payload = PayloadBuilders.task(task)
            add("task", task.id, "upsert", payload, task.rev)
        }
        for (photo in database.photoDao().getAllOnce()) {
            if (photo.assetId == null && photo.activityId == null) continue
            val payload = PayloadBuilders.photoLink(photo)
            add(
                "photo_link",
                photo.id,
                "upsert",
                payload,
                photo.rev,
                changed = listOf("photo_id", "asset_id", "log_id")
            )
        }
        database.withTransaction {
            // A full upsert replaces anything still waiting for the same row, so pairing
            // again (or tapping upload twice) never queues the same record twice.
            ops.forEach { database.syncOutboxDao().deletePendingFor(it.entity, it.entityId) }
            if (ops.isNotEmpty()) database.syncOutboxDao().insertAll(ops)
            database.syncKvDao().put(
                com.farmos.mobile.data.local.entity.SyncKvEntity(PairingRepository.KEY_FIRST_SYNC_PROMPT, "0")
            )
        }
        runCatching { SyncScheduler.syncNow(context, immediate = true) }
    }

    private fun orderAssets(assets: List<AssetEntity>): List<AssetEntity> {
        val ordered = mutableListOf<AssetEntity>()
        val remaining = assets.toMutableList()
        while (remaining.isNotEmpty()) {
            val parents = remaining.filter { it.parentAssetId == null || ordered.any { o -> o.id == it.parentAssetId } }
            if (parents.isEmpty()) {
                ordered.addAll(remaining)
                break
            }
            ordered.addAll(parents)
            remaining.removeAll(parents.toSet())
        }
        return ordered
    }
}
