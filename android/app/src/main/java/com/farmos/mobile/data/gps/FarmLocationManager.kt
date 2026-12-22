package com.farmos.mobile.data.gps

import android.annotation.SuppressLint
import android.content.Context
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.tasks.await

// docs/04 §6 — hardware integration, verbatim: GPS capture via a LIVE fix request
// (getCurrentLocation(PRIORITY_HIGH_ACCURACY)), NOT a lastLocation cache read — a
// cache read returns stale/null on cold start and never triggers the GPS HAL on the
// emulator. Returns null on any failure; callers must surface "GPS unavailable —
// retry / enter manually" rather than fail silently.
data class GpsLocationResult(val latitude: Double, val longitude: Double, val accuracyMeters: Float)

class FarmLocationManager(context: Context) {
    private val fusedLocationClient: FusedLocationProviderClient =
        LocationServices.getFusedLocationProviderClient(context)

    @SuppressLint("MissingPermission") // caller MUST have already requested ACCESS_FINE_LOCATION via the runtime permission launcher
    suspend fun getCurrentLocation(): GpsLocationResult? = try {
        val location = fusedLocationClient.getCurrentLocation(
            Priority.PRIORITY_HIGH_ACCURACY, null
        ).await()
        location?.let { GpsLocationResult(it.latitude, it.longitude, it.accuracy) }
    } catch (_: Exception) {
        null   // caller must show "GPS unavailable — retry / enter manually", not fail silently
    }
}
