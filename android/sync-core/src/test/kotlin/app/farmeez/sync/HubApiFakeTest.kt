package app.farmeez.sync

import app.farmeez.model.HubInfo
import app.farmeez.model.PairCompleteRequest
import app.farmeez.model.PairCompleteResponse
import app.farmeez.model.PairUser
import app.farmeez.model.SyncPullResponse
import app.farmeez.model.SyncPushRequest
import app.farmeez.model.SyncPushResponse
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

/**
 * G40: tests for HubApi interface — a fake implementation exercises all methods,
 * including the default implementations (hubGet/hubSend/hubUploadFile/hubGetBytes
 * throw UnsupportedOperationException by default).
 */
class HubApiFakeTest {

    private class FakeHubApi : HubApi {
        var info: HubInfo? = null
        var lastPairRequest: PairCompleteRequest? = null
        var lastPushRequest: SyncPushRequest? = null
        var lastPullSince: Long = -1
        var lastPullLimit: Int = 500
        var lastPhoto: PhotoUpload? = null
        var lastDownloadPhotoId: String? = null
        var lastDownloadThumb: Boolean = false
        var hubGetPath: String? = null
        var hubSendMethod: String? = null
        var hubSendPath: String? = null
        var hubSendBody: Any? = null
        var hubUploadFilePath: String? = null
        var hubUploadFileBytes: ByteArray? = null
        var hubUploadFileFilename: String? = null
        var hubGetBytesPath: String? = null

        override suspend fun hubInfo(): HubInfo = info!!
        override suspend fun pairComplete(request: PairCompleteRequest): PairCompleteResponse {
            lastPairRequest = request
            return PairCompleteResponse(
                token = "token-1",
                deviceId = "device-1",
                user = PairUser("user-1", "user1", "User One", "owner"),
                hubId = "hub-1"
            )
        }
        override suspend fun push(request: SyncPushRequest): SyncPushResponse {
            lastPushRequest = request
            return SyncPushResponse(emptyList())
        }
        override suspend fun pull(since: Long, limit: Int): SyncPullResponse {
            lastPullSince = since
            lastPullLimit = limit
            return SyncPullResponse(emptyList(), 0, false, "")
        }
        override suspend fun uploadPhoto(photo: PhotoUpload) {
            lastPhoto = photo
        }
        override suspend fun downloadPhoto(photoId: String, thumb: Boolean): ByteArray {
            lastDownloadPhotoId = photoId
            lastDownloadThumb = thumb
            return byteArrayOf(1, 2, 3)
        }
        override suspend fun hubGet(path: String): JsonElement {
            hubGetPath = path
            return JsonPrimitive("got:$path")
        }
        override suspend fun hubSend(method: String, path: String, body: JsonObject?): JsonElement {
            hubSendMethod = method
            hubSendPath = path
            hubSendBody = body
            return JsonObject(emptyMap())
        }
        override suspend fun hubUploadFile(
            path: String,
            bytes: ByteArray,
            filename: String,
            fields: Map<String, String>
        ): JsonElement {
            hubUploadFilePath = path
            hubUploadFileBytes = bytes
            hubUploadFileFilename = filename
            return JsonObject(mapOf("ok" to JsonPrimitive(true)))
        }
        override suspend fun hubGetBytes(path: String): ByteArray {
            hubGetBytesPath = path
            return byteArrayOf(9, 8, 7)
        }
    }

    // hubInfo: returns HubInfo from the fake
    @Test
    fun hubApi_hubInfo() = runBlocking {
        val api = FakeHubApi().apply { info = HubInfo("hub-1", "Test Hub", "1.0", 1, listOf("sync"), null, null, null) }
        val info = api.hubInfo()
        assertEquals("hub-1", info.hubId)
        assertEquals("Test Hub", info.name)
    }

    // pairComplete: passes request through, returns PairCompleteResponse
    @Test
    fun hubApi_pairComplete() = runBlocking {
        val api = FakeHubApi()
        val req = PairCompleteRequest("code-123", null, null, "dev-1", "Android", "1.0")
        val resp = api.pairComplete(req)
        assertEquals("token-1", resp.token)
        assertEquals("device-1", resp.deviceId)
        assertEquals(req, api.lastPairRequest)
    }

    // push: passes request through, returns SyncPushResponse
    @Test
    fun hubApi_push() = runBlocking {
        val api = FakeHubApi()
        val req = SyncPushRequest("dev-1", emptyList())
        val resp = api.push(req)
        assertEquals(0, resp.results.size)
        assertEquals(req, api.lastPushRequest)
    }

