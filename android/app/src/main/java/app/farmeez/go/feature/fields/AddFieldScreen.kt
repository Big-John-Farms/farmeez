package app.farmeez.go.feature.fields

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
import app.farmeez.go.R
import app.farmeez.go.data.local.entity.AssetType
import app.farmeez.go.ui.components.AssetTypeEmoji
import app.farmeez.go.ui.components.BoundaryCanvas
import app.farmeez.go.ui.components.MapCenter
import app.farmeez.go.ui.components.SatelliteMap
import app.farmeez.go.ui.theme.AlertRed
import app.farmeez.go.ui.theme.DarkCardSurface
import app.farmeez.go.ui.theme.FarmGreenPrimary
import app.farmeez.go.ui.theme.TextSecondary
import app.farmeez.go.utils.ThaiFarmUnitConverter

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

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.action_back))
            }
            Text(
                text = stringResource(R.string.field_add),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 4.dp)
            )
        }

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
                    color = TextSecondary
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
                        color = TextSecondary
                    )
                }
            }
            if (locationUnavailable) {
                Text(
                    text = stringResource(R.string.field_location_unavailable),
                    style = MaterialTheme.typography.bodySmall,
                    color = AlertRed
                )
            }
            if (permissionDenied) {
                Text(
                    text = stringResource(R.string.field_location_permission_denied),
                    style = MaterialTheme.typography.bodySmall,
                    color = AlertRed
                )
            }

            FieldMap(
                centerLat = latitude,
                centerLng = longitude,
                onTapPlace = viewModel::setCenterFromMap,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(200.dp)
            )

            var drawingBoundary by remember { mutableStateOf(false) }
            val hasCenter = latitude != null && longitude != null
            OutlinedButton(
                onClick = { drawingBoundary = !drawingBoundary },
                enabled = hasCenter
            ) {
                Icon(Icons.Rounded.Draw, contentDescription = null)
                Text(
                    stringResource(R.string.field_draw_boundary),
                    modifier = Modifier.padding(start = 8.dp)
                )
            }
            if (!hasCenter) {
                Text(
                    text = stringResource(R.string.field_boundary_requires_gps),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            } else {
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
                        color = TextSecondary,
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
            }

            Spacer(Modifier.height(8.dp))

            Button(
                onClick = viewModel::save,
                enabled = viewModel.canSave(),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
            ) {
                AssetTypeEmoji(AssetType.FIELD, fontSize = 18.sp)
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
    onTapPlace: (Double, Double) -> Unit,
    modifier: Modifier = Modifier
) {
    // Default view before any location is known — dilutes the white space and shows
    // existing context; taps re-center and fill the coordinate fields above.
    val defaultCenter = remember {
        MapCenter(DEFAULT_MAP_LAT, DEFAULT_MAP_LNG)
    }
    SatelliteMap(
        center = if (centerLat != null && centerLng != null) {
            MapCenter(centerLat, centerLng)
        } else {
            defaultCenter
        },
        zoom = 14f,
        showMarker = centerLat != null && centerLng != null,
        placeMarker = true,
        homeCenter = defaultCenter,
        onCenterChanged = { onTapPlace(it.lat, it.lng) },
        modifier = modifier
    )
    Text(
        text = stringResource(R.string.field_map_tap_hint),
        style = MaterialTheme.typography.bodySmall,
        color = TextSecondary
    )
}

private const val DEFAULT_MAP_LAT = 15.8700
private const val DEFAULT_MAP_LNG = 100.9925

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AreaUnitDropdown(
    selected: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            value = selected,
            onValueChange = {},
            readOnly = true,
            label = { Text(stringResource(R.string.field_area_unit)) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = modifier.menuAnchor()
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
    var text by remember { mutableStateOf(external?.let(::formatCoord) ?: "") }
    var touched by remember { mutableStateOf(false) }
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
