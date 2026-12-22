package com.farmos.mobile.feature.farm

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.farmos.mobile.R
import com.farmos.mobile.data.local.entity.AssetType
import com.farmos.mobile.data.repository.AssetRepository
import com.farmos.mobile.ui.design5.D5Group
import com.farmos.mobile.ui.design5.D5IconCalendar
import com.farmos.mobile.ui.design5.D5IconChart
import com.farmos.mobile.ui.design5.D5IconGear
import com.farmos.mobile.ui.design5.D5IconNotifications
import com.farmos.mobile.ui.design5.D5IconSave
import com.farmos.mobile.ui.design5.D5IconToday
import com.farmos.mobile.ui.design5.D5LargeTitle
import com.farmos.mobile.ui.design5.D5Row
import com.farmos.mobile.ui.design5.D5SectionHeader
import com.farmos.mobile.ui.design5.D5WorkAnimals
import com.farmos.mobile.ui.design5.D5WorkFields
import com.farmos.mobile.ui.design5.D5WorkMachines
import com.farmos.mobile.ui.design5.D5WorkPlants
import com.farmos.mobile.ui.design5.D5WorkSupplies
import com.farmos.mobile.ui.design5.assetTypeIcon
import com.farmos.mobile.ui.design5.assetWorkColor
import com.farmos.mobile.ui.design5.d5bg
import com.farmos.mobile.ui.design5.d5tint
import com.farmos.mobile.ui.theme.LocalFarmeezColors
import com.farmos.mobile.ui.navigation.ExtensionHostViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

@HiltViewModel
class FarmViewModel @Inject constructor(
    assetRepository: AssetRepository
) : ViewModel() {
    val counts: StateFlow<Map<AssetType, Int>> = assetRepository.getActive()
        .map { assets -> assets.groupingBy { it.type }.eachCount() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())
}

/** Design 5 Farm hub: farm records in inset groups, tools (reports, backup, settings) below. */
@Composable
fun FarmScreen(
    viewModel: FarmViewModel = hiltViewModel(),
    onOpenType: (AssetType) -> Unit,
    onOpenTasks: () -> Unit = {},
    onOpenReports: () -> Unit = {},
    onOpenCalendar: () -> Unit = {},
    onOpenMap: () -> Unit = {},
    onOpenNotifications: () -> Unit = {},
    onOpenBackup: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    extensionHost: ExtensionHostViewModel? = null,
    onNavigateRoute: (String) -> Unit = {}
) {
    val c = LocalFarmeezColors.current
    val counts by viewModel.counts.collectAsState()
    val rows = listOf(
        Triple(AssetType.ANIMAL, R.string.asset_type_animal, D5WorkAnimals),
        Triple(AssetType.PLANT, R.string.asset_type_plant, D5WorkPlants),
        Triple(AssetType.FIELD, R.string.asset_type_field, D5WorkFields),
        Triple(AssetType.EQUIPMENT, R.string.asset_type_equipment, D5WorkMachines),
        Triple(AssetType.INVENTORY_ITEM, R.string.asset_type_inventory, D5WorkSupplies)
    )
    Column(
        Modifier
            .fillMaxSize()
            .background(c.d5bg)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(bottom = 24.dp)
    ) {
        D5LargeTitle(stringResource(R.string.d5_farm))
        val context = androidx.compose.ui.platform.LocalContext.current
        val extTiles = extensionHost?.extraTilesEntries.orEmpty().flatMap { it.tiles(context) }

        D5SectionHeader(stringResource(R.string.d5_section_records))
        D5Group {
            rows.forEach { (type, label, color) ->
                D5Row(
                    title = stringResource(label),
                    value = (counts[type] ?: 0).toString(),
                    icon = assetTypeIcon(type),
                    iconColor = color,
                    chevron = true
                ) { onOpenType(type) }
            }
        }

        D5SectionHeader(stringResource(R.string.d5_section_work))
        D5Group {
            D5Row(
                title = stringResource(R.string.d5_all_tasks),
                icon = D5IconToday,
                iconColor = D5WorkPlants,
                chevron = true,
                divider = true,
                onClick = onOpenTasks
            )
            D5Row(
                title = stringResource(R.string.d5_calendar),
                icon = D5IconCalendar,
                iconColor = D5WorkPlants,
                chevron = true,
                divider = true,
                onClick = onOpenCalendar
            )
            D5Row(
                title = stringResource(R.string.d5_reports),
                icon = D5IconChart,
                iconColor = D5WorkPlants,
                chevron = true,
                divider = true,
                onClick = onOpenReports
            )
            D5Row(
                title = stringResource(R.string.d5_notifications),
                icon = D5IconNotifications,
                iconColor = D5WorkMachines,
                chevron = true,
                divider = false,
                onClick = onOpenNotifications
            )
        }

        D5SectionHeader(stringResource(R.string.d5_section_more))
        D5Group {
            D5Row(
                title = stringResource(R.string.d5_map),
                icon = assetTypeIcon(AssetType.FIELD),
                iconColor = D5WorkFields,
                chevron = true,
                divider = true,
                onClick = onOpenMap
            )
            extTiles.forEach { tile ->
                D5Row(
                    title = tile.label,
                    icon = tile.icon,
                    iconColor = tile.accent,
                    chevron = true,
                    divider = true,
                    onClick = { onNavigateRoute(tile.route) }
                )
            }
            D5Row(
                title = stringResource(R.string.d5_settings),
                icon = D5IconGear,
                iconColor = D5WorkSupplies,
                chevron = true,
                divider = false,
                onClick = onOpenSettings
            )
        }
    }
}
