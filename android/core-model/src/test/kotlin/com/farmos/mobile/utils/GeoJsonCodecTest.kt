package com.farmos.mobile.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * G40: hand-worked tests for GeoJson.kt — GeoJsonCodec (encode/decode round trip)
 * and ringAreaSquareMeters (spherical excess area, same formula as the Hub).
 * Every expected value is computed by hand in the comment.
 */
class GeoJsonCodecTest {

    // encodePolygon then decodePolygonRing is a round trip:
    // Input [[0,0],[1,0],[1,1],[0,1]] -> JSON -> decode -> [[0,0],[1,0],[1,1],[0,1]]
    @Test
    fun encodeDecodePolygonRoundTrip() {
        val ring = listOf(
            listOf(0.0, 0.0),
            listOf(1.0, 0.0),
            listOf(1.0, 1.0),
            listOf(0.0, 1.0)
        )
        val json = GeoJsonCodec.encodePolygon(ring)
        val decoded = GeoJsonCodec.decodePolygonRing(json)
        assertEquals(ring, decoded)
    }

    // encodePolygon produces valid GeoJSON with "type":"Polygon"
    @Test
    fun encodePolygonHasTypePolygon() {
        val ring = listOf(listOf(0.0, 0.0), listOf(1.0, 0.0), listOf(1.0, 1.0))
        val json = GeoJsonCodec.encodePolygon(ring)
        assertTrue(json.contains("\"type\":\"Polygon\""))
        assertTrue(json.contains("\"coordinates\""))
    }

    // decodePolygonRing on empty JSON returns empty list
    @Test
    fun decodePolygonRing_emptyJson() {
        val result = GeoJsonCodec.decodePolygonRing("{}")
        assertTrue(result.isEmpty())
    }

    // ringAreaSquareMeters: 1-degree box at the equator
    // Computed by hand with spherical excess formula:
    //   EARTH_RADIUS_M = 6371008.8, RAD = PI/180
    //   sum = (1-0)*RAD*(2 + sin(0) + sin(0)) + (0-1)*RAD*(2 + sin(0) + sin(1*RAD)) + ...
    //   = 12363718145.18 sq m
    @Test
    fun ringArea_oneDegreeBoxAtEquator() {
        val ring = listOf(
            listOf(0.0, 0.0),
            listOf(1.0, 0.0),
            listOf(1.0, 1.0),
            listOf(0.0, 1.0)
        )
        val area = ringAreaSquareMeters(ring)
        assertNotNull(area)
        assertEquals(12363718145.18, area!!, 1000.0) // within 1 km²
    }

    // ringAreaSquareMeters: tiny 0.001-degree box near origin
    // Computed by hand: ~12364.3459 sq m
    @Test
    fun ringArea_tinyBox() {
        val ring = listOf(
            listOf(0.0, 0.0),
            listOf(0.001, 0.0),
            listOf(0.001, 0.001),
            listOf(0.0, 0.001)
        )
        val area = ringAreaSquareMeters(ring)
        assertNotNull(area)
        assertEquals(12364.3459, area!!, 1.0) // within 1 sq m
    }

    // ringAreaSquareMeters: fewer than 3 points -> null
    @Test
    fun ringArea_fewerThanThreePoints() {
        val ring = listOf(
            listOf(0.0, 0.0),
            listOf(1.0, 0.0)
        )
        assertNull(ringAreaSquareMeters(ring))
    }

    // ringAreaSquareMeters: collinear points -> null
    @Test
    fun ringArea_collinearPoints() {
        val ring = listOf(
            listOf(0.0, 0.0),
            listOf(1.0, 0.0),
            listOf(2.0, 0.0)
        )
        assertNull(ringAreaSquareMeters(ring))
    }

    // ringAreaSquareMeters: closed ring (first == last) works the same
    @Test
    fun ringArea_closedRing() {
        val open = listOf(
            listOf(0.0, 0.0),
            listOf(1.0, 0.0),
            listOf(1.0, 1.0),
            listOf(0.0, 1.0)
        )
        val closed = listOf(
            listOf(0.0, 0.0),
            listOf(1.0, 0.0),
            listOf(1.0, 1.0),
            listOf(0.0, 1.0),
            listOf(0.0, 0.0)
        )
        assertEquals(ringAreaSquareMeters(open), ringAreaSquareMeters(closed))
    }

    private fun assertNotNull(value: Any?) {
        org.junit.Assert.assertNotNull(value)
    }
}
