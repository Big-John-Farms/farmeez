package com.farmos.mobile.data.sync

import app.farmeez.sync.HubApi
import app.farmeez.sync.PhotoUpload
import app.farmeez.sync.sha256Hex
import com.farmos.mobile.data.local.FarmDatabase
import com.farmos.mobile.extension.SyncPreflightEntry
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Uploads queued cash-bill photos and documents before each outbox push. */
class UploadPreflight @Inject constructor(
    private val database: FarmDatabase,
    private val pairingRepository: PairingRepository
) : SyncPreflightEntry {

    override suspend fun beforePush() {
        val api: HubApi = pairingRepository.storedHubApi() ?: return
        val pending = database.extRowDao()
            .byEntityState(CashRowStore.ENTITY_UPLOAD, "PENDING")
        if (pending.isEmpty()) return
        val json = Json { ignoreUnknownKeys = true }
        for (row in pending) {
            runCatching {
                val data = json.parseToJsonElement(row.dataJson).jsonObject
                val kind = data["kind"]?.jsonPrimitive?.contentOrNull ?: return@runCatching
                val clientId = data["clientId"]?.jsonPrimitive?.contentOrNull ?: row.id
                val path = data["localPath"]?.jsonPrimitive?.contentOrNull ?: return@runCatching
                val bytes = withContext(Dispatchers.IO) {
                    File(path).takeIf { it.exists() }?.readBytes()
                } ?: return@runCatching
                when (kind) {
                    "photo" -> api.uploadPhoto(
                        PhotoUpload(
                            id = clientId,
                            sha256 = sha256Hex(bytes),
                            bytes = bytes
                        )
                    )
                    "document" -> {
                        val fields = mutableMapOf("id" to clientId)
                        listOf("doc_type", "asset_id").forEach { key ->
                            data[key]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                                ?.let { fields[key] = it }
                        }
                        val name = data["filename"]?.jsonPrimitive?.contentOrNull ?: "document"
                        api.hubUploadFile("/api/documents", bytes, name, fields)
                    }
                }
                database.extRowDao().upsert(
                    row.copy(state = "UPLOADED", updatedAt = System.currentTimeMillis())
                )
            }
        }
    }
}
