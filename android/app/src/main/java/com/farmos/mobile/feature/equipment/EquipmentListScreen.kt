package com.farmos.mobile.feature.equipment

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
import com.farmos.mobile.data.local.relation.AssetWithEquipmentDetails
import com.farmos.mobile.ui.components.AssetCard
import com.farmos.mobile.ui.components.AssetTypeEmoji

// docs/02 §7 — equipment list per docs/03 §9 cards; service-due hint in subtitle when nextServiceDate passed.
@Composable
fun EquipmentListScreen(
    viewModel: EquipmentListViewModel = hiltViewModel(),
    onBack: () -> Unit,
    onAddEquipment: () -> Unit,
    onOpenEquipment: (String) -> Unit
) {
    val uiState by viewModel.uiState.collectAsState()
    Scaffold(
        topBar = { EquipmentTopBar(stringResource(R.string.asset_type_equipment), onBack) },
        floatingActionButton = {
            FloatingActionButton(
                onClick = onAddEquipment,
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary
            ) {
                Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.equipment_add))
            }
        }
    ) { innerPadding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (val state = uiState) {
                is EquipmentListUiState.Loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                is EquipmentListUiState.Empty -> EquipmentEmptyState(onAddEquipment)
                is EquipmentListUiState.Error -> EquipmentErrorState(state.message)
                is EquipmentListUiState.Success -> EquipmentList(state.equipment, onOpenEquipment)
            }
        }
    }
}

@Composable
private fun EquipmentList(
    equipment: List<AssetWithEquipmentDetails>,
    onOpenEquipment: (String) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(equipment, key = { it.asset.id }) { item ->
            val details = item.details
            val dueSuffix = details?.nextServiceDate?.let { next ->
                if (next < System.currentTimeMillis()) stringResource(R.string.equipment_service_due) else null
            }
            val subtitle = listOfNotNull(details?.equipmentType, details?.brand, details?.model, dueSuffix)
                .joinToString(" · ")
            AssetCard(
                asset = item.asset,
                typeLabel = stringResource(R.string.equipment_label),
                subtitle = subtitle.ifBlank { null },
                onClick = { onOpenEquipment(item.asset.id) }
            )
        }
    }
}

@Composable
private fun EquipmentEmptyState(onAddEquipment: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        AssetTypeEmoji(AssetType.EQUIPMENT, size = 64.dp)
        Spacer(Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.equipment_empty_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = stringResource(R.string.equipment_empty_subtitle),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(16.dp))
        Button(onClick = onAddEquipment) {
            Text(stringResource(R.string.equipment_add))
        }
    }
}

@Composable
private fun EquipmentErrorState(message: String) {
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
fun EquipmentTopBar(title: String, onBack: () -> Unit) {
    com.farmos.mobile.ui.design5.D5ScreenHeader(
        title = title,
        backLabel = stringResource(R.string.d5_farm),
        onBack = onBack
    )
}