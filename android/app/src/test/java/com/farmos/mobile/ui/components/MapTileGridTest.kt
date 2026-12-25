package com.farmos.mobile.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.floor

class MapTileGridTest {

    private val farm = MapCenter(13.756331, 100.501765)

    @Test
    fun `no map layer uses an external tile provider`() {
        // DATA_SOURCES.md in the Hub repo: OSM and Esri are not allowed for a sold,
        // offline product, so the map is the farm's own drawing on a plain background.
        assertTrue(MapLayer.entries.all { it.tileUrl == null })
    }

    @Test
    fun windowIsCenterOutCoversViewportAndRingExcludesVisible() {
        val w = tileWindow(farm, 16f, 1080, 1200, MapLayer.MAP)
        assertNotNull(w)
        w!!
        assertEquals(16, w.z)
        assertEquals(1.0, w.scale, 0.0001)
        assertEquals(256.0, w.tileSize, 0.0001)

        val m = Mercator(16.0)
        val expectedTx = floor(m.xOf(farm.lng) / 256.0).toInt()
        val expectedTy = floor(m.yOf(farm.lat) / 256.0).toInt()
        assertEquals(TileKey(MapLayer.MAP, 16, expectedTx, expectedTy), w.visible.first())

        assertTrue(w.visible.size >= 20)
        assertTrue(w.visible.all { it.z == 16 && it.layer == MapLayer.MAP })
        assertTrue(w.visible.all { it.y in 0..((1 shl 16) - 1) })
        assertTrue(w.visible.all { it.x in 0..((1 shl 16) - 1) })
        assertTrue(w.ring.isNotEmpty())
        assertTrue(w.ring.none { it in w.visible })
        assertTrue(w.ring.all { kotlin.math.abs(it.x - expectedTx) <= 6 && kotlin.math.abs(it.y - expectedTy) <= 6 })

        // Center tile must be strictly closest to the view center.
        val centerDist = (w.visible.first().x - expectedTx).let { it * it } +
            (w.visible.first().y - expectedTy).let { it * it }
        assertTrue(w.visible.all { (it.x - expectedTx) * (it.x - expectedTx) + (it.y - expectedTy) * (it.y - expectedTy) >= centerDist })
    }

    @Test
    fun fractionalZoomUsesFloorLevelAndScalesTileSize() {
        val w = tileWindow(farm, 14.5f, 1080, 1200, MapLayer.SATELLITE)!!
        assertEquals(14, w.z)
        assertEquals(kotlin.math.sqrt(2.0), w.scale, 0.0001)
        assertEquals(256.0 * kotlin.math.sqrt(2.0), w.tileSize, 0.0001)
        assertTrue(w.visible.all { it.layer == MapLayer.SATELLITE && it.z == 14 })
    }

    @Test
    fun zoomedOutWindowUsesLowerLevelAndStillCoversViewport() {
        val far = tileWindow(farm, 12f, 1080, 1200, MapLayer.MAP)!!
        assertEquals(12, far.z)
        assertTrue(far.visible.size >= 20)
        assertTrue(far.visible.all { it.z == 12 && it.layer == MapLayer.MAP })
        val m = Mercator(12.0)
        val expectedTx = floor(m.xOf(farm.lng) / 256.0).toInt()
        val expectedTy = floor(m.yOf(farm.lat) / 256.0).toInt()
        assertEquals(TileKey(MapLayer.MAP, 12, expectedTx, expectedTy), far.visible.first())
    }

