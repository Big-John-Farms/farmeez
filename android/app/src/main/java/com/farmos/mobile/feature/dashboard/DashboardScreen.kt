package com.farmos.mobile.feature.dashboard
import com.farmos.mobile.ui.navigation.QuickActionTargets
import com.farmos.mobile.ui.theme.LocalFarmeezColors

import android.content.Context
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Eco
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Grass
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.farmos.mobile.R
import java.util.Locale
import com.farmos.mobile.data.local.entity.ActivityType
import com.farmos.mobile.data.local.entity.AssetType
import com.farmos.mobile.data.local.entity.TaskEntity
import com.farmos.mobile.data.local.relation.ActivityWithDetails
import com.farmos.mobile.data.weather.WeatherKind
import com.farmos.mobile.data.weather.WeatherSnapshot
import com.farmos.mobile.ui.components.AssetTypeEmoji
import com.farmos.mobile.ui.components.activityTypeAccent
import com.farmos.mobile.ui.components.activityTypeIcon
import com.farmos.mobile.ui.components.activityTypeLabel
import com.farmos.mobile.ui.components.assetTypeAccent
import com.farmos.mobile.ui.navigation.Screen
import com.farmos.mobile.feature.sync.SyncStatusChip
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import com.farmos.mobile.utils.AppDateFormats

// docs/03 §7 — dashboard: weather, today's tasks, overdue, quick stats, quick actions, recent
// activity. Real Room flows via DashboardViewModel (Step 10 wired directly — no fake-data pass).
@Composable
fun DashboardScreen(
    viewModel: DashboardViewModel = hiltViewModel(),
    onNavigate: (Screen) -> Unit = {},
    onOpenTask: (String) -> Unit = {},
    // Extension contributions (WP-G1): rendered after the core quick-actions row.
    dashboardCards: List<app.farmeez.model.DashboardCard> = emptyList(),
    onNavigateRoute: (String) -> Unit = {}
) {
    val uiState by viewModel.uiState.collectAsState()
    val unreadCount by viewModel.unreadCount.collectAsState()
    val weather by viewModel.weather.collectAsState()
    val uiMode by viewModel.uiMode.collectAsState()
    val syncStatus by viewModel.syncStatus.collectAsState()
    Column(Modifier.fillMaxSize()) {
        DashboardHeader(
            uiState = uiState,
            unreadCount = unreadCount,
            onNavigate = onNavigate,
            darkNow = viewModel.effectiveDark(uiMode),
            onToggleDark = { viewModel.toggleDarkLight(uiMode) }
        )
        SyncStatusChip(status = syncStatus, onClick = { onNavigate(Screen.Settings) })
        when (val state = uiState) {
            is DashboardUiState.Loading -> CenteredBox { CircularProgressIndicator() }
            is DashboardUiState.Empty -> EmptyState(viewModel)
            is DashboardUiState.Error -> ErrorState(state, viewModel)
            is DashboardUiState.Success -> DashboardContent(
                state,
                weather,
                onNavigate,
                onOpenTask,
                onWeatherRefresh = viewModel::refreshWeather,
                dashboardCards = dashboardCards,
                onNavigateRoute = onNavigateRoute
            )
        }
    }
}

@Composable
private fun DashboardHeader(
    uiState: DashboardUiState,
    unreadCount: Int,
    onNavigate: (Screen) -> Unit,
    darkNow: Boolean,
    onToggleDark: () -> Unit
) {
    // Top bar uses the theme `band` color (plan 5b.2a) with a one-tap
    // Dark/Light toggle for bright-sun readability (plan 5b.5).
    val bandColors = com.farmos.mobile.ui.theme.LocalFarmeezColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(bandColors.band)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Image(
            painter = painterResource(R.drawable.farmeez_emblem),
            contentDescription = null,
            modifier = Modifier
                .size(40.dp)
                .padding(end = 10.dp)
        )
        val farmName = (uiState as? DashboardUiState.Success)?.farmName
        Column(Modifier.weight(1f)) {
            Text(
                text = farmName ?: stringResource(R.string.app_name),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = bandColors.onBand
            )
            Text(
                text = stringResource(R.string.nav_dashboard),
                style = MaterialTheme.typography.bodySmall,
                color = bandColors.onBand
            )
        }
        IconButton(onClick = onToggleDark) {
            Icon(
                if (darkNow) Icons.Rounded.WbSunny else Icons.Rounded.DarkMode,
                contentDescription = stringResource(if (darkNow) R.string.mode_light else R.string.mode_dark),
                tint = bandColors.onBand
            )
        }
        IconButton(onClick = { onNavigate(Screen.Calendar) }) {
            Icon(
                Icons.Rounded.CalendarMonth,
                contentDescription = stringResource(R.string.menu_calendar),
                tint = bandColors.onBand
            )
        }
        IconButton(onClick = { onNavigate(Screen.Settings) }) {
            Icon(
                Icons.Rounded.Settings,
                contentDescription = stringResource(R.string.menu_settings),
                tint = bandColors.onBand
            )
        }
        BadgedBox(
            badge = {
                if (unreadCount > 0) {
                    Badge { Text(unreadCount.toString()) }
                }
            }
        ) {
            IconButton(onClick = { onNavigate(Screen.Notifications) }) {
                Icon(
                    Icons.Rounded.Notifications,
                    contentDescription = stringResource(R.string.menu_notifications),
                    tint = bandColors.onBand
                )
            }
        }
    }
}

