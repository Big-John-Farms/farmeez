package app.farmeez.sync

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient

val HubJson: Json = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    encodeDefaults = true
}

/** HTTP client for Hub API calls with a preconfigured OkHttp client (pinned trust). */
fun createHubHttpClient(okHttpClient: OkHttpClient): HttpClient =
    HttpClient(OkHttp) {
        expectSuccess = false
        engine { preconfigured = okHttpClient }
        install(ContentNegotiation) { json(HubJson) }
    }


/** Build the Hub API client around a preconfigured OkHttp client (pinned trust). */
fun createHubApi(
    okHttpClient: OkHttpClient,
    baseUrl: String,
    tokenProvider: suspend () -> String? = { null }
): HubApi = KtorHubApi(createHubHttpClient(okHttpClient), baseUrl, tokenProvider)
