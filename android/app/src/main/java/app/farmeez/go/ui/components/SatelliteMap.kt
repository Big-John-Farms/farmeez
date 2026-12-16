package app.farmeez.go.ui.components

import android.graphics.drawable.BitmapDrawable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil.imageLoader
import coil.request.ImageRequest
import app.farmeez.go.ui.theme.DarkCardSurface
import app.farmeez.go.ui.theme.FarmGreenPrimary
import app.farmeez.go.ui.theme.TextSecondary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sinh
import kotlin.math.tan

// docs/02 §17 — satellite map (Esri World Imagery, keyless, BUILD_PLAN step 23 keeps the
// Google Maps SDK out of v1): Mercator tile math + Compose Canvas. Tiles load over Coil and
// are cached in memory for the session; offline they simply don't render and the grid
// backdrop remains. Drag/pinch to pan/zoom, tap to place the center (placeMarker).
private const val TILE_URL =
    "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile"
private const val TILE_PX = 256
private const val MIN_ZOOM = 2f
private const val MAX_ZOOM = 19f
private const val HIT_RADIUS_PX = 32

private class PinHit(val lat: Double, val lng: Double, val distanceSq: Double)

data class MapCenter(val lat: Double, val lng: Double)

private class Mercator(zoom: Double) {
    val world: Double = TILE_PX * 2.0.pow(zoom)

    fun xOf(lng: Double): Double = (lng + 180.0) / 360.0 * world

    fun yOf(lat: Double): Double {
        val phi = Math.toRadians(lat)
        return (1.0 - ln(tan(phi) + 1.0 / cos(phi)) / PI) / 2.0 * world
    }

    fun lngOf(x: Double): Double = x / world * 360.0 - 180.0

    fun latOf(y: Double): Double = Math.toDegrees(atan(sinh(PI * (1.0 - 2.0 * y / world))))
}