@Composable
private fun DashboardContent(
    state: DashboardUiState.Success,
    weather: WeatherUiState,
    onNavigate: (Screen) -> Unit,
    onOpenTask: (String) -> Unit,
    onWeatherRefresh: () -> Unit,
    dashboardCards: List<app.farmeez.model.DashboardCard> = emptyList(),
    onNavigateRoute: (String) -> Unit = {}
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(
            start = 16.dp, end = 16.dp, bottom = 24.dp
        ),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item { WeatherCard(state = weather, onRefresh = onWeatherRefresh) }
        item { QuickStatsRow(state, onNavigate) }
        item {
            TasksSection(
                todayTasks = state.todayTasks,
                overdueTasks = state.overdueTasks,
                upcomingTasks = state.upcomingTasks,
                urgentCount = state.urgentCount,
                onOpenTask = onOpenTask,
                onTasksClick = { onNavigate(Screen.TaskList) }
            )
        }
        item {
            SectionHeader(title = stringResource(R.string.section_quick_actions))
            HomeQuickActionsRow(onNavigate)
        }
        // L2 G1: extension dashboard cards.
        dashboardCards.forEach { card ->
            item { card.Content(onNavigateRoute) }
        }
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.dashboard_recent_activity),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = state.todayActivities.size.toString(),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (state.todayActivities.isNotEmpty()) {
                    TextButton(onClick = { onNavigate(Screen.ActivityList) }) {
                        Text(stringResource(R.string.activity_view_all))
                    }
                }
            }
        }
        if (state.todayActivities.isEmpty()) {
            item { EmptyInline() }
        } else {
            items(state.todayActivities.take(5)) { activity -> ActivityRow(activity) }
        }
    }
}

// docs/02 §11 — weather card: local sensor readings through the paired Hub (DATA_SOURCES.md
// uses no external weather service), anchored to the first field with GPS coordinates and
// cached for offline. Tap anywhere to refresh.
@Composable
private fun WeatherCard(state: WeatherUiState, onRefresh: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onRefresh() }
    ) {
        when (state) {
            is WeatherUiState.Loading -> Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Rounded.WbSunny,
                    contentDescription = null,
                    tint = LocalFarmeezColors.current.statusWarn,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = stringResource(R.string.dashboard_weather),
                    style = MaterialTheme.typography.titleSmall
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.weather_loading),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
            is WeatherUiState.NoLocation -> WeatherPlaceholderRow(R.string.weather_no_location)
            is WeatherUiState.Failed -> WeatherPlaceholderRow(R.string.weather_failed)
            is WeatherUiState.Loaded -> LoadedWeatherCard(state.snapshot)
        }
    }
}

