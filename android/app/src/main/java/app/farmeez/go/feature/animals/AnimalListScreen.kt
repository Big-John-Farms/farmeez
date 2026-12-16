package app.farmeez.go.feature.animals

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
import app.farmeez.go.data.local.relation.AssetWithAnimalDetails
import app.farmeez.go.ui.components.AssetCard
import app.farmeez.go.ui.components.AssetTypeEmoji
import app.farmeez.go.ui.theme.AlertRed
import app.farmeez.go.ui.theme.FarmSandOnPrimary
import app.farmeez.go.ui.theme.FarmSandPrimary
import app.farmeez.go.ui.theme.TextSecondary

// docs/02 §6 — animal list per docs/03 §9 cards; Loading/Success/Empty/Error (docs/05 §4).
@Composable
fun AnimalListScreen(
    viewModel: AnimalListViewModel = hiltViewModel(),
    onBack: () -> Unit,
    onAddAnimal: () -> Unit,
    onOpenAnimal: (String) -> Unit
) {
    val uiState by viewModel.uiState.collectAsState()
    Scaffold(
        topBar = { AnimalTopBar(stringResource(R.string.asset_type_animal), onBack) },
        floatingActionButton = {
            FloatingActionButton(
                onClick = onAddAnimal,
            containerColor = FarmSandPrimary,
            contentColor = FarmSandOnPrimary
            ) {
                Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.animal_add))
            }
        }
    ) { innerPadding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (val state = uiState) {
                is AnimalListUiState.Loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                is AnimalListUiState.Empty -> AnimalEmptyState(onAddAnimal)
                is AnimalListUiState.Error -> AnimalErrorState(state.message)
                is AnimalListUiState.Success -> AnimalList(state.animals, onOpenAnimal)
            }
        }
    }
}

@Composable
private fun AnimalList(animals: List<AssetWithAnimalDetails>, onOpenAnimal: (String) -> Unit) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(animals, key = { it.asset.id }) { animal ->
            val details = animal.details
            val groupSuffix = if (details?.isGroup == true && (details.groupCount ?: 1) > 1) {
                "×${details.groupCount}"
            } else {
                null
            }
            val subtitle = listOfNotNull(details?.species, details?.breed, groupSuffix).joinToString(" · ")
            AssetCard(
                asset = animal.asset,
                typeLabel = stringResource(R.string.animal_label),
                subtitle = subtitle.ifBlank { null },
                onClick = { onOpenAnimal(animal.asset.id) }
            )
        }
    }
}

@Composable
private fun AnimalEmptyState(onAddAnimal: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        AssetTypeEmoji(AssetType.ANIMAL, fontSize = 64.sp)
        Spacer(Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.animal_empty_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = stringResource(R.string.animal_empty_subtitle),
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(16.dp))
        Button(onClick = onAddAnimal) {
            Text(stringResource(R.string.animal_add))
        }
    }
}

@Composable
private fun AnimalErrorState(message: String) {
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
fun AnimalTopBar(title: String, onBack: () -> Unit) {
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