@Composable
fun SatelliteMap(
    center: MapCenter,
    zoom: Float = 16f,
    pins: List<Pair<Double, Double>> = emptyList(),
    polygon: List<Pair<Double, Double>> = emptyList(),
    polygons: List<List<Pair<Double, Double>>> = emptyList(),
    showMarker: Boolean = true,
    placeMarker: Boolean = false,
    onCenterChanged: ((MapCenter) -> Unit)? = null,
    onPinClick: ((lat: Double, lng: Double) -> Unit)? = null,
    homeCenter: MapCenter? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val imageLoader = context.imageLoader
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    var centerLatLng by remember { mutableStateOf(center) }
    var zoomValue by remember { mutableFloatStateOf(zoom.coerceIn(MIN_ZOOM, MAX_ZOOM)) }

    // Pan/zoom is clamped so the viewport can never leave the world — the map can't be
    // dragged off screen. Clamping happens in Mercator world space, where the world is
    // exactly [0..world] on both axes (Mercator y is 0 at +85.05°N, world at −85.05°S).
    fun clampCenter(lat: Double, lng: Double, zoomValue: Double): MapCenter {
        val m = Mercator(zoomValue)
        val world = m.world
        val halfW = viewport.width / 2.0
        val halfH = viewport.height / 2.0
        val cx = if (world >= viewport.width) {
            m.xOf(lng).coerceIn(halfW, world - halfW)
        } else {
            world / 2.0
        }
        val cy = if (world >= viewport.height) {
            m.yOf(lat).coerceIn(halfH, world - halfH)
        } else {
            world / 2.0
        }
        return MapCenter(m.latOf(cy), m.lngOf(cx))
    }

    LaunchedEffect(center.lat, center.lng) {
        centerLatLng = clampCenter(center.lat, center.lng, zoomValue.toDouble())
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(DarkCardSurface, RoundedCornerShape(12.dp))
            .onSizeChanged { viewport = it }
            .pointerInput(placeMarker, onPinClick, pins) {
                if (placeMarker || onPinClick != null) {
                    detectTapGestures { offset ->
                        val hitPin: PinHit? = onPinClick?.let { _ ->
                            var best: PinHit? = null
                            val m = Mercator(zoomValue.toDouble())
                            val cwx = m.xOf(centerLatLng.lng)
                            val cwy = m.yOf(centerLatLng.lat)
                            for ((lat, lng) in pins) {
                                val p = Offset(
                                    viewport.width / 2f + (m.xOf(lng) - cwx).toFloat(),
                                    viewport.height / 2f + (m.yOf(lat) - cwy).toFloat()
                                )
                                val d = ((offset.x - p.x) * (offset.x - p.x) +
                                    (offset.y - p.y) * (offset.y - p.y)).toDouble()
                                if (best == null || d < best.distanceSq) best = PinHit(lat, lng, d)
                            }
                            best
                        }
                        val hitDist = hitPin?.distanceSq
                        if (hitDist != null && hitDist < HIT_RADIUS_PX * HIT_RADIUS_PX) {
                            onPinClick?.invoke(hitPin.lat, hitPin.lng)
                        } else if (placeMarker) {
                            val m = Mercator(zoomValue.toDouble())
                            val cwx = m.xOf(centerLatLng.lng)
                            val cwy = m.yOf(centerLatLng.lat)
                            val wx = cwx + (offset.x - viewport.width / 2f)
                            val wy = cwy + (offset.y - viewport.height / 2f)
                            val next = clampCenter(m.latOf(wy), m.lngOf(wx), zoomValue.toDouble())
                            centerLatLng = next
                            onCenterChanged?.invoke(next)
                        }
                    }
                }
            }
            .pointerInput(Unit) {
                detectTransformGestures { centroid, pan, zoomChange, _ ->
                    val oldZoom = zoomValue.toDouble()
                    val newZoom = (oldZoom + Math.log(zoomChange.toDouble()) / Math.log(2.0))
                        .coerceIn(MIN_ZOOM.toDouble(), MAX_ZOOM.toDouble())
                    val ratio = 2.0.pow(newZoom - oldZoom)
                    val mOld = Mercator(oldZoom)
                    val mNew = Mercator(newZoom)
                    val cwx = mOld.xOf(centerLatLng.lng)
                    val cwy = mOld.yOf(centerLatLng.lat)
                    // World point that was under the gesture centroid (old frame):
                    val wx = cwx + (centroid.x - viewport.width / 2f)
                    val wy = cwy + (centroid.y - viewport.height / 2f)
                    // After zoom(ratio) + drag(pan) it sits under the moved centroid:
                    val nwx = wx * ratio - (centroid.x + pan.x - viewport.width / 2f)
                    val nwy = wy * ratio - (centroid.y + pan.y - viewport.height / 2f)
                    zoomValue = newZoom.toFloat()
                    centerLatLng = clampCenter(
                        mNew.latOf(nwy), mNew.lngOf(nwx), newZoom
                    )
                }
            }
    ) {
        TileGrid(
            centerLatLng = centerLatLng,
            zoomValue = zoomValue,
            viewport = viewport,
            imageLoader = imageLoader,
            modifier = Modifier.fillMaxSize()
        )
        MapOverlay(
            center = centerLatLng,
            zoom = zoomValue,
            viewport = viewport,
            pins = pins,
            polygons = if (polygon.size >= 3) listOf(polygon) else polygons,
            showMarker = showMarker,
            modifier = Modifier.fillMaxSize()
        )
        Column(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(8.dp),
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)
        ) {
            if (homeCenter != null) {
                FilledTonalIconButton(
                    onClick = { centerLatLng = homeCenter },
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(Icons.Rounded.CenterFocusStrong, contentDescription = "recenter")
                }
            }
            FilledTonalIconButton(
                onClick = { zoomValue = (zoomValue + 1f).coerceAtMost(MAX_ZOOM) },
                modifier = Modifier.size(40.dp)
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "zoom in")
            }
            FilledTonalIconButton(
                onClick = { zoomValue = (zoomValue - 1f).coerceAtLeast(MIN_ZOOM) },
                modifier = Modifier.size(40.dp)
            ) {
                Icon(Icons.Rounded.Remove, contentDescription = "zoom out")
            }
        }
    }
}

