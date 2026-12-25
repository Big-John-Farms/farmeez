package com.farmos.mobile.feature.notifications

import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Agriculture
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Cake
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material.icons.rounded.Thunderstorm
import androidx.compose.material.icons.rounded.Vaccines
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.farmos.mobile.R
import com.farmos.mobile.data.local.entity.NotificationEntity
import com.farmos.mobile.data.local.entity.NotificationType
import com.farmos.mobile.ui.design5.D5IconBadge
import com.farmos.mobile.ui.design5.D5ScreenHeader
import com.farmos.mobile.ui.design5.D5ToolbarTextButton
import com.farmos.mobile.ui.design5.D5WorkAnimals
import com.farmos.mobile.ui.design5.D5WorkCheck
import com.farmos.mobile.ui.design5.D5WorkFeed
import com.farmos.mobile.ui.design5.D5WorkFields
import com.farmos.mobile.ui.design5.D5WorkFix
import com.farmos.mobile.ui.design5.D5WorkHarvest
import com.farmos.mobile.ui.design5.D5WorkMedicine
import com.farmos.mobile.ui.design5.D5WorkPlants
import com.farmos.mobile.ui.design5.D5WorkSupplies
import com.farmos.mobile.ui.design5.D5WorkWater
import com.farmos.mobile.ui.design5.d5Glass
import com.farmos.mobile.ui.design5.d5fill
import com.farmos.mobile.ui.design5.d5ink
import com.farmos.mobile.ui.design5.d5red
import com.farmos.mobile.ui.design5.d5sub
import com.farmos.mobile.ui.design5.d5tint
import com.farmos.mobile.ui.theme.LocalFarmText
import com.farmos.mobile.ui.theme.LocalFarmeezColors

// docs/03 §4 — in-app notification center: WorkManager rows (Step 20), newest first; unread
// rows show a tint dot, tapping one marks it read.
@Composable
fun NotificationsScreen(
    viewModel: NotificationsViewModel = hiltViewModel(),
    onBack: () -> Unit = {}
) {
    val uiState by viewModel.uiState.collectAsState()
    val unreadCount by viewModel.unreadCount.collectAsState()

    Column(Modifier.fillMaxSize()) {
        D5ScreenHeader(
            title = stringResource(R.string.notifications_title),
            backLabel = stringResource(R.string.d5_farm),
            onBack = onBack,
            trailing = {
                if (unreadCount > 0) {
                    D5ToolbarTextButton(
                        text = stringResource(R.string.notifications_mark_all_read),
                        onClick = viewModel::markAllRead
                    )
                }
            }
        )

        when (val state = uiState) {
            is NotificationsUiState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = LocalFarmeezColors.current.d5tint)
            }
            is NotificationsUiState.Error -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    state.message,
                    style = LocalFarmText.current.Body,
                    color = LocalFarmeezColors.current.d5red
                )
            }
            is NotificationsUiState.Empty -> NotificationsEmpty()
            is NotificationsUiState.Success ->
                if (state.items.isEmpty()) {
                    NotificationsEmpty()
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(state.items, key = { it.id }) { item ->
                            NotificationCard(item, viewModel::open)
                        }
                    }
                }
        }
    }
}

@Composable
private fun NotificationsEmpty() {
    val c = LocalFarmeezColors.current
    val t = LocalFarmText.current
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 32.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(CircleShape)
                    .background(c.d5fill),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Rounded.NotificationsNone,
                    contentDescription = null,
                    tint = c.d5sub,
                    modifier = Modifier.size(36.dp)
                )
            }
            Spacer(Modifier.height(14.dp))
            Text(
                text = stringResource(R.string.notifications_empty),
                style = t.Body,
                color = c.d5sub,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun NotificationCard(item: NotificationEntity, onOpen: (NotificationEntity) -> Unit) {
    val c = LocalFarmeezColors.current
    val t = LocalFarmText.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .d5Glass(RoundedCornerShape(16.dp), elevation = 5.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            D5IconBadge(
                icon = notificationTypeIcon(item.type),
                color = notificationTypeColor(item.type)
            )
            Spacer(Modifier.size(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    style = if (item.isRead) t.Body else t.RowName,
                    fontWeight = if (item.isRead) FontWeight.Normal else FontWeight.SemiBold,
                    color = if (item.isRead) c.d5sub else c.d5ink,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (item.body.isNotBlank()) {
                    Text(
                        text = item.body,
                        style = t.Detail,
                        color = c.d5sub,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = relativeTime(item.createdAt),
                    style = t.Detail,
                    color = c.d5sub
                )
            }
            if (!item.isRead) {
                Spacer(Modifier.size(8.dp))
                Box(
                    Modifier
                        .size(10.dp)
                        .background(c.d5tint, CircleShape)
                )
            }
        }
    }
}

private fun notificationTypeIcon(type: NotificationType): ImageVector = when (type) {
    NotificationType.TASK_DUE -> Icons.Rounded.TaskAlt
    NotificationType.TASK_UPCOMING -> Icons.Rounded.Event
    NotificationType.TASK_OVERDUE -> Icons.Rounded.CheckCircle
    NotificationType.MAINTENANCE_DUE -> Icons.Rounded.Build
    NotificationType.HARVEST_REMINDER -> Icons.Rounded.Agriculture
    NotificationType.VACCINATION_REMINDER -> Icons.Rounded.Vaccines
    NotificationType.BIRTH_EXPECTED -> Icons.Rounded.Cake
    NotificationType.EXPIRY_REMINDER -> Icons.Rounded.DeleteSweep
    NotificationType.LOW_INVENTORY -> Icons.Rounded.Inventory2
    NotificationType.WEATHER_ALERT -> Icons.Rounded.Thunderstorm
    NotificationType.BACKUP_REMINDER -> Icons.Rounded.Backup
    NotificationType.PHONE_BACKUP_REMINDER -> Icons.Rounded.Save
    NotificationType.AI_INSIGHT -> Icons.Rounded.Lightbulb
}

private fun notificationTypeColor(type: NotificationType): Color = when (type) {
    NotificationType.TASK_DUE,
    NotificationType.TASK_UPCOMING,
    NotificationType.TASK_OVERDUE -> D5WorkCheck
    NotificationType.MAINTENANCE_DUE -> D5WorkFix
    NotificationType.HARVEST_REMINDER -> D5WorkHarvest
    NotificationType.VACCINATION_REMINDER -> D5WorkMedicine
    NotificationType.BIRTH_EXPECTED -> D5WorkAnimals
    NotificationType.EXPIRY_REMINDER,
    NotificationType.LOW_INVENTORY -> D5WorkSupplies
    NotificationType.WEATHER_ALERT -> D5WorkWater
    NotificationType.BACKUP_REMINDER -> D5WorkFeed
    NotificationType.PHONE_BACKUP_REMINDER -> D5WorkFeed
    NotificationType.AI_INSIGHT -> D5WorkPlants
}

@Composable
private fun relativeTime(epochMillis: Long): String {
    val minutes = (System.currentTimeMillis() - epochMillis) / 60_000
    return when {
        minutes < 1 -> stringResource(R.string.notif_time_just_now)
        minutes < 60 -> stringResource(R.string.notif_time_mins, minutes)
        minutes < 24 * 60 -> stringResource(R.string.notif_time_hours, minutes / 60)
        else -> stringResource(R.string.notif_time_days, minutes / (24 * 60))
    }
}
