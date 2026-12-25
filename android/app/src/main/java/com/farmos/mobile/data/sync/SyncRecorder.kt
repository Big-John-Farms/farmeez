package com.farmos.mobile.data.sync

import app.farmeez.sync.PayloadEnricher
import app.farmeez.sync.changedJson
import com.farmos.mobile.data.local.FarmDatabase
import com.farmos.mobile.data.local.entity.PhotoEntity
import com.farmos.mobile.data.local.entity.SyncOutboxEntity
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Records local writes into sync_outbox inside the same DB transaction. */
fun interface SyncEnqueuer {
    fun enqueueNow()

    companion object {
        val NONE: SyncEnqueuer = SyncEnqueuer { }
    }
}

interface SyncRecorder {
    suspend fun assetPayload(assetId: String): JsonObject?
    suspend fun taskPayload(taskId: String): JsonObject?
    suspend fun asset(assetId: String, action: String = "upsert", before: JsonObject? = null, baseRev: Long? = null)
    suspend fun log(activityId: String, entity: String = "log", before: JsonObject? = null, baseRev: Long? = null)
    suspend fun logSupersede(activityId: String)
    suspend fun task(
        taskId: String,
        action: String = "upsert",
        before: JsonObject? = null,
        baseRev: Long? = null,
        completionNote: String? = null
    )
    suspend fun photo(photo: PhotoEntity)
    suspend fun treatmentHold(holdId: String, before: JsonObject? = null, baseRev: Long? = null)
    suspend fun weighSample(sampleId: String, before: JsonObject? = null, baseRev: Long? = null)
}

/** No-op recorder for tests that do not exercise sync. */
object NoopSyncRecorder : SyncRecorder {
    override suspend fun assetPayload(assetId: String): JsonObject? = null
    override suspend fun taskPayload(taskId: String): JsonObject? = null
    override suspend fun asset(assetId: String, action: String, before: JsonObject?, baseRev: Long?) = Unit
    override suspend fun log(activityId: String, entity: String, before: JsonObject?, baseRev: Long?) = Unit
    override suspend fun logSupersede(activityId: String) = Unit
    override suspend fun task(
        taskId: String, action: String, before: JsonObject?, baseRev: Long?, completionNote: String?
    ) = Unit
    override suspend fun photo(photo: PhotoEntity) = Unit
    override suspend fun treatmentHold(holdId: String, before: JsonObject?, baseRev: Long?) = Unit
    override suspend fun weighSample(sampleId: String, before: JsonObject?, baseRev: Long?) = Unit
}

