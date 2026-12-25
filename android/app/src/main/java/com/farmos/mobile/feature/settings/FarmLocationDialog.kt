package com.farmos.mobile.feature.settings

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.farmos.mobile.R
import com.farmos.mobile.ui.components.DEFAULT_MAP_CENTER
import com.farmos.mobile.ui.components.MapCenter
import com.farmos.mobile.ui.components.SatelliteMap
import com.farmos.mobile.ui.components.formatLatLng
import com.farmos.mobile.ui.components.parseLatLng

/**
 * Farm location picker: drag the embedded map and use its center, use a live GPS fix, or
 * type/paste "lat, lng". Saved into UserPrefs so Map, Add Field and the recenter button
 * open on the farm instead of the last-resort default.
 */
@Composable
internal fun FarmLocationDialog(
    savedLat: Double?,
    savedLng: Double?,
    onDismiss: () -> Unit,
    onSave: (Double, Double) -> Unit,
    onRequestGps: ((Pair<Double, Double>?) -> Unit) -> Unit
) {
    val context = LocalContext.current
    val initialCenter = remember(savedLat, savedLng) {
        if (savedLat != null && savedLng != null) MapCenter(savedLat, savedLng) else DEFAULT_MAP_CENTER
    }
    // SRP A3.3: typed/pasted coordinates and the map center survive turning the device.
    var previewLat by rememberSaveable { mutableStateOf(initialCenter.lat) }
    var previewLng by rememberSaveable { mutableStateOf(initialCenter.lng) }
    val previewCenter = MapCenter(previewLat, previewLng)
    var text by rememberSaveable {
        mutableStateOf(if (savedLat != null && savedLng != null) formatLatLng(savedLat, savedLng) else "")
    }
    var errorRes by rememberSaveable { mutableStateOf<Int?>(null) }
    var gpsBusy by rememberSaveable { mutableStateOf(false) }

    fun applyGpsResult(location: Pair<Double, Double>?) {
        gpsBusy = false
        if (location != null) {
            val center = MapCenter(
                location.first.coerceIn(-85.05112878, 85.05112878),
                location.second.coerceIn(-180.0, 180.0)
            )
            previewLat = center.lat
            previewLng = center.lng
            text = formatLatLng(center.lat, center.lng)
            errorRes = null
        } else {
            errorRes = R.string.settings_farm_location_gps_failed
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            gpsBusy = true
            onRequestGps(::applyGpsResult)
        } else {
            errorRes = R.string.settings_farm_location_gps_failed
        }
    }

    fun requestGps() {
        val granted = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            gpsBusy = true
            onRequestGps(::applyGpsResult)
        } else {
            permissionLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_farm_location)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(190.dp)  // R5 fixed presentational size
                        .clip(RoundedCornerShape(12.dp))
                ) {
                    SatelliteMap(
                        center = previewCenter,
                        zoom = 16f,
                        showMarker = true,
                        placeMarker = false,
                        onViewChanged = { previewLat = it.lat; previewLng = it.lng },
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Text(
                    text = stringResource(R.string.settings_farm_location_map_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = text,
                    onValueChange = {
                        text = it
                        errorRes = null
                    },
                    label = { Text(stringResource(R.string.settings_farm_location_input)) },
                    placeholder = { Text("13.756331, 100.501765") },
                    isError = errorRes != null,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                errorRes?.let { res ->
                    Text(
                        text = stringResource(res),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = ::requestGps,
                        enabled = !gpsBusy,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.settings_farm_location_gps))
                    }
                    OutlinedButton(
                        onClick = {
                            text = formatLatLng(previewCenter.lat, previewCenter.lng)
                            errorRes = null
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.settings_farm_location_map_center))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val parsed = parseLatLng(text)
                    if (parsed == null) {
                        errorRes = R.string.settings_farm_location_invalid
                    } else {
                        onSave(parsed.lat, parsed.lng)
                    }
                }
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}
