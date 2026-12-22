package app.farmeez.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/**
 * Wire DTOs for Hub pairing and sync (build plan sections 5.3–5.4).
 * Entity payloads ride as [JsonObject] in `data`/`record`; their field mapping
 * lives in [Mapping] tables plus detail builders in later work packages.
 */

/** One push operation. `op_id` makes resends idempotent on the Hub. */
@Serializable
data class SyncOp(
    @SerialName("op_id") val opId: String,
    val entity: String,
    val action: String,
    val id: String,
    @SerialName("base_rev") val baseRev: Long? = null,
    val changed: List<String> = emptyList(),
    val data: JsonObject? = null,
    @SerialName("client_ts") val clientTs: String? = null
)

@Serializable
data class SyncPushRequest(
    @SerialName("device_id") val deviceId: String,
    val ops: List<SyncOp>
)

@Serializable
data class SyncOpError(
    val code: String,
    val detail: String? = null
)

/** Per-op push result: applied | duplicate | conflict | rejected. */
@Serializable
data class SyncOpResult(
    @SerialName("op_id") val opId: String,
    val status: String,
    val rev: Long? = null,
    val record: JsonObject? = null,
    val error: SyncOpError? = null
)

@Serializable
data class SyncPushResponse(
    val results: List<SyncOpResult>
)

/** One pulled change; `data` is null on a tombstone (`deleted = true`). */
@Serializable
data class SyncPullChange(
    val entity: String,
    val id: String,
    val rev: Long,
    val deleted: Boolean = false,
    val data: JsonObject? = null
)

@Serializable
data class SyncPullResponse(
    val changes: List<SyncPullChange>,
    @SerialName("next_since") val nextSince: Long,
    @SerialName("has_more") val hasMore: Boolean,
    @SerialName("server_time") val serverTime: String,
    @SerialName("sync_epoch") val syncEpoch: String? = null
)

/** `GET /api/hub/info` (no auth). */
@Serializable
data class HubInfo(
    @SerialName("hub_id") val hubId: String,
    val name: String,
    val version: String,
    val api: Int,
    val capabilities: List<String> = emptyList(),
    @SerialName("ca_sha256") val caSha256: String? = null,
    @SerialName("sync_epoch") val syncEpoch: String? = null,
    val time: String? = null
)

/**
 * Pairing QR payload: `farmeez://pair?d=<base64url(json)>`.
 * Optional [u] is the target user's display name and [p] = 1 marks a code
 * created for that user (one-scan pairing: no username/password prompt).
 */
@Serializable
data class PairQrPayload(
    val v: Int,
    val hub: String,
    val hid: String,
    val ca: String,
    val pc: String,
    val u: String? = null,
    val p: Int? = null
)

@Serializable
data class PairCompleteRequest(
    val code: String,
    // Omitted for one-scan pairing codes (created for a specific Hub user).
    val username: String? = null,
    // Optional: owner/manager password; worker/extension methods can pass fields via extra.
    val password: String? = null,
    @SerialName("device_name") val deviceName: String,
    val platform: String,
    @SerialName("app_version") val appVersion: String,
    @SerialName("app_capabilities") val appCapabilities: List<String> = emptyList(),
    // Extension login fields are sent as top-level JSON fields;
    // core does not name them. KtorHubApi flattens this map into the request body.
    val extra: Map<String, String> = emptyMap()
)

@Serializable
data class PairUser(
    val id: String,
    val username: String,
    @SerialName("display_name") val displayName: String? = null,
    val role: String? = null
)

@Serializable
data class PairCompleteResponse(
    val token: String,
    @SerialName("device_id") val deviceId: String,
    val user: PairUser,
    @SerialName("hub_id") val hubId: String
)
