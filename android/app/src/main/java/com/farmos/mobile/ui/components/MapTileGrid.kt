package com.farmos.mobile.ui.components

import java.util.Locale
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sinh
import kotlin.math.tan

/**
 * Map views. DATA_SOURCES.md in the Hub repo: no external tile provider is used, because
 * none of the checked ones allows a sold, offline product. The farm's own drawing (fields,
 * pins, farm location) on a plain background is the whole map, so no layer has a tile URL.
 * The enum stays so saved screens and the drawing code keep one shape.
 */
enum class MapLayer(val tileUrl: String?) {
    MAP(null),
    SATELLITE(null)
}

data class MapCenter(val lat: Double, val lng: Double)

internal const val TILE_PX = 256
internal const val MIN_ZOOM = 2
internal const val MAX_ZOOM = 19
internal const val MAX_CACHED_TILES = 300

/** Last-resort fallback when neither fields nor a saved farm location exist. */
internal val DEFAULT_MAP_CENTER = MapCenter(15.8700, 100.9925)

internal class Mercator(zoom: Double) {
    val world: Double = TILE_PX * 2.0.pow(zoom)

    fun xOf(lng: Double): Double = (lng + 180.0) / 360.0 * world

    fun yOf(lat: Double): Double {
        val phi = Math.toRadians(lat)
        return (1.0 - ln(tan(phi) + 1.0 / cos(phi)) / PI) / 2.0 * world
    }

    fun lngOf(x: Double): Double = x / world * 360.0 - 180.0

    fun latOf(y: Double): Double = Math.toDegrees(atan(sinh(PI * (1.0 - 2.0 * y / world))))
}

internal data class TileKey(val layer: MapLayer, val z: Int, val x: Int, val y: Int)

/**
 * Visible tiles at the integer zoom floor(zoomValue), ordered center-out, plus the
 * surrounding +1 ring (loaded only when idle and the visible tiles are done).
 */
internal data class TileWindow(
    val z: Int,
    val scale: Double,
    val tileSize: Double,
    val centerWorldX: Double,
    val centerWorldY: Double,
    val visible: List<TileKey>,
    val ring: List<TileKey>
)

internal fun tileWindow(
    center: MapCenter,
    zoomValue: Float,
    viewportWidth: Int,
    viewportHeight: Int,
    layer: MapLayer
): TileWindow? {
    if (viewportWidth <= 0 || viewportHeight <= 0) return null
    val zoomClamped = zoomValue.coerceIn(MIN_ZOOM.toFloat(), MAX_ZOOM.toFloat())
    val z = floor(zoomClamped.toDouble()).toInt().coerceIn(MIN_ZOOM, MAX_ZOOM)
    val scale = 2.0.pow(zoomClamped.toDouble() - z)
    val tileSize = TILE_PX * scale
    val m = Mercator(zoomClamped.toDouble())
    val cwx = m.xOf(center.lng)
    val cwy = m.yOf(center.lat)
    val n = 1 shl z
    val maxTile = n - 1
    val tx0 = floor((cwx - viewportWidth / 2.0) / tileSize).toInt()
    val tx1 = floor((cwx + viewportWidth / 2.0) / tileSize).toInt()
    val ty0 = floor((cwy - viewportHeight / 2.0) / tileSize).toInt()
    val ty1 = floor((cwy + viewportHeight / 2.0) / tileSize).toInt()
    val centerTileX = cwx / tileSize
    val centerTileY = cwy / tileSize

    fun wrapX(tx: Int): Int = ((tx % n) + n) % n

    val visibleSeen = LinkedHashSet<TileKey>()
    for (ty in ty0..ty1) {
        if (ty < 0 || ty > maxTile) continue
        for (tx in tx0..tx1) {
            visibleSeen.add(TileKey(layer, z, wrapX(tx), ty))
        }
    }
    // Center-out ordering: tiles whose centers are closest to the view center first, so
    // OkHttp's 5-per-host slots serve what is on screen before edge tiles.
    val visible = visibleSeen.sortedBy { key ->
        val dx = (key.x + 0.5) - centerTileX.mod(n.toDouble())
        val dy = (key.y + 0.5) - centerTileY
        dx * dx + dy * dy
    }

    val ringSeen = LinkedHashSet<TileKey>()
    for (ty in (ty0 - 1)..(ty1 + 1)) {
        if (ty < 0 || ty > maxTile) continue
        for (tx in (tx0 - 1)..(tx1 + 1)) {
            val key = TileKey(layer, z, wrapX(tx), ty)
            if (key !in visibleSeen) ringSeen.add(key)
        }
    }
    val ring = ringSeen.sortedBy { key ->
        val dx = (key.x + 0.5) - centerTileX.mod(n.toDouble())
        val dy = (key.y + 0.5) - centerTileY
        dx * dx + dy * dy
    }
    return TileWindow(
        z = z,
        scale = scale,
        tileSize = tileSize,
        centerWorldX = cwx,
        centerWorldY = cwy,
        visible = visible,
        ring = ring
    )
}