@Composable
private fun TileGrid(
    centerLatLng: MapCenter,
    zoomValue: Float,
    viewport: IntSize,
    imageLoader: coil.ImageLoader,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    // Bitmaps are converted to ImageBitmap once and reused every frame — no per-frame
    // allocation. Loading happens only when the visible tile window changes (a drag frame
    // that stays inside the same tiles just re-draws the cache, which is cheap).
    val tileCache = remember { LinkedHashMap<String, ImageBitmap>() }
    // The cache is a plain map; this version counter is the Compose state that pushes
    // newly loaded tiles into the draw phase (the Canvas reads it to stay invalidated).
    var tilesVersion by remember { mutableIntStateOf(0) }
    val viewportWidth = viewport.width
    val viewportHeight = viewport.height

    // Keyed on the live state (centerLatLng/zoomValue from SatelliteMap), so zoom buttons,
    // pan and external center changes all recompute the window. Cached tiles are skipped,
    // so a drag frame that stays inside the same tiles only does cheap map lookups.
    // Loads happen in a composition-scoped scope NOT tied to the effect keys: a continuous
    // drag restarts the window-recompute LaunchedEffect every frame, which used to cancel
    // in-flight tile downloads before they could finish (only the final resting position
    // ever loaded). Cache lookups dedup duplicate launches.
    val loadScope = rememberCoroutineScope()
    LaunchedEffect(viewportWidth, viewportHeight, zoomValue, centerLatLng.lat, centerLatLng.lng) {
        if (viewport == IntSize.Zero) return@LaunchedEffect
        // Tiles exist at integer zooms only. Fetch floor(zoom) tiles and scale them by
        // 2^(zoom − z) so fractional pinch-zoom renders at the right size instead of
        // mixing world math with unscaled 256px blits (gaps/overlaps during pinch).
        val z = kotlin.math.floor(zoomValue).toInt().coerceIn(MIN_ZOOM.toInt(), MAX_ZOOM.toInt())
        val scale = 2.0.pow(zoomValue.toDouble() - z)
        val tileSize = TILE_PX * scale
        val m = Mercator(zoomValue.toDouble())
        val cwx = m.xOf(centerLatLng.lng)
        val cwy = m.yOf(centerLatLng.lat)
        val tx0 = Math.floor((cwx - viewportWidth / 2f) / tileSize).toInt() - 1
        val tx1 = Math.ceil((cwx + viewportWidth / 2f) / tileSize).toInt() + 1
        val ty0 = Math.floor((cwy - viewportHeight / 2f) / tileSize).toInt() - 1
        val ty1 = Math.ceil((cwy + viewportHeight / 2f) / tileSize).toInt() + 1
        val maxTile = (1 shl z) - 1
        // Load missing tiles concurrently off the main thread; each finished tile bumps
        // tilesVersion so the Canvas repaints progressively instead of blocking on every
        // single network round-trip (which froze the UI for many seconds).
        for (ty in ty0..ty1) {
            for (tx in tx0..tx1) {
                if (ty < 0 || ty > maxTile) continue // Mercator poles have no tiles
                val wrappedTx = ((tx % (maxTile + 1)) + (maxTile + 1)) % (maxTile + 1)
                val key = "$z/$wrappedTx/$ty"
                if (tileCache.containsKey(key)) continue
                val request = ImageRequest.Builder(context)
                    .data("$TILE_URL/$z/$ty/$wrappedTx")
                    .allowHardware(false)
                    .build()
                loadScope.launch(Dispatchers.IO) {
                    if (tileCache.containsKey(key)) return@launch
                    val drawable = runCatching { imageLoader.execute(request).drawable }.getOrNull()
                    if (drawable is BitmapDrawable) {
                        val bitmap = drawable.bitmap
                        if (bitmap != null && !bitmap.isRecycled) {
                            synchronized(tileCache) {
                                tileCache[key] = bitmap.asImageBitmap()
                                // Bound the cache: evict oldest entries (insertion order) so a
                                // long drag can't grow it unboundedly without nuking the just
                                // loaded window (a full clear left the map half-filled).
                                while (tileCache.size > MAX_CACHED_TILES) {
                                    tileCache.entries.iterator().run { next(); remove() }
                                }
                            }
                            tilesVersion++
                        }
                    }
                }
            }
        }
    }

    Canvas(modifier) {
        if (viewport == IntSize.Zero) return@Canvas
        val v = tilesVersion
        val z = kotlin.math.floor(zoomValue).toInt().coerceIn(MIN_ZOOM.toInt(), MAX_ZOOM.toInt())
        val scale = 2.0.pow(zoomValue.toDouble() - z)
        val tileSize = TILE_PX * scale
        val m = Mercator(zoomValue.toDouble())
        val cwx = m.xOf(centerLatLng.lng)
        val cwy = m.yOf(centerLatLng.lat)
        // Defensive copy: tiles arrive from IO coroutines mid-draw, and iterating a
        // mutating LinkedHashMap would throw ConcurrentModificationException.
        val cache = synchronized(tileCache) { LinkedHashMap(tileCache) }
        cache.forEach { (key, bitmap) ->
            val parts = key.split('/')
            if (parts.size == 3 && parts[0].toInt() == z) {
                drawImage(
                    image = bitmap,
                    dstOffset = IntOffset(
                        (viewportWidth / 2f + (parts[1].toInt().toDouble() * tileSize - cwx).toFloat()).toInt(),
                        (viewportHeight / 2f + (parts[2].toInt().toDouble() * tileSize - cwy).toFloat()).toInt()
                    ),
                    // +1px overlap hides sampling seams between scaled adjacent tiles.
                    dstSize = IntSize((tileSize).toInt() + 1, (tileSize).toInt() + 1)
                )
            }
        }
    }
}

