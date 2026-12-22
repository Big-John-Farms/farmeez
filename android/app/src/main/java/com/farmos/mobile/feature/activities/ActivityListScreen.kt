package com.farmos.mobile.feature.activities
import com.farmos.mobile.ui.theme.LocalFarmeezColors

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Agriculture
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Cake
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Eco
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.EventNote
import androidx.compose.material.icons.rounded.FactCheck
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.LocalGasStation
import androidx.compose.material.icons.rounded.MonitorHeart
import androidx.compose.material.icons.rounded.MonitorWeight
import androidx.compose.material.icons.rounded.PestControl
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Sell
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material.icons.rounded.Spa
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Vaccines
import androidx.compose.material.icons.rounded.Water
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.farmos.mobile.R
import com.farmos.mobile.ui.components.activityTypeAccent
import com.farmos.mobile.ui.components.activityTypeIcon
import com.farmos.mobile.data.local.entity.ActivityType
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import com.farmos.mobile.utils.AppDateFormats

// docs/03 §4 — global activity timeline, filterable by type. Reached from the dashboard
// "Recent Activity → View all" affordance; rows are display-only (no per-activity screen yet).
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActivityListScreen(
    viewModel: ActivityListViewModel = hiltViewModel(),
    onBack: () -> Unit = {},
    workerEntries: List<com.farmos.mobile.extension.ActivityListEntry> = emptyList()
) {
    val uiState by viewModel.uiState.collectAsState()
    val filter by viewModel.filter.collectAsState()
    var filterExpanded by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        com.farmos.mobile.ui.design5.D5ScreenHeader(
            title = stringResource(R.string.menu_activities),
            backLabel = stringResource(R.string.d5_farm),
            onBack = onBack
        )

        ExposedDropdownMenuBox(
            expanded = filterExpanded,
            onExpandedChange = { filterExpanded = it },
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
        ) {
            OutlinedTextField(
                value = filter?.let { activityTypeLabel(it) } ?: stringResource(R.string.activity_all_types),
                onValueChange = {},
                readOnly = true,
                label = { Text(stringResource(R.string.activity_filter)) },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = filterExpanded) },
                modifier = Modifier
                    .menuAnchor()
                    .fillMaxWidth()
            )
            ExposedDropdownMenu(
                expanded = filterExpanded,
                onDismissRequest = { filterExpanded = false }
            ) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.activity_all_types)) },
                    onClick = {
                        viewModel.setFilter(null)
                        filterExpanded = false
                    }
                )
                ActivityType.entries.forEach { type ->
                    DropdownMenuItem(
                        text = { Text(activityTypeLabel(type)) },
                        onClick = {
                            viewModel.setFilter(type)
                            filterExpanded = false
                        }
                    )
                }
            }
        }

        when (val state = uiState) {
            is ActivityListUiState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            is ActivityListUiState.Error -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(state.message, color = MaterialTheme.colorScheme.error)
            }
            is ActivityListUiState.Success ->
                if (state.rows.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            text = stringResource(R.string.activity_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(state.rows, key = { it.id }) { row -> ActivityCard(row, workerEntries) }
                    }
                }
        }
    }
}

@Composable
private fun ActivityCard(
    row: ActivityListViewModel.ActivityRow,
    workerEntries: List<com.farmos.mobile.extension.ActivityListEntry>
) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    activityTypeIcon(row.type),
                    contentDescription = null,
                    tint = activityTypeAccent(row.type),
                    modifier = Modifier.size(24.dp)
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = activityTypeLabel(row.type),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = row.assetName,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = formatActivityDate(row.startedAt),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            workerEntries.forEach { entry -> entry.Content(row.workerId) }
            row.notes?.let { notes ->
                Spacer(Modifier.height(4.dp))
                Text(
                    text = notes,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun activityTypeLabel(type: ActivityType): String = when (type) {
    ActivityType.PLANT -> stringResource(R.string.activity_type_plant)
    ActivityType.HARVEST -> stringResource(R.string.quick_harvest)
    ActivityType.WATER -> stringResource(R.string.quick_water)
    ActivityType.FERTILIZE -> stringResource(R.string.quick_fertilize)
    ActivityType.SPRAY -> stringResource(R.string.quick_spray)
    ActivityType.PRUNE -> stringResource(R.string.quick_prune)
    ActivityType.FEED -> stringResource(R.string.quick_feed)
    ActivityType.VACCINATE -> stringResource(R.string.quick_vaccinate)
    ActivityType.HEALTH_CHECK -> stringResource(R.string.quick_health_check)
    ActivityType.WEIGHT -> stringResource(R.string.quick_weight)
    ActivityType.BREEDING -> stringResource(R.string.activity_type_breeding)
    ActivityType.BIRTH -> stringResource(R.string.activity_type_birth)
    ActivityType.HATCH -> stringResource(R.string.activity_type_hatch)
    ActivityType.BUTCHER -> stringResource(R.string.quick_butcher)
    ActivityType.SALE -> stringResource(R.string.activity_type_sale)
    ActivityType.WATER_CHANGE -> stringResource(R.string.activity_type_water_change)
    ActivityType.CLEAN -> stringResource(R.string.activity_type_clean)
    ActivityType.MAINTENANCE -> stringResource(R.string.quick_service)
    ActivityType.FUEL -> stringResource(R.string.quick_fuel)
    ActivityType.PURCHASE -> stringResource(R.string.quick_restock)
    ActivityType.INVENTORY_ADJUSTMENT -> stringResource(R.string.quick_use)
    ActivityType.SPOILAGE -> stringResource(R.string.activity_type_spoilage)
    ActivityType.NOTE -> stringResource(R.string.quick_note)
    ActivityType.INSPECTION -> stringResource(R.string.quick_inspect)
    ActivityType.DEATH -> stringResource(R.string.activity_type_death)
    ActivityType.MOVEMENT -> stringResource(R.string.activity_type_movement)
}

private val activityListDateFormatter: DateTimeFormatter = AppDateFormats.of("d MMM yyyy")

private fun formatActivityDate(epochMillis: Long): String =
    Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).format(activityListDateFormatter)