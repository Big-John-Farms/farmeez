package com.farmos.mobile.data.weather

import android.content.Context
import android.content.SharedPreferences
import com.farmos.mobile.data.local.dao.WeatherCacheDao
import com.farmos.mobile.data.local.entity.WeatherCacheEntity
import com.farmos.mobile.data.prefs.UserPrefsRepository
import com.farmos.mobile.data.sync.PairingRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import org.json.JSONObject
import timber.log.Timber

// Dashboard weather card (docs/02 §11). DATA_SOURCES.md in the Hub repo: no external
// weather service is used (TMD needs an account and forbids commercial use). Readings
// come from the farm's own sensors through the paired Hub, and only from there.
// No Hub or no sensor reading: the card keeps the last saved snapshot, or shows nothing.
// Demo mode never opens a connection. Every successful read also lands a
// WeatherCacheEntity row (docs/01 §8) so the weather-alert worker evaluates real
// threshold values.
@Singleton
class WeatherRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val weatherCacheDao: WeatherCacheDao,
    private val pairingRepository: PairingRepository,
    private val prefsRepository: UserPrefsRepository
) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("weather_cache", Context.MODE_PRIVATE)

    fun cached(): WeatherSnapshot? =
        prefs.getString(KEY_SNAPSHOT, null)?.let { parse(JSONObject(it)) }?.copy(fromCache = true)

    /**
     * Latest local sensor values from the Hub. Coordinates are kept for the cache row only:
     * the reading belongs to the farm's own sensors, not to a location-based web service.
     */
    suspend fun fetch(latitude: Double, longitude: Double): WeatherSnapshot? =
        withContext(Dispatchers.IO) {
            // D19 demo farm: offline by design, so never touch the Hub from here.
            if (prefsRepository.prefs.first().demoMode) return@withContext cached()
            val api = pairingRepository.storedHubApi() ?: return@withContext cached()
            runCatching {
                val readings = api.hubGet("/api/sensors/latest").jsonArray
                val points = readings.mapNotNull { element ->
                    val obj = element as? JsonObject ?: return@mapNotNull null
                    val point = obj["point"]?.jsonPrimitive?.contentOrNull?.lowercase()
                        ?: return@mapNotNull null
                    val value = obj["value"]?.jsonPrimitive?.doubleOrNull
                        ?: return@mapNotNull null
                    point to value
                }.toMap()
                fun anyOf(vararg needles: String): Double? =
                    points.entries.firstOrNull { (point, _) ->
                        needles.any { point.contains(it) }
                    }?.value

                val tempC = anyOf("temp")
                val humidity = anyOf("humidity", "rh")
                val wind = anyOf("wind")
                val rain = anyOf("rain", "precip")
                if (tempC == null && humidity == null && wind == null && rain == null) {
                    return@runCatching null
                }
                val snapshot = WeatherSnapshot(
                    // No forecast code comes from a sensor, so the kind stays "overcast"
                    // unless a rain gauge reports water.
                    code = if (rain != null && rain > 0.0) 61 else 3,
                    tempC = tempC,
                    humidityPct = humidity?.roundToInt(),
                    windKph = wind,
                    precipMm = rain,
                    updatedAt = System.currentTimeMillis(),
                    daily = emptyList()
                )
                save(snapshot)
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
                Timber.tag("WeatherRepository").d("Hub sensor weather ok lat=%s lon=%s", latitude, longitude)
                snapshot
            }.getOrNull()
        }

    private fun save(snapshot: WeatherSnapshot) {
        val json = JSONObject()
            .put("code", snapshot.code)
            .put("tempC", snapshot.tempC)
            .put("humidityPct", snapshot.humidityPct)
            .put("windKph", snapshot.windKph)
            .put("precipMm", snapshot.precipMm)
            .put("updatedAt", snapshot.updatedAt)
        prefs.edit().putString(KEY_SNAPSHOT, json.toString()).apply()
    }

    private fun parse(json: JSONObject): WeatherSnapshot = WeatherSnapshot(
        code = json.optInt("code", 3),
        tempC = json.optDouble("tempC").takeUnless { it.isNaN() },
        humidityPct = json.optInt("humidityPct").takeIf { it != 0 },
        windKph = json.optDouble("windKph").takeUnless { it.isNaN() },
        precipMm = json.optDouble("precipMm").takeUnless { it.isNaN() },
        updatedAt = json.optLong("updatedAt"),
        daily = emptyList()
    )

    // Threshold-shaped payload consumed by NotificationCheckWorker.checkWeather():
    // rain/temperature/wind in mm, °C, km/h — the worker's keys (precipitation_mm, temp_c, wind_kph).
    private fun alertPayloadJson(snapshot: WeatherSnapshot): String = runCatching {
        JSONObject()
            .put("precipitation_mm", (snapshot.precipMm ?: 0.0).coerceAtLeast(0.0))
            .put("temp_c", snapshot.tempC ?: 0.0)
            .put("wind_kph", snapshot.windKph ?: 0.0)
            .toString()
    }.getOrDefault("{}")

    companion object {
        private const val KEY_SNAPSHOT = "last_snapshot"
        private const val PREFS_TTL_MS = 2L * 60 * 60 * 1000
        private const val CACHE_RETENTION_MS = 7L * 24 * 60 * 60 * 1000
    }
}
