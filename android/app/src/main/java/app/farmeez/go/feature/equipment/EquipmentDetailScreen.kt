package app.farmeez.go.feature.equipment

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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import app.farmeez.go.R
import app.farmeez.go.data.local.entity.ActivityType
import app.farmeez.go.data.local.entity.AssetType
import app.farmeez.go.data.local.relation.ActivityWithDetails
import app.farmeez.go.data.local.relation.AssetWithEquipmentDetails
import app.farmeez.go.ui.components.QrLabelDialog
import app.farmeez.go.ui.components.QuickActionBar
import app.farmeez.go.ui.components.StatusChip
import app.farmeez.go.ui.components.activityTypeIcon
import app.farmeez.go.ui.components.activityTypeLabel
import app.farmeez.go.ui.components.assetTypeAccent
import app.farmeez.go.ui.components.assetTypeEmoji
import app.farmeez.go.ui.theme.AlertRed
import app.farmeez.go.ui.theme.DarkCardSurface
import app.farmeez.go.ui.theme.FarmGreenPrimary
import app.farmeez.go.ui.theme.TextSecondary
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import app.farmeez.go.utils.AppDateFormats

// docs/03 §8 + docs/02 §7 — equipment detail: header (name, status, QR), 72dp quick actions
// (Service/Fuel/Inspect/Note), information fields, activity timeline.
@Composable
fun EquipmentDetailScreen(
    viewModel: EquipmentDetailViewModel = hiltViewModel(),
    onBack: () -> Unit,
    onQuickAction: (ActivityType) -> Unit,
    onEdit: () -> Unit = {}
) {
    val uiState by viewModel.uiState.collectAsState()
    var showServiceDialog by remember { mutableStateOf(false) }
    var hoursInput by remember { mutableStateOf("") }

    Column(Modifier.fillMaxSize()) {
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
                text = stringResource(R.string.equipment_label),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 4.dp)
            )
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onEdit) {
                Icon(Icons.Rounded.Edit, contentDescription = stringResource(R.string.asset_edit))
            }
        }
        when (val state = uiState) {
            is EquipmentDetailUiState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            is EquipmentDetailUiState.Error -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(state.message, color = AlertRed)
            }
            is EquipmentDetailUiState.Success -> EquipmentDetailContent(
                state = state,
                onQuickAction = { type ->
                    if (type == ActivityType.MAINTENANCE) {
                        hoursInput = ""
                        showServiceDialog = true
                    } else {
                        onQuickAction(type)
                    }
                }
            )
        }
    }

    if (showServiceDialog) {
        AlertDialog(
            onDismissRequest = { showServiceDialog = false },
            title = { Text(stringResource(R.string.equipment_service_confirm_title)) },
            text = {
                Column {
                    Text(stringResource(R.string.equipment_service_confirm_body))
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = hoursInput,
                        onValueChange = { hoursInput = it.filter { c -> c.isDigit() || c == '.' } },
                        label = { Text(stringResource(R.string.field_hours_added)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showServiceDialog = false
                    viewModel.recordService(hoursInput.toDoubleOrNull() ?: 0.0)
                    onQuickAction(ActivityType.MAINTENANCE)
                }) { Text(stringResource(R.string.action_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { showServiceDialog = false }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }
}

@Composable
private fun EquipmentDetailContent(
    state: EquipmentDetailUiState.Success,
    onQuickAction: (ActivityType) -> Unit
) {
    val equipment = state.equipment
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { EquipmentHeader(equipment) }
        item {
            SectionTitle(stringResource(R.string.section_quick_actions))
            QuickActionBar(
                assetType = AssetType.EQUIPMENT,
                alwaysInclude = listOf(ActivityType.NOTE),
                onQuickAction = onQuickAction
            )
        }
        item {
            SectionTitle(stringResource(R.string.section_information))
            EquipmentInfoCard(equipment)
        }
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
        equipment.asset.notes?.let { notes ->
            item {
                SectionTitle(stringResource(R.string.section_notes))
                Card(
                    colors = CardDefaults.cardColors(containerColor = DarkCardSurface),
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
private fun EquipmentHeader(equipment: AssetWithEquipmentDetails) {
    var showQrLabel by remember { mutableStateOf(false) }
    Card(
        colors = CardDefaults.cardColors(containerColor = DarkCardSurface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = equipment.asset.name,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (!equipment.asset.qrCodeId.isNullOrBlank()) {
                    IconButton(onClick = { showQrLabel = true }) {
                        Icon(Icons.Rounded.QrCode2, contentDescription = equipment.asset.qrCodeId, tint = TextSecondary)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            StatusChip(equipment.asset.status, assetTypeEmoji(equipment.asset.type), accent = assetTypeAccent(equipment.asset.type))
        }
    }

    if (showQrLabel) {
        QrLabelDialog(asset = equipment.asset, onDismiss = { showQrLabel = false })
    }
}

// docs/03 §8 — information card: type-specific fields (type, brand, model, service schedule).
@Composable
private fun EquipmentInfoCard(equipment: AssetWithEquipmentDetails) {
    val d = equipment.details
    Card(
        colors = CardDefaults.cardColors(containerColor = DarkCardSurface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            InfoRow(stringResource(R.string.field_equipment_type), d?.equipmentType ?: "—")
            InfoRow(stringResource(R.string.field_brand), d?.brand ?: "—")
            InfoRow(stringResource(R.string.field_model), d?.model ?: "—")
            InfoRow(stringResource(R.string.field_serial), d?.serial ?: "—")
            InfoRow(stringResource(R.string.field_purchase_date), d?.purchaseDate?.let { formatDate(it) } ?: "—")
            InfoRow(stringResource(R.string.field_running_hours), d?.let { formatHours(it.runningHours) } ?: "—")
            InfoRow(stringResource(R.string.field_fuel_type), d?.fuelType ?: "—")
            InfoRow(stringResource(R.string.field_service_interval), d?.let {
                when {
                    it.serviceIntervalDays != null -> "${it.serviceIntervalDays} ${stringResource(R.string.unit_days)}"
                    it.serviceIntervalHours != null -> "${it.serviceIntervalHours} ${stringResource(R.string.unit_hours)}"
                    else -> "—"
                }
            } ?: "—")
            InfoRow(stringResource(R.string.field_next_service_date), d?.nextServiceDate?.let {
                val due = if (it < System.currentTimeMillis()) " · ${stringResource(R.string.equipment_service_due)}" else ""
                "${formatDate(it)}$due"
            } ?: "—")
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary,
            modifier = Modifier.width(140.dp)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun ActivityTimelineRow(activity: ActivityWithDetails) {
    Card(
        colors = CardDefaults.cardColors(containerColor = DarkCardSurface),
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
                tint = FarmGreenPrimary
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
                    color = TextSecondary
                )
            }
            activity.quantities.firstOrNull()?.let { q ->
                Text(
                    text = "${q.value} ${q.unit}",
                    style = MaterialTheme.typography.labelMedium,
                    color = FarmGreenPrimary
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
            Text(it.toString(), style = MaterialTheme.typography.labelLarge, color = TextSecondary)
        }
    }
}

@Composable
private fun MutedText(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = TextSecondary,
        modifier = Modifier.padding(vertical = 4.dp)
    )
}

private fun formatHours(hours: Double): String {
    val number = if (hours % 1.0 == 0.0) hours.toInt().toString() else hours.toString()
    return "$number h"
}

private val detailDateFormatter: DateTimeFormatter = AppDateFormats.of("d MMM yyyy")

private fun formatDate(epochMillis: Long): String =
    Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).format(detailDateFormatter)