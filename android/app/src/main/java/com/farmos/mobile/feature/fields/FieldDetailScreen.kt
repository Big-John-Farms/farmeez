package com.farmos.mobile.feature.fields
import com.farmos.mobile.ui.components.ExtensionAssetDocs
import com.farmos.mobile.ui.theme.LocalFarmeezColors

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import coil.compose.AsyncImage
import com.farmos.mobile.R
import com.farmos.mobile.data.local.entity.ActivityType
import com.farmos.mobile.data.local.entity.AssetType
import com.farmos.mobile.data.local.relation.ActivityWithDetails
import com.farmos.mobile.data.local.relation.AssetWithFieldDetails
import com.farmos.mobile.ui.components.BoundaryCanvas
import com.farmos.mobile.ui.components.PhotoModelViewerDialog
import com.farmos.mobile.ui.components.rememberPhotoModel
import com.farmos.mobile.ui.components.QrLabelDialog
import com.farmos.mobile.ui.components.QuickActionBar
import com.farmos.mobile.ui.components.StatusChip
import com.farmos.mobile.ui.components.activityTypeAccent
import com.farmos.mobile.ui.components.activityTypeIcon
import com.farmos.mobile.ui.components.activityTypeLabel
import com.farmos.mobile.ui.components.assetTypeAccent
import com.farmos.mobile.ui.components.assetTypeEmoji
import com.farmos.mobile.ui.components.MapCard
import com.farmos.mobile.utils.GeoJsonCodec
import com.farmos.mobile.utils.ThaiFarmUnitConverter
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import com.farmos.mobile.utils.AppDateFormats

// docs/03 §8 + docs/02 §2 — field detail: header (name, status, QR), 72dp quick actions
// (Inspect/Note), information card (area + sqm equivalent + GPS + Maps link), photos,
// activity timeline.
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FieldDetailScreen(
    viewModel: FieldDetailViewModel = hiltViewModel(),
    onBack: () -> Unit,
    onQuickAction: (ActivityType) -> Unit,
    onAddPhoto: () -> Unit = {},
    onEdit: () -> Unit = {}
) {
    val uiState by viewModel.uiState.collectAsState()
    val locationEditorOpen by viewModel.locationEditorOpen.collectAsState()

    val context = LocalContext.current
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) viewModel.captureLocation() else viewModel.onLocationPermissionDenied()
    }

    Column(Modifier.fillMaxSize()) {
        com.farmos.mobile.ui.design5.D5ScreenHeader(
            title = stringResource(R.string.field_label),
            backLabel = stringResource(R.string.d5_farm),
            onBack = onBack,
            trailing = {
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onEdit) {
                Icon(Icons.Rounded.Edit, contentDescription = stringResource(R.string.asset_edit))
                }
            }
        )
        when (val state = uiState) {
            is FieldDetailUiState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            is FieldDetailUiState.Error -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(state.message, color = MaterialTheme.colorScheme.error)
            }
            is FieldDetailUiState.Success -> FieldDetailContent(
                state = state,
                onQuickAction = onQuickAction,
                onAddPhoto = onAddPhoto,
                onEditLocation = viewModel::openLocationEditor
            )
        }
    }

    if (locationEditorOpen) {
        LocationEditorDialog(
            viewModel = viewModel,
            onDismiss = viewModel::closeLocationEditor,
            onGetLocation = {
                if (ContextCompat.checkSelfPermission(
                        context, Manifest.permission.ACCESS_FINE_LOCATION
                    ) == PackageManager.PERMISSION_GRANTED
                ) {
                    viewModel.captureLocation()
                } else {
                    permissionLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
                }
            }
        )
    }
}

