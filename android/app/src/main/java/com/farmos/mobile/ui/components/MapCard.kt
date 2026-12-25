package com.farmos.mobile.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.farmos.mobile.R

// docs/03 §6 — MapCard: satellite preview of a single location pin (+ optional field
// polygon) via SatelliteMap tiles. Tap opens the external maps app via caller-provided
// onClick. Offline falls back to the grid backdrop.
@Composable
fun MapCard(
    latitude: Double?,
    longitude: Double?,
    polygon: List<Pair<Double, Double>> = emptyList(),
    name: String? = null,
    onClick: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    Card(
        onClick = onClick,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
            .fillMaxWidth()
            .height(160.dp)  // R5 fixed presentational size
    ) {
        if (latitude == null || longitude == null) {
            MapCardEmptyState()
        } else {
            SatelliteMap(
                center = MapCenter(latitude, longitude),
                zoom = 16f,
                polygon = polygon,
                showMarker = true,
                placeMarker = false
            )
        }
    }
}

@Composable
private fun MapCardEmptyState() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(160.dp)  // R5 fixed presentational size
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            Icons.Rounded.Map,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(40.dp)
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.map_card_no_location),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}