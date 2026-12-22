package com.farmos.mobile.weather

import com.farmos.mobile.data.weather.WeatherKind
import com.farmos.mobile.data.weather.weatherKindFromCode
import org.junit.Assert.assertEquals
import org.junit.Test

// build56 — WMO weather-code → kind mapping (Open-Meteo; docs/02 §11).
class WeatherKindTest {
    @Test
    fun `clear sky codes map to CLEAR`() {
        assertEquals(WeatherKind.CLEAR, weatherKindFromCode(0))
    }

    @Test
    fun `light cloud codes map to PARTLY_CLOUDY`() {
        assertEquals(WeatherKind.PARTLY_CLOUDY, weatherKindFromCode(1))
        assertEquals(WeatherKind.PARTLY_CLOUDY, weatherKindFromCode(2))
    }

    @Test
    fun `overcast maps to CLOUDY`() {
        assertEquals(WeatherKind.CLOUDY, weatherKindFromCode(3))
    }

    @Test
    fun `fog codes map to FOG`() {
        assertEquals(WeatherKind.FOG, weatherKindFromCode(45))
        assertEquals(WeatherKind.FOG, weatherKindFromCode(48))
    }

    @Test
    fun `drizzle and showers map to RAIN`() {
        assertEquals(WeatherKind.RAIN, weatherKindFromCode(51))
        assertEquals(WeatherKind.RAIN, weatherKindFromCode(56))
        assertEquals(WeatherKind.RAIN, weatherKindFromCode(61))
        assertEquals(WeatherKind.RAIN, weatherKindFromCode(80))
    }

    @Test
    fun `heavy rain codes map to HEAVY_RAIN`() {
        assertEquals(WeatherKind.HEAVY_RAIN, weatherKindFromCode(65))
        assertEquals(WeatherKind.HEAVY_RAIN, weatherKindFromCode(66))
        assertEquals(WeatherKind.HEAVY_RAIN, weatherKindFromCode(67))
    }

    @Test
    fun `snow codes map to SNOW`() {
        assertEquals(WeatherKind.SNOW, weatherKindFromCode(71))
        assertEquals(WeatherKind.SNOW, weatherKindFromCode(85))
    }

    @Test
    fun `thunderstorm codes map to THUNDERSTORM`() {
        assertEquals(WeatherKind.THUNDERSTORM, weatherKindFromCode(95))
        assertEquals(WeatherKind.THUNDERSTORM, weatherKindFromCode(96))
        assertEquals(WeatherKind.THUNDERSTORM, weatherKindFromCode(99))
    }

    @Test
    fun `unknown codes fall back to CLOUDY`() {
        assertEquals(WeatherKind.CLOUDY, weatherKindFromCode(-1))
        assertEquals(WeatherKind.CLOUDY, weatherKindFromCode(999))
    }
}