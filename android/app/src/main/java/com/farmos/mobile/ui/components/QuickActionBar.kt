package com.farmos.mobile.ui.components
import com.farmos.mobile.ui.theme.LocalFarmeezColors
import com.farmos.mobile.ui.design5.D5WorkTile
import com.farmos.mobile.ui.design5.activityWorkColor
import com.farmos.mobile.ui.design5.activityWorkIcon

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.farmos.mobile.R
import com.farmos.mobile.data.ActivityPickerPreferences
import com.farmos.mobile.data.local.dao.ActivityDao
import com.farmos.mobile.data.local.entity.ActivityType
import com.farmos.mobile.data.local.entity.AssetType
import com.farmos.mobile.data.rankedActivitiesForType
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

// C2: 2-column design-5 work tile grid (rule 6 colors) ranked by favorites → usage →
// commonality, with a few always-available actions pinned on the end (e.g. Note, Butcher).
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

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        activities.chunked(2).forEach { pair ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                pair.forEach { activity ->
                    Row(Modifier.weight(1f)) {
                        D5WorkTile(
                            icon = activityWorkIcon(activity),
                            label = activityTypeLabel(activity),
                            color = activityWorkColor(activity),
                            onClick = { onQuickAction(activity) }
                        )
                    }
                }
                if (pair.size == 1) {
                    androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
                }
            }
        }
    }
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
    ActivityType.DEATH -> stringResource(R.string.activity_type_death)
    ActivityType.MOVEMENT -> stringResource(R.string.activity_type_movement)
}
