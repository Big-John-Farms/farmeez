package com.farmos.mobile.feature.record

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.farmos.mobile.R
import com.farmos.mobile.data.local.entity.ActivityType
import com.farmos.mobile.data.local.entity.AssetEntity
import com.farmos.mobile.feature.activities.QuickLogViewModel
import com.farmos.mobile.feature.activities.compatibleAssetsFor
import com.farmos.mobile.feature.activities.defaultAssetIdFor
import com.farmos.mobile.feature.activities.recordAmountSpec
import com.farmos.mobile.feature.holds.FarmDay
import com.farmos.mobile.feature.holds.HoldRecordSection
import com.farmos.mobile.feature.holds.HoldWarningDialog
import com.farmos.mobile.feature.weigh.WeighRecordSection
import com.farmos.mobile.ui.design5.D5Field
import com.farmos.mobile.ui.design5.D5Group
import com.farmos.mobile.ui.design5.D5LargeTitle
import com.farmos.mobile.ui.design5.D5MainButton
import com.farmos.mobile.ui.design5.D5NavBar
import com.farmos.mobile.ui.design5.D5Row
import com.farmos.mobile.ui.design5.D5Stepper
import com.farmos.mobile.ui.design5.FarmDatePickerDialog
import com.farmos.mobile.ui.design5.d5bg
import com.farmos.mobile.ui.design5.d5ink
import com.farmos.mobile.ui.design5.d5sub
import com.farmos.mobile.ui.theme.LocalFarmText
import com.farmos.mobile.ui.theme.LocalFarmeezColors
import com.farmos.mobile.utils.AppDateFormats
import java.time.Instant
import java.time.LocalDate
import java.util.Locale

/**
 * Design 5 record flow: picture tile -> amount screen (big number, large
 * minus/plus stepper, where, when, photo/note rows, one main Save button).
 * Writes through the existing QuickLogViewModel so sync and stock side
 * effects stay unchanged.
 */
