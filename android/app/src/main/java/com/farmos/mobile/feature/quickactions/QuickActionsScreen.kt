package com.farmos.mobile.feature.quickactions
import com.farmos.mobile.ui.theme.LocalFarmeezColors

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AddCircle
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material.icons.rounded.Warehouse
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.farmos.mobile.R
import com.farmos.mobile.ui.navigation.QuickActionTargets
import com.farmos.mobile.ui.navigation.Screen

// Quick Actions launcher (owner feedback 2026-08-07: the search screen made no sense —
// replaced by a grid of big 72dp+ destination tiles, docs/03 §2 touch-target rule).
@Composable
fun QuickActionsScreen(
    onBack: () -> Unit,
    onNavigate: (Screen) -> Unit,
    extraTilesEntries: List<com.farmos.mobile.extension.ExtraTilesEntry> = emptyList(),
    onNavigateRoute: (String) -> Unit = {}
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    Column(Modifier.fillMaxSize()) {
        com.farmos.mobile.ui.design5.D5ScreenHeader(
            title = stringResource(R.string.quick_actions),
            backLabel = stringResource(R.string.d5_farm),
            onBack = onBack
        )

        val actions = listOf(
            QuickActionTile(Icons.Rounded.QrCodeScanner, R.string.menu_qr_scan, LocalFarmeezColors.current.statusWater) { onNavigate(QuickActionTargets.scan()) },
            QuickActionTile(Icons.Rounded.EditNote, R.string.quick_new_activity, LocalFarmeezColors.current.statusWarn) { onNavigate(QuickActionTargets.newActivity()) },
            QuickActionTile(Icons.Rounded.AddCircle, R.string.quick_add_asset, LocalFarmeezColors.current.statusOk) { onNavigate(QuickActionTargets.addAsset()) },
            QuickActionTile(Icons.Rounded.TaskAlt, R.string.quick_new_task, LocalFarmeezColors.current.statusWater) { onNavigate(QuickActionTargets.newTask()) },
            QuickActionTile(Icons.Rounded.Map, R.string.menu_map, MaterialTheme.colorScheme.primary) { onNavigate(Screen.MapScreen) },
            QuickActionTile(Icons.Rounded.BarChart, R.string.nav_reports, LocalFarmeezColors.current.statusWater) { onNavigate(Screen.Reports) },
            QuickActionTile(Icons.Rounded.Warehouse, R.string.menu_backup_restore, LocalFarmeezColors.current.statusWarn) { onNavigate(Screen.BackupRestore) },
            QuickActionTile(Icons.Rounded.Notifications, R.string.menu_notifications, LocalFarmeezColors.current.statusWater) { onNavigate(Screen.Notifications) },
            QuickActionTile(Icons.Rounded.CalendarMonth, R.string.menu_calendar, MaterialTheme.colorScheme.onSurfaceVariant) { onNavigate(Screen.Calendar) },
            QuickActionTile(Icons.Rounded.Settings, R.string.menu_settings, MaterialTheme.colorScheme.onSurfaceVariant) { onNavigate(Screen.Settings) }
        )

        val extraTiles = extraTilesEntries.flatMap { entry -> entry.tiles(context) }

        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(actions, key = { it.labelRes }) { tile ->
                QuickActionTileView(tile)
            }
            items(extraTiles, key = { "extra-" + it.route }) { tile ->
                QuickActionTileView(
                    QuickActionTile(tile.icon, 0, tile.accent, tile.label) { onNavigateRoute(tile.route) }
                )
            }
        }
    }
}

private data class QuickActionTile(
    val icon: ImageVector,
    val labelRes: Int,
    val accent: androidx.compose.ui.graphics.Color,
    val label: String? = null,
    val onClick: () -> Unit
)

@Composable
private fun QuickActionTileView(tile: QuickActionTile) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(14.dp))
            .clickable(onClick = tile.onClick)
            .padding(vertical = 14.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(tile.icon, contentDescription = null, tint = tile.accent, modifier = Modifier.size(26.dp))
        Spacer(Modifier.height(8.dp))
        Text(
            text = tile.label ?: stringResource(tile.labelRes),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}
