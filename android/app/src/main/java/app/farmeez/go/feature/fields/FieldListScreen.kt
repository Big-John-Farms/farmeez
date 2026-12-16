package app.farmeez.go.feature.fields

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import app.farmeez.go.R
import app.farmeez.go.data.local.entity.AssetType
import app.farmeez.go.data.local.relation.AssetWithFieldDetails
import app.farmeez.go.ui.components.AssetCard
import app.farmeez.go.ui.components.AssetTypeEmoji
import app.farmeez.go.ui.theme.AlertRed
import app.farmeez.go.ui.theme.FarmSandOnPrimary
import app.farmeez.go.ui.theme.FarmSandPrimary
import app.farmeez.go.ui.theme.TextSecondary
import app.farmeez.go.utils.ThaiFarmUnitConverter

// docs/02 §2 — field list per docs/03 §9 cards; subtitle = formatted area (docs/04 §7 converter).
@Composable
fun FieldListScreen(
    viewModel: FieldListViewModel = hiltViewModel(),
    onBack: () -> Unit,
    onAddField: () -> Unit,
    onOpenField: (String) -> Unit,
    onOpenMap: () -> Unit = {}
) {
    val uiState by viewModel.uiState.collectAsState()
    Scaffold(
        topBar = { FieldTopBar(stringResource(R.string.asset_type_field), onBack, onOpenMap) },
        floatingActionButton = {
            FloatingActionButton(
                onClick = onAddField,
            containerColor = FarmSandPrimary,
            contentColor = FarmSandOnPrimary
            ) {
                Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.field_add))
            }
        }
    ) { innerPadding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (val state = uiState) {
                is FieldListUiState.Loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                is FieldListUiState.Empty -> FieldEmptyState(onAddField)
                is FieldListUiState.Error -> FieldErrorState(state.message)
                is FieldListUiState.Success -> FieldList(state.items, onOpenField)
            }
        }
    }
}

@Composable
private fun FieldList(
    items: List<AssetWithFieldDetails>,
    onOpenField: (String) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(items, key = { it.asset.id }) { item ->
            val subtitle = item.details?.let { formatArea(it.areaValue, it.areaUnit) }
            AssetCard(
                asset = item.asset,
                typeLabel = stringResource(R.string.field_label),
                subtitle = subtitle,
                onClick = { onOpenField(item.asset.id) }
            )
        }
    }
}

@Composable
private fun FieldEmptyState(onAddField: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        AssetTypeEmoji(AssetType.FIELD, fontSize = 64.sp)
        Spacer(Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.field_empty_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = stringResource(R.string.field_empty_subtitle),
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(16.dp))
        Button(onClick = onAddField) {
            Text(stringResource(R.string.field_add))
        }
    }
}

@Composable
private fun FieldErrorState(message: String) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = stringResource(R.string.dashboard_error),
            style = MaterialTheme.typography.titleMedium,
            color = AlertRed
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
fun FieldTopBar(title: String, onBack: () -> Unit, onOpenMap: () -> Unit = {}) {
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
            text = title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .weight(1f)
                .padding(start = 4.dp)
        )
        IconButton(onClick = onOpenMap) {
            Icon(Icons.Rounded.Map, contentDescription = stringResource(R.string.menu_map))
        }
    }
}

/** "5 rai" / "1,600 sqm" — code → localized label via the UI layer (converter stays resource-free). */
@Composable
fun formatArea(value: Double, unit: String): String =
    "${ThaiFarmUnitConverter.formatNumber(value)} ${areaUnitLabel(unit)}"

@Composable
fun areaUnitLabel(unit: String): String = when (unit) {
    "sqm" -> stringResource(R.string.unit_sqm)
    "rai" -> stringResource(R.string.unit_rai)
    "ngan" -> stringResource(R.string.unit_ngan)
    "sqwa" -> stringResource(R.string.unit_sqwa)
    else -> unit
}
