package com.farmos.mobile.feature.record

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.farmos.mobile.R
import com.farmos.mobile.data.local.entity.ActivityType
import com.farmos.mobile.ui.design5.D5LargeTitle
import com.farmos.mobile.ui.design5.D5WorkFix
import com.farmos.mobile.ui.design5.D5WorkTile
import com.farmos.mobile.ui.design5.activityWorkColor
import com.farmos.mobile.ui.design5.activityWorkIcon
import com.farmos.mobile.ui.design5.d5bg
import com.farmos.mobile.ui.design5.d5sub
import com.farmos.mobile.ui.theme.LocalFarmText
import com.farmos.mobile.ui.theme.LocalFarmeezColors

/** Design 5 Record: photo-backed work tiles; no typing needed to start. */
@Composable
fun RecordScreen(
    onStartActivity: (ActivityType?) -> Unit,
    viewModel: RecordViewModel = hiltViewModel()
) {
    val c = LocalFarmeezColors.current
    val t = LocalFarmText.current
    val backgrounds by viewModel.backgrounds.collectAsState()
    val tiles = listOf(
        ActivityType.FEED to R.string.d5_act_feed,
        ActivityType.WATER to R.string.d5_act_water,
        ActivityType.HARVEST to R.string.d5_act_harvest,
        ActivityType.VACCINATE to R.string.d5_act_medicine,
        ActivityType.INSPECTION to R.string.d5_act_check,
        ActivityType.MAINTENANCE to R.string.d5_act_fix,
        ActivityType.PLANT to R.string.d5_act_plant,
        ActivityType.NOTE to R.string.d5_act_note
    )
    Column(
        Modifier
            .fillMaxSize()
            .background(c.d5bg)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(bottom = 28.dp)
    ) {
        D5LargeTitle(stringResource(R.string.d5_record))
        Text(
            text = stringResource(R.string.d5_what_did_you_do),
            style = t.Body,
            color = c.d5sub,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        Column(
            modifier = Modifier.fillMaxWidth().padding(top = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            tiles.chunked(2).forEach { pair ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    pair.forEach { (type, label) ->
                        Row(Modifier.weight(1f)) {
                            D5WorkTile(
                                icon = activityWorkIcon(type),
                                label = stringResource(label),
                                color = activityWorkColor(type),
                                imageModel = viewModel.familyFor(type)?.let { backgrounds[it] }
                            ) { onStartActivity(type) }
                        }
                    }
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(Modifier.weight(1f)) {
                    D5WorkTile(
                        icon = activityWorkIcon(ActivityType.HEALTH_CHECK),
                        label = stringResource(R.string.d5_act_more),
                        color = D5WorkFix
                    ) { onStartActivity(null) }
                }
                androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
            }
        }
    }
}
