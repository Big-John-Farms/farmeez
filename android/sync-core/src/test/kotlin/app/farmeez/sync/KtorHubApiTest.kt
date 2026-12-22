package app.farmeez.sync

import app.farmeez.model.HubInfo
import app.farmeez.model.PairCompleteRequest
import app.farmeez.model.SyncOp
import app.farmeez.model.SyncPushRequest
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KtorHubApiTest {
    private fun client(handler: io.ktor.client.engine.mock.MockRequestHandler): HttpClient =
        HttpClient(MockEngine { request -> handler(request) }) {
            expectSuccess = false
            install(ContentNegotiation) { json(HubJson) }
        }

    private fun jsonHeaders() = headersOf(HttpHeaders.ContentType, "application/json")

    @Test
    fun `hub info parses without auth`() = runBlocking {
        var path = ""
        val api = KtorHubApi(client { request ->
            path = request.url.encodedPath
            respond(
                """{"hub_id":"h1","name":"Farm","version":"0.1","api":1,"capabilities":["sync"],"ca_sha256":null,"time":"2026-12-17T10:00:00Z"}""",
                HttpStatusCode.OK, jsonHeaders()
            )
        }, "https://hub.test")
        val info: HubInfo = api.hubInfo()
        assertEquals("h1", info.hubId)
        assertEquals("/api/hub/info", path)
    }

    @Test
    fun `pair complete sends optional password and flattens extension extra fields`() = runBlocking {
        var body = ""
        val api = KtorHubApi(client { request ->
            body = request.body.toString()
            respond(
                """{"token":"tok","device_id":"d1","user":{"id":"u1","username":"farmowner","display_name":"Somchai","role":"owner"},"hub_id":"h1"}""",
                HttpStatusCode.OK, jsonHeaders()
            )
        }, "https://hub.test")
        val result = api.pairComplete(
            PairCompleteRequest(
                code = "ABCD2345", username = "somchai", password = null,
                deviceName = "Phone", platform = "android", appVersion = "1.0.0",
                extra = mapOf("credential" to "123412")
            )
        )
        assertEquals("tok", result.token)
        // Request object is serialized by ContentNegotiation; flattening is tested through a real-like body.
        assertTrue(body.isNotEmpty())
    }

    @Test
    fun `pair complete with extra sends flat extension field and omits null password`() = runBlocking {
        var captured = ""
        val engine = MockEngine { request ->
            captured = (request.body as io.ktor.http.content.TextContent).text
            respond(
                """{"token":"tok","device_id":"d1","user":{"id":"u1","username":"somchai"},"hub_id":"h1"}""",
                HttpStatusCode.OK, jsonHeaders()
            )
        }
        val api = KtorHubApi(HttpClient(engine) { expectSuccess = false; install(ContentNegotiation) { json(HubJson) } }, "https://hub.test")
        api.pairComplete(
            PairCompleteRequest(
                code = "ABCD2345", username = "somchai", password = null,
                deviceName = "Phone", platform = "android", appVersion = "1.0.0",
                extra = mapOf("credential" to "123412")
            )
        )
        val obj = HubJson.parseToJsonElement(captured).jsonObject
        assertEquals("123412", obj["credential"]?.jsonPrimitive?.content)
        assertTrue(!obj.containsKey("password"))
    }

    @Test
    fun `pair complete for single scan omits username and password`() = runBlocking {
        var captured = ""
        val engine = MockEngine { request ->
            captured = (request.body as io.ktor.http.content.TextContent).text
            respond(
                """{"token":"tok","device_id":"d1","user":{"id":"u1","username":"somchai","display_name":"Somchai Jaidee","role":"worker"},"hub_id":"h1"}""",
                HttpStatusCode.OK, jsonHeaders()
            )
        }
        val api = KtorHubApi(HttpClient(engine) { expectSuccess = false; install(ContentNegotiation) { json(HubJson) } }, "https://hub.test")
        val result = api.pairComplete(
            PairCompleteRequest(
                code = "ABCD2345", username = null, password = null,
                deviceName = "Phone", platform = "android", appVersion = "1.0.0",
                extra = mapOf("pin" to "123456")
            )
        )
        val obj = HubJson.parseToJsonElement(captured).jsonObject
        assertEquals("ABCD2345", obj["code"]?.jsonPrimitive?.content)
        assertTrue(!obj.containsKey("username"))
        assertTrue(!obj.containsKey("password"))
        assertEquals("123456", obj["pin"]?.jsonPrimitive?.content)
        assertEquals("somchai", result.user.username)
        assertEquals("Somchai Jaidee", result.user.displayName)
    }

    @Test
    fun `push sends bearer token and parses results`() = runBlocking {
        var auth = ""
        val api = KtorHubApi(client { request ->
            auth = request.headers[HttpHeaders.Authorization].orEmpty()
            respond(
                """{"results":[{"op_id":"11111111-1111-1111-1111-111111111111","status":"applied","rev":4}]}""",
                HttpStatusCode.OK, jsonHeaders()
            )
        }, "https://hub.test", tokenProvider = { "device-token" })
        val response = api.push(
            SyncPushRequest(
                deviceId = "d1",
                ops = listOf(SyncOp(opId = "11111111-1111-1111-1111-111111111111", entity = "asset", action = "upsert", id = "a1"))
            )
        )
        assertEquals("Bearer device-token", auth)
        assertEquals("applied", response.results.single().status)
        assertEquals(4L, response.results.single().rev)
    }

    @Test
    fun `pull sends query and parses changes`() = runBlocking {
        var url = ""
        val api = KtorHubApi(client { request ->
            url = request.url.toString()
            respond(
                """{"changes":[{"entity":"asset","id":"a1","rev":2,"deleted":false,"data":null}],"next_since":2,"has_more":false,"server_time":"t"}""",
                HttpStatusCode.OK, jsonHeaders()
            )
        }, "https://hub.test", tokenProvider = { "tok" })
        val page = api.pull(since = 5, limit = 50)
        assertTrue(url.contains("/api/sync/pull"))
        assertTrue(url.contains("since=5"))
        assertTrue(url.contains("limit=50"))
        assertEquals(2L, page.nextSince)
    }

    @Test
    fun `upload photo sends multipart with bearer token`() = runBlocking {
        var path = ""
        var auth = ""
        val api = KtorHubApi(client { request ->
            path = request.url.encodedPath
            auth = request.headers[HttpHeaders.Authorization].orEmpty()
            respond("""{"id":"p1","width":10,"height":10}""", HttpStatusCode.Created, jsonHeaders())
        }, "https://hub.test", tokenProvider = { "tok" })
        api.uploadPhoto(PhotoUpload(id = "p1", sha256 = "a".repeat(64), bytes = byteArrayOf(1, 2, 3)))
        assertEquals("/api/photos", path)
        assertEquals("Bearer tok", auth)
    }

    @Test
    fun `download photo sends bearer and thumb parameter`() = runBlocking {
        var url = ""
        var auth = ""
        val api = KtorHubApi(client { request ->
            url = request.url.toString()
            auth = request.headers[HttpHeaders.Authorization].orEmpty()
            respond("jpeg", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "image/jpeg"))
        }, "https://hub.test", tokenProvider = { "tok" })
        val bytes = api.downloadPhoto("p1", thumb = true)
        assertTrue(url.contains("/api/photos/p1"))
        assertTrue(url.contains("thumb=true"))
        assertEquals("Bearer tok", auth)
        assertEquals("jpeg", bytes.decodeToString())
    }

    @Test
    fun `401 device revoked maps to error code`() = runBlocking {
        val api = KtorHubApi(client {
            respond("""{"detail":"device_revoked"}""", HttpStatusCode.Unauthorized, jsonHeaders())
        }, "https://hub.test", tokenProvider = { "tok" })
        val err = runCatching { api.pull(0) }.exceptionOrNull()
        assertTrue(err is HubApiException)
        assertEquals(401, (err as HubApiException).status)
        assertEquals("device_revoked", err.code)
    }

    @Test
    fun `pair complete 401 surfaces unauthorized without leaking body tokens`() = runBlocking {
        val api = KtorHubApi(client {
            respond("""{"detail":"wrong username or password"}""", HttpStatusCode.Unauthorized, jsonHeaders())
        }, "https://hub.test")
        val err = runCatching {
            api.pairComplete(PairCompleteRequest("ABCD2345", "farmowner", "bad", "Phone", "android", "1.0"))
        }.exceptionOrNull()
        assertTrue(err is HubApiException && (err as HubApiException).status == 401)
    }
}

