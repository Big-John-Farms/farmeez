package com.farmos.mobile.ui.components
import com.farmos.mobile.ui.theme.LocalFarmeezColors
import androidx.compose.material3.MaterialTheme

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
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.pow
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds

// docs/02 §17 — satellite map (Esri World Imagery, keyless, BUILD_PLAN step 23 keeps the
// Google Maps SDK out of v1): Mercator tile math + Compose Canvas. Tiles load over Coil and
// are cached in memory for the session; offline they simply don't render and the grid
// backdrop remains. Drag/pinch to pan/zoom, tap to place the center (placeMarker).
private const val HIT_RADIUS_PX = 32
private const val IDLE_DELAY_MS = 350L

private class PinHit(val lat: Double, val lng: Double, val distanceSq: Double)

@Composable
fun SatelliteMap(
    center: MapCenter,
    zoom: Float = 16f,
    pins: List<Pair<Double, Double>> = emptyList(),
    polygon: List<Pair<Double, Double>> = emptyList(),
    polygons: List<List<Pair<Double, Double>>> = emptyList(),
    showMarker: Boolean = true,
    placeMarker: Boolean = false,
    farmCenter: MapCenter? = null,
    onCenterChanged: ((MapCenter) -> Unit)? = null,
    onViewChanged: ((MapCenter) -> Unit)? = null,
    onPinClick: ((lat: Double, lng: Double) -> Unit)? = null,
    homeCenter: MapCenter? = null,
    layer: MapLayer = MapLayer.MAP,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val imageLoader = context.imageLoader
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    var centerLatLng by remember { mutableStateOf(center) }
    var zoomValue by remember { mutableFloatStateOf(zoom.coerceIn(MIN_ZOOM.toFloat(), MAX_ZOOM.toFloat())) }
    var interactionTick by remember { mutableIntStateOf(0) }

    // Pan/zoom is clamped so the viewport can never leave the world — the map can't be
    // dragged off screen. Clamping happens in Mercator world space, where the world is
    // exactly [0..world] on both axes (Mercator y is 0 at +85.05°N, world at −85.05°S).
    fun clampCenter(lat: Double, lng: Double, z: Double): MapCenter {
        val m = Mercator(z)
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
        interactionTick++
    }

    // Parent zoom can arrive/change after first composition (e.g. saved farm location
    // loaded from settings -> open at zoom 16); adopt it without fighting manual zoom.
    LaunchedEffect(zoom) {
        zoomValue = zoom.coerceIn(MIN_ZOOM.toFloat(), MAX_ZOOM.toFloat())
        interactionTick++
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(12.dp))
            .clipToBounds()
            .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(12.dp))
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
                            interactionTick++
                            onCenterChanged?.invoke(next)
                            onViewChanged?.invoke(next)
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
                    val next = clampCenter(mNew.latOf(nwy), mNew.lngOf(nwx), newZoom)
                    centerLatLng = next
                    interactionTick++
                    onViewChanged?.invoke(next)
                }
            }
    ) {
        TileGrid(
            centerLatLng = centerLatLng,
            zoomValue = zoomValue,
            viewport = viewport,
            imageLoader = imageLoader,
            layer = layer,
            interactionTick = interactionTick,
            modifier = Modifier.fillMaxSize()
        )
        MapOverlay(
            center = centerLatLng,
            zoom = zoomValue,
            viewport = viewport,
            pins = pins,
            polygons = if (polygon.size >= 3) listOf(polygon) else polygons,
            showMarker = showMarker,
            farmCenter = farmCenter,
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
                    onClick = {
                        val next = clampCenter(homeCenter.lat, homeCenter.lng, zoomValue.toDouble())
                        centerLatLng = next
                        interactionTick++
                        onViewChanged?.invoke(next)
                    },
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(Icons.Rounded.CenterFocusStrong, contentDescription = "recenter")
                }
            }
            FilledTonalIconButton(
                onClick = {
                    zoomValue = (zoomValue + 1f).coerceAtMost(MAX_ZOOM.toFloat())
                    interactionTick++
                },
                modifier = Modifier.size(40.dp)
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "zoom in")
            }
            FilledTonalIconButton(
                onClick = {
                    zoomValue = (zoomValue - 1f).coerceAtLeast(MIN_ZOOM.toFloat())
                    interactionTick++
                },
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
    layer: MapLayer,
    interactionTick: Int,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    // Access-order LRU (~300 tiles) that never evicts tiles in the current visible window.
    // ImageBitmaps are converted once and reused every frame; Canvas iterates the visible
    // tile range and looks keys up directly (no per-frame copy, no string parsing).
    val cache = remember { TileLruCache<ImageBitmap>(MAX_CACHED_TILES) }
    val tracker = remember { TileLoadTracker() }
    val jobs = remember { HashMap<TileKey, Job>() }
    val levelKeys = remember { HashMap<Pair<MapLayer, Int>, MutableSet<TileKey>>() }
    val protectedWindow = remember { AtomicReference<Set<TileKey>>(emptySet()) }
    var tilesVersion by remember { mutableIntStateOf(0) }
    val loadScope = rememberCoroutineScope()

    val window = remember(centerLatLng, zoomValue, viewport, layer) {
        tileWindow(centerLatLng, zoomValue, viewport.width, viewport.height, layer)
    }
    var isIdle by remember { mutableStateOf(true) }
    LaunchedEffect(interactionTick) {
        if (interactionTick > 0) {
            isIdle = false
            delay(IDLE_DELAY_MS)
            isIdle = true
        }
    }

    fun launchTile(key: TileKey) {
        // DATA_SOURCES.md: no external tile provider. Nothing is fetched; the farm drawing
        // and pins still render over the plain background.
        val tileUrl = key.layer.tileUrl ?: return
        if (cache.contains(key)) return
        if (!tracker.tryStart(key)) return
        val request = ImageRequest.Builder(context)
            .data("$tileUrl/${key.z}/${key.y}/${key.x}")
            .allowHardware(false)
            .build()
        lateinit var job: Job
        job = loadScope.launch(Dispatchers.IO, start = CoroutineStart.LAZY) {
            var success = false
            try {
                val drawable = try {
                    imageLoader.execute(request).drawable
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    timber.log.Timber.w(t, "map tile failed: %s", key)
                    null
                }
                if (drawable is BitmapDrawable) {
                    val bitmap = drawable.bitmap
                    if (bitmap != null && !bitmap.isRecycled) {
                        cache.put(key, bitmap.asImageBitmap(), protectedWindow.get())
                        success = true
                    }
                }
            } finally {
                withContext(NonCancellable + Dispatchers.Main.immediate) {
                    if (jobs[key] === job) {
                        jobs.remove(key)
                        if (success) {
                            levelKeys.getOrPut(key.layer to key.z) { LinkedHashSet() }.add(key)
                        }
                        tracker.finish(key, success)
                        tilesVersion++
                    }
                }
            }
        }
        jobs[key] = job
        job.start()
    }

    // Window changed: cancel in-flight tiles that are no longer visible, then request the
    // visible tiles center-out (deduped and skipped when cached). A drag frame that lands
    // inside the same tile set cancels nothing and starts nothing.
    LaunchedEffect(window) {
        if (window == null) return@LaunchedEffect
        val visibleSet = window.visible.toSet()
        protectedWindow.set(visibleSet)
        val stale = tracker.stale(visibleSet)
        for (key in stale) {
            tracker.cancel(key)
            jobs.remove(key)?.cancel()
        }
        tracker.retainWindow(visibleSet + window.ring.toSet())
    }

    // Visible tiles load immediately (center-out), including one retry after a failure.
    LaunchedEffect(window, tilesVersion) {
        if (window == null) return@LaunchedEffect
        for (key in window.visible) {
            if (!cache.contains(key)) launchTile(key)
        }
    }

    // The +1 ring loads only once the gesture is idle and every visible tile is done
    // (cached or no longer in flight).
    LaunchedEffect(window, isIdle, tilesVersion) {
        if (window == null || !isIdle) return@LaunchedEffect
        if (window.visible.any { tracker.isInFlight(it) }) return@LaunchedEffect
        for (key in window.ring) {
            if (!cache.contains(key)) launchTile(key)
        }
    }

    Canvas(modifier) {
        if (viewport == IntSize.Zero) return@Canvas
        // Read the version so newly loaded tiles invalidate the draw phase.
        val v = tilesVersion
        val w = tileWindow(centerLatLng, zoomValue, viewport.width, viewport.height, layer) ?: return@Canvas
        val vw = viewport.width
        val vh = viewport.height
        val fallbackDepth = 4

        fun drawZoomInRange(zz: Int) {
            if (zz < MIN_ZOOM || zz > MAX_ZOOM) return
            val pixelsPerTile = TILE_PX * 2.0.pow(zoomValue.toDouble() - zz)
            val n = 1 shl zz
            val tx0 = floor((w.centerWorldX - vw / 2.0) / pixelsPerTile).toInt()
            val tx1 = floor((w.centerWorldX + vw / 2.0) / pixelsPerTile).toInt()
            val ty0 = floor((w.centerWorldY - vh / 2.0) / pixelsPerTile).toInt()
            val ty1 = floor((w.centerWorldY + vh / 2.0) / pixelsPerTile).toInt()
            val destSize = ceil(pixelsPerTile).toInt() + 1
            for (ty in ty0..ty1) {
                if (ty < 0 || ty > n - 1) continue
                for (tx in tx0..tx1) {
                    val wrappedX = ((tx % n) + n) % n
                    val bitmap = cache.get(TileKey(layer, zz, wrappedX, ty)) ?: continue
                    val offsetX = (vw / 2.0 + tx * pixelsPerTile - w.centerWorldX).toInt()
                    val offsetY = (vh / 2.0 + ty * pixelsPerTile - w.centerWorldY).toInt()
                    drawImage(
                        image = bitmap,
                        dstOffset = IntOffset(offsetX, offsetY),
                        // +1px overlap hides sampling seams between scaled adjacent tiles.
                        dstSize = IntSize(destSize, destSize)
                    )
                }
            }
        }

        fun drawZoomCached(zz: Int) {
            if (zz < MIN_ZOOM || zz > MAX_ZOOM) return
            val keys = levelKeys[layer to zz] ?: return
            if (keys.isEmpty()) return
            val pixelsPerTile = TILE_PX * 2.0.pow(zoomValue.toDouble() - zz)
            val destSize = ceil(pixelsPerTile).toInt() + 1
            for (key in keys) {
                val offsetX = (vw / 2.0 + key.x * pixelsPerTile - w.centerWorldX).toInt()
                val offsetY = (vh / 2.0 + key.y * pixelsPerTile - w.centerWorldY).toInt()
                if (offsetX > vw || offsetY > vh || offsetX + destSize < 0 || offsetY + destSize < 0) continue
                val bitmap = cache.get(key) ?: continue
                drawImage(
                    image = bitmap,
                    dstOffset = IntOffset(offsetX, offsetY),
                    dstSize = IntSize(destSize, destSize)
                )
            }
        }

        // 1) cached lower zoom levels (far -> near so the nearest lower wins over far ones).
        for (d in fallbackDepth downTo 1) drawZoomInRange(w.z - d)

        // 2) Cover missing target tiles with scaled placeholders from cached higher zoom
        // tiles so a fast 4-step zoom-out is never blank while the target level loads.
        val targetPixels = TILE_PX * 2.0.pow(zoomValue.toDouble() - w.z)
        val targetSize = ceil(targetPixels).toInt() + 1
        for (key in w.visible) {
            if (cache.contains(key)) continue
            var hasLower = false
            for (d in 1..fallbackDepth) {
                val lz = w.z - d
                if (lz < MIN_ZOOM) break
                val ancestor = TileKey(layer, lz, key.x shr d, key.y shr d)
                if (cache.contains(ancestor)) {
                    hasLower = true
                    break
                }
            }
            if (hasLower) continue
            val placeholder = cache.nearestHigherPlaceholder(layer, w.z, key.x, key.y, fallbackDepth) ?: continue
            val offsetX = (vw / 2.0 + key.x * targetPixels - w.centerWorldX).toInt()
            val offsetY = (vh / 2.0 + key.y * targetPixels - w.centerWorldY).toInt()
            drawImage(
                image = placeholder,
                dstOffset = IntOffset(offsetX, offsetY),
                dstSize = IntSize(targetSize, targetSize)
            )
        }

        // 3) cached higher zoom tiles (from before zooming out), at their true positions.
        for (d in fallbackDepth downTo 1) drawZoomCached(w.z + d)

        // 4) sharp target level on top.
        drawZoomInRange(w.z)
    }
}

