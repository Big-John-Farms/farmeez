package app.farmeez.go.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Agriculture
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Cake
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Egg
import androidx.compose.material.icons.rounded.FactCheck
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.Grass
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.LocalDining
import androidx.compose.material.icons.rounded.LocalGasStation
import androidx.compose.material.icons.rounded.MonitorHeart
import androidx.compose.material.icons.rounded.PestControl
import androidx.compose.material.icons.rounded.Pool
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Sell
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material.icons.rounded.Vaccines
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.farmeez.go.R
import app.farmeez.go.data.ActivityPickerPreferences
import app.farmeez.go.data.local.dao.ActivityDao
import app.farmeez.go.data.local.entity.ActivityType
import app.farmeez.go.data.local.entity.AssetType
import app.farmeez.go.data.rankedActivitiesForType
import app.farmeez.go.ui.theme.FarmCyan
import app.farmeez.go.ui.theme.FarmGreenPrimary
import app.farmeez.go.ui.theme.FarmOrange
import app.farmeez.go.ui.theme.FarmTeal
import app.farmeez.go.ui.theme.FarmViolet
import app.farmeez.go.ui.theme.HarvestAmber
import app.farmeez.go.ui.theme.InfoBlue
import app.farmeez.go.ui.theme.TextSecondary
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

// Single source of the Add-tab picker personalization for every asset-detail screen: the
// quick-action bar ranks the same way the Add-tab activity picker does, so starring or
// using an activity there reorders the asset screen's buttons immediately
// (owner feedback 2026-08-05 "quick actions match order of add task").
@HiltViewModel
class QuickActionViewModel @Inject constructor(
    private val activityDao: ActivityDao,
    private val pickerPrefs: ActivityPickerPreferences
) : ViewModel() {

    private val _favorites = MutableStateFlow(
        pickerPrefs.favoriteActivityNames().mapNotNull { name ->
            runCatching { enumValueOf<ActivityType>(name) }.getOrNull()
        }.toSet()
    )
    val favorites: StateFlow<Set<ActivityType>> = _favorites.asStateFlow()

    private val _usageCounts = MutableStateFlow<Map<ActivityType, Int>>(emptyMap())
    val usageCounts: StateFlow<Map<ActivityType, Int>> = _usageCounts.asStateFlow()

    init {
        viewModelScope.launch {
            activityDao.countByType().collect { counts ->
                _usageCounts.value = counts.associate { it.activityType to it.count }
            }
        }
    }
}