    // pull: passes since/limit through, default limit is 500
    @Test
    fun hubApi_pull() = runBlocking {
        val api = FakeHubApi()
        val resp = api.pull(100, 200)
        assertEquals(emptyList<app.farmeez.model.SyncPullChange>(), resp.changes)
        assertEquals(100, api.lastPullSince)
        assertEquals(200, api.lastPullLimit)
    }

    // pull default limit: when limit not specified, defaults to 500
    @Test
    fun hubApi_pullDefaultLimit() = runBlocking {
        val api = FakeHubApi()
        api.pull(100)
        assertEquals(500, api.lastPullLimit)
    }

    // hubGet: default implementation throws UnsupportedOperationException
    @Test
    fun hubApi_hubGetDefaultThrows() = runBlocking {
        val api = object : HubApi {
            override suspend fun hubInfo(): HubInfo = error("not implemented")
            override suspend fun pairComplete(request: PairCompleteRequest): PairCompleteResponse = error("not implemented")
            override suspend fun push(request: SyncPushRequest): SyncPushResponse = error("not implemented")
            override suspend fun pull(since: Long, limit: Int): SyncPullResponse = error("not implemented")
            override suspend fun uploadPhoto(photo: PhotoUpload) = error("not implemented")
            override suspend fun downloadPhoto(photoId: String, thumb: Boolean): ByteArray = error("not implemented")
        }
        try {
            api.hubGet("/api/something")
            throw AssertionError("Expected UnsupportedOperationException but no exception was thrown")
        } catch (e: UnsupportedOperationException) {
            // expected
        }
    }

    // hubSend: default implementation throws UnsupportedOperationException
    @Test
    fun hubApi_hubSendDefaultThrows() = runBlocking {
        val api = object : HubApi {
            override suspend fun hubInfo(): HubInfo = error("not implemented")
            override suspend fun pairComplete(request: PairCompleteRequest): PairCompleteResponse = error("not implemented")
            override suspend fun push(request: SyncPushRequest): SyncPushResponse = error("not implemented")
            override suspend fun pull(since: Long, limit: Int): SyncPullResponse = error("not implemented")
            override suspend fun uploadPhoto(photo: PhotoUpload) = error("not implemented")
            override suspend fun downloadPhoto(photoId: String, thumb: Boolean): ByteArray = error("not implemented")
        }
        try {
            api.hubSend("POST", "/api/thing", null)
            throw AssertionError("Expected UnsupportedOperationException but no exception was thrown")
        } catch (e: UnsupportedOperationException) {
            // expected
        }
    }

    // hubUploadFile: default implementation throws UnsupportedOperationException
    @Test
    fun hubApi_hubUploadFileDefaultThrows() = runBlocking {
        val api = object : HubApi {
            override suspend fun hubInfo(): HubInfo = error("not implemented")
            override suspend fun pairComplete(request: PairCompleteRequest): PairCompleteResponse = error("not implemented")
            override suspend fun push(request: SyncPushRequest): SyncPushResponse = error("not implemented")
            override suspend fun pull(since: Long, limit: Int): SyncPullResponse = error("not implemented")
            override suspend fun uploadPhoto(photo: PhotoUpload) = error("not implemented")
            override suspend fun downloadPhoto(photoId: String, thumb: Boolean): ByteArray = error("not implemented")
        }
        try {
            api.hubUploadFile("/api/photos", byteArrayOf(1), "x.jpg")
            throw AssertionError("Expected UnsupportedOperationException but no exception was thrown")
        } catch (e: UnsupportedOperationException) {
            // expected
        }
    }

    // hubGetBytes: default implementation throws UnsupportedOperationException
    @Test
    fun hubApi_hubGetBytesDefaultThrows() = runBlocking {
        val api = object : HubApi {
            override suspend fun hubInfo(): HubInfo = error("not implemented")
            override suspend fun pairComplete(request: PairCompleteRequest): PairCompleteResponse = error("not implemented")
            override suspend fun push(request: SyncPushRequest): SyncPushResponse = error("not implemented")
            override suspend fun pull(since: Long, limit: Int): SyncPullResponse = error("not implemented")
            override suspend fun uploadPhoto(photo: PhotoUpload) = error("not implemented")
            override suspend fun downloadPhoto(photoId: String, thumb: Boolean): ByteArray = error("not implemented")
        }
        try {
            api.hubGetBytes("/api/doc/1")
            throw AssertionError("Expected UnsupportedOperationException but no exception was thrown")
        } catch (e: UnsupportedOperationException) {
            // expected
        }
    }
}
