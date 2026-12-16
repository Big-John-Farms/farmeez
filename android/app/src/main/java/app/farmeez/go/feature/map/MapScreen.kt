package app.farmeez.go.feature.map

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import app.farmeez.go.R
import app.farmeez.go.data.local.entity.AssetType
import app.farmeez.go.ui.components.AssetTypeEmoji
import app.farmeez.go.ui.components.MapCenter
import app.farmeez.go.ui.components.SatelliteMap
import app.farmeez.go.ui.theme.DarkCardSurface
import app.farmeez.go.ui.theme.FarmGreenPrimary
import app.farmeez.go.ui.theme.TextSecondary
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
    Column(Modifier.fillMaxSize()) {
        MapTopBar(onBack)
        val center = remember(uiState.locatedFields) {
            if (uiState.locatedFields.isEmpty()) {
                MapCenter(DEFAULT_MAP_LAT, DEFAULT_MAP_LNG)
            } else {
                val lats = uiState.locatedFields.map { it.latitude }
                val lngs = uiState.locatedFields.map { it.longitude }
                MapCenter(
                    (lats.min() + lats.max()) / 2.0,
                    (lngs.min() + lngs.max()) / 2.0
                )
            }
        }
        SatelliteMap(
            center = center,
            zoom = 14f,
            pins = uiState.locatedFields.map { it.latitude to it.longitude },
            polygons = uiState.locatedFields.mapNotNull { field ->
                field.polygon.takeIf { it.size >= 3 }
            },
            showMarker = false,
            placeMarker = false,
            homeCenter = center,
            onPinClick = { lat, lng ->
                uiState.locatedFields
                    .minByOrNull {
                        val dLat = it.latitude - lat
                        val dLng = it.longitude - lng
                        dLat * dLat + dLng * dLng
                    }
                    ?.let { onOpenField(it.assetId) }
            },
            modifier = Modifier
                .fillMaxWidth()
                .weight(0.55f)
                .padding(horizontal = 16.dp)
        )
        if (uiState.locatedFields.isEmpty()) {
            MapEmptyState(Modifier.weight(0.45f))
        } else {
            FieldPinList(uiState.locatedFields, onOpenField, Modifier.weight(0.45f))
        }
    }
}

@Composable
private fun MapTopBar(onBack: () -> Unit) {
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
            text = stringResource(R.string.menu_map),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 4.dp)
        )
    }
}

@Composable
private fun MapEmptyState(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            Icons.Rounded.Map,
            contentDescription = null,
            tint = FarmGreenPrimary,
            modifier = Modifier.size(48.dp)
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.map_empty_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = stringResource(R.string.map_empty_hint),
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
            textAlign = TextAlign.Center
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
                color = TextSecondary,
                modifier = Modifier.padding(top = 8.dp)
            )
        }
        items(fields, key = { it.assetId }) { pin ->
            Card(
                onClick = { onOpenField(pin.assetId) },
                colors = CardDefaults.cardColors(containerColor = DarkCardSurface),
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
                            color = TextSecondary
                        )
                    }
                    Icon(
                        Icons.AutoMirrored.Rounded.ArrowForward,
                        contentDescription = null,
                        tint = TextSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

private const val DEFAULT_MAP_LAT = 15.8700
private const val DEFAULT_MAP_LNG = 100.9925