@Composable
private fun WeatherPlaceholderRow(textRes: Int) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            Icons.Rounded.WbSunny,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(22.dp)
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = stringResource(R.string.dashboard_weather),
            style = MaterialTheme.typography.titleSmall
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = stringResource(textRes),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun LoadedWeatherCard(snapshot: WeatherSnapshot) {
    val context = LocalContext.current
    val kind = snapshot.kind
    Column(Modifier.fillMaxWidth()) {
        // Compact single-row layout (owner feedback: card took too much vertical space):
        // icon | condition + temp · humidity/wind/rain on one line | updated time.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                weatherKindIcon(kind),
                contentDescription = null,
                tint = weatherKindTint(kind),
                modifier = Modifier.size(22.dp)
            )
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = stringResource(weatherKindLabelRes(kind)),
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = buildString {
                        snapshot.tempC?.let {
                            append(String.format(Locale.getDefault(), "%.0f°C", it))
                        }
                        snapshot.humidityPct?.let {
                            if (isNotEmpty()) append("  ·  ")
                            append(stringResource(R.string.weather_humidity, it))
                        }
                        snapshot.windKph?.let {
                            if (isNotEmpty()) append("  ·  ")
                            append(stringResource(R.string.weather_wind, it))
                        }
                        snapshot.precipMm?.takeIf { p -> p > 0.0 }?.let {
                            if (isNotEmpty()) append("  ·  ")
                            append(stringResource(R.string.weather_precip, it))
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = stringResource(
                    if (snapshot.fromCache) R.string.weather_offline else R.string.weather_updated,
                    formatUpdatedTime(context, snapshot.updatedAt)
                ),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 132.dp)
            )
            Icon(
                Icons.Rounded.Refresh,
                contentDescription = stringResource(R.string.weather_tap_to_refresh),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .padding(start = 4.dp)
                    .size(14.dp)
            )
        }
        if (snapshot.daily.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 14.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                snapshot.daily.take(3).forEach { day ->
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(8.dp))
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (day.epochDay == java.time.LocalDate.now().toEpochDay()) {
                                stringResource(R.string.weather_today)
                            } else {
                                com.farmos.mobile.utils.AppDateFormats
                                    .of("E", Locale.getDefault())
                                    .format(java.time.LocalDate.ofEpochDay(day.epochDay))
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = buildString {
                                day.tMinC?.let { append(String.format(Locale.getDefault(), "%.0f°", it)) }
                                day.tMaxC?.let { append("/").append(String.format(Locale.getDefault(), "%.0f°", it)) }
                            },
                            style = MaterialTheme.typography.labelSmall
                        )
                        val prob = day.rainProbPct
                        Text(
                            text = if (prob != null && prob > 0) "$prob%" else "",
                            style = MaterialTheme.typography.labelSmall,
                            color = LocalFarmeezColors.current.statusWater
                        )
                    }
                }
            }
        }
    }
}

private fun formatUpdatedTime(context: Context, millis: Long): String =
    java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT)
        .format(java.util.Date(millis))

@Composable
private fun weatherKindIcon(kind: WeatherKind): ImageVector = when (kind) {
    WeatherKind.CLEAR -> Icons.Rounded.WbSunny
    WeatherKind.PARTLY_CLOUDY -> Icons.Rounded.Cloud
    WeatherKind.CLOUDY -> Icons.Rounded.Cloud
    WeatherKind.RAIN, WeatherKind.HEAVY_RAIN -> Icons.Rounded.WaterDrop
    WeatherKind.THUNDERSTORM -> Icons.Rounded.Bolt
    WeatherKind.SNOW -> Icons.Rounded.AcUnit
    WeatherKind.FOG -> Icons.Rounded.Cloud
}

@Composable
private fun weatherKindTint(kind: WeatherKind): Color = when (kind) {
    WeatherKind.CLEAR, WeatherKind.PARTLY_CLOUDY -> LocalFarmeezColors.current.statusWarn
    WeatherKind.CLOUDY, WeatherKind.FOG -> MaterialTheme.colorScheme.onSurfaceVariant
    WeatherKind.RAIN, WeatherKind.HEAVY_RAIN -> LocalFarmeezColors.current.statusWater
    WeatherKind.THUNDERSTORM -> MaterialTheme.colorScheme.error
    WeatherKind.SNOW -> LocalFarmeezColors.current.statusWater
}

private fun weatherKindLabelRes(kind: WeatherKind): Int = when (kind) {
    WeatherKind.CLEAR -> R.string.weather_kind_clear
    WeatherKind.PARTLY_CLOUDY -> R.string.weather_kind_partly
    WeatherKind.CLOUDY -> R.string.weather_kind_cloudy
    WeatherKind.RAIN -> R.string.weather_kind_rain
    WeatherKind.HEAVY_RAIN -> R.string.weather_kind_heavy
    WeatherKind.THUNDERSTORM -> R.string.weather_kind_storm
    WeatherKind.SNOW -> R.string.weather_kind_snow
    WeatherKind.FOG -> R.string.weather_kind_fog
}

