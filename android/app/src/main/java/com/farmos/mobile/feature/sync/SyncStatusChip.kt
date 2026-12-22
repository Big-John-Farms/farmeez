package com.farmos.mobile.feature.sync

import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.farmeez.sync.SyncState
import app.farmeez.sync.SyncStatus
import com.farmos.mobile.R
import kotlinx.coroutines.delay

/** Dashboard top-bar Hub status chip (hidden until the phone has paired once). */
@Composable
fun SyncStatusChip(status: SyncStatus, onClick: () -> Unit) {
    if (!status.everPaired) return
    val now by produceState(System.currentTimeMillis(), status.lastSyncAt) {
        value = System.currentTimeMillis()
        while (true) {
            delay(30_000)
            value = System.currentTimeMillis()
        }
    }
    val label = when (status.state) {
        SyncState.UNREACHABLE, SyncState.WRONG_HUB -> stringResource(R.string.hub_pair_unreachable)
        SyncState.UNPAIRED_BY_HUB, SyncState.NOT_PAIRED -> stringResource(R.string.hub_not_paired)
        SyncState.SYNCING -> stringResource(R.string.hub_chip_syncing)
        else -> when {
            status.waiting > 0 -> stringResource(R.string.hub_chip_waiting, status.waiting)
            status.failed > 0 -> stringResource(R.string.hub_chip_failed, status.failed)
            status.lastSyncAt != null -> {
                val syncAt = status.lastSyncAt ?: now
                val rel = DateUtils.getRelativeTimeSpanString(
                    syncAt, now, DateUtils.MINUTE_IN_MILLIS
                ).toString()
                stringResource(R.string.hub_chip_synced, rel)
            }
            else -> stringResource(R.string.hub_chip_not_synced)
        }
    }
    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier
            .padding(start = 16.dp, end = 16.dp, bottom = 6.dp)
            .clickable(onClick = onClick)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium
            )
        }
    }
}
