package app.farmeez.go.feature.plants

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
import app.farmeez.go.R
import app.farmeez.go.data.local.entity.AssetType
import app.farmeez.go.ui.components.AssetCard
import app.farmeez.go.ui.components.AssetTypeEmoji
import app.farmeez.go.ui.theme.AlertRed
import app.farmeez.go.ui.theme.FarmSandOnPrimary
import app.farmeez.go.ui.theme.FarmSandPrimary
import app.farmeez.go.ui.theme.TextSecondary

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
                containerColor = FarmSandPrimary,
                contentColor = FarmSandOnPrimary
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
private fun PlantList(plants: List<app.farmeez.go.data.local.relation.AssetWithPlantDetails>, onOpenPlant: (String) -> Unit) {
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
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        AssetTypeEmoji(AssetType.PLANT, fontSize = 64.sp)
        Spacer(Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.plant_empty_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = stringResource(R.string.plant_empty_subtitle),
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(16.dp))
        androidx.compose.material3.Button(onClick = onAddPlant) {
            Text(stringResource(R.string.plant_add))
        }
    }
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
fun PlantTopBar(title: String, onBack: () -> Unit) {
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
            modifier = Modifier.padding(start = 4.dp)
        )
    }
}
