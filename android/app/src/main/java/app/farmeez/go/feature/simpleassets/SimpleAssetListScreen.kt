package app.farmeez.go.feature.simpleassets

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import app.farmeez.go.R
import app.farmeez.go.data.local.entity.AssetType
import app.farmeez.go.ui.components.AssetCard
import app.farmeez.go.ui.theme.AlertRed
import app.farmeez.go.ui.theme.FarmSandOnPrimary
import app.farmeez.go.ui.theme.FarmSandPrimary
import app.farmeez.go.ui.theme.TextSecondary

// Generic list for BUILDING/INFRASTRUCTURE/LOCATION (docs/01 §1 line 99) — same card
// layout as the Asset types, distinct per-type labels/emoji from the AssetCard.
@Composable
fun SimpleAssetListScreen(
    type: AssetType,
    viewModel: SimpleAssetListViewModel = hiltViewModel(),
    onBack: () -> Unit,
    onAdd: () -> Unit,
    onOpen: (String) -> Unit
) {
    val uiState by viewModel.uiState.collectAsState()
    val typeLabel = stringResource(typeLabelRes(type))
    Scaffold(
        topBar = {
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
                    text = typeLabel,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(start = 4.dp)
                )
            }
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = onAdd,
                containerColor = FarmSandPrimary,
                contentColor = FarmSandOnPrimary
            ) {
                Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.quick_add_asset))
            }
        }
    ) { innerPadding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (val state = uiState) {
                is SimpleAssetListUiState.Loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                is SimpleAssetListUiState.Empty -> SimpleEmptyState(type)
                is SimpleAssetListUiState.Error -> Text(
                    state.message,
                    color = AlertRed,
                    modifier = Modifier.align(Alignment.Center)
                )
                is SimpleAssetListUiState.Success -> LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(state.items) { asset ->
                        AssetCard(
                            asset = asset,
                            typeLabel = typeLabel,
                            subtitle = null,
                            onClick = { onOpen(asset.id) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SimpleEmptyState(type: AssetType) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = stringResource(emptyTitleRes(type)),
            style = MaterialTheme.typography.titleMedium,
            color = TextSecondary
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(emptySubtitleRes(type)),
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary
        )
    }
}

private fun typeLabelRes(type: AssetType): Int = when (type) {
    AssetType.BUILDING -> R.string.asset_type_building
    AssetType.INFRASTRUCTURE -> R.string.asset_type_infrastructure
    AssetType.LOCATION -> R.string.asset_type_location
    else -> 0
}

private fun emptyTitleRes(type: AssetType): Int = when (type) {
    AssetType.BUILDING -> R.string.building_empty_title
    AssetType.INFRASTRUCTURE -> R.string.infrastructure_empty_title
    AssetType.LOCATION -> R.string.location_empty_title
    else -> R.string.building_empty_title
}

private fun emptySubtitleRes(type: AssetType): Int = when (type) {
    AssetType.BUILDING -> R.string.building_empty_subtitle
    AssetType.INFRASTRUCTURE -> R.string.infrastructure_empty_subtitle
    AssetType.LOCATION -> R.string.location_empty_subtitle
    else -> R.string.building_empty_subtitle
}