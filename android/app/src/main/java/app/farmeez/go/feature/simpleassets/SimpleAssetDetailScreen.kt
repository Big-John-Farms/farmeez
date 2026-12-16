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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import app.farmeez.go.R
import app.farmeez.go.data.local.entity.ActivityType
import app.farmeez.go.data.local.entity.AssetEntity
import app.farmeez.go.data.local.entity.AssetStatus
import app.farmeez.go.data.local.entity.AssetType
import app.farmeez.go.data.local.relation.ActivityWithDetails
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

// Generic detail for BUILDING/INFRASTRUCTURE/LOCATION (docs/01 §1 line 99): header
// (name, status, QR), 72dp quick actions, base information, notes, activity timeline.
@Composable
fun SimpleAssetDetailScreen(
    assetType: AssetType,
    viewModel: SimpleAssetDetailViewModel = hiltViewModel(),
    onBack: () -> Unit,
    onQuickAction: (ActivityType) -> Unit,
    onEdit: () -> Unit = {}
) {
    val uiState by viewModel.uiState.collectAsState()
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
                text = stringResource(typeLabelRes(assetType)),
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
            is SimpleAssetDetailUiState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            is SimpleAssetDetailUiState.Error -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(state.message, color = AlertRed)
            }
            is SimpleAssetDetailUiState.Success -> SimpleDetailContent(
                state = state,
                assetType = assetType,
                onQuickAction = onQuickAction
            )
        }
    }
}

@Composable
private fun SimpleDetailContent(
    state: SimpleAssetDetailUiState.Success,
    assetType: AssetType,
    onQuickAction: (ActivityType) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { SimpleHeader(state.asset) }
        item {
            SectionTitle(stringResource(R.string.section_quick_actions))
            QuickActionBar(
                assetType = assetType,
                alwaysInclude = listOf(ActivityType.NOTE),
                onQuickAction = onQuickAction
            )
        }
        item {
            SectionTitle(stringResource(R.string.section_information))
            SimpleInfoCard(state.asset)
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
        state.asset.notes?.let { notes ->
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

@Composable
private fun SimpleHeader(asset: AssetEntity) {
    var showQrLabel by remember { mutableStateOf(false) }
    Card(
        colors = CardDefaults.cardColors(containerColor = DarkCardSurface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = asset.name,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (!asset.qrCodeId.isNullOrBlank()) {
                    IconButton(onClick = { showQrLabel = true }) {
                        Icon(Icons.Rounded.QrCode2, contentDescription = asset.qrCodeId, tint = TextSecondary)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            StatusChip(asset.status, assetTypeEmoji(asset.type), accent = assetTypeAccent(asset.type))
        }
    }

    if (showQrLabel) {
        QrLabelDialog(asset = asset, onDismiss = { showQrLabel = false })
    }
}

@Composable
private fun SimpleInfoCard(asset: AssetEntity) {
    Card(
        colors = CardDefaults.cardColors(containerColor = DarkCardSurface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            InfoRow(stringResource(R.string.field_status), stringResource(statusLabel(asset.status)))
            InfoRow(
                label = stringResource(R.string.field_created),
                value = formatDate(asset.createdAt)
            )
            asset.latitude?.let { lat ->
                asset.longitude?.let { lng ->
                    InfoRow(
                        label = stringResource(R.string.field_coordinates),
                        value = String.format(java.util.Locale.US, "%.6f, %.6f", lat, lng)
                    )
                }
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
            color = TextSecondary,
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

private fun typeLabelRes(type: AssetType): Int = when (type) {
    AssetType.BUILDING -> R.string.asset_type_building
    AssetType.INFRASTRUCTURE -> R.string.asset_type_infrastructure
    AssetType.LOCATION -> R.string.asset_type_location
    else -> 0
}

private fun statusLabel(status: AssetStatus): Int = when (status) {
    AssetStatus.HEALTHY -> R.string.status_healthy
    AssetStatus.ATTENTION -> R.string.status_attention
    AssetStatus.MAINTENANCE_DUE -> R.string.status_maintenance_due
    AssetStatus.ARCHIVED -> R.string.status_archived
    AssetStatus.SOLD -> R.string.status_sold
    AssetStatus.RETIRED -> R.string.status_retired
}

private val detailDateFormatter: DateTimeFormatter = AppDateFormats.of("d MMM yyyy")

private fun formatDate(epochMillis: Long): String =
    Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).format(detailDateFormatter)