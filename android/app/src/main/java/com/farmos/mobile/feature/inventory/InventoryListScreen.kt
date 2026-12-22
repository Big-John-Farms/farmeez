package com.farmos.mobile.feature.inventory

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
import com.farmos.mobile.R
import com.farmos.mobile.data.local.entity.AssetType
import com.farmos.mobile.data.local.relation.AssetWithInventoryDetails
import com.farmos.mobile.ui.components.AssetCard
import com.farmos.mobile.ui.components.AssetTypeEmoji

// docs/02 §8 — inventory list per docs/03 §9 cards; low-stock suffix when quantity <= minimumStock.
@Composable
fun InventoryListScreen(
    viewModel: InventoryListViewModel = hiltViewModel(),
    onBack: () -> Unit,
    onAddItem: () -> Unit,
    onOpenItem: (String) -> Unit
) {
    val uiState by viewModel.uiState.collectAsState()
    Scaffold(
        topBar = { InventoryTopBar(stringResource(R.string.asset_type_inventory), onBack) },
        floatingActionButton = {
            FloatingActionButton(
                onClick = onAddItem,
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary
            ) {
                Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.inventory_add))
            }
        }
    ) { innerPadding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (val state = uiState) {
                is InventoryListUiState.Loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                is InventoryListUiState.Empty -> InventoryEmptyState(onAddItem)
                is InventoryListUiState.Error -> InventoryErrorState(state.message)
                is InventoryListUiState.Success -> InventoryList(state.items, onOpenItem)
            }
        }
    }
}

@Composable
private fun InventoryList(
    items: List<AssetWithInventoryDetails>,
    onOpenItem: (String) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(items, key = { it.asset.id }) { item ->
            val details = item.details
            val lowStockSuffix = details?.let {
                if (it.quantity <= it.minimumStock) stringResource(R.string.inventory_low_stock) else null
            }
            val subtitle = listOfNotNull(
                details?.category,
                details?.let { formatQuantity(it.quantity, it.unit) },
                lowStockSuffix
            ).joinToString(" · ")
            AssetCard(
                asset = item.asset,
                typeLabel = stringResource(R.string.inventory_label),
                subtitle = subtitle.ifBlank { null },
                onClick = { onOpenItem(item.asset.id) }
            )
        }
    }
}

@Composable
private fun InventoryEmptyState(onAddItem: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        AssetTypeEmoji(AssetType.INVENTORY_ITEM, size = 64.dp)
        Spacer(Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.inventory_empty_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = stringResource(R.string.inventory_empty_subtitle),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(16.dp))
        Button(onClick = onAddItem) {
            Text(stringResource(R.string.inventory_add))
        }
    }
}

@Composable
private fun InventoryErrorState(message: String) {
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
fun InventoryTopBar(title: String, onBack: () -> Unit) {
    com.farmos.mobile.ui.design5.D5ScreenHeader(
        title = title,
        backLabel = stringResource(R.string.d5_farm),
        onBack = onBack
    )
}

private fun formatQuantity(quantity: Double, unit: String): String {
    val number = if (quantity % 1.0 == 0.0) quantity.toInt().toString() else quantity.toString()
    return "$number $unit"
}