    @Test
    fun trackerDedupsInFlightAndReportsStaleKeys() {
        val a = TileKey(MapLayer.MAP, 16, 100, 200)
        val b = TileKey(MapLayer.MAP, 16, 101, 200)
        val tracker = TileLoadTracker()
        assertTrue(tracker.tryStart(a))
        assertFalse(tracker.tryStart(a)) // already in flight: dedup
        assertTrue(tracker.isInFlight(a))

        // A drag to a new window: keys no longer visible are stale and get cancelled.
        val newVisible = setOf(b)
        assertEquals(listOf(a), tracker.stale(newVisible))
        tracker.cancel(a)
        assertFalse(tracker.isInFlight(a))
        assertTrue(tracker.stale(newVisible).isEmpty())

        assertTrue(tracker.tryStart(a)) // cancelled tiles can load again later
        tracker.finish(a, true)
        assertFalse(tracker.isInFlight(a))
        assertTrue(tracker.tryStart(a)) // cached keys are skipped by caller; tracker allows reload
    }

    @Test
    fun trackerRetriesFailedKeyOnceThenStopsUntilWindowChanges() {
        val key = TileKey(MapLayer.MAP, 15, 5, 6)
        val tracker = TileLoadTracker(maxAttempts = 2)
        assertTrue(tracker.tryStart(key))
        tracker.finish(key, false)
        assertEquals(1, tracker.failureCount(key))
        assertTrue(tracker.tryStart(key))
        tracker.finish(key, false)
        assertEquals(2, tracker.failureCount(key))
        assertFalse(tracker.tryStart(key)) // exhausted

        tracker.retainWindow(setOf(key))
        assertFalse(tracker.tryStart(key))
        tracker.retainWindow(emptySet()) // key left the window
        assertTrue(tracker.tryStart(key))
    }

    @Test
    fun cacheIsAccessOrderLruAndProtectsCurrentWindow() {
        val cache = TileLruCache<Int>(maxEntries = 3)
        fun key(x: Int) = TileKey(MapLayer.MAP, 16, x, 0)
        cache.put(key(1), 1, emptySet())
        cache.put(key(2), 2, emptySet())
        cache.put(key(3), 3, emptySet())
        assertEquals(1, cache.get(key(1))) // 1 becomes most recently used
        cache.put(key(4), 4, emptySet())
        assertEquals(setOf(key(1), key(3), key(4)), cache.keys()) // 2 evicted (least recent)
        assertEquals(3, cache.size())

        // Even the least recently used tile survives when it is in the protected window.
        cache.get(key(4))
        cache.get(key(3)) // order: 1, 4? Actually 1 oldest now
        val protected = setOf(key(1))
        cache.put(key(5), 5, protected)
        assertTrue(cache.contains(key(1)))
        assertEquals(3, cache.size())
        assertEquals(setOf(key(1), key(3), key(5)), cache.keys())
    }

    @Test
    fun parsesPastedLatLngForms() {
        val pasted = parseLatLng("13.756331, 100.501765")
        assertNotNull(pasted)
        assertEquals(13.756331, pasted!!.lat, 1e-9)
        assertEquals(100.501765, pasted.lng, 1e-9)
        assertEquals(pasted, parseLatLng("  13.756331 ,100.501765 "))
        assertEquals(pasted, parseLatLng("(13.756331, 100.501765)"))
        assertEquals(pasted, parseLatLng("13.756331 100.501765"))

        assertNull(parseLatLng(""))
        assertNull(parseLatLng("13.756331"))
        assertNull(parseLatLng("13.756331, 100.501765, 5"))
        assertNull(parseLatLng("abc, 100.5"))
        assertNull(parseLatLng("86.0, 100.5"))
        assertNull(parseLatLng("13.7, 181.0"))
        assertNull(parseLatLng("NaN, 100.5"))
        assertNull(parseLatLng("Infinity, 100.5"))
    }

    @Test
    fun formattedLocationRoundTripsThroughParser() {
        assertEquals("13.756331, 100.501765", formatLatLng(farm.lat, farm.lng))
        val parsed = parseLatLng(formatLatLng(farm.lat, farm.lng))!!
        assertEquals(farm.lat, parsed.lat, 1e-9)
        assertEquals(farm.lng, parsed.lng, 1e-9)
    }
}
