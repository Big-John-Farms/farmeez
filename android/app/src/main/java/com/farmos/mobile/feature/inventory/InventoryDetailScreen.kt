package com.farmos.mobile.feature.inventory
import com.farmos.mobile.ui.components.ExtensionAssetDocs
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.farmos.mobile.R
import com.farmos.mobile.utils.formatMoney
import com.farmos.mobile.data.local.entity.ActivityType
import com.farmos.mobile.data.local.entity.AssetType
import com.farmos.mobile.data.local.relation.ActivityWithDetails
import com.farmos.mobile.data.local.relation.AssetWithInventoryDetails
import com.farmos.mobile.ui.components.QrLabelDialog
import com.farmos.mobile.ui.components.QuickActionBar
import com.farmos.mobile.ui.components.StatusChip
import com.farmos.mobile.ui.components.activityTypeAccent
import com.farmos.mobile.ui.components.activityTypeIcon
import com.farmos.mobile.ui.components.activityTypeLabel
import com.farmos.mobile.ui.components.assetTypeAccent
import com.farmos.mobile.ui.components.assetTypeEmoji
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import com.farmos.mobile.utils.AppDateFormats

// docs/03 §8 + docs/02 §8 — inventory detail: header (name, status, QR), 72dp quick actions
// (Restock/Use/Inspect/Note), information fields (incl. low-stock warning), activity timeline.
@Composable
fun InventoryDetailScreen(
    viewModel: InventoryDetailViewModel = hiltViewModel(),
    onBack: () -> Unit,
    onQuickAction: (ActivityType) -> Unit,
    onEdit: () -> Unit = {}
) {
    val uiState by viewModel.uiState.collectAsState()
    var showRestockDialog by rememberSaveable { mutableStateOf(false) }
    var showUseDialog by rememberSaveable { mutableStateOf(false) }
    var quantityInput by rememberSaveable { mutableStateOf("") }

    Column(Modifier.fillMaxSize()) {
        com.farmos.mobile.ui.design5.D5ScreenHeader(
            title = stringResource(R.string.inventory_label),
            backLabel = stringResource(R.string.d5_farm),
            onBack = onBack,
            trailing = {
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onEdit) {
                Icon(Icons.Rounded.Edit, contentDescription = stringResource(R.string.asset_edit))
                }
            }
        )
        when (val state = uiState) {
            is InventoryDetailUiState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            is InventoryDetailUiState.Error -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(state.message, color = MaterialTheme.colorScheme.error)
            }
            is InventoryDetailUiState.Success -> InventoryDetailContent(
                state = state,
                onQuickAction = { type ->
                    when (type) {
                        ActivityType.PURCHASE -> {
                            quantityInput = ""
                            showRestockDialog = true
                        }
                        ActivityType.INVENTORY_ADJUSTMENT -> {
                            quantityInput = ""
                            showUseDialog = true
                        }
                        else -> onQuickAction(type)
                    }
                }
            )
        }
    }

    if (showRestockDialog) {
        QuantityDialog(
            title = stringResource(R.string.inventory_restock_confirm_title),
            body = stringResource(R.string.inventory_restock_confirm_body),
            fieldLabel = stringResource(R.string.field_quantity_added),
            quantity = quantityInput,
            onQuantityChange = { quantityInput = it },
            onDismiss = { showRestockDialog = false },
            onConfirm = {
                showRestockDialog = false
                viewModel.restock(quantityInput.toDoubleOrNull() ?: 0.0)
                onQuickAction(ActivityType.PURCHASE)
            }
        )
    }

    if (showUseDialog) {
        QuantityDialog(
            title = stringResource(R.string.inventory_use_confirm_title),
            body = stringResource(R.string.inventory_use_confirm_body),
            fieldLabel = stringResource(R.string.field_quantity_used),
            quantity = quantityInput,
            onQuantityChange = { quantityInput = it },
            onDismiss = { showUseDialog = false },
            onConfirm = {
                showUseDialog = false
                viewModel.consume(quantityInput.toDoubleOrNull() ?: 0.0)
                onQuickAction(ActivityType.INVENTORY_ADJUSTMENT)
            }
        )
    }
}

@Composable
private fun QuantityDialog(
    title: String,
    body: String,
    fieldLabel: String,
    quantity: String,
    onQuantityChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                Text(body)
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = quantity,
                    onValueChange = { onQuantityChange(it.filter { c -> c.isDigit() || c == '.' }) },
                    label = { Text(fieldLabel) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(stringResource(R.string.action_confirm)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        }
    )
}

