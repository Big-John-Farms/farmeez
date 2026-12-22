package com.farmos.mobile.data.weather

// WMO weather-condition mapping (Open-Meteo `weather_code`, docs/02 §11 — weather card
// on the dashboard). Pure + unit-testable; the icon/tint choice lives in the UI layer.
enum class WeatherKind { CLEAR, PARTLY_CLOUDY, CLOUDY, RAIN, HEAVY_RAIN, THUNDERSTORM, SNOW, FOG }

fun weatherKindFromCode(code: Int): WeatherKind = when (code) {
    0 -> WeatherKind.CLEAR
    1, 2 -> WeatherKind.PARTLY_CLOUDY
    3 -> WeatherKind.CLOUDY
    45, 48 -> WeatherKind.FOG
    51, 53, 55, 56, 57 -> WeatherKind.RAIN
    61, 63 -> WeatherKind.RAIN
    65, 66, 67 -> WeatherKind.HEAVY_RAIN
    71, 73, 75, 77, 85, 86 -> WeatherKind.SNOW
    80, 81, 82 -> WeatherKind.RAIN
    95, 96, 99 -> WeatherKind.THUNDERSTORM
    else -> WeatherKind.CLOUDY
}

data class WeatherDaily(
    val epochDay: Long,
    val tMaxC: Double?,
    val tMinC: Double?,
    val rainProbPct: Int?
)

data class WeatherSnapshot(
    val code: Int,
    val tempC: Double?,
    val humidityPct: Int?,
    val windKph: Double?,
    val precipMm: Double?,
    val updatedAt: Long,
    val daily: List<WeatherDaily>,
    val fromCache: Boolean = false
) {
    val kind: WeatherKind get() = weatherKindFromCode(code)
}