@Composable
private fun LocationEditorDialog(
    viewModel: FieldDetailViewModel,
    onDismiss: () -> Unit,
    onGetLocation: () -> Unit
) {
    val latitude by viewModel.editLatitude.collectAsState()
    val longitude by viewModel.editLongitude.collectAsState()
    val locationBusy by viewModel.locationBusy.collectAsState()
    val locationUnavailable by viewModel.locationUnavailable.collectAsState()
    val permissionDenied by viewModel.permissionDenied.collectAsState()
    val polygonPoints by viewModel.editPolygonPoints.collectAsState()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.field_edit_location)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(onClick = onGetLocation, enabled = !locationBusy) {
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
                // Manual coordinate entry — GPS and map taps push in via `external`, text
                // commits on Done (same CoordField contract as AddField).
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CoordField(
                        label = stringResource(R.string.field_latitude),
                        external = latitude,
                        onCommit = viewModel::setEditLatitude,
                        modifier = Modifier.weight(1f)
                    )
                    CoordField(
                        label = stringResource(R.string.field_longitude),
                        external = longitude,
                        onCommit = viewModel::setEditLongitude,
                        modifier = Modifier.weight(1f)
                    )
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
                if (latitude != null && longitude != null) {
                    BoundaryCanvas(
                        points = polygonPoints,
                        onTap = viewModel::addEditPolygonPoint,
                        heightDp = 180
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
                            onClick = viewModel::undoEditPolygonPoint,
                            enabled = polygonPoints.isNotEmpty()
                        ) {
                            Text(stringResource(R.string.field_boundary_undo))
                        }
                        TextButton(
                            onClick = viewModel::clearEditPolygon,
                            enabled = polygonPoints.isNotEmpty()
                        ) {
                            Text(stringResource(R.string.field_boundary_clear))
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = viewModel::saveLocation) {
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FieldDetailContent(
    state: FieldDetailUiState.Success,
    onQuickAction: (ActivityType) -> Unit,
    onAddPhoto: () -> Unit,
    onEditLocation: () -> Unit
) {
    val field = state.field
    val context = LocalContext.current
    var viewingPhoto by remember { mutableStateOf<com.farmos.mobile.data.local.entity.PhotoEntity?>(null) }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { FieldHeader(field) }
        item {
            SectionTitle(stringResource(R.string.section_quick_actions))
            QuickActionBar(
                assetType = AssetType.FIELD,
                alwaysInclude = listOf(ActivityType.NOTE),
                onQuickAction = onQuickAction
            )
        }
        item {
            SectionTitle(stringResource(R.string.section_information))
            FieldInfoCard(field)
        }
        item { ExtensionAssetDocs(field.asset.id) }
        item {
            SectionTitle(stringResource(R.string.field_location))
            val lat = field.asset.latitude
            val lng = field.asset.longitude
            MapCard(
                latitude = lat,
                longitude = lng,
                polygon = field.details?.polygonJson
                    ?.let { raw ->
                        GeoJsonCodec.decodePolygonRing(raw).mapNotNull { pt ->
                            if (pt.size >= 2) Pair(pt[1], pt[0]) else null
                        }
                    }
                    .orEmpty(),
                name = field.asset.name,
                onClick = {
                    if (lat != null && lng != null) openInMaps(context, lat, lng)
                }
            )
            OutlinedButton(
                onClick = onEditLocation,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
            ) {
                Icon(Icons.Rounded.GpsFixed, contentDescription = null)
                Text(
                    stringResource(
                        if (lat == null || lng == null) R.string.field_set_location
                        else R.string.field_edit_location
                    ),
                    modifier = Modifier.padding(start = 8.dp)
                )
            }
        }
        item {
            SectionTitle(
                title = stringResource(R.string.activity_photos),
                count = state.photos.size
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                state.photos.forEach { photo ->
                    AsyncImage(
                        model = rememberPhotoModel(photo, thumbnail = true),
                        contentDescription = stringResource(R.string.photos_view),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(88.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { viewingPhoto = photo }
                    )
                }
            }
            TextButton(onClick = onAddPhoto) {
                Icon(Icons.Rounded.PhotoCamera, contentDescription = null)
                Text(stringResource(R.string.photos_add), modifier = Modifier.padding(start = 8.dp))
            }
        }
        item {
            SectionTitle(
                title = stringResource(R.string.section_activities),
                count = state.activities.size
            )
        }
        if (state.activities.isEmpty()) {
            item { MutedText(stringResource(R.string.activity_empty)) }
        } else {
            items(state.activities.take(10)) { activity -> ActivityTimelineRow(activity) }
        }
        field.asset.notes?.let { notes ->
            item {
                SectionTitle(stringResource(R.string.section_notes))
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = notes,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        }
    }

    viewingPhoto?.let { photo ->
        PhotoModelViewerDialog(photo) { viewingPhoto = null }
    }
}

// docs/03 §8 — header: name, status chip, QR badge.
@Composable
private fun FieldHeader(field: AssetWithFieldDetails) {
    var showQrLabel by remember { mutableStateOf(false) }
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = field.asset.name,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (!field.asset.qrCodeId.isNullOrBlank()) {
                    IconButton(onClick = { showQrLabel = true }) {
                        Icon(Icons.Rounded.QrCode2, contentDescription = field.asset.qrCodeId, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            StatusChip(field.asset.status, assetTypeEmoji(field.asset.type), accent = assetTypeAccent(field.asset.type))
        }
    }

    if (showQrLabel) {
        QrLabelDialog(asset = field.asset, onDismiss = { showQrLabel = false })
    }
}

// docs/02 §2 — information card: area in the stored unit + sqm equivalent via docs/04 §7
// converter; GPS point captured at add-time opens in Google Maps when tapped.
@Composable
private fun FieldInfoCard(field: AssetWithFieldDetails) {
    val context = LocalContext.current
    val d = field.details
    val areaText = d?.let { formatArea(it.areaValue, it.areaUnit) } ?: "—"
    val sqmText = d?.let { ThaiFarmUnitConverter.formatNumber(ThaiFarmUnitConverter.areaToSqm(it.areaValue, it.areaUnit)) } ?: "—"
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            InfoRow(stringResource(R.string.field_area), areaText)
            InfoRow(stringResource(R.string.field_area_sqm), "$sqmText ${stringResource(R.string.unit_sqm)}")
            val lat = field.asset.latitude
            val lng = field.asset.longitude
            if (lat != null && lng != null) {
                InfoRow(
                    stringResource(R.string.field_coordinates),
                    String.format("%.6f, %.6f", lat, lng)
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { openInMaps(context, lat, lng) },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Rounded.OpenInNew,
                        contentDescription = null,
                        tint = LocalFarmeezColors.current.statusOk,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.field_open_maps),
                        style = MaterialTheme.typography.bodyMedium,
                        color = LocalFarmeezColors.current.statusOk
                    )
                }
            }
        }
    }
}

private fun openInMaps(context: Context, lat: Double, lng: Double) {
    try {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse("geo:$lat,$lng?q=$lat,$lng"))
        )
    } catch (_: ActivityNotFoundException) {
        // No maps app installed — the coordinates are already visible on screen.
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(140.dp)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun ActivityTimelineRow(activity: ActivityWithDetails) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                activityTypeIcon(activity.activity.activityType),
                contentDescription = null,
                tint = activityTypeAccent(activity.activity.activityType)
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = activityTypeLabel(activity.activity.activityType),
                    style = MaterialTheme.typography.bodyLarge
                )
                Text(
                    text = formatDate(activity.activity.startedAt),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            activity.quantities.firstOrNull()?.let { q ->
                Text(
                    text = "${q.value} ${q.unit}",
                    style = MaterialTheme.typography.labelMedium,
                    color = LocalFarmeezColors.current.statusOk
                )
            }
        }
    }
}

@Composable
private fun SectionTitle(title: String, count: Int? = null) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f)
        )
        count?.let {
            Text(it.toString(), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun MutedText(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(vertical = 4.dp)
    )
}

private val detailDateFormatter: DateTimeFormatter = AppDateFormats.of("d MMM yyyy")

private fun formatDate(epochMillis: Long): String =
    Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).format(detailDateFormatter)

// Manual lat/lng entry with the same commit contract as AddFieldScreen's CoordField:
// text is edited freely, parsed on Done, and GPS/map results push in via `external`.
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
    if (value % 1.0 == 0.0) value.toLong().toString() else value.toString()