// Scrollable quick-action row ranked by favorites → usage → commonality, with a few
// always-available actions pinned on the end (e.g. Note, and Butcher on animals).
@Composable
fun QuickActionBar(
    assetType: AssetType,
    onQuickAction: (ActivityType) -> Unit,
    alwaysInclude: List<ActivityType> = emptyList(),
    viewModel: QuickActionViewModel = hiltViewModel()
) {
    val favorites by viewModel.favorites.collectAsState()
    val usageCounts by viewModel.usageCounts.collectAsState()
    val activities = remember(favorites, usageCounts) {
        buildList {
            addAll(rankedActivitiesForType(assetType, favorites, usageCounts).take(6))
            alwaysInclude.forEach { if (it !in this) add(it) }
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        activities.forEach { activity ->
            QuickActionButton(
                icon = activityTypeIcon(activity),
                label = activityTypeLabel(activity),
                accent = activityTypeAccent(activity),
                onClick = { onQuickAction(activity) }
            )
        }
    }
}

// 72dp tile with a 48dp icon button (≥48dp tap target) and a single-line label inside bounds.
@Composable
private fun QuickActionButton(icon: ImageVector, label: String, accent: Color, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .size(72.dp)
            .padding(top = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        IconButton(
            onClick = onClick,
            modifier = Modifier.size(48.dp),
        ) {
            Icon(icon, contentDescription = label, tint = accent)
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}

// One canonical activity icon map for every screen that renders activity types.
fun activityTypeIcon(type: ActivityType): ImageVector = when (type) {
    ActivityType.PLANT -> Icons.Rounded.Grass
    ActivityType.HARVEST -> Icons.Rounded.Agriculture
    ActivityType.WATER -> Icons.Rounded.WaterDrop
    ActivityType.FERTILIZE -> Icons.Rounded.Science
    ActivityType.SPRAY -> Icons.Rounded.PestControl
    ActivityType.PRUNE -> Icons.Rounded.ContentCut
    ActivityType.NOTE -> Icons.Rounded.EditNote
    ActivityType.INSPECTION -> Icons.Rounded.FactCheck
    ActivityType.FEED -> Icons.Rounded.Restaurant
    ActivityType.VACCINATE -> Icons.Rounded.Vaccines
    ActivityType.HEALTH_CHECK -> Icons.Rounded.MonitorHeart
    ActivityType.WEIGHT -> Icons.Rounded.FitnessCenter
    ActivityType.BREEDING -> Icons.Rounded.Favorite
    ActivityType.BIRTH -> Icons.Rounded.Cake
    ActivityType.HATCH -> Icons.Rounded.Egg
    ActivityType.BUTCHER -> Icons.Rounded.LocalDining
    ActivityType.SALE -> Icons.Rounded.Sell
    ActivityType.WATER_CHANGE -> Icons.Rounded.Pool
    ActivityType.CLEAN -> Icons.Rounded.CleaningServices
    ActivityType.MAINTENANCE -> Icons.Rounded.Build
    ActivityType.FUEL -> Icons.Rounded.LocalGasStation
    ActivityType.PURCHASE -> Icons.Rounded.ShoppingCart
    ActivityType.INVENTORY_ADJUSTMENT -> Icons.Rounded.Inventory2
    ActivityType.SPOILAGE -> Icons.Rounded.DeleteSweep
}

// Per-activity natural accent — one hue per activity family so quick actions and timelines
// carry color variety (owner feedback 2026-08-06: "too monochrome").
fun activityTypeAccent(type: ActivityType): Color = when (type) {
    ActivityType.PLANT -> FarmGreenPrimary
    ActivityType.PRUNE -> FarmGreenPrimary
    ActivityType.HARVEST -> HarvestAmber
    ActivityType.FEED -> HarvestAmber
    ActivityType.HATCH -> HarvestAmber
    ActivityType.PURCHASE -> HarvestAmber
    ActivityType.BIRTH -> HarvestAmber
    ActivityType.SALE -> HarvestAmber
    ActivityType.WATER -> FarmTeal
    ActivityType.WATER_CHANGE -> FarmTeal
    ActivityType.FERTILIZE -> FarmViolet
    ActivityType.MAINTENANCE -> FarmViolet
    ActivityType.INVENTORY_ADJUSTMENT -> FarmViolet
    ActivityType.SPOILAGE -> FarmViolet
    ActivityType.BREEDING -> FarmViolet
    ActivityType.SPRAY -> FarmOrange
    ActivityType.BUTCHER -> FarmOrange
    ActivityType.FUEL -> FarmOrange
    ActivityType.CLEAN -> FarmCyan
    ActivityType.WEIGHT -> FarmCyan
    ActivityType.VACCINATE -> InfoBlue
    ActivityType.HEALTH_CHECK -> InfoBlue
    ActivityType.INSPECTION -> InfoBlue
    ActivityType.NOTE -> TextSecondary
}

// Localized activity label — one source so picker, quick actions and timelines agree.
@Composable
fun activityTypeLabel(type: ActivityType): String = when (type) {
    ActivityType.PLANT -> stringResource(R.string.activity_type_plant)
    ActivityType.HARVEST -> stringResource(R.string.quick_harvest)
    ActivityType.WATER -> stringResource(R.string.quick_water)
    ActivityType.FERTILIZE -> stringResource(R.string.quick_fertilize)
    ActivityType.SPRAY -> stringResource(R.string.quick_spray)
    ActivityType.PRUNE -> stringResource(R.string.quick_prune)
    ActivityType.FEED -> stringResource(R.string.quick_feed)
    ActivityType.VACCINATE -> stringResource(R.string.quick_vaccinate)
    ActivityType.HEALTH_CHECK -> stringResource(R.string.quick_health_check)
    ActivityType.WEIGHT -> stringResource(R.string.quick_weight)
    ActivityType.BREEDING -> stringResource(R.string.activity_type_breeding)
    ActivityType.BIRTH -> stringResource(R.string.activity_type_birth)
    ActivityType.HATCH -> stringResource(R.string.activity_type_hatch)
    ActivityType.BUTCHER -> stringResource(R.string.quick_butcher)
    ActivityType.SALE -> stringResource(R.string.activity_type_sale)
    ActivityType.WATER_CHANGE -> stringResource(R.string.activity_type_water_change)
    ActivityType.CLEAN -> stringResource(R.string.activity_type_clean)
    ActivityType.MAINTENANCE -> stringResource(R.string.quick_service)
    ActivityType.FUEL -> stringResource(R.string.quick_fuel)
    ActivityType.PURCHASE -> stringResource(R.string.quick_restock)
    ActivityType.INVENTORY_ADJUSTMENT -> stringResource(R.string.quick_use)
    ActivityType.SPOILAGE -> stringResource(R.string.activity_type_spoilage)
    ActivityType.NOTE -> stringResource(R.string.quick_note)
    ActivityType.INSPECTION -> stringResource(R.string.quick_inspect)
}