@Singleton
class RoomSyncRecorder @Inject constructor(
    private val database: FarmDatabase,
    private val enqueuer: SyncEnqueuer = SyncEnqueuer.NONE,
    private val enrichers: @JvmSuppressWildcards Set<PayloadEnricher> = emptySet()
) : SyncRecorder {

    /** Runs contributed payload enrichers; a failing enricher never blocks recording. */
    private suspend fun enriched(entity: String, payload: JsonObject): JsonObject =
        enrichers.fold(payload) { acc, enricher ->
            runCatching { enricher.enrich(entity, acc) }.getOrDefault(acc)
        }

    private suspend fun enrichedOrNull(entity: String, payload: JsonObject?): JsonObject? =
        payload?.let { enriched(entity, it) }

    private suspend fun isPaired(): Boolean =
        !database.syncKvDao().get(KEY_DEVICE_ID).isNullOrBlank()

    private suspend fun record(
        entity: String,
        id: String,
        action: String,
        payload: JsonObject?,
        changed: List<String>,
        baseRev: Long?
    ) {
        if (!isPaired() || changed.isEmpty()) return
        database.syncOutboxDao().insert(
            SyncOutboxEntity(
                opId = UUID.randomUUID().toString(),
                entity = entity,
                entityId = id,
                action = action,
                payloadJson = payload?.toString() ?: "{}",
                changedJson = changedJson(changed),
                baseRev = baseRev,
                createdAt = System.currentTimeMillis()
            )
        )
        runCatching { enqueuer.enqueueNow() }
    }

    override suspend fun assetPayload(assetId: String): JsonObject? {
        val asset = database.assetDao().getByIdOnce(assetId) ?: return null
        return PayloadBuilders.asset(asset, database)
    }

    override suspend fun taskPayload(taskId: String): JsonObject? {
        val task = database.taskDao().getByIdOnce(taskId) ?: return null
        return PayloadBuilders.task(task)
    }

    override suspend fun asset(assetId: String, action: String, before: JsonObject?, baseRev: Long?) {
        val asset = database.assetDao().getByIdOnce(assetId) ?: return
        val after = PayloadBuilders.asset(asset, database)
        val changed = PayloadBuilders.diffPayload(before, after)
        record("asset", assetId, action, after, changed, baseRev ?: asset.rev)
    }

    private suspend fun activityPayload(activityId: String): JsonObject? {
        val activity = database.activityDao().getByIdOnce(activityId) ?: return null
        return PayloadBuilders.activity(
            activity = activity,
            quantities = database.activityDao().getQuantitiesFor(activityId),
            inventoryUsed = database.activityDao().getInventoryUsageFor(activityId),
            relatedAssets = database.activityDao().getRelatedAssetsFor(activityId)
        )
    }

    override suspend fun log(activityId: String, entity: String, before: JsonObject?, baseRev: Long?) {
        val activity = database.activityDao().getByIdOnce(activityId) ?: return
        val rawAfter = activityPayload(activityId) ?: return
        val after = enriched(entity, rawAfter)
        val changed = PayloadBuilders.diffPayload(enrichedOrNull(entity, before), after)
        record(entity, activityId, "upsert", after, changed, baseRev ?: activity.rev)
    }

    override suspend fun logSupersede(activityId: String) {
        val activity = database.activityDao().getByIdOnce(activityId) ?: return
        val rawAfter = activityPayload(activityId) ?: return
        val after = enriched("log_supersede", rawAfter)
        val changed = PayloadBuilders.diffPayload(null, after)
        record("log_supersede", activityId, "upsert", after, changed, activity.rev)
    }

    override suspend fun task(
        taskId: String,
        action: String,
        before: JsonObject?,
        baseRev: Long?,
        completionNote: String?
    ) {
        val task = database.taskDao().getByIdOnce(taskId) ?: return
        val rev = baseRev ?: task.rev
        if (action == "complete") {
            // Only the note typed at completion is sent; the Hub appends it to existing notes.
            // completedAt keeps the offline completion time; Hub ignores future/invalid values.
            val payload = buildJsonObject {
                if (!completionNote.isNullOrBlank()) put("notes", completionNote)
                task.completedAt?.let { put("completedAt", it) }
            }
            val changed = buildList {
                add("status")
                add("completedAt")
                add("completedByWorkerId")
                if (!completionNote.isNullOrBlank()) add("notes")
            }
            record("task", taskId, action, payload, changed, rev)
            return
        }
        val after = PayloadBuilders.task(task)
        if (action == "start") {
            // startedAt keeps the offline start time; Hub ignores future/invalid values.
            val rawPayload = JsonObject(after + ("startedAt" to (task.startedAt?.let { JsonPrimitive(it) } ?: JsonNull)))
            val payload = enriched("task", rawPayload)
            val changed = PayloadBuilders.diffPayload(enrichedOrNull("task", before), payload)
            record("task", taskId, action, payload, changed, rev)
            return
        }
        val enrichedAfter = enriched("task", after)
        val changed = PayloadBuilders.diffPayload(enrichedOrNull("task", before), enrichedAfter)
        record("task", taskId, action, enrichedAfter, changed, rev)
    }

    override suspend fun photo(photo: PhotoEntity) {
        if (!isPaired()) return
        record("photo_link", photo.id, "upsert", PayloadBuilders.photoLink(photo), listOf("photo_id", "asset_id", "log_id"), photo.rev)
    }

    override suspend fun treatmentHold(holdId: String, before: JsonObject?, baseRev: Long?) {
        val hold = database.treatmentHoldDao().getById(holdId) ?: return
        val after = PayloadBuilders.treatmentHold(hold)
        val changed = PayloadBuilders.diffPayload(before, after)
        record("treatment_hold", holdId, "upsert", after, changed, baseRev ?: hold.rev)
    }

    override suspend fun weighSample(sampleId: String, before: JsonObject?, baseRev: Long?) {
        val row = database.extRowDao().get(com.farmos.mobile.data.weigh.WeighWire.ENTITY, sampleId) ?: return
        val sample = com.farmos.mobile.data.weigh.WeighWire.parseStored(row.dataJson, row.state) ?: return
        val after = PayloadBuilders.weighSample(sample)
        val changed = PayloadBuilders.diffPayload(before, after)
        record(com.farmos.mobile.data.weigh.WeighWire.ENTITY, sampleId, "upsert", after, changed, baseRev ?: row.rev)
    }

    companion object {
        const val KEY_DEVICE_ID = "device_id"
    }
}