// Assets overview: one compact card — total count up top, then a 4-column grid of
// per-type counts (emoji + number + short label). Zero-count types are skipped, so the
// card stays one/two rows regardless of how many types are in use. Every cell navigates
// to its asset list; the low-stock line jumps to inventory when anything is low.
@Composable
private fun QuickStatsRow(state: DashboardUiState.Success, onNavigate: (Screen) -> Unit) {
    val types = listOf(
        AssetType.FIELD, AssetType.PLANT, AssetType.ANIMAL, AssetType.EQUIPMENT,
        AssetType.INVENTORY_ITEM, AssetType.BUILDING, AssetType.INFRASTRUCTURE, AssetType.LOCATION
    ).filter { (state.counts[it] ?: 0) > 0 }
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onNavigate(Screen.AssetHub) }
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.dashboard_total_assets),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = state.counts.values.sum().toString(),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            if (types.isEmpty()) {
                Text(
                    text = stringResource(R.string.dashboard_empty_inline),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                types.chunked(4).forEach { rowTypes ->
                    Row(Modifier.fillMaxWidth()) {
                        rowTypes.forEach { type ->
                            AssetTypeCell(
                                type = type,
                                count = state.counts[type] ?: 0,
                                onClick = { onNavigate(Screen.AssetList(type)) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        repeat(4 - rowTypes.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
            if (state.lowStockCount > 0) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onNavigate(Screen.AssetList(AssetType.INVENTORY_ITEM)) },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        Icons.Rounded.WarningAmber,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = stringResource(R.string.dashboard_low_stock) + " " + state.lowStockCount,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}

@Composable
private fun AssetTypeCell(
    type: AssetType,
    count: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        AssetTypeEmoji(type, size = 16.dp)
        Text(
            text = count.toString(),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = assetTypeAccent(type)
        )
        Text(
            text = stringResource(assetTypeLabelRes(type)),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun assetTypeLabelRes(type: AssetType): Int = when (type) {
    AssetType.FIELD -> R.string.asset_type_field
    AssetType.PLANT -> R.string.asset_type_plant
    AssetType.ANIMAL -> R.string.asset_type_animal
    AssetType.EQUIPMENT -> R.string.asset_type_equipment
    AssetType.INVENTORY_ITEM -> R.string.asset_type_inventory
    AssetType.BUILDING -> R.string.asset_type_building
    AssetType.INFRASTRUCTURE -> R.string.asset_type_infrastructure
    AssetType.LOCATION -> R.string.asset_type_location
}

@Composable
private fun SectionHeader(title: String, count: Int? = null, accent: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurfaceVariant) {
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
        if (count != null) {
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.labelLarge,
                color = accent
            )
        }
    }
}

// docs/03 §7 — compact task card: Today + Overdue in two columns, Upcoming as short rows.
// Dense layout per build-55 QA; weather stays a dedicated card above.
@Composable
private fun TasksSection(
    todayTasks: List<TaskEntity>,
    overdueTasks: List<TaskEntity>,
    upcomingTasks: List<TaskEntity>,
    urgentCount: Int,
    onOpenTask: (String) -> Unit,
    onTasksClick: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onTasksClick() }
                    .padding(vertical = 4.dp)
            ) {
                Icon(
                    Icons.Rounded.TaskAlt,
                    contentDescription = null,
                    tint = LocalFarmeezColors.current.statusOk,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.section_tasks),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                if (urgentCount > 0) {
                    Text(
                        text = stringResource(R.string.task_priority_urgent) + " " + urgentCount,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(end = 4.dp)
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MiniTaskColumn(
                    title = stringResource(R.string.dashboard_today_tasks),
                    tasks = todayTasks,
                    accent = LocalFarmeezColors.current.statusOk,
                    onOpenTask = onOpenTask,
                    modifier = Modifier.weight(1f)
                )
                MiniTaskColumn(
                    title = stringResource(R.string.dashboard_overdue_tasks),
                    tasks = overdueTasks,
                    accent = MaterialTheme.colorScheme.error,
                    onOpenTask = onOpenTask,
                    modifier = Modifier.weight(1f)
                )
            }
            Text(
                text = stringResource(R.string.dashboard_upcoming_tasks) + " " + upcomingTasks.size,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp)
            )
            if (todayTasks.isEmpty() && overdueTasks.isEmpty() && upcomingTasks.isEmpty()) {
                EmptyInline()
            } else {
                upcomingTasks.take(3).forEach { task ->
                    MiniTaskRow(task, accent = LocalFarmeezColors.current.statusOk, onOpenTask = onOpenTask)
                }
                if (upcomingTasks.isEmpty()) EmptyInline()
            }
        }
    }
}

@Composable
private fun MiniTaskColumn(
    title: String,
    tasks: List<TaskEntity>,
    accent: androidx.compose.ui.graphics.Color,
    onOpenTask: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // build61 — same typography as the "total assets" header row (owner feedback:
            // today/overdue headers were too large).
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = tasks.size.toString(),
                style = MaterialTheme.typography.labelLarge,
                color = accent,
                fontWeight = FontWeight.SemiBold
            )
        }
        if (tasks.isEmpty()) {
            Text(
                text = stringResource(R.string.dashboard_empty_inline),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 4.dp)
            )
        } else {
            tasks.take(4).forEach { task ->
                MiniTaskRow(task, accent, onOpenTask)
            }
        }
    }
}