/**
 * Pure in-flight / failure tracking for tile loads. Dedups launches (never starts a key
 * that is already in flight), caps automatic retries per failed key, and reports which
 * in-flight keys fall outside the new visible window so their jobs can be cancelled.
 */
internal class TileLoadTracker(private val maxAttempts: Int = 2) {
    private val inFlight = LinkedHashSet<TileKey>()
    private val failures = HashMap<TileKey, Int>()

    @Synchronized
    fun tryStart(key: TileKey): Boolean {
        if (key in inFlight) return false
        if ((failures[key] ?: 0) >= maxAttempts) return false
        inFlight.add(key)
        return true
    }

    @Synchronized
    fun isInFlight(key: TileKey): Boolean = key in inFlight

    @Synchronized
    fun finish(key: TileKey, success: Boolean) {
        inFlight.remove(key)
        if (success) {
            failures.remove(key)
        } else {
            failures[key] = (failures[key] ?: 0) + 1
        }
    }

    @Synchronized
    fun cancel(key: TileKey) {
        inFlight.remove(key)
    }

    /** In-flight keys no longer in the visible window; the caller cancels those jobs. */
    @Synchronized
    fun stale(visible: Set<TileKey>): List<TileKey> = inFlight.filter { it !in visible }

    /** Forget failure counters for keys that left the window so a revisit can retry. */
    @Synchronized
    fun retainWindow(keep: Set<TileKey>) {
        failures.keys.retainAll(keep)
    }

    @Synchronized
    fun failureCount(key: TileKey): Int = failures[key] ?: 0
}

/** Access-order LRU tile cache; never evicts keys in [protectedKeys] (current window). */
internal class TileLruCache<V>(private val maxEntries: Int = MAX_CACHED_TILES) {
    private val map = LinkedHashMap<TileKey, V>(64, 0.75f, true)

    @Synchronized
    fun get(key: TileKey): V? = map[key]

    @Synchronized
    fun contains(key: TileKey): Boolean = map.containsKey(key)

    @Synchronized
    fun put(key: TileKey, value: V, protectedKeys: Set<TileKey>) {
        map[key] = value
        if (map.size > maxEntries) {
            val iterator = map.entries.iterator()
            while (map.size > maxEntries && iterator.hasNext()) {
                val entry = iterator.next()
                if (entry.key !in protectedKeys) iterator.remove()
            }
        }
    }

    /**
     * Temporary placeholder for a missing target tile: the nearest cached higher-zoom
     * tile (preferring the closest zoom level, then closest position). Iterates the map
     * under the cache lock without copying it.
     */
    @Synchronized
    fun nearestHigherPlaceholder(layer: MapLayer, z: Int, tx: Int, ty: Int, maxDelta: Int = 4): V? {
        var best: V? = null
        var bestScore = Double.MAX_VALUE
        for ((key, value) in map) {
            if (key.layer != layer || key.z <= z || key.z > z + maxDelta) continue
            val delta = key.z - z
            val scale = 1 shl delta
            val cx = (tx + 0.5) * scale
            val cy = (ty + 0.5) * scale
            val dx = (key.x + 0.5) - cx
            val dy = (key.y + 0.5) - cy
            val score = delta * 1_000_000.0 + dx * dx + dy * dy
            if (score < bestScore) {
                bestScore = score
                best = value
            }
        }
        return best
    }

    @Synchronized
    fun keys(): Set<TileKey> = map.keys.toSet()

    @Synchronized
    fun size(): Int = map.size
}

/**
 * Parses a pasted "lat, lng" pair such as "13.756331, 100.501765". Also accepts a space
 * separator or surrounding parentheses. Rejects out-of-range or non-finite input.
 */
internal fun parseLatLng(input: String): MapCenter? {
    val cleaned = input.trim().trim('(', ')').trim()
    if (cleaned.isEmpty()) return null
    val parts = if (cleaned.contains(',')) cleaned.split(',') else cleaned.split(Regex("\\s+"))
    if (parts.size != 2) return null
    val lat = parts[0].trim().toDoubleOrNull() ?: return null
    val lng = parts[1].trim().toDoubleOrNull() ?: return null
    if (!lat.isFinite() || !lng.isFinite()) return null
    if (lat < -85.05112878 || lat > 85.05112878) return null
    if (lng < -180.0 || lng > 180.0) return null
    return MapCenter(lat, lng)
}

internal fun formatLatLng(lat: Double, lng: Double): String =
    String.format(Locale.US, "%.6f, %.6f", lat, lng)