@Composable
fun DesignRecordAmountScreen(
    viewModel: QuickLogViewModel = hiltViewModel(),
    activityType: ActivityType?,
    onBack: () -> Unit,
    onSaved: () -> Unit,
    onSavedNotice: (Int?) -> Unit = { onSaved() },
    onAddPhoto: () -> Unit
) {
    val c = LocalFarmeezColors.current
    val t = LocalFarmText.current
    val type by viewModel.type.collectAsState()
    val assets by viewModel.assets.collectAsState()
    val assetId by viewModel.assetId.collectAsState()
    val amountText by viewModel.yieldKg.collectAsState()
    val yieldUnit by viewModel.yieldUnit.collectAsState()
    val inventoryAssets by viewModel.inventoryAssets.collectAsState()
    val harvestToInventoryId by viewModel.harvestToInventoryId.collectAsState()
    val date by viewModel.date.collectAsState()
    val capturedPhotos by viewModel.capturedPhotos.collectAsState()
    val notes by viewModel.notes.collectAsState()
    val saved by viewModel.saved.collectAsState()
    val saveFailed by viewModel.saveFailed.collectAsState()
    val saveErrorRes by viewModel.saveErrorRes.collectAsState()
    // holds
    val holdProduct by viewModel.holdProduct.collectAsState()
    val holdReason by viewModel.holdReason.collectAsState()
    val holdOutput by viewModel.holdOutput.collectAsState()
    val holdDays by viewModel.holdDays.collectAsState()
    val holdSource by viewModel.holdSource.collectAsState()
    val holdNote by viewModel.holdNote.collectAsState()
    val holdExisting by viewModel.holdExisting.collectAsState()
    val holdWarning by viewModel.holdWarning.collectAsState()
    val holdErrorRes by viewModel.holdErrorRes.collectAsState()
    // weigh sample
    val weighCount by viewModel.weighCount.collectAsState()
    val weighTotal by viewModel.weighTotal.collectAsState()
    val weighUnit by viewModel.weighUnit.collectAsState()
    val weighExisting by viewModel.weighExisting.collectAsState()
    val weighErrorRes by viewModel.weighErrorRes.collectAsState()
    var assetMenu by remember { mutableStateOf(false) }
    var whenMenu by remember { mutableStateOf(false) }
    var harvestMenu by remember { mutableStateOf(false) }
    var showDatePicker by remember { mutableStateOf(false) }

    LaunchedEffect(activityType) {
        if (activityType != null && type != activityType) viewModel.setType(activityType)
    }

    val activeType = type ?: activityType
    val compatibleAssets = remember(activeType, assets) { compatibleAssetsFor(activeType, assets) }

    // pick only a fitting, unambiguous default; multiple choices stay unselected.
    LaunchedEffect(activeType, assets, assetId) {
        if (activeType != null) {
            val currentOk = assetId != null && compatibleAssets.any { it.id == assetId }
            if (!currentOk) {
                val defaultId = defaultAssetIdFor(activeType, assets)
                if (defaultId != assetId) viewModel.setAssetId(defaultId)
            }
        }
    }

    // physical unit per type and last amount for this type + place (or blank = 0).
    LaunchedEffect(activeType, assetId) {
        viewModel.prefillRecordAmount(activeType, assetId)
    }

    LaunchedEffect(saved) {
        if (saved) {
            val notice = viewModel.saveNoticeRes.value
            viewModel.consumeSaved()
            onSavedNotice(notice)
        }
    }

    val title = activeType?.let { activityLabel(it) } ?: stringResource(R.string.d5_record)
    val spec = recordAmountSpec(activeType)
    val asset = assets.firstOrNull { it.id == assetId }
    val dateFormatter = remember { AppDateFormats.of("d MMM yyyy") }
    val dateLabel = remember(date) {
        Instant.ofEpochMilli(date).atZone(FarmDay.zone).toLocalDate().format(dateFormatter)
    }
    val zone = remember { FarmDay.zone }
    val todayStart = remember { LocalDate.now(zone).atStartOfDay(zone).toInstant().toEpochMilli() }
    val yesterdayStart = remember { LocalDate.now(zone).minusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() }
    val treatedOnIso = remember(date) {
        Instant.ofEpochMilli(date).atZone(zone).toLocalDate().toString()
    }
    // A hold belongs to a medicine record; a sale, harvest or slaughter is warned against one.
    val holdVisible = activeType == ActivityType.VACCINATE || activeType == ActivityType.HEALTH_CHECK

    Column(Modifier.fillMaxSize().background(c.d5bg)) {
        D5NavBar(backLabel = stringResource(R.string.d5_record), title = null, onBack = onBack)
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp)
        ) {
            D5LargeTitle(title)
            if (asset != null) {
                Text(
                    asset.name,
                    style = t.Detail,
                    color = c.d5sub,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }
            // hide the stepper for work types with no amount (check, fix, note, plant).
            // Weight uses the sample section (animals + total -> average, growth line).
            if (spec != null && activeType != ActivityType.WEIGHT) {
                val current = amountText.toDoubleOrNull() ?: 0.0
                D5Stepper(
                    value = formatQty(current),
                    unit = if (activeType == ActivityType.HARVEST && yieldUnit.isNotBlank()) yieldUnit else spec.unit,
                    onMinus = { viewModel.setYieldKg(formatQty((current - 1.0).coerceAtLeast(0.0))) },
                    onPlus = { viewModel.setYieldKg(formatQty(current + 1.0)) }
                )
            }
            D5Group {
                Box {
                    D5Row(
                        title = stringResource(R.string.d5_where),
                        value = asset?.name ?: stringResource(R.string.d5_choose),
                        chevron = compatibleAssets.isNotEmpty(),
                        onClick = { if (compatibleAssets.isNotEmpty()) assetMenu = true }
                    )
                    DropdownMenu(expanded = assetMenu, onDismissRequest = { assetMenu = false }) {
                        compatibleAssets.forEach { a: AssetEntity ->
                            DropdownMenuItem(
                                text = { Text(a.name) },
                                onClick = {
                                    viewModel.setAssetId(a.id)
                                    assetMenu = false
                                }
                            )
                        }
                    }
                }
                Box {
                    D5Row(
                        title = stringResource(R.string.d5_when),
                        value = dateLabel,
                        chevron = true,
                        onClick = { whenMenu = true }
                    )
                    DropdownMenu(expanded = whenMenu, onDismissRequest = { whenMenu = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.d5_today)) },
                            onClick = {
                                viewModel.setDate(todayStart)
                                whenMenu = false
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.d5_yesterday)) },
                            onClick = {
                                viewModel.setDate(yesterdayStart)
                                whenMenu = false
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.d5_pick_date)) },
                            onClick = {
                                whenMenu = false
                                showDatePicker = true
                            }
                        )
                    }
                }
                // a weighing is saved as weigh_sample (no activity photo link), so
                // do not offer Add photo on the Weight form; nothing can be silently dropped.
                if (activeType != ActivityType.WEIGHT) {
                    D5Row(
                        title = stringResource(R.string.d5_add_photo),
                        value = if (capturedPhotos.isEmpty()) null else capturedPhotos.size.toString(),
                        chevron = false,
                        divider = true,
                        onClick = onAddPhoto
                    )
                }
            }
            WeighRecordSection(
                visible = activeType == ActivityType.WEIGHT,
                sampleCount = weighCount,
                onSampleCount = viewModel::setWeighCount,
                totalWeight = weighTotal,
                onTotalWeight = viewModel::setWeighTotal,
                unit = weighUnit,
                onUnit = viewModel::setWeighUnit,
                existing = weighExisting,
                errorRes = weighErrorRes
            )
            // a harvest can credit the chosen stock item in the same record.
            if (activeType == ActivityType.HARVEST && inventoryAssets.isNotEmpty()) {
                val targetName = inventoryAssets.firstOrNull { it.id == harvestToInventoryId }?.name
                    ?: stringResource(R.string.activity_harvest_to_none)
                D5Group(modifier = Modifier.padding(top = 12.dp)) {
                    Box {
                        D5Row(
                            title = stringResource(R.string.activity_harvest_to),
                            value = targetName,
                            chevron = true,
                            onClick = { harvestMenu = true }
                        )
                        DropdownMenu(expanded = harvestMenu, onDismissRequest = { harvestMenu = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.activity_harvest_to_none)) },
                                onClick = {
                                    viewModel.setHarvestToInventoryId(null)
                                    harvestMenu = false
                                }
                            )
                            inventoryAssets.forEach { item ->
                                DropdownMenuItem(
                                    text = { Text(item.name) },
                                    onClick = {
                                        viewModel.setHarvestToInventoryId(item.id)
                                        harvestMenu = false
                                    }
                                )
                            }
                        }
                    }
                }
            }
            if (saveFailed && !(activeType == ActivityType.WEIGHT && weighErrorRes != null)) {
                Text(
                    text = stringResource(saveErrorRes ?: R.string.activity_save_error),
                    style = t.Detail,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp)
                )
            }
            D5Field(
                value = notes,
                onValueChange = viewModel::setNotes,
                label = stringResource(R.string.d5_note_label),
                minLines = 2,
                singleLine = false,
                modifier = Modifier.padding(top = 12.dp)
            )
            HoldRecordSection(
                visible = holdVisible,
                product = holdProduct,
                onProduct = viewModel::setHoldProduct,
                reason = holdReason,
                onReason = viewModel::setHoldReason,
                output = holdOutput,
                onOutput = viewModel::setHoldOutput,
                days = holdDays,
                onDays = viewModel::setHoldDays,
                source = holdSource,
                onSource = viewModel::setHoldSource,
                note = holdNote,
                onNote = viewModel::setHoldNote,
                treatedOnIso = treatedOnIso,
                existing = holdExisting,
                onExtend = viewModel::extendHold,
                errorRes = holdErrorRes
            )
        }
        Column(Modifier.padding(horizontal = 16.dp)) {
            D5MainButton(
                text = stringResource(R.string.d5_save),
                enabled = assetId != null && activeType != null,
                onClick = { viewModel.save(null) }
            )
        }
    }

    if (showDatePicker) {
        FarmDatePickerDialog(
            initialMillis = date,
            onDismiss = { showDatePicker = false },
            onPick = {
                viewModel.setDate(it)
                showDatePicker = false
            },
            zone = FarmDay.zone
        )
    }

    HoldWarningDialog(
        gate = holdWarning,
        workLabel = title,
        onCancel = viewModel::dismissHoldWarning,
        onRecordAnyway = { viewModel.recordAnyway(null) }
    )
}

private fun formatQty(v: Double): String =
    if (v % 1.0 == 0.0) v.toLong().toString() else String.format(Locale.US, "%.1f", v)

@Composable
private fun activityLabel(type: ActivityType): String = when (type) {
    ActivityType.FEED -> stringResource(R.string.d5_act_feed)
    ActivityType.WATER -> stringResource(R.string.d5_act_water)
    ActivityType.HARVEST -> stringResource(R.string.d5_act_harvest)
    ActivityType.VACCINATE, ActivityType.HEALTH_CHECK -> stringResource(R.string.d5_act_medicine)
    ActivityType.INSPECTION -> stringResource(R.string.d5_act_check)
    ActivityType.MAINTENANCE -> stringResource(R.string.d5_act_fix)
    ActivityType.PLANT -> stringResource(R.string.d5_act_plant)
    ActivityType.NOTE -> stringResource(R.string.d5_act_note)
    ActivityType.WEIGHT -> stringResource(R.string.quick_weight)
    else -> type.name
}