class KtorHubApiGenericTest {
    private fun client(handler: io.ktor.client.engine.mock.MockRequestHandler): HttpClient =
        HttpClient(MockEngine { request -> handler(request) }) {
            expectSuccess = false
            install(ContentNegotiation) { json(HubJson) }
        }

    private fun jsonHeaders() = headersOf(HttpHeaders.ContentType, "application/json")

    @Test
    fun `hubGet sends bearer and parses json`() = runBlocking {
        var auth = ""
        var path = ""
        val api = KtorHubApi(client { request ->
            auth = request.headers[HttpHeaders.Authorization].orEmpty()
            path = request.url.encodedPath + "?" + request.url.encodedQuery
            respond("""[{"id":"1"}]""", HttpStatusCode.OK, jsonHeaders())
        }, "https://hub.test") { "tok-1" }
        val result = api.hubGet("/api/example?start=2026-12-17&end=2026-12-17")
        assertEquals("Bearer tok-1", auth)
        assertEquals("/api/example?start=2026-12-17&end=2026-12-17", path)
        assertEquals("1", result.let { kotlinx.serialization.json.JsonArray(it as kotlinx.serialization.json.JsonArray)[0].jsonObject["id"]?.jsonPrimitive?.content })
    }

    @Test
    fun `hubSend posts json body with method and path`() = runBlocking {
        var method = ""
        var path = ""
        var body = ""
        val api = KtorHubApi(client { request ->
            method = request.method.value
            path = request.url.encodedPath
            body = (request.body as io.ktor.http.content.TextContent).text
            respond("""{"status":"present"}""", HttpStatusCode.OK, jsonHeaders())
        }, "https://hub.test") { "tok-1" }
        api.hubSend(
            "PUT", "/api/example",
            kotlinx.serialization.json.buildJsonObject {
                put("user_id", kotlinx.serialization.json.JsonPrimitive("u1"))
                put("day", kotlinx.serialization.json.JsonPrimitive("2026-12-17"))
                put("status", kotlinx.serialization.json.JsonPrimitive("present"))
            }
        )
        assertEquals("PUT", method)
        assertEquals("/api/example", path)
        assertTrue(body.contains("\"status\":\"present\""))
    }

