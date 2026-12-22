package app.farmeez.sync

import app.farmeez.model.HubInfo
import app.farmeez.model.PairCompleteRequest
import app.farmeez.model.PairCompleteResponse
import app.farmeez.model.SyncPullResponse
import app.farmeez.model.SyncPushRequest
import app.farmeez.model.SyncPushResponse
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * Hub HTTP API used by pairing and sync. The Ktor implementation
 * (`KtorHubApi`) lands with the pairing work package; tests drive this
 * interface with a fake Hub.
 */
data class PhotoUpload(
    val id: String,
    val sha256: String,
    val bytes: ByteArray,
    val takenAt: Long? = null,
    val latitude: Double? = null,
    val longitude: Double? = null
)

interface HubApi {
    /** `GET /api/hub/info` — no auth. */
    suspend fun hubInfo(): HubInfo

    /** `POST /api/pair/complete` — exchange pair code + credentials for a device token. */
    suspend fun pairComplete(request: PairCompleteRequest): PairCompleteResponse

    /** `POST /api/sync/push` — device token required. */
    suspend fun push(request: SyncPushRequest): SyncPushResponse

    /** `GET /api/sync/pull?since=<rev>&limit=<n>` — device token required. */
    suspend fun pull(since: Long, limit: Int = 500): SyncPullResponse

    /** `POST /api/photos` multipart upload (id/sha256 make retries idempotent). */
    suspend fun uploadPhoto(photo: PhotoUpload)

    /** `GET /api/photos/{id}?thumb=true|false` — device token required. */
    suspend fun downloadPhoto(photoId: String, thumb: Boolean): ByteArray

    /**
     * Generic authenticated Hub API access for extension screens: `GET`
     * under `/api/` returning the parsed JSON body. Default keeps simple
     * fakes compiling; the Ktor client implements it.
     */
    suspend fun hubGet(path: String): JsonElement =
        throw UnsupportedOperationException("hubGet not implemented")

    /**
     * Generic authenticated JSON request (`POST`/`PUT`/`PATCH`) under
     * `/api/`; [body] may be null for body-less posts.
     */
    suspend fun hubSend(method: String, path: String, body: JsonObject? = null): JsonElement =
        throw UnsupportedOperationException("hubSend not implemented")

    /** Generic authenticated multipart file upload under `/api/` (form fields plus one file part). */
    suspend fun hubUploadFile(
        path: String,
        bytes: ByteArray,
        filename: String,
        fields: Map<String, String> = emptyMap()
    ): JsonElement = throw UnsupportedOperationException("hubUploadFile not implemented")

    /** Generic authenticated `GET` returning raw bytes (e.g. a PDF document). */
    suspend fun hubGetBytes(path: String): ByteArray =
        throw UnsupportedOperationException("hubGetBytes not implemented")
}
