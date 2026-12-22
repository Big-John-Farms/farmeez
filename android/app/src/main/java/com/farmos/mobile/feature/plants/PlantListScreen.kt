package com.farmos.mobile.feature.plants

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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.farmos.mobile.R
import com.farmos.mobile.data.local.entity.AssetType
import com.farmos.mobile.ui.components.AssetCard
import com.farmos.mobile.ui.components.AssetTypeEmoji

// Plant list per docs/03 §9 cards; Loading/Success/Empty/Error (docs/05 §4 checklist).
@Composable
fun PlantListScreen(
    viewModel: PlantListViewModel = hiltViewModel(),
    onBack: () -> Unit,
    onAddPlant: () -> Unit,
    onOpenPlant: (String) -> Unit
) {
    val uiState by viewModel.uiState.collectAsState()
    Scaffold(
        topBar = { PlantTopBar(stringResource(R.string.asset_type_plant), onBack) },
        floatingActionButton = {
            FloatingActionButton(
                onClick = onAddPlant,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            ) {
                Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.plant_add))
            }
        }
    ) { innerPadding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (val state = uiState) {
                is PlantListUiState.Loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                is PlantListUiState.Empty -> PlantEmptyState(onAddPlant)
                is PlantListUiState.Error -> PlantErrorState(state.message)
                is PlantListUiState.Success -> PlantList(state.plants, onOpenPlant)
            }
        }
    }
}

@Composable
private fun PlantList(plants: List<com.farmos.mobile.data.local.relation.AssetWithPlantDetails>, onOpenPlant: (String) -> Unit) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(plants, key = { it.asset.id }) { plant ->
            val details = plant.details
            val subtitle = listOfNotNull(
                details?.species,
                details?.variety
            ).joinToString(" · ")
            AssetCard(
                asset = plant.asset,
                typeLabel = stringResource(R.string.plant_label),
                subtitle = subtitle.ifBlank { null },
                onClick = { onOpenPlant(plant.asset.id) }
            )
        }
    }
}

@Composable
private fun PlantEmptyState(onAddPlant: () -> Unit) {
    com.farmos.mobile.ui.design5.D5EmptyState(
        icon = com.farmos.mobile.ui.design5.assetTypeIcon(AssetType.PLANT),
        message = stringResource(R.string.plant_empty_title),
        buttonText = stringResource(R.string.plant_add),
        onButton = onAddPlant
    )
}

@Composable
private fun PlantErrorState(message: String) {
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
            color = MaterialTheme.colorScheme.error
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
fun PlantTopBar(title: String, onBack: () -> Unit) {
    com.farmos.mobile.ui.design5.D5ScreenHeader(
        title = title,
        backLabel = stringResource(R.string.d5_farm),
        onBack = onBack
    )
}
