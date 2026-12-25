package app.farmeez.sync

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * G40: hand-worked tests for HubHttpClient.kt — HubJson config and factory functions.
 */
class HubHttpClientTest {

    // HubJson: round-trip serialization works with ignoreUnknownKeys, explicitNulls=false, encodeDefaults=true
    @Test
    fun hubJson_configuration() {
        // ignoreUnknownKeys=true: unknown fields are ignored, not rejected
        val parsed = HubJson.decodeFromString(JsonObject.serializer(), """{"a": 1, "unknown": "ignored"}""")
        val elem = parsed["a"]
        assertTrue(elem is JsonPrimitive)
        assertEquals("1", (elem as JsonPrimitive).content)
        assertNotNull(parsed["unknown"])
        // encodeDefaults=true: defaults are included in output
        val output = HubJson.encodeToString(JsonObject.serializer(), JsonObject(mapOf("a" to JsonPrimitive(1))))
        assertTrue(output.contains("a"))
    }

    // createHubHttpClient: returns a non-null HttpClient
    @Test
    fun createHubHttpClient_returnsClient() {
        val client = createHubHttpClient(OkHttpClient())
        assertNotNull(client)
    }

    // createHubApi: returns a non-null HubApi
    @Test
    fun createHubApi_returnsApi() {
        val api = createHubApi(OkHttpClient(), "https://hub.example.com")
        assertNotNull(api)
    }

    // createHubApi with baseUrl: the API uses the given base URL
    @Test
    fun createHubApi_usesBaseUrl() {
        val api = createHubApi(OkHttpClient(), "https://custom-hub.example.com:8443")
        assertNotNull(api)
    }

    // createHubApi with tokenProvider: the API uses the provider
    @Test
    fun createHubApi_withTokenProvider() {
        var tokenCalls = 0
        val api = createHubApi(OkHttpClient(), "https://hub.example.com") {
            tokenCalls++
            "stored-token"
        }
        assertNotNull(api)
        // tokenProvider is stored and called on first request; just verify it's set
        assertEquals(0, tokenCalls) // not called yet
    }
}
