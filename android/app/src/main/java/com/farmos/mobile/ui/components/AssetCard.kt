package com.farmos.mobile.ui.components
import com.farmos.mobile.ui.theme.LocalFarmeezColors

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.farmos.mobile.R
import com.farmos.mobile.data.local.entity.AssetEntity
import com.farmos.mobile.data.local.entity.AssetStatus
import com.farmos.mobile.ui.design5.D5IconBadge
import com.farmos.mobile.ui.design5.assetTypeIcon
import com.farmos.mobile.ui.design5.assetWorkColor
import com.farmos.mobile.ui.design5.d5Glass
import com.farmos.mobile.ui.theme.LocalFarmText

// docs/03 §9 — asset list item in design 5: glass card row, family icon badge,
// name, subtitle and status, GPS/QR badges, chevron. Tap → AssetDetail.
@Composable
fun AssetCard(
    asset: AssetEntity,
    typeLabel: String,
    subtitle: String? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = LocalFarmeezColors.current
    val t = LocalFarmText.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .d5Glass(RoundedCornerShape(16.dp), elevation = 5.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        D5IconBadge(assetTypeIcon(asset.type), assetWorkColor(asset.type), size = 44.dp, iconSize = 26.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = asset.name,
                style = t.RowName,
                color = c.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle ?: typeLabel,
                style = t.Detail,
                color = c.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = when (asset.status) {
                        AssetStatus.HEALTHY -> Icons.Rounded.CheckCircle
                        AssetStatus.ATTENTION -> Icons.Rounded.Warning
                        AssetStatus.MAINTENANCE_DUE -> Icons.Rounded.Build
                        else -> Icons.Rounded.CheckCircle
                    },
                    contentDescription = null,
                    tint = statusColor(asset.status),
                    modifier = Modifier.size(14.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = stringResource(statusLabel(asset.status)),
                    style = t.Detail,
                    color = statusColor(asset.status),
                    maxLines = 1
                )
            }
        }
        if (asset.latitude != null && asset.longitude != null) {
            Icon(
                Icons.Rounded.GpsFixed,
                contentDescription = null,
                tint = c.statusWater,
                modifier = Modifier.size(18.dp).padding(end = 2.dp)
            )
        }
        if (!asset.qrCodeId.isNullOrBlank()) {
            Icon(
                Icons.Rounded.QrCode2,
                contentDescription = null,
                tint = c.muted,
                modifier = Modifier.size(18.dp)
            )
        }
        Icon(
            Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = c.muted,
            modifier = Modifier.size(20.dp)
        )
    }
}

// Kept for detail screens: status icon + color word, never color alone.
@Composable
fun StatusChip(status: AssetStatus, emoji: String, modifier: Modifier = Modifier, accent: Color = LocalFarmeezColors.current.statusOk) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = when (status) {
                AssetStatus.HEALTHY -> Icons.Rounded.CheckCircle
                AssetStatus.ATTENTION -> Icons.Rounded.Warning
                AssetStatus.MAINTENANCE_DUE -> Icons.Rounded.Build
                else -> Icons.Rounded.CheckCircle
            },
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(4.dp))
        Text(
            text = stringResource(statusLabel(status)),
            style = MaterialTheme.typography.labelMedium,
            color = statusColor(status),
            maxLines = 1
        )
    }
}

@Composable
private fun statusColor(status: AssetStatus): Color = when (status) {
    AssetStatus.HEALTHY -> LocalFarmeezColors.current.statusOk
    AssetStatus.ATTENTION -> LocalFarmeezColors.current.statusWarn
    AssetStatus.MAINTENANCE_DUE -> LocalFarmeezColors.current.statusWarn
    AssetStatus.ARCHIVED, AssetStatus.SOLD, AssetStatus.RETIRED -> LocalFarmeezColors.current.muted
}

private fun statusLabel(status: AssetStatus): Int = when (status) {
    AssetStatus.HEALTHY -> R.string.status_healthy
    AssetStatus.ATTENTION -> R.string.status_attention
    AssetStatus.MAINTENANCE_DUE -> R.string.status_maintenance_due
    AssetStatus.ARCHIVED -> R.string.status_archived
    AssetStatus.SOLD -> R.string.status_sold
    AssetStatus.RETIRED -> R.string.status_retired
}