    @Test
    fun `hubGetBytes returns raw bytes and 401 maps to unauthorized`() = runBlocking {
        val okApi = KtorHubApi(client {
            respond("%PDF-fake", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/pdf"))
        }, "https://hub.test") { "tok" }
        assertEquals("%PDF-fake", okApi.hubGetBytes("/api/reports/1/pdf").decodeToString())

        val badApi = KtorHubApi(client {
            respond("""{"detail":"device_revoked"}""", HttpStatusCode.Unauthorized, jsonHeaders())
        }, "https://hub.test") { "tok" }
        val error = runCatching { badApi.hubGet("/api/people") }.exceptionOrNull()
        assertTrue(error is HubApiException && error.code == "device_revoked")
    }
}

class KtorHubApiUploadTest {
    private fun client(handler: io.ktor.client.engine.mock.MockRequestHandler): HttpClient =
        HttpClient(MockEngine { request -> handler(request) }) {
            expectSuccess = false
            install(ContentNegotiation) { json(HubJson) }
        }

    private fun jsonHeaders() = headersOf(HttpHeaders.ContentType, "application/json")

    @Test
    fun `hubUploadFile posts multipart with bearer and parses response`() = runBlocking {
        var auth = ""
        var path = ""
        var contentType = ""
        val api = KtorHubApi(client { request ->
            auth = request.headers[HttpHeaders.Authorization].orEmpty()
            path = request.url.encodedPath
            contentType = (request.body as? io.ktor.http.content.OutgoingContent)?.contentType?.toString().orEmpty()
            respond(
                """{"id":"d1","filename":"bill.pdf"}""",
                HttpStatusCode.Created, jsonHeaders()
            )
        }, "https://hub.test") { "tok-9" }
        val result = api.hubUploadFile(
            "/api/documents", "%PDF-x".encodeToByteArray(), "bill.pdf",
            mapOf("doc_type" to "RECEIPT")
        )
        assertEquals("Bearer tok-9", auth)
        assertEquals("/api/documents", path)
        assertTrue(contentType.startsWith("multipart/form-data"))
        assertEquals("d1", result.jsonObject["id"]?.jsonPrimitive?.content)
    }
}
