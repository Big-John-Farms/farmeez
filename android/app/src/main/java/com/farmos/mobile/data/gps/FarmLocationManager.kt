package com.farmos.mobile.data.gps

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

// docs/04 §6 — hardware integration, verbatim: GPS capture via a LIVE fix request through
// Android's own LocationManager (NOT a lastLocation cache read — a cache read returns
// stale/null on cold start and never triggers the GPS HAL on the emulator). No Google Play
// services. BOTH enabled providers are requested (GPS and network) so a Wi-Fi/cell fix indoors
// is available; the FIRST fix is not taken at face value (G11 review P1): a fix better than
// ACCURATE_METERS wins at once, a coarse one (a cell fix) is only accepted after a short grace
// for a better fix, and the most accurate fix seen is the one returned. Returns null when no
// provider is on, on any failure, or on timeout; callers must surface "GPS unavailable — retry
// / enter manually" rather than fail silently.
data class GpsLocationResult(val latitude: Double, val longitude: Double, val accuracyMeters: Float)

class FarmLocationManager(context: Context) {
    private val locationManager =
        context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private val handler = Handler(Looper.getMainLooper())

    @SuppressLint("MissingPermission") // caller MUST have already requested ACCESS_FINE_LOCATION via the runtime permission launcher
    suspend fun getCurrentLocation(): GpsLocationResult? = suspendCancellableCoroutine { cont ->
        val providers = listOfNotNull(
            LocationManager.GPS_PROVIDER.takeIf { locationManager.isProviderEnabled(it) },
            LocationManager.NETWORK_PROVIDER.takeIf { locationManager.isProviderEnabled(it) }
        )
        if (providers.isEmpty()) {
            cont.resume(null)
            return@suspendCancellableCoroutine
        }

        var finished = false
        var listener: LocationListener? = null
        var timeout: Runnable? = null
        var grace: Runnable? = null
        var best: Location? = null

        fun asResult(loc: Location?): GpsLocationResult? =
            loc?.let { GpsLocationResult(it.latitude, it.longitude, it.accuracy) }

        // G11 review P2: guard the resume, so the listener, the grace and the timeout can never
        // each resume the continuation (IllegalStateException: already resumed).
        fun finish(result: GpsLocationResult?) {
            if (finished) return
            finished = true
            timeout?.let { handler.removeCallbacks(it) }
            grace?.let { handler.removeCallbacks(it) }
            listener?.let { l -> providers.forEach { runCatching { locationManager.removeUpdates(l) } } }
            cont.resume(result)
        }

        val first = LocationListener { location ->
            // Keep the most accurate fix seen.
            val cur = best
            if (cur == null ||
                (location.hasAccuracy() && (!cur.hasAccuracy() || location.accuracy < cur.accuracy))
            ) {
                best = location
            }
            val b = best
            when {
                // An accurate fix wins immediately.
                b != null && b.hasAccuracy() && b.accuracy <= ACCURATE_METERS -> finish(asResult(b))
                // A coarse fix (cell) is not taken at face value: give a better fix a short
                // grace, then take the best we have.
                b != null && grace == null -> {
                    val g = Runnable { finish(asResult(best)) }
                    grace = g
                    handler.postDelayed(g, GRACE_MS)
                }
                else -> Unit
            }
        }
        val tick = Runnable { finish(asResult(best)) } // backstop: the best fix, or null
        listener = first
        timeout = tick

        try {
            providers.forEach {
                locationManager.requestLocationUpdates(it, 0L, 0f, first, handler.looper)
            }
            handler.postDelayed(tick, TIMEOUT_MS)
        } catch (_: SecurityException) {
            finish(null)
        } catch (_: IllegalArgumentException) {
            // G11 review P2: a provider disabled between the check and the call, or a bad
            // provider name. Resume null instead of crashing a caller that does not wrap.
            finish(null)
        }
        cont.invokeOnCancellation {
            if (!finished) {
                finished = true
                timeout?.let { handler.removeCallbacks(it) }
                grace?.let { handler.removeCallbacks(it) }
                listener?.let { l -> providers.forEach { runCatching { locationManager.removeUpdates(l) } } }
            }
        }
    }

    private companion object {
        const val TIMEOUT_MS = 15_000L   // backstop when no provider gives any fix
        const val GRACE_MS = 2_500L      // short wait for a better fix after a coarse one
        const val ACCURATE_METERS = 100f // a fix this good wins at once; coarser waits the grace
    }
}
