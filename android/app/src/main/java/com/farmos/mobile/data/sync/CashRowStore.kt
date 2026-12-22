package com.farmos.mobile.data.sync

import android.content.Context
import androidx.room.withTransaction
import app.farmeez.sync.changedJson
import com.farmos.mobile.data.local.FarmDatabase
import com.farmos.mobile.data.local.entity.ExtRowEntity
import com.farmos.mobile.data.local.entity.SyncOutboxEntity
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Offline-first storage for the core cash book. Cash writes and their outbox
 * operations share one Room transaction; bill uploads use stable client ids so
 * retries do not create duplicate Hub files.
 */
@Singleton
class CashRowStore @Inject constructor(
    private val database: FarmDatabase,
    private val enqueuer: SyncEnqueuer,
    @ApplicationContext private val context: Context
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun isPaired(): Boolean =
        !database.syncKvDao().get("device_id").isNullOrBlank()

    /** Writes the local row and, when paired, its outbox operation atomically. */
    suspend fun record(entity: String, id: String, data: JsonObject) {
        val payload = JsonObject(data + ("id" to JsonPrimitive(id)))
        database.withTransaction {
            database.extRowDao().upsert(
                ExtRowEntity(
                    entity = entity,
                    id = id,
                    dataJson = payload.toString(),
                    rev = null,
                    state = "LOCAL",
                    updatedAt = System.currentTimeMillis()
                )
            )
            if (isPaired()) {
                database.syncOutboxDao().insert(
                    SyncOutboxEntity(
                        opId = UUID.randomUUID().toString(),
                        entity = entity,
                        entityId = id,
                        action = "upsert",
                        payloadJson = payload.toString(),
                        changedJson = changedJson(payload.keys.toList()),
                        baseRev = null,
                        createdAt = System.currentTimeMillis()
                    )
                )
            }
        }
        runCatching { enqueuer.enqueueNow() }
    }

    /** Records a pending file upload; [fields] become multipart form fields. */
    suspend fun queueUpload(
        kind: String,
        clientId: String,
        filename: String,
        bytes: ByteArray,
        fields: Map<String, String>
    ): String {
        val dir = File(context.filesDir, "FarmData/Uploads").apply { mkdirs() }
        val file = File(dir, "$clientId.bin")
        withContext(Dispatchers.IO) { file.writeBytes(bytes) }
        val data = buildJsonObject {
            put("kind", JsonPrimitive(kind))
            put("clientId", JsonPrimitive(clientId))
            put("filename", JsonPrimitive(filename))
            put("localPath", JsonPrimitive(file.absolutePath))
            for ((key, value) in fields) put(key, JsonPrimitive(value))
        }
        database.extRowDao().upsert(
            ExtRowEntity(
                entity = ENTITY_UPLOAD,
                id = clientId,
                dataJson = data.toString(),
                rev = null,
                state = "PENDING",
                updatedAt = System.currentTimeMillis()
            )
        )
        runCatching { enqueuer.enqueueNow() }
        return clientId
    }

    fun parse(dataJson: String): JsonObject =
        runCatching { json.parseToJsonElement(dataJson).jsonObject }
            .getOrDefault(JsonObject(emptyMap()))

    suspend fun listJson(entity: String): List<JsonObject> =
        database.extRowDao().byEntity(entity).map { parse(it.dataJson) }

    suspend fun getJson(entity: String, id: String): JsonObject? =
        database.extRowDao().get(entity, id)?.let { parse(it.dataJson) }

    suspend fun localFile(clientId: String): String? =
        getJson(ENTITY_UPLOAD, clientId)?.get("localPath")?.jsonPrimitive?.contentOrNull

    suspend fun removeLocal(entity: String, id: String) {
        database.extRowDao().delete(entity, id)
    }

    suspend fun markUploaded(clientId: String) {
        val row = database.extRowDao().get(ENTITY_UPLOAD, clientId) ?: return
        database.extRowDao().upsert(
            row.copy(state = "UPLOADED", updatedAt = System.currentTimeMillis())
        )
    }

    /** Caches reference rows, such as cash categories, without an outbox operation. */
    suspend fun cache(entity: String, id: String, data: JsonObject) {
        database.extRowDao().upsert(
            ExtRowEntity(
                entity = entity,
                id = id,
                dataJson = data.toString(),
                rev = null,
                state = "CACHE",
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    companion object {
        const val ENTITY_CASH = "cash_entry"
        const val ENTITY_UPLOAD = "pending_upload"
    }
}