@Composable
private fun InventoryDetailContent(
    state: InventoryDetailUiState.Success,
    onQuickAction: (ActivityType) -> Unit
) {
    val item = state.item
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { InventoryHeader(item) }
        item {
            SectionTitle(stringResource(R.string.section_quick_actions))
            QuickActionBar(
                assetType = AssetType.INVENTORY_ITEM,
                alwaysInclude = listOf(ActivityType.NOTE),
                onQuickAction = onQuickAction
            )
        }
        item {
            SectionTitle(stringResource(R.string.section_information))
            InventoryInfoCard(item)
        }
        item { ExtensionAssetDocs(item.asset.id) }
        item {
            SectionTitle(
                title = stringResource(R.string.section_activities),
                count = state.activities.size
            )
        }
        if (state.activities.isEmpty()) {
            item { MutedText(stringResource(R.string.activity_empty)) }
        } else {
            items(state.activities.take(10)) { activity -> ActivityTimelineRow(activity) }
        }
        item.asset.notes?.let { notes ->
            item {
                SectionTitle(stringResource(R.string.section_notes))
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = notes,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        }
    }
}

// docs/03 §8 — header: name, status chip, QR badge.
@Composable
private fun InventoryHeader(item: AssetWithInventoryDetails) {
    var showQrLabel by remember { mutableStateOf(false) }
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = item.asset.name,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (!item.asset.qrCodeId.isNullOrBlank()) {
                    IconButton(onClick = { showQrLabel = true }) {
                        Icon(Icons.Rounded.QrCode2, contentDescription = item.asset.qrCodeId, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            StatusChip(item.asset.status, assetTypeEmoji(item.asset.type), accent = assetTypeAccent(item.asset.type))
        }
    }

    if (showQrLabel) {
        QrLabelDialog(asset = item.asset, onDismiss = { showQrLabel = false })
    }
}

// docs/03 §8 — information card: stock level, category, supplier; low-stock warning in red.
@Composable
private fun InventoryInfoCard(item: AssetWithInventoryDetails) {
    val d = item.details
    val lowStock = d != null && d.quantity <= d.minimumStock
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            InfoRow(stringResource(R.string.field_category), d?.category ?: "—")
            InfoRow(
                label = stringResource(R.string.field_quantity),
                value = d?.let { formatQuantity(it.quantity, it.unit) } ?: "—",
                valueColor = if (lowStock) MaterialTheme.colorScheme.error else null
            )
            InfoRow(stringResource(R.string.field_unit), d?.unit ?: "—")
            InfoRow(
                label = stringResource(R.string.field_minimum_stock),
                value = d?.let { formatQuantity(it.minimumStock, it.unit) } ?: "—"
            )
            InfoRow(stringResource(R.string.field_supplier), d?.supplier ?: "—")
            InfoRow(stringResource(R.string.field_unit_cost), d?.unitCost?.let { "${formatMoney(it)} / ${d.unit}" } ?: "—")
            if (lowStock) {
                Text(
                    text = stringResource(R.string.inventory_low_stock),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String, valueColor: androidx.compose.ui.graphics.Color? = null) {
    Row(Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(140.dp)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = valueColor ?: androidx.compose.ui.graphics.Color.Unspecified,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun ActivityTimelineRow(activity: ActivityWithDetails) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                activityTypeIcon(activity.activity.activityType),
                contentDescription = null,
                tint = activityTypeAccent(activity.activity.activityType)
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = activityTypeLabel(activity.activity.activityType),
                    style = MaterialTheme.typography.bodyLarge
                )
                Text(
                    text = formatDate(activity.activity.startedAt),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            activity.quantities.firstOrNull()?.let { q ->
                Text(
                    text = "${q.value} ${q.unit}",
                    style = MaterialTheme.typography.labelMedium,
                    color = LocalFarmeezColors.current.statusOk
                )
            }
        }
    }
}

@Composable
private fun SectionTitle(title: String, count: Int? = null) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f)
        )
        count?.let {
            Text(it.toString(), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun MutedText(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(vertical = 4.dp)
    )
}

private fun formatQuantity(quantity: Double, unit: String): String {
    val number = if (quantity % 1.0 == 0.0) quantity.toInt().toString() else quantity.toString()
    return "$number $unit"
}

private val detailDateFormatter: DateTimeFormatter = AppDateFormats.of("d MMM yyyy")

private fun formatDate(epochMillis: Long): String =
    Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).format(detailDateFormatter)