package com.farmos.mobile.utils

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GeoJsonCodecTest {

    @Test
    fun encodePolygon_producesPolygonGeometryWithClosedRing() {
        val ring = listOf(
            listOf(100.0, 14.0),
            listOf(100.01, 14.0),
            listOf(100.01, 14.01),
            listOf(100.0, 14.0)
        )
        val json = GeoJsonCodec.encodePolygon(ring)

        assertTrue(json.contains("\"type\":\"Polygon\""))
        assertTrue(json.contains("\"coordinates\""))
        assertTrue(
            json.contains("[[100.0,14.0],[100.01,14.0],[100.01,14.01],[100.0,14.0]]")
        )
    }

    @Test
    fun decodePolygonRing_returnsExteriorRing() {
        val json = GeoJsonCodec.encodePolygon(
            listOf(
                listOf(99.5, 13.5),
                listOf(99.6, 13.5),
                listOf(99.6, 13.6),
                listOf(99.5, 13.5)
            )
        )
        val ring = GeoJsonCodec.decodePolygonRing(json)

        assertEquals(4, ring.size)
        assertEquals(listOf(99.5, 13.5), ring.first())
        assertEquals(listOf(99.5, 13.5), ring.last())
    }

    @Test
    fun decodePolygonRing_isSafeOnGarbage() {
        assertTrue(GeoJsonCodec.decodePolygonRing("not json").isEmpty())
        assertTrue(GeoJsonCodec.decodePolygonRing("").isEmpty())
        assertTrue(GeoJsonCodec.decodePolygonRing("""{"type":"Point","coordinates":[1.0,2.0]}""").isEmpty())
        assertTrue(GeoJsonCodec.decodePolygonRing("""{"type":"Polygon","coordinates":[]}""").isEmpty())
    }

    @Test
    fun decodePolygonRing_ignoresUnknownKeysAndHoles() {
        // A Polygon with an interior ring: only the exterior (first) ring is returned.
        val json = """
            {
              "type": "Polygon",
              "bbox": [99.0, 13.0, 100.0, 14.0],
              "coordinates": [
                [[99.0,13.0],[99.5,13.0],[99.5,13.5],[99.0,13.0]],
                [[99.2,13.2],[99.3,13.2],[99.3,13.3],[99.2,13.2]]
              ]
            }
        """.trimIndent()
        val ring = GeoJsonCodec.decodePolygonRing(json)

        assertEquals(4, ring.size)
        assertEquals(listOf(99.0, 13.0), ring.first())
    }

    @Test
    fun encodeDecode_roundTrips() {
        val ring = listOf(
            listOf(98.98, 18.79),
            listOf(98.99, 18.80),
            listOf(98.98, 18.81),
            listOf(98.98, 18.79)
        )
        val decoded = GeoJsonCodec.decodePolygonRing(GeoJsonCodec.encodePolygon(ring))
        assertEquals(ring, decoded)
    }

    private val square = listOf(
        listOf(100.5, 15.0), listOf(100.501, 15.0), listOf(100.501, 15.001), listOf(100.5, 15.001)
    )
    private val triangle = listOf(listOf(100.5, 15.0), listOf(100.502, 15.0), listOf(100.5, 15.001))

    private fun close(actual: Double?, expected: Double) {
        assertTrue("expected a number, got $actual", actual != null)
        assertTrue("$actual vs $expected", abs(actual!! - expected) <= expected * 0.001)
    }

    @Test
    fun ringArea_matchesTheKnownVectors() {
        close(ringAreaSquareMeters(square), 11943.0)
        close(ringAreaSquareMeters(triangle), 11943.0)
    }

    @Test
    fun ringArea_closesAnOpenRingAndIgnoresDirection() {
        val open = square.take(3)
        assertEquals(ringAreaSquareMeters(open), ringAreaSquareMeters(open + listOf(open.first())))
        close(ringAreaSquareMeters(square.reversed()), ringAreaSquareMeters(square)!!)
    }

    @Test
    fun ringArea_isNullWhenItCannotBeHonest() {
        assertNull(ringAreaSquareMeters(listOf(listOf(100.5, 15.0), listOf(100.51, 15.0))))
        assertNull(ringAreaSquareMeters(listOf(listOf(100.5, 15.0), listOf(100.51, 15.0), listOf(100.52, 15.0))))
        assertNull(ringAreaSquareMeters(listOf(listOf(0.0, 0.0), listOf(1.0, 1.0), listOf(1.0, 0.0), listOf(0.0, 1.0))))
        assertNull(ringAreaSquareMeters(emptyList()))
    }
}
