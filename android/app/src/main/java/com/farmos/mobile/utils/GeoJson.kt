package com.farmos.mobile.utils

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// docs/01 §3 — field boundaries are stored as a GeoJSON Polygon geometry
// ({"type":"Polygon","coordinates":[[[lng,lat],...]]}); only the exterior ring is used.
@Serializable
data class GeoJsonPolygon(
    val type: String = "Polygon",
    val coordinates: List<List<List<Double>>>
)

object GeoJsonCodec {
    // encodeDefaults: GeoJSON requires the "type" member even though it has a default value.
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun encodePolygon(ringLngLat: List<List<Double>>): String =
        json.encodeToString(GeoJsonPolygon.serializer(), GeoJsonPolygon(coordinates = listOf(ringLngLat)))

    fun decodePolygonRing(raw: String): List<List<Double>> =
        runCatching {
            json.decodeFromString(GeoJsonPolygon.serializer(), raw).coordinates.firstOrNull().orEmpty()
        }.getOrDefault(emptyList())
}
