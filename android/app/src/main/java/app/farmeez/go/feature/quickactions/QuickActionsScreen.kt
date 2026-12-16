package app.farmeez.go.feature.quickactions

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
import app.farmeez.go.R
import app.farmeez.go.ui.navigation.Screen
import app.farmeez.go.ui.theme.DarkCardSurface
import app.farmeez.go.ui.theme.FarmGreenPrimary
import app.farmeez.go.ui.theme.FarmSandPrimary
import app.farmeez.go.ui.theme.FarmTeal
import app.farmeez.go.ui.theme.HarvestAmber
import app.farmeez.go.ui.theme.InfoBlue
import app.farmeez.go.ui.theme.TextSecondary

// Quick Actions launcher (owner feedback 2026-08-07: the search screen made no sense —
// replaced by a grid of big 72dp+ destination tiles, docs/03 §2 touch-target rule).
@Composable
fun QuickActionsScreen(
    onBack: () -> Unit,
    onNavigate: (Screen) -> Unit
) {
    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.action_back)
                )
            }
            Text(
                text = stringResource(R.string.quick_actions),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 4.dp)
            )
        }

        val actions = listOf(
            QuickActionTile(Icons.Rounded.QrCodeScanner, R.string.menu_qr_scan, InfoBlue) { onNavigate(Screen.QrScanner) },
            QuickActionTile(Icons.Rounded.EditNote, R.string.quick_new_activity, HarvestAmber) { onNavigate(Screen.QuickLog()) },
            QuickActionTile(Icons.Rounded.AddCircle, R.string.quick_add_asset, FarmGreenPrimary) { onNavigate(Screen.AssetHub) },
            QuickActionTile(Icons.Rounded.TaskAlt, R.string.quick_new_task, FarmTeal) { onNavigate(Screen.TaskList) },
            QuickActionTile(Icons.Rounded.Map, R.string.menu_map, FarmSandPrimary) { onNavigate(Screen.MapScreen) },
            QuickActionTile(Icons.Rounded.BarChart, R.string.nav_reports, InfoBlue) { onNavigate(Screen.Reports) },
            QuickActionTile(Icons.Rounded.Warehouse, R.string.menu_backup_restore, HarvestAmber) { onNavigate(Screen.BackupRestore) },
            QuickActionTile(Icons.Rounded.Notifications, R.string.menu_notifications, FarmTeal) { onNavigate(Screen.Notifications) },
            QuickActionTile(Icons.Rounded.Person, R.string.menu_workers, FarmGreenPrimary) { onNavigate(Screen.WorkerList) },
            QuickActionTile(Icons.Rounded.CalendarMonth, R.string.menu_calendar, TextSecondary) { onNavigate(Screen.Calendar) },
            QuickActionTile(Icons.Rounded.Settings, R.string.menu_settings, TextSecondary) { onNavigate(Screen.Settings) }
        )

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
        }
    }
}

private data class QuickActionTile(
    val icon: ImageVector,
    val labelRes: Int,
    val accent: androidx.compose.ui.graphics.Color,
    val onClick: () -> Unit
)

@Composable
private fun QuickActionTileView(tile: QuickActionTile) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(DarkCardSurface, RoundedCornerShape(14.dp))
            .clickable(onClick = tile.onClick)
            .padding(vertical = 14.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(tile.icon, contentDescription = null, tint = tile.accent, modifier = Modifier.size(26.dp))
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(tile.labelRes),
            style = MaterialTheme.typography.labelSmall,
            fontSize = 11.sp,
            color = TextSecondary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}
