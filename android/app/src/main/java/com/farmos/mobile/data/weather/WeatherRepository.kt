package com.farmos.mobile.data.weather

import android.content.Context
import android.content.SharedPreferences
import com.farmos.mobile.data.local.dao.WeatherCacheDao
import com.farmos.mobile.data.local.entity.WeatherCacheEntity
import dagger.hilt.android.qualifiers.ApplicationContext
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

// Dashboard weather card (docs/02 §11, "Weather" deferred in docs/06): current conditions +
// a 3-day outlook from Open-Meteo (free, keyless, no account). The only genuinely network
// surface in v1; on failure it falls back to the last cached snapshot. Every successful
// fetch also lands a WeatherCacheEntity row (docs/01 §8) so the Step 20 weather-alert
// worker evaluates real thresholds — previously that table was never written.
// Built on HttpURLConnection + org.json so the dependency graph stays untouched.
@Singleton
class WeatherRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val weatherCacheDao: WeatherCacheDao
) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("weather_cache", Context.MODE_PRIVATE)

    fun cached(): WeatherSnapshot? =
        prefs.getString(KEY_SNAPSHOT, null)?.let { parse(JSONObject(it)) }?.copy(fromCache = true)

    suspend fun fetch(latitude: Double, longitude: Double): WeatherSnapshot? =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = buildString {
                    append(BASE_URL)
                    append("latitude=").append(latitude)
                    append("&longitude=").append(longitude)
                    append("&current=temperature_2m,relative_humidity_2m,precipitation,weather_code,wind_speed_10m")
                    append("&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max")
                    append("&timezone=auto&forecast_days=3")
                }
                val conn = URL(url).openConnection() as HttpURLConnection
                try {
                    conn.connectTimeout = 8_000
                    conn.readTimeout = 10_000
                    conn.requestMethod = "GET"
                    if (conn.responseCode != HttpURLConnection.HTTP_OK) return@withContext null
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    val snapshot = parse(JSONObject(body)).copy(updatedAt = System.currentTimeMillis())
                    prefs.edit().putString(KEY_SNAPSHOT, body).apply()
                    // docs/01 §8 — keep the alert worker fed with real, threshold-shaped data.
                    runCatching {
                        weatherCacheDao.insert(
                            WeatherCacheEntity(
                                latitude = latitude, longitude = longitude,
                                fetchedAt = snapshot.updatedAt,
                                expiresAt = snapshot.updatedAt + PREFS_TTL_MS,
                                payloadJson = alertPayloadJson(snapshot)
                            )
                        )
                        weatherCacheDao.deleteOlderThan(System.currentTimeMillis() - CACHE_RETENTION_MS)
                    }
                    Timber.tag("WeatherRepository").d("weather fetch ok lat=%s lon=%s", latitude, longitude)
                    snapshot
                } finally {
                    conn.disconnect()
                }
            }.getOrNull()
        }

    private fun parse(json: JSONObject): WeatherSnapshot {
        val current = json.optJSONObject("current")
        val daily = json.optJSONObject("daily")
        val times = daily?.optJSONArray("time")
        val dayList = if (times != null) {
            val maxes = daily.optJSONArray("temperature_2m_max")
            val mins = daily.optJSONArray("temperature_2m_min")
            val probs = daily.optJSONArray("precipitation_probability_max")
            (0 until times.length()).map { i ->
                WeatherDaily(
                    epochDay = runCatching {
                        java.time.LocalDate.parse(times.optString(i)).toEpochDay()
                    }.getOrDefault(0L),
                    tMaxC = maxes?.takeIf { i < it.length() }?.optDouble(i)?.takeIf { !it.isNaN() },
                    tMinC = mins?.takeIf { i < it.length() }?.optDouble(i)?.takeIf { !it.isNaN() },
                    rainProbPct = probs?.takeIf { i < it.length() }?.optInt(i)?.takeIf { it >= 0 }
                )
            }
        } else {
            emptyList()
        }
        return WeatherSnapshot(
            code = current?.optInt("weather_code") ?: 0,
            tempC = current?.optDouble("temperature_2m").takeUnless { it == null || it.isNaN() },
            humidityPct = current?.optInt("relative_humidity_2m").takeIf { it != null && it >= 0 },
            windKph = current?.optDouble("wind_speed_10m").takeUnless { it == null || it.isNaN() },
            precipMm = current?.optDouble("precipitation").takeUnless { it == null || it.isNaN() },
            updatedAt = System.currentTimeMillis(),
            daily = dayList
        )
    }

    // Threshold-shaped payload consumed by NotificationCheckWorker.checkWeather() (Step 20):
    // rain/temperature/wind in mm, °C, km/h — the worker's keys (precipitation_mm, temp_c, wind_kph).
    private fun alertPayloadJson(snapshot: WeatherSnapshot): String = runCatching {
        JSONObject()
            .put("precipitation_mm", (snapshot.precipMm ?: 0.0).coerceAtLeast(0.0))
            .put("temp_c", snapshot.tempC ?: 0.0)
            .put("wind_kph", snapshot.windKph ?: 0.0)
            .toString()
    }.getOrDefault("{}")

    companion object {
        private const val BASE_URL = "https://api.open-meteo.com/v1/forecast?"
        private const val KEY_SNAPSHOT = "last_snapshot"
        private const val PREFS_TTL_MS = 2L * 60 * 60 * 1000
        private const val CACHE_RETENTION_MS = 7L * 24 * 60 * 60 * 1000
    }
}