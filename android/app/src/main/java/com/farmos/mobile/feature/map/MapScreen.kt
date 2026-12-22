package com.farmos.mobile.feature.map
import com.farmos.mobile.ui.theme.LocalFarmeezColors

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.farmos.mobile.R
import com.farmos.mobile.data.local.entity.AssetType
import com.farmos.mobile.ui.components.AssetTypeEmoji
import com.farmos.mobile.ui.components.DEFAULT_MAP_CENTER
import com.farmos.mobile.ui.components.MapCenter
import com.farmos.mobile.ui.components.MapLayer
import com.farmos.mobile.ui.components.SatelliteMap
import com.farmos.mobile.ui.design5.d5Glass
import com.farmos.mobile.ui.design5.d5ink
import com.farmos.mobile.ui.theme.LocalFarmText
import java.util.Locale

// docs/02 §17 — satellite map (Esri World Imagery, keyless) with GPS pins; tap a pin or
// list row → field detail. Offline falls back to the grid backdrop.
@Composable
fun MapScreen(
    viewModel: MapViewModel = hiltViewModel(),
    onBack: () -> Unit,
    onOpenField: (String) -> Unit
) {
    val uiState by viewModel.uiState.collectAsState()
    val prefs by viewModel.prefs.collectAsState()
    val farmCenter = prefs.farmLat?.let { lat -> prefs.farmLng?.let { lng -> MapCenter(lat, lng) } }
    var layer by remember { mutableStateOf(MapLayer.MAP) }
    Column(Modifier.fillMaxSize()) {
        MapTopBar(onBack)
        Box(Modifier.padding(horizontal = 16.dp)) {
            com.farmos.mobile.ui.design5.D5Segmented(
                options = listOf(stringResource(R.string.map_layer_map), stringResource(R.string.map_layer_satellite)),
                selectedIndex = if (layer == MapLayer.MAP) 0 else 1,
                onSelect = { layer = if (it == 0) MapLayer.MAP else MapLayer.SATELLITE }
            )
        }
        val fieldsCenter = remember(uiState.locatedFields) {
            if (uiState.locatedFields.isEmpty()) {
                null
            } else {
                val lats = uiState.locatedFields.map { it.latitude }
                val lngs = uiState.locatedFields.map { it.longitude }
                MapCenter(
                    (lats.min() + lats.max()) / 2.0,
                    (lngs.min() + lngs.max()) / 2.0
                )
            }
        }
        val center = fieldsCenter ?: farmCenter ?: DEFAULT_MAP_CENTER
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 12.dp)
        ) {
            SatelliteMap(
                center = center,
                zoom = if (farmCenter != null) 16f else 14f,
                pins = uiState.locatedFields.map { it.latitude to it.longitude },
                polygons = uiState.locatedFields.mapNotNull { field ->
                    field.polygon.takeIf { it.size >= 3 }
                },
                showMarker = false,
                placeMarker = false,
                farmCenter = farmCenter,
                homeCenter = farmCenter ?: center,
                layer = layer,
                onPinClick = { lat, lng ->
                    uiState.locatedFields
                        .minByOrNull {
                            val dLat = it.latitude - lat
                            val dLng = it.longitude - lng
                            dLat * dLat + dLng * dLng
                        }
                        ?.let { onOpenField(it.assetId) }
                },
                modifier = Modifier.fillMaxSize()
            )
            if (uiState.locatedFields.isEmpty()) {
                MapEmptyHint(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 14.dp)
                )
            } else {
                FieldPinList(
                    fields = uiState.locatedFields,
                    onOpenField = onOpenField,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 8.dp)
                        .heightIn(max = 200.dp)
                )
            }
        }
    }
}

@Composable
private fun MapTopBar(onBack: () -> Unit) {
    com.farmos.mobile.ui.design5.D5ScreenHeader(
        title = stringResource(R.string.menu_map),
        backLabel = stringResource(R.string.d5_farm),
        onBack = onBack
    )
}

@Composable
private fun MapEmptyHint(modifier: Modifier = Modifier) {
    val c = LocalFarmeezColors.current
    val t = LocalFarmText.current
    Box(
        modifier = modifier
            .d5Glass(RoundedCornerShape(14.dp), elevation = 5.dp)
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Text(
            text = stringResource(R.string.map_empty_title),
            style = t.Detail,
            color = c.d5ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun FieldPinList(
    fields: List<FieldPin>,
    onOpenField: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        item {
            Text(
                text = stringResource(R.string.map_located_fields),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp)
            )
        }
        items(fields, key = { it.assetId }) { pin ->
            Card(
                onClick = { onOpenField(pin.assetId) },
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(12.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AssetTypeEmoji(AssetType.FIELD)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = pin.name,
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = String.format(Locale.US, "%.5f, %.5f", pin.latitude, pin.longitude),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Icon(
                        Icons.AutoMirrored.Rounded.ArrowForward,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