private const val MAX_CACHED_TILES = 96

@Composable
private fun MapOverlay(
    center: MapCenter,
    zoom: Float,
    viewport: IntSize,
    pins: List<Pair<Double, Double>>,
    polygons: List<List<Pair<Double, Double>>>,
    showMarker: Boolean,
    modifier: Modifier = Modifier
) {
    Canvas(modifier) {
        val m = Mercator(zoom.toDouble())
        val cwx = m.xOf(center.lng)
        val cwy = m.yOf(center.lat)
        fun sx(wx: Double): Float = (viewport.width / 2f + (wx - cwx)).toFloat()
        fun sy(wy: Double): Float = (viewport.height / 2f + (wy - cwy)).toFloat()

        // Grid backdrop — visible until/unless satellite tiles arrive (offline fallback).
        val grid = TextSecondary.copy(alpha = 0.15f)
        for (i in 1..4) {
            val x = size.width * i / 5f
            val y = size.height * i / 5f
            drawLine(grid, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
            drawLine(grid, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
        }

        polygons.forEach { polygon ->
            if (polygon.size >= 3) {
                val path = Path()
                polygon.forEachIndexed { i, (lat, lng) ->
                    val p = Offset(sx(m.xOf(lng)), sy(m.yOf(lat)))
                    if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
                }
                path.close()
                drawPath(path, FarmGreenPrimary.copy(alpha = 0.20f))
                drawPath(path, FarmGreenPrimary, style = Stroke(width = 2f))
            }
        }

        pins.forEach { (lat, lng) ->
            val p = Offset(sx(m.xOf(lng)), sy(m.yOf(lat)))
            drawCircle(FarmGreenPrimary, radius = 10f, center = p)
            drawCircle(Color.White, radius = 4f, center = p)
        }

        if (showMarker) {
            val p = Offset(viewport.width / 2f, viewport.height / 2f)
            drawCircle(FarmGreenPrimary.copy(alpha = 0.25f), radius = 26f, center = p, style = Stroke(width = 2f))
            drawCircle(FarmGreenPrimary, radius = 16f, center = p)
            drawCircle(Color.White, radius = 6f, center = p)
        }
    }
}