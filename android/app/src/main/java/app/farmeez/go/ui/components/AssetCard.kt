package app.farmeez.go.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.farmeez.go.R
import app.farmeez.go.data.local.entity.AssetEntity
import app.farmeez.go.data.local.entity.AssetStatus
import app.farmeez.go.ui.theme.AlertRed
import app.farmeez.go.ui.theme.ArchivedGrey
import app.farmeez.go.ui.theme.DarkCardSurface
import app.farmeez.go.ui.theme.FarmGreenPrimary
import app.farmeez.go.ui.theme.HarvestAmber
import app.farmeez.go.ui.theme.InfoBlue
import app.farmeez.go.ui.theme.TextSecondary

// docs/03 §9 — asset list item (min 64dp): status chip + icon, name, type, GPS/QR badges,
// subtitle. Tap anywhere → AssetDetail.
@Composable
fun AssetCard(
    asset: AssetEntity,
    typeLabel: String,
    subtitle: String? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = DarkCardSurface)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            StatusChip(asset.status, assetTypeEmoji(asset.type), accent = assetTypeAccent(asset.type))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = asset.name,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle ?: typeLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (asset.latitude != null && asset.longitude != null) {
                Icon(
                    Icons.Rounded.GpsFixed,
                    contentDescription = null,
                    tint = InfoBlue,
                    modifier = Modifier
                        .size(20.dp)
                        .padding(end = 4.dp)
                )
            }
            if (!asset.qrCodeId.isNullOrBlank()) {
                Icon(
                    Icons.Rounded.QrCode2,
                    contentDescription = null,
                    tint = TextSecondary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

// docs/03 §6 StatusChip — emoji + color, never color alone.
@Composable
fun StatusChip(status: AssetStatus, emoji: String, modifier: Modifier = Modifier, accent: Color = FarmGreenPrimary) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(accent.copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = emoji,
                fontSize = 15.sp,
                textAlign = TextAlign.Center
            )
        }
        Spacer(Modifier.width(4.dp))
        Text(
            text = stringResource(statusLabel(status)),
            style = MaterialTheme.typography.labelMedium,
            color = statusColor(status),
            maxLines = 1
        )
    }
}

private fun statusColor(status: AssetStatus): Color = when (status) {
    AssetStatus.HEALTHY -> FarmGreenPrimary
    AssetStatus.ATTENTION -> HarvestAmber
    AssetStatus.MAINTENANCE_DUE -> HarvestAmber
    AssetStatus.ARCHIVED, AssetStatus.SOLD, AssetStatus.RETIRED -> ArchivedGrey
}

private fun statusLabel(status: AssetStatus): Int = when (status) {
    AssetStatus.HEALTHY -> R.string.status_healthy
    AssetStatus.ATTENTION -> R.string.status_attention
    AssetStatus.MAINTENANCE_DUE -> R.string.status_maintenance_due
    AssetStatus.ARCHIVED -> R.string.status_archived
    AssetStatus.SOLD -> R.string.status_sold
    AssetStatus.RETIRED -> R.string.status_retired
}
