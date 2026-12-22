package com.farmos.mobile.data.sync

import com.farmos.mobile.data.local.FarmDatabase
import com.farmos.mobile.data.local.entity.ExtRowEntity
import com.farmos.mobile.extension.SyncRowHandler
import javax.inject.Inject
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Applies pulled and push-confirmed cash-book rows to the generic row store. */
class CashSyncRowHandler @Inject constructor(
    private val database: FarmDatabase
) : SyncRowHandler {

    private val json = Json { ignoreUnknownKeys = true }

    override val entities: Set<String> = setOf("cash_entry")

    override suspend fun onPull(
        entity: String,
        id: String,
        rev: Long,
        deleted: Boolean,
        data: JsonObject?,
        pending: Set<String>,
        now: Long
    ) {
        if (deleted) {
            database.extRowDao().delete(entity, id)
            return
        }
        val incoming = data ?: return
        val existing = database.extRowDao().get(entity, id)
        val base = existing?.let {
            runCatching { json.parseToJsonElement(it.dataJson).jsonObject }.getOrNull()
        }
        val merged = if (existing == null || pending.isEmpty()) {
            incoming
        } else {
            JsonObject(base.orEmpty() + incoming.filterKeys { it !in pending })
        }
        database.extRowDao().upsert(
            ExtRowEntity(
                entity = entity,
                id = id,
                dataJson = merged.toString(),
                rev = rev,
                state = "SYNCED",
                updatedAt = now
            )
        )
    }

    override suspend fun onPushRecord(
        entity: String,
        id: String,
        action: String,
        record: JsonObject?,
        pending: Set<String>,
        rev: Long?,
        now: Long
    ) {
        val incoming = record ?: return
        val recordId = incoming["id"]?.jsonPrimitive?.contentOrNull ?: id
        if (recordId != id) {
            // The Hub matched an existing row by natural key; adopt its canonical id.
            database.extRowDao().delete(entity, id)
        }
        database.extRowDao().upsert(
            ExtRowEntity(
                entity = entity,
                id = recordId,
                dataJson = incoming.toString(),
                rev = rev,
                state = "SYNCED",
                updatedAt = now
            )
        )
    }
}