@Composable
private fun MiniTaskRow(
    task: TaskEntity,
    accent: androidx.compose.ui.graphics.Color,
    onOpenTask: (String) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onOpenTask(task.id) }
            .padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(8.dp)
                .background(accent, CircleShape)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = task.title,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun ActivityRow(activity: ActivityWithDetails) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(12.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(activityTypeIcon(activity.activity.activityType), contentDescription = null, tint = activityTypeAccent(activity.activity.activityType))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = activityTypeLabel(activity.activity.activityType),
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1
                )
                Text(
                    text = formatTime(activity.activity.startedAt),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

// All five quick actions fit a single row on a 360dp screen (5 × 60.8dp + 4 × 6dp gaps =
// 328dp = the padded content width). No horizontal scroll, nothing clipped at the edge.
@Composable
internal fun HomeQuickActionsRow(onNavigate: (Screen) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        QuickAction(
            icon = Icons.Rounded.QrCodeScanner,
            label = stringResource(R.string.menu_qr_scan),
            accent = LocalFarmeezColors.current.statusWater,
            modifier = Modifier.weight(1f)
        ) { onNavigate(QuickActionTargets.scan()) }
        QuickAction(
            icon = Icons.Rounded.EditNote,
            label = stringResource(R.string.quick_new_activity),
            accent = LocalFarmeezColors.current.statusWarn,
            modifier = Modifier.weight(1f)
        ) { onNavigate(QuickActionTargets.newActivity()) }
        QuickAction(
            icon = Icons.Rounded.Eco,
            label = stringResource(R.string.quick_add_asset),
            accent = LocalFarmeezColors.current.statusOk,
            modifier = Modifier.weight(1f)
        ) { onNavigate(QuickActionTargets.addAsset()) }
        QuickAction(
            icon = Icons.Rounded.TaskAlt,
            label = stringResource(R.string.quick_new_task),
            accent = LocalFarmeezColors.current.statusWater,
            modifier = Modifier.weight(1f)
        ) { onNavigate(QuickActionTargets.newTask()) }
        QuickAction(
            icon = Icons.Rounded.GridView,
            label = stringResource(R.string.quick_actions),
            accent = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        ) { onNavigate(QuickActionTargets.allActions()) }
    }
}

@Composable
private fun QuickAction(
    icon: ImageVector,
    label: String,
    accent: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier = modifier
            .heightIn(min = 60.dp)
            .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 2.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(icon, contentDescription = label, tint = accent, modifier = Modifier.size(20.dp))
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
    }
}

@Composable
private fun EmptyState(viewModel: DashboardViewModel) {
    CenteredBox {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                Icons.Rounded.Grass,
                contentDescription = null,
                tint = LocalFarmeezColors.current.statusOk,
                modifier = Modifier.size(64.dp)
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = stringResource(R.string.dashboard_empty_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.dashboard_empty_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
        }
    }
}

@Composable
private fun ErrorState(state: DashboardUiState.Error, viewModel: DashboardViewModel) {
    CenteredBox {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = stringResource(R.string.dashboard_error),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.error
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = state.message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
            Spacer(Modifier.height(12.dp))
            androidx.compose.material3.Button(onClick = viewModel::refresh) {
                Text(stringResource(R.string.dashboard_retry))
            }
        }
    }
}

@Composable
private fun EmptyInline() {
    Text(
        text = stringResource(R.string.dashboard_empty_inline),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
    )
}

@Composable
private fun CenteredBox(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { content() }
}

private val timeFormatter: DateTimeFormatter = AppDateFormats.of("HH:mm")

private fun formatTime(epochMillis: Long): String =
    Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).format(timeFormatter)