@Composable
private fun MapOverlay(
    center: MapCenter,
    zoom: Float,
    viewport: IntSize,
    pins: List<Pair<Double, Double>>,
    polygons: List<List<Pair<Double, Double>>>,
    showMarker: Boolean,
    farmCenter: MapCenter?,
    modifier: Modifier = Modifier
) {
    val gridColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.15f)
    val pinColor = LocalFarmeezColors.current.statusOk
    Canvas(modifier) {
        val m = Mercator(zoom.toDouble())
        val cwx = m.xOf(center.lng)
        val cwy = m.yOf(center.lat)
        fun sx(wx: Double): Float = (viewport.width / 2f + (wx - cwx)).toFloat()
        fun sy(wy: Double): Float = (viewport.height / 2f + (wy - cwy)).toFloat()

        // Grid backdrop — visible until/unless satellite tiles arrive (offline fallback).
        val grid = gridColor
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
                drawPath(path, pinColor.copy(alpha = 0.20f))
                drawPath(path, pinColor, style = Stroke(width = 2f))
            }
        }

        pins.forEach { (lat, lng) ->
            val p = Offset(sx(m.xOf(lng)), sy(m.yOf(lat)))
            drawCircle(pinColor, radius = 10f, center = p)
            drawCircle(Color.White, radius = 4f, center = p)
        }

        // Saved farm location: a house pin so the farm stands apart from field pins.
        farmCenter?.let { farm ->
            val p = Offset(sx(m.xOf(farm.lng)), sy(m.yOf(farm.lat)))
            val house = Color(0xFF7A4A2C)
            drawCircle(Color.White, radius = 18f, center = p)
            drawCircle(house, radius = 15f, center = p)
            val roof = Path().apply {
                moveTo(p.x - 9f, p.y - 1f)
                lineTo(p.x, p.y - 10f)
                lineTo(p.x + 9f, p.y - 1f)
                close()
            }
            drawPath(roof, Color.White)
            val walls = Path().apply {
                moveTo(p.x - 6f, p.y - 1f)
                lineTo(p.x + 6f, p.y - 1f)
                lineTo(p.x + 6f, p.y + 8f)
                lineTo(p.x - 6f, p.y + 8f)
                close()
            }
            drawPath(walls, Color.White)
            drawRect(house, topLeft = Offset(p.x - 2f, p.y + 2f), size = androidx.compose.ui.geometry.Size(4f, 6f))
        }

        if (showMarker) {
            val p = Offset(viewport.width / 2f, viewport.height / 2f)
            drawCircle(pinColor.copy(alpha = 0.25f), radius = 26f, center = p, style = Stroke(width = 2f))
            drawCircle(pinColor, radius = 16f, center = p)
            drawCircle(Color.White, radius = 6f, center = p)
        }
    }
}
