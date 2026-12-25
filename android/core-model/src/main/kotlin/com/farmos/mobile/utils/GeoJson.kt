package com.farmos.mobile.utils

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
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

private const val EARTH_RADIUS_M = 6371008.8
private const val RAD = PI / 180.0

private fun orient(a: Pair<Double, Double>, b: Pair<Double, Double>, c: Pair<Double, Double>): Double =
    (b.first - a.first) * (c.second - a.second) - (b.second - a.second) * (c.first - a.first)

private fun onSegment(a: Pair<Double, Double>, b: Pair<Double, Double>, p: Pair<Double, Double>): Boolean =
    p.first in minOf(a.first, b.first)..maxOf(a.first, b.first) &&
        p.second in minOf(a.second, b.second)..maxOf(a.second, b.second)

private fun segmentsCross(
    a: Pair<Double, Double>, b: Pair<Double, Double>,
    c: Pair<Double, Double>, d: Pair<Double, Double>
): Boolean {
    val d1 = orient(c, d, a)
    val d2 = orient(c, d, b)
    val d3 = orient(a, b, c)
    val d4 = orient(a, b, d)
    if (((d1 > 0 && d2 < 0) || (d1 < 0 && d2 > 0)) && ((d3 > 0 && d4 < 0) || (d3 < 0 && d4 > 0))) return true
    if (d1 == 0.0 && onSegment(c, d, a)) return true
    if (d2 == 0.0 && onSegment(c, d, b)) return true
    if (d3 == 0.0 && onSegment(a, b, c)) return true
    if (d4 == 0.0 && onSegment(a, b, d)) return true
    return false
}

/** Two edges that are not neighbours cross (a bow-tie outline). */
private fun crosses(closed: List<Pair<Double, Double>>): Boolean {
    val edges = closed.size - 1
    for (i in 0 until edges) {
        for (j in i + 1 until edges) {
            if (j == i + 1) continue
            if (i == 0 && j == edges - 1) continue
            if (segmentsCross(closed[i], closed[i + 1], closed[j], closed[j + 1])) return true
        }
    }
    return false
}

/** Square meters inside a [lng, lat] ring (spherical excess, the same formula as the Hub).
 *  The ring is closed if it is open; fewer than three different points or crossing lines
 *  give null - no honest number. */
fun ringAreaSquareMeters(ringLngLat: List<List<Double>>): Double? {
    val points = ringLngLat
        .filter { it.size >= 2 && it[0].isFinite() && it[1].isFinite() }
        .map { it[0] to it[1] }
    if (points.size < 3) return null
    if (points.toSet().size < 3) return null
    val closed = points.toMutableList()
    if (closed.first() != closed.last()) closed.add(closed.first())
    if (crosses(closed)) return null
    var planar = 0.0
    for (i in 0 until closed.size - 1) {
        planar += closed[i].first * closed[i + 1].second - closed[i + 1].first * closed[i].second
    }
    if (abs(planar) < 1e-12) return null // all points on one line
    var sum = 0.0
    for (i in 0 until closed.size - 1) {
        val (lon1, lat1) = closed[i]
        val (lon2, lat2) = closed[i + 1]
        sum += (lon2 - lon1) * RAD * (2 + sin(lat1 * RAD) + sin(lat2 * RAD))
    }
    return abs(sum) * EARTH_RADIUS_M * EARTH_RADIUS_M / 2
}
