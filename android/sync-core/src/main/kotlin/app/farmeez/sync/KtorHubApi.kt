package app.farmeez.sync

import app.farmeez.model.HubInfo
import app.farmeez.model.PairCompleteRequest
import app.farmeez.model.PairCompleteResponse
import app.farmeez.model.SyncPullResponse
import app.farmeez.model.SyncPushRequest
import app.farmeez.model.SyncPushResponse
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.forms.MultiPartFormDataContent
import io.ktor.client.request.forms.formData
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.HttpMethod
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class HubApiException(val status: Int, val code: String? = null, message: String) : Exception(message)

/** Ktor implementation of the Hub HTTP API (plan 5.3/5.4). */
class KtorHubApi(
    private val client: HttpClient,
    private val baseUrl: String,
    private val tokenProvider: suspend () -> String? = { null }
) : HubApi {
    private val json = HubJson
    private val base = baseUrl.trimEnd('/')

    init {
        require(base.startsWith("https://")) { "Hub URL must use HTTPS" }
    }

    private suspend fun ensureOk(response: HttpResponse, operation: String) {
        if (response.status.value in 200..299) return
        val raw = runCatching { response.bodyAsText() }.getOrDefault("")
        val detail = runCatching {
            json.parseToJsonElement(raw).let { element ->
                if (element is kotlinx.serialization.json.JsonObject) {
                    element["detail"]?.let { d ->
                        if (d is kotlinx.serialization.json.JsonPrimitive) d.content else d.toString()
                    }
                } else null
            }
        }.getOrNull() ?: raw.take(200)
        val code = when {
            detail == "device_revoked" -> "device_revoked"
            detail == "cursor_ahead" -> "cursor_ahead"
            response.status == HttpStatusCode.Unauthorized -> "unauthorized"
            response.status == HttpStatusCode.Forbidden -> "forbidden"
            response.status == HttpStatusCode.TooManyRequests -> "rate_limited"
            else -> null
        }
        throw HubApiException(response.status.value, code, "$operation failed (${response.status.value}): $detail")
    }

    private suspend fun authHeader(): String? = tokenProvider()?.let { "Bearer $it" }

    override suspend fun hubInfo(): HubInfo {
        val response = client.get("$base/api/hub/info")
        ensureOk(response, "hubInfo")
        return json.decodeFromString(HubInfo.serializer(), response.bodyAsText())
    }

    override suspend fun pairComplete(request: PairCompleteRequest): PairCompleteResponse {
        val payload = buildJsonObject {
            put("code", request.code)
            request.username?.takeIf { it.isNotBlank() }?.let { put("username", it) }
            request.password?.takeIf { it.isNotEmpty() }?.let { put("password", it) }
            put("device_name", request.deviceName)
            put("platform", request.platform)
            put("app_version", request.appVersion)
            put("app_capabilities", kotlinx.serialization.json.JsonArray(request.appCapabilities.map { kotlinx.serialization.json.JsonPrimitive(it) }))
            request.extra.forEach { (key, value) ->
                if (key !in setOf("code", "username", "password", "device_name", "platform", "app_version", "app_capabilities")) {
                    put(key, value)
                }
            }
        }
        val response = client.post("$base/api/pair/complete") {
            contentType(ContentType.Application.Json)
            setBody(payload)
        }
        ensureOk(response, "pairComplete")
        return json.decodeFromString(PairCompleteResponse.serializer(), response.bodyAsText())
    }

    override suspend fun push(request: SyncPushRequest): SyncPushResponse {
        val response = client.post("$base/api/sync/push") {
            authHeader()?.let { header(HttpHeaders.Authorization, it) }
            contentType(ContentType.Application.Json)
            setBody(request)
        }
        ensureOk(response, "push")
        return json.decodeFromString(SyncPushResponse.serializer(), response.bodyAsText())
    }

    override suspend fun pull(since: Long, limit: Int): SyncPullResponse {
        val response = client.get("$base/api/sync/pull") {
            authHeader()?.let { header(HttpHeaders.Authorization, it) }
            parameter("since", since)
            parameter("limit", limit)
        }
        ensureOk(response, "pull")
        return json.decodeFromString(SyncPullResponse.serializer(), response.bodyAsText())
    }

    override suspend fun uploadPhoto(photo: PhotoUpload) {
        val body = MultiPartFormDataContent(
            formData {
                append("id", photo.id)
                append("sha256", photo.sha256)
                photo.takenAt?.let { append("taken_at", java.time.Instant.ofEpochMilli(it).toString()) }
                photo.latitude?.let { append("lat", it.toString()) }
                photo.longitude?.let { append("lon", it.toString()) }
                append(
                    "file",
                    photo.bytes,
                    Headers.build {
                        append(HttpHeaders.ContentType, "image/jpeg")
                        append(HttpHeaders.ContentDisposition, "form-data; name=\"file\"; filename=\"${photo.id}.jpg\"")
                    }
                )
            }
        )
        val response = client.post("$base/api/photos") {
            authHeader()?.let { header(HttpHeaders.Authorization, it) }
            setBody(body)
        }
        ensureOk(response, "uploadPhoto")
    }

    private fun checkedPath(path: String): String {
        require(path.startsWith("/api/")) { "Hub API path must start with /api/" }
        return path
    }

    override suspend fun hubGet(path: String): JsonElement {
        val response = client.get(base + checkedPath(path)) {
            authHeader()?.let { header(HttpHeaders.Authorization, it) }
        }
        ensureOk(response, "hubGet")
        return json.parseToJsonElement(response.bodyAsText())
    }

    override suspend fun hubSend(method: String, path: String, body: JsonObject?): JsonElement {
        val response = client.request(base + checkedPath(path)) {
            this.method = HttpMethod.parse(method)
            authHeader()?.let { header(HttpHeaders.Authorization, it) }
            if (body != null) {
                contentType(ContentType.Application.Json)
                setBody(body)
            }
        }
        ensureOk(response, "hubSend")
        val text = response.bodyAsText()
        return if (text.isBlank()) JsonObject(emptyMap()) else json.parseToJsonElement(text)
    }

    override suspend fun hubUploadFile(
        path: String,
        bytes: ByteArray,
        filename: String,
        fields: Map<String, String>
    ): JsonElement {
        val body = MultiPartFormDataContent(
            formData {
                fields.forEach { (key, value) -> append(key, value) }
                append(
                    "file",
                    bytes,
                    Headers.build {
                        append(HttpHeaders.ContentType, "application/octet-stream")
                        append(
                            HttpHeaders.ContentDisposition,
                            "form-data; name=\"file\"; filename=\"${filename.replace('"', '_')}\""
                        )
                    }
                )
            }
        )
        val response = client.post(base + checkedPath(path)) {
            authHeader()?.let { header(HttpHeaders.Authorization, it) }
            setBody(body)
        }
        ensureOk(response, "hubUploadFile")
        val text = response.bodyAsText()
        return if (text.isBlank()) JsonObject(emptyMap()) else json.parseToJsonElement(text)
    }

    override suspend fun hubGetBytes(path: String): ByteArray {
        val response = client.get(base + checkedPath(path)) {
            authHeader()?.let { header(HttpHeaders.Authorization, it) }
        }
        ensureOk(response, "hubGetBytes")
        return response.body()
    }

    override suspend fun downloadPhoto(photoId: String, thumb: Boolean): ByteArray {
        val response = client.get("$base/api/photos/$photoId") {
            authHeader()?.let { header(HttpHeaders.Authorization, it) }
            if (thumb) parameter("thumb", true)
        }
        ensureOk(response, "downloadPhoto")
        return response.body()
    }
}
