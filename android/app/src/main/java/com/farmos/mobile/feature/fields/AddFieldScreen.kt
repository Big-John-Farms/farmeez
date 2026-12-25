package com.farmos.mobile.feature.fields

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import com.farmos.mobile.R
import com.farmos.mobile.data.local.entity.AssetType
import com.farmos.mobile.ui.components.AssetTypeEmoji
import com.farmos.mobile.ui.components.BoundaryCanvas
import com.farmos.mobile.ui.components.DEFAULT_MAP_CENTER
import com.farmos.mobile.ui.components.MapCenter
import com.farmos.mobile.ui.components.SatelliteMap
import com.farmos.mobile.utils.ThaiFarmUnitConverter

// docs/02 §2 — Add Field form: Name → Area value + Area unit (rai default) → Save.
// Area codes "sqm"|"rai"|"ngan"|"sqwa" per docs/01 §3; labels localized via string resources.
@Composable
fun AddFieldScreen(
    viewModel: AddFieldViewModel = hiltViewModel(),
    onBack: () -> Unit,
    onSaved: () -> Unit
) {
    val saved by viewModel.saved.collectAsState()
    LaunchedEffect(saved) { if (saved) onSaved() }

    val context = LocalContext.current
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) viewModel.captureLocation() else viewModel.onLocationPermissionDenied()
    }

    val name by viewModel.name.collectAsState()
    val areaValue by viewModel.areaValue.collectAsState()
    val areaUnit by viewModel.areaUnit.collectAsState()
    val latitude by viewModel.latitude.collectAsState()
    val longitude by viewModel.longitude.collectAsState()
    val locationUnavailable by viewModel.locationUnavailable.collectAsState()
    val locationBusy by viewModel.locationBusy.collectAsState()
    val permissionDenied by viewModel.permissionDenied.collectAsState()
    val polygonPoints by viewModel.polygonPoints.collectAsState()
    val prefs by viewModel.prefs.collectAsState()
    val farmCenter = prefs.farmLat?.let { lat -> prefs.farmLng?.let { lng -> MapCenter(lat, lng) } }

    Column(Modifier.fillMaxSize()) {
        com.farmos.mobile.ui.design5.D5ScreenHeader(
            title = stringResource(R.string.field_add),
            backLabel = stringResource(R.string.d5_farm),
            onBack = onBack
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedTextField(
                value = name,
                onValueChange = viewModel::setName,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Sentences),
                label = { Text(stringResource(R.string.field_name)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = areaValue,
                    onValueChange = viewModel::setAreaValue,
                    label = { Text(stringResource(R.string.field_area)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    supportingText = {
                        Text(stringResource(R.string.field_area_hint))
                    },
                    modifier = Modifier.weight(1f)
                )
                AreaUnitDropdown(
                    selected = areaUnit,
                    onSelect = viewModel::setAreaUnit,
                    modifier = Modifier.weight(1f)
                )
            }
            val areaNum = areaValue.toDoubleOrNull()
            if (areaNum != null && areaNum > 0.0) {
                val sqm = ThaiFarmUnitConverter.areaToSqm(areaNum, areaUnit)
                Text(
                    text = stringResource(R.string.field_area_sqm) + " " +
                        ThaiFarmUnitConverter.formatNumber(sqm) + " " +
                        stringResource(R.string.unit_sqm) + " · " +
                        ThaiFarmUnitConverter.sqmToThaiLandText(sqm),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // docs/02 §17 — the field location comes from either the live GPS fix, manual
            // coordinate entry, or tapping the satellite map. All three feed the same state.
            Text(
                text = stringResource(R.string.field_location),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 4.dp)
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CoordField(
                    label = stringResource(R.string.field_latitude),
                    external = latitude,
                    onCommit = viewModel::setLatitude,
                    modifier = Modifier.weight(1f)
                )
                CoordField(
                    label = stringResource(R.string.field_longitude),
                    external = longitude,
                    onCommit = viewModel::setLongitude,
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        if (ContextCompat.checkSelfPermission(
                                context, Manifest.permission.ACCESS_FINE_LOCATION
                            ) == PackageManager.PERMISSION_GRANTED
                        ) {
                            viewModel.captureLocation()
                        } else {
                            permissionLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
                        }
                    },
                    enabled = !locationBusy
                ) {
                    Icon(Icons.Rounded.GpsFixed, contentDescription = null)
                    Text(
                        stringResource(R.string.field_get_location),
                        modifier = Modifier.padding(start = 8.dp)
                    )
                }
                if (latitude != null && longitude != null) {
                    Text(
                        text = String.format("%.6f, %.6f", latitude, longitude),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (locationUnavailable) {
                Text(
                    text = stringResource(R.string.field_location_unavailable),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            if (permissionDenied) {
                Text(
                    text = stringResource(R.string.field_location_permission_denied),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            FieldMap(
                centerLat = latitude,
                centerLng = longitude,
                farmCenter = farmCenter,
                onTapPlace = viewModel::setCenterFromMap,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(200.dp)  // R5 fixed presentational size
            )

            var drawingBoundary by remember { mutableStateOf(false) }
            OutlinedButton(
                onClick = { drawingBoundary = !drawingBoundary }
            ) {
                Icon(Icons.Rounded.Draw, contentDescription = null)
                Text(
                    stringResource(R.string.field_draw_boundary),
                    modifier = Modifier.padding(start = 8.dp)
                )
            }
            BoundaryCanvas(
                points = polygonPoints,
                onTap = if (drawingBoundary) viewModel::addPolygonPoint else null
            )
            Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.field_boundary_points, polygonPoints.size),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = viewModel::undoPolygonPoint,
                        enabled = polygonPoints.isNotEmpty()
                    ) {
                        Text(stringResource(R.string.field_boundary_undo))
                    }
                    TextButton(
                        onClick = viewModel::clearPolygon,
                        enabled = polygonPoints.isNotEmpty()
                    ) {
                        Text(stringResource(R.string.field_boundary_clear))
                    }
                }
            val outlineSqm = if (polygonPoints.size >= 3) viewModel.outlineAreaSqm() else null
            if (outlineSqm != null) {
                Text(
                    text = stringResource(
                        R.string.field_outline_area,
                        ThaiFarmUnitConverter.sqmToThaiLandText(outlineSqm),
                        ThaiFarmUnitConverter.formatNumber(outlineSqm)
                    ),
                    style = MaterialTheme.typography.bodySmall
                )
                TextButton(onClick = viewModel::useOutlineArea) {
                    Text(stringResource(R.string.field_outline_use))
                }
                Text(
                    text = stringResource(R.string.field_outline_estimate),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(Modifier.height(8.dp))

            Button(
                onClick = viewModel::save,
                enabled = viewModel.canSave(),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
            ) {
                AssetTypeEmoji(AssetType.FIELD, size = 18.dp)
                Text(stringResource(R.string.action_save), modifier = Modifier.padding(start = 8.dp))
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FieldMap(
    centerLat: Double?,
    centerLng: Double?,
    farmCenter: MapCenter?,
    onTapPlace: (Double, Double) -> Unit,
    modifier: Modifier = Modifier
) {
    // Open on the saved farm location when set (zoom 16); fall back to the last-resort
    // default before any location is known. Taps re-center and fill the coordinate fields.
    val defaultCenter = remember(farmCenter) {
        farmCenter ?: DEFAULT_MAP_CENTER
    }
    SatelliteMap(
        center = if (centerLat != null && centerLng != null) {
            MapCenter(centerLat, centerLng)
        } else {
            defaultCenter
        },
        zoom = if (farmCenter != null) 16f else 14f,
        showMarker = centerLat != null && centerLng != null,
        placeMarker = true,
        homeCenter = defaultCenter,
        onCenterChanged = { onTapPlace(it.lat, it.lng) },
        modifier = modifier
    )
    Text(
        text = stringResource(R.string.field_map_tap_hint),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AreaUnitDropdown(
    selected: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }, modifier = modifier) {
        OutlinedTextField(
            value = selected,
            onValueChange = {},
            readOnly = true,
            label = { Text(stringResource(R.string.field_area_unit)) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier.menuAnchor().fillMaxWidth()
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            AddFieldViewModel.AREA_UNITS.forEach { unit ->
                DropdownMenuItem(
                    text = { Text(areaUnitLabel(unit)) },
                    onClick = {
                        onSelect(unit)
                        expanded = false
                    }
                )
            }
        }
    }
}

// Independent local text state — typing can never blank the field (the old binding pushed
// the parsed Double straight back into the field, so a mid-typing state like "." reset it).
// Values commit on Done; GPS/map-tap results push in from outside via `external`.
@Composable
private fun CoordField(
    label: String,
    external: Double?,
    onCommit: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    // SRP A3.3: typed coordinates survive turning the device.
    var text by rememberSaveable { mutableStateOf(external?.let(::formatCoord) ?: "") }
    var touched by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(external) {
        if (external != null && !touched) text = formatCoord(external)
    }
    OutlinedTextField(
        value = text,
        onValueChange = { newValue ->
            text = newValue
            touched = true
        },
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        keyboardActions = KeyboardActions(onDone = { onCommit(text.trim()) }),
        modifier = modifier
    )
}

private fun formatCoord(value: Double): String =
    String.format(java.util.Locale.US, "%.6f", value).trimEnd('0').trimEnd('.')
