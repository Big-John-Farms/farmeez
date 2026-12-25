package com.farmos.mobile.feature.activities
import com.farmos.mobile.ui.theme.LocalFarmeezColors

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.ManageSearch
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.Manifest
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.hilt.navigation.compose.hiltViewModel
import coil.compose.AsyncImage
import com.farmos.mobile.R
import com.farmos.mobile.data.activitiesForType
import com.farmos.mobile.data.local.entity.ActivityType
import com.farmos.mobile.data.local.entity.AssetEntity
import com.farmos.mobile.data.local.entity.AssetType
import com.farmos.mobile.data.rankedActivitiesForType
import com.farmos.mobile.feature.holds.FarmDay
import com.farmos.mobile.feature.holds.HoldRecordSection
import com.farmos.mobile.feature.holds.HoldWarningDialog
import com.farmos.mobile.feature.weigh.WeighRecordSection
import com.farmos.mobile.ui.components.AssetTypeEmoji
import com.farmos.mobile.ui.components.PhotoViewerDialog
import com.farmos.mobile.ui.components.activityTypeAccent
import com.farmos.mobile.ui.components.activityTypeIcon
import com.farmos.mobile.ui.components.activityTypeLabel
import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt
import com.farmos.mobile.utils.AppDateFormats
import com.farmos.mobile.utils.CURRENCY_CODE
import com.farmos.mobile.ui.design5.FarmDatePickerDialog
import java.math.BigDecimal

// docs/02 §9 — shared activity-entry wizard: Type → Select Asset → Date → Worker → Notes →
// Photos → Inventory Used → Save. Every asset-detail quick action arrives pre-filled via
// QuickLog(assetId, activityType); the Add tab arrives empty and shows category cards that
// pop up their ranked activity list (owner feedback 2026-08-05).
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun QuickLogScreen(
    viewModel: QuickLogViewModel = hiltViewModel(),
    onBack: () -> Unit = {},
    onSaved: () -> Unit = {},
    onSavedNotice: (Int?) -> Unit = { onSaved() },
    onAddPhoto: () -> Unit = {},
    onManageInventory: () -> Unit = {},
    fieldsEntries: List<com.farmos.mobile.extension.ActivityFieldsEntry> = emptyList()
) {
    // Contributed-field selection holder (owned by the view model).
    val activitySelection = viewModel.extensionSelection
    val saved by viewModel.saved.collectAsState()
    val saveNoticeRes by viewModel.saveNoticeRes.collectAsState()
    LaunchedEffect(saved) { if (saved) onSavedNotice(saveNoticeRes) }

    val context = LocalContext.current
    val gpsPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) viewModel.captureGps() else viewModel.onGpsPermissionDenied()
    }
    val onGetGps: () -> Unit = {
        if (ContextCompat.checkSelfPermission(
                context, Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            viewModel.captureGps()
        } else {
            gpsPermissionLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }

    val saveFailed by viewModel.saveFailed.collectAsState()
    val saveErrorRes by viewModel.saveErrorRes.collectAsState()
    val type by viewModel.type.collectAsState()
    val assets by viewModel.assets.collectAsState()
    val inventoryAssets by viewModel.inventoryAssets.collectAsState()
    val assetId by viewModel.assetId.collectAsState()
    val date by viewModel.date.collectAsState()
    val notes by viewModel.notes.collectAsState()
    val yieldKg by viewModel.yieldKg.collectAsState()
    val yieldUnit by viewModel.yieldUnit.collectAsState()
    val harvestToInventoryId by viewModel.harvestToInventoryId.collectAsState()
    val inventoryRows by viewModel.inventoryRows.collectAsState()
    val amount by viewModel.amountText.collectAsState()
    val amountUnit by viewModel.amountUnit.collectAsState()
    val saleMoney by viewModel.saleMoneyText.collectAsState()
    val oversellAsk by viewModel.oversellAsk.collectAsState()
    val capturedPhotos by viewModel.capturedPhotos.collectAsState()
    val gpsLatitude by viewModel.gpsLatitude.collectAsState()
    val gpsLongitude by viewModel.gpsLongitude.collectAsState()
    val gpsBusy by viewModel.gpsBusy.collectAsState()
    val gpsUnavailable by viewModel.gpsUnavailable.collectAsState()
    val gpsPermissionDenied by viewModel.gpsPermissionDenied.collectAsState()
    val favorites by viewModel.favorites.collectAsState()
    val usageCounts by viewModel.usageCounts.collectAsState()
    val groupOrder by viewModel.groupOrder.collectAsState()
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

    // build49 — only assets whose type supports the chosen activity appear (owner feedback
    // 2026-08-07: no fertilizing animals, no vaccinating plants). Null type = Add-tab pre-pick.
    val compatibleAssets = if (type == null) assets
        else assets.filter { activitiesForType[it.type]?.contains(type) == true }

    // build49+ — reverse-direction guard (owner feedback 2026-08-07: "first choosing asset,
    // then it still allows any activity type"). Once an asset is chosen, the type picker only
    // shows the category matching that asset's type, so incompatible activities (e.g. Vaccinate
    // for a plant) are never offered. Mirrors compatibleAssets for the asset-first flow.
    val selectedAssetType = assets.firstOrNull { it.id == assetId }?.type

    var showDatePicker by remember { mutableStateOf(false) }
    var viewingPhoto by remember { mutableStateOf<String?>(null) }
    var assetExpanded by remember { mutableStateOf(false) }
    val datePickerState = rememberDatePickerState(initialSelectedDateMillis = toUtcDateMillis(date))

    Column(Modifier.fillMaxSize()) {
        com.farmos.mobile.ui.design5.D5ScreenHeader(
            title = stringResource(R.string.activity_title),
            backLabel = stringResource(R.string.d5_farm),
            onBack = onBack
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(stringResource(R.string.activity_type), style = MaterialTheme.typography.titleSmall)
            if (type == null) {
                var pickerTarget by remember { mutableStateOf<AssetType?>(null) }
                var dragSource by remember { mutableStateOf<AssetType?>(null) }
                var dragOffsetY by remember { mutableStateOf(0f) }
                var groupHeightPx by remember { mutableStateOf(0f) }
                val groups = groupOrder.filter { group ->
                    if (selectedAssetType == null) {
                        !activitiesForType[group].isNullOrEmpty()
                    } else {
                        group == selectedAssetType
                    }
                }
                groups.forEach { assetType ->
                    val isDragging = dragSource == assetType
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .zIndex(if (isDragging) 1f else 0f)
                            .onSizeChanged { if (groupHeightPx == 0f) groupHeightPx = it.height.toFloat() }
                            .graphicsLayer {
                                translationY = if (isDragging) dragOffsetY else 0f
                                if (isDragging) alpha = 0.85f
                            }
                            .pointerInput(assetType) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = { dragSource = assetType },
                                    onDragEnd = {
                                        if (groupHeightPx > 0f && dragSource != null) {
                                            val shift = (dragOffsetY / groupHeightPx).roundToInt()
                                            val from = groups.indexOf(dragSource!!)
                                            val to = (from + shift).coerceIn(0, groups.size - 1)
                                            if (to != from) {
                                                viewModel.reorderGroups(
                                                    groups.toMutableList().apply { add(to, removeAt(from)) }
                                                )
                                            }
                                        }
                                        dragSource = null
                                        dragOffsetY = 0f
                                    },
                                    onDragCancel = {
                                        dragSource = null
                                        dragOffsetY = 0f
                                    },
                                    onDrag = { change, dragAmount ->
                                        change.consume()
                                        dragOffsetY += dragAmount.y
                                    }
                                )
                            }
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .clickable { pickerTarget = assetType }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Rounded.DragHandle,
                            contentDescription = stringResource(R.string.action_reorder),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        AssetTypeEmoji(assetType, size = 22.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = assetTypeLabel(assetType),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            Icons.Rounded.ChevronRight,
                            contentDescription = stringResource(R.string.activity_choose),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                pickerTarget?.let { target ->
                    ActivityPickerDialog(
                        category = target,
                        activities = rankedActivitiesForType(target, favorites, usageCounts).filter {
                            selectedAssetType == null || activitiesForType[selectedAssetType]?.contains(it) == true
                        },
                        favorites = favorites,
                        onSelect = { activity ->
                            viewModel.setType(activity)
                            pickerTarget = null
                        },
                        onToggleFavorite = viewModel::toggleFavorite,
                        onDismiss = { pickerTarget = null }
                    )
                }
            } else {
                OutlinedTextField(
                    value = activityTypeLabel(type!!),
                    onValueChange = {},
                    readOnly = true,
                    label = { Text(stringResource(R.string.activity_type)) },
                    trailingIcon = {
                        IconButton(onClick = viewModel::clearType) {
                            Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.action_cancel))
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            ExposedDropdownMenuBox(
                expanded = assetExpanded,
                onExpandedChange = { assetExpanded = it }
            ) {
                OutlinedTextField(
                    value = assets.firstOrNull { it.id == assetId }?.let { "${it.name} (${assetTypeLabel(it.type)})" }
                        ?: stringResource(R.string.activity_select_asset),
                    onValueChange = {},
                    readOnly = true,
                    label = { Text(stringResource(R.string.activity_asset)) },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = assetExpanded) },
                    modifier = Modifier
                        .menuAnchor()
                        .fillMaxWidth()
                )
                ExposedDropdownMenu(
                    expanded = assetExpanded,
                    onDismissRequest = { assetExpanded = false }
                ) {
                    if (compatibleAssets.isEmpty()) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.quicklog_no_compatible)) },
                            enabled = false,
                            onClick = {}
                        )
                    }
                    compatibleAssets.forEach { asset ->
                        DropdownMenuItem(
                            text = { Text("${asset.name} (${assetTypeLabel(asset.type)})") },
                            onClick = {
                                viewModel.setAssetId(asset.id)
                                assetExpanded = false
                            }
                        )
                    }
                }
            }

            fieldsEntries.forEach { entry -> entry.Content(activitySelection) }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = formatDate(date),
                    onValueChange = {},
                    readOnly = true,
                    label = { Text(stringResource(R.string.activity_date)) },
                    trailingIcon = {
                        IconButton(onClick = { showDatePicker = true }) {
                            Icon(
                                Icons.Rounded.CalendarMonth,
                                contentDescription = stringResource(R.string.activity_date)
                            )
                        }
                    },
                    modifier = Modifier.weight(1f)
                )
            }

            WeighRecordSection(
                visible = type == ActivityType.WEIGHT,
                sampleCount = weighCount,
                onSampleCount = viewModel::setWeighCount,
                totalWeight = weighTotal,
                onTotalWeight = viewModel::setWeighTotal,
                unit = weighUnit,
                onUnit = viewModel::setWeighUnit,
                existing = weighExisting,
                errorRes = weighErrorRes
            )

            OutlinedTextField(
                value = notes,
                onValueChange = viewModel::setNotes,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Sentences),
                label = { Text(stringResource(R.string.activity_notes)) },
                minLines = 3,
                modifier = Modifier.fillMaxWidth()
            )

            // WEIGHT saves a weigh_sample (no activity row), so photo, GPS and
            // inventory controls are hidden there; nothing captured can be silently lost.
            if (type != ActivityType.WEIGHT) {
            Text(stringResource(R.string.activity_photos), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                capturedPhotos.forEach { photo ->
                    Box {
                        AsyncImage(
                            model = File(photo.thumbnailUri),
                            contentDescription = stringResource(R.string.photos_view),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(96.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { viewingPhoto = photo.localUri }
                        )
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(4.dp)
                                .size(20.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.6f))
                                .clickable { viewModel.removePhoto(photo.id) },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.photos_remove),
                                tint = Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
            TextButton(onClick = onAddPhoto) {
                Icon(Icons.Rounded.PhotoCamera, contentDescription = null)
                Text(stringResource(R.string.photos_add), modifier = Modifier.padding(start = 8.dp))
            }

            // build53 — GPS capture for the activity (Doc 05 §9 DoD: "photos and GPS").
            // Mirrors the AddField/FieldDetail location flow: runtime permission launcher +
            // FarmLocationManager live fix; lat/lng persist with the activity row on Save.
            Text(stringResource(R.string.field_location), style = MaterialTheme.typography.titleSmall)
            if (gpsLatitude != null && gpsLongitude != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = stringResource(R.string.field_coordinates) + ": " +
                                String.format(java.util.Locale.US, "%.6f, %.6f", gpsLatitude, gpsLongitude),
                            style = MaterialTheme.typography.bodyMedium,
                            color = LocalFarmeezColors.current.statusOk,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                        )
                    }
                    IconButton(onClick = viewModel::clearGps) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.quicklog_gps_remove),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            OutlinedButton(
                onClick = onGetGps,
                enabled = !gpsBusy,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (gpsBusy) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                } else {
                    Icon(Icons.Rounded.MyLocation, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                }
                Text(stringResource(R.string.field_get_location))
            }
            if (gpsUnavailable) {
                Text(
                    text = stringResource(R.string.field_location_unavailable),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            if (gpsPermissionDenied) {
                Text(
                    text = stringResource(R.string.field_location_permission_denied),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            }

            if (type == ActivityType.HARVEST) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = yieldKg,
                        onValueChange = viewModel::setYieldKg,
                        label = { Text(stringResource(R.string.activity_yield)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                    UnitPicker(
                        value = yieldUnit,
                        onSelect = viewModel::setYieldUnit,
                        modifier = Modifier.width(96.dp)
                    )
                }
                if (inventoryAssets.isNotEmpty()) {
                    HarvestTargetPicker(
                        assets = inventoryAssets,
                        selectedId = harvestToInventoryId,
                        onSelect = viewModel::setHarvestToInventoryId
                    )
                }
            }

            // build61 — SPOILAGE (amount lost) and PURCHASE (money paid) share one row.
            // SALE has two fields: the quantity/head count sold, and the money received.
            if (type == ActivityType.SALE) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = amount,
                        onValueChange = viewModel::setAmountText,
                        label = { Text(stringResource(R.string.activity_sale_quantity)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                    UnitPicker(
                        value = amountUnit,
                        onSelect = viewModel::setAmountUnit,
                        modifier = Modifier.width(96.dp)
                    )
                }
                OutlinedTextField(
                    value = saleMoney,
                    onValueChange = viewModel::setSaleMoneyText,
                    label = { Text(stringResource(R.string.activity_sale_money)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
            } else if (type == ActivityType.SPOILAGE || type == ActivityType.PURCHASE) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = amount,
                        onValueChange = viewModel::setAmountText,
                        label = { Text(stringResource(R.string.activity_amount)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                    UnitPicker(
                        value = amountUnit,
                        onSelect = viewModel::setAmountUnit,
                        money = type == ActivityType.PURCHASE,
                        modifier = Modifier.width(96.dp)
                    )
                }
            }

            HoldRecordSection(
                visible = type == ActivityType.VACCINATE || type == ActivityType.HEALTH_CHECK,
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
                treatedOnIso = FarmDay.dayOf(date),
                existing = holdExisting,
                onExtend = viewModel::extendHold,
                errorRes = holdErrorRes
            )

            if (type != ActivityType.WEIGHT) {
            Text(stringResource(R.string.activity_inventory_used), style = MaterialTheme.typography.titleSmall)
            // build61 — uniform row anatomy: asset dropdown flexes, quantity and unit are
            // FIXED-width single-liners, delete is a fixed icon. No more mixed shapes/wraps.
            inventoryRows.forEach { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    var rowExpanded by remember { mutableStateOf(false) }
                    ExposedDropdownMenuBox(
                        expanded = rowExpanded,
                        onExpandedChange = { rowExpanded = it },
                        modifier = Modifier.weight(1f)
                    ) {
                        OutlinedTextField(
                            value = inventoryAssets.firstOrNull { it.id == row.inventoryAssetId }?.name
                                ?: stringResource(R.string.activity_select_asset),
                            onValueChange = {},
                            readOnly = true,
                            singleLine = true,
                            label = { Text(stringResource(R.string.activity_asset)) },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = rowExpanded) },
                            modifier = Modifier
                                .menuAnchor()
                                .fillMaxWidth()
                        )
                        ExposedDropdownMenu(
                            expanded = rowExpanded,
                            onDismissRequest = { rowExpanded = false }
                        ) {
                            inventoryAssets.forEach { item ->
                                DropdownMenuItem(
                                    text = { Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    onClick = {
                                        viewModel.setInventoryRowAsset(row.id, item.id)
                                        rowExpanded = false
                                    }
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        value = row.quantityText,
                        onValueChange = { viewModel.setInventoryRowQuantity(row.id, it) },
                        label = { Text(stringResource(R.string.field_quantity_used)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.width(88.dp)
                    )
                    UnitPicker(
                        value = row.unit,
                        onSelect = { viewModel.setInventoryRowUnit(row.id, it) },
                        modifier = Modifier.width(96.dp)
                    )
                    IconButton(onClick = { viewModel.removeInventoryRow(row.id) }) {
                        Icon(
                            Icons.Rounded.Delete,
                            contentDescription = stringResource(R.string.activity_remove_item),
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
            TextButton(onClick = viewModel::addInventoryRow) {
                Icon(Icons.Rounded.Add, contentDescription = null)
                Text(stringResource(R.string.activity_add_item), modifier = Modifier.padding(start = 8.dp))
            }
            TextButton(onClick = onManageInventory) {
                Icon(Icons.Rounded.ManageSearch, contentDescription = null)
                Text(stringResource(R.string.inventory_manage), modifier = Modifier.padding(start = 8.dp))
            }
            }

            if (saveFailed && !(type == ActivityType.WEIGHT && weighErrorRes != null)) {
                Text(
                    text = stringResource(saveErrorRes ?: R.string.activity_save_error),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            if (!viewModel.canSave()) {
                Text(
                    text = stringResource(R.string.quicklog_save_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(Modifier.height(8.dp))

            Button(
                onClick = { viewModel.save(activitySelection.personId) },
                enabled = viewModel.canSave(),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
            ) {
                Text(stringResource(R.string.action_save), modifier = Modifier.padding(start = 8.dp))
            }
            Spacer(Modifier.height(16.dp))
        }
    }

    PhotoViewerDialog(viewingPhoto) { viewingPhoto = null }

    if (showDatePicker) {
        FarmDatePickerDialog(
            initialMillis = date,
            onDismiss = { showDatePicker = false },
            onPick = { viewModel.setDate(it); showDatePicker = false },
            zone = FarmDay.zone
        )
    }

    HoldWarningDialog(
        gate = holdWarning,
        workLabel = type?.let { activityTypeLabel(it) } ?: "",
        onCancel = viewModel::dismissHoldWarning,
        onRecordAnyway = { viewModel.recordAnyway(activitySelection.personId) }
    )

    // a sale larger than what is on hand asks before anything is written.
    oversellAsk?.let { ask ->
        AlertDialog(
            onDismissRequest = viewModel::dismissOversell,
            title = { Text(stringResource(R.string.sale_oversell_title)) },
            text = {
                Text(
                    when (ask.kind) {
                        OversellKind.STOCK -> stringResource(
                            R.string.sale_oversell_stock_body,
                            formatSaleQty(ask.available),
                            ask.unit,
                            formatSaleQty(ask.requested)
                        )
                        OversellKind.HEADS -> stringResource(
                            R.string.sale_oversell_heads_body,
                            ask.available.toInt(),
                            ask.requested.toInt()
                        )
                    }
                )
            },
            confirmButton = {
                TextButton(onClick = { viewModel.confirmOversell(activitySelection.personId) }) {
                    Text(stringResource(R.string.sale_oversell_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissOversell) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

private fun formatSaleQty(value: Double): String {
    if (!value.isFinite()) return "0"
    return BigDecimal.valueOf(value).stripTrailingZeros().toPlainString()
}

// Category cards pop up their activity list instead of inline dropdowns (owner feedback
// 2026-08-05): rows keep the star toggle and reuse the shared favorites→usage ranking.
@Composable
private fun ActivityPickerDialog(
    category: AssetType,
    activities: List<ActivityType>,
    favorites: Set<ActivityType>,
    onSelect: (ActivityType) -> Unit,
    onToggleFavorite: (ActivityType) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AssetTypeEmoji(category, size = 20.dp)
                Spacer(Modifier.width(8.dp))
                Text(assetTypeLabel(category))
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 400.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                activities.forEach { activity ->
                    val isFavorite = activity in favorites
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onSelect(activity) }
                            .padding(horizontal = 4.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            activityTypeIcon(activity),
                            contentDescription = null,
                            tint = activityTypeAccent(activity),
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = activityTypeLabel(activity),
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { onToggleFavorite(activity) }) {
                            Icon(
                                if (isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                contentDescription = stringResource(R.string.activity_favorite),
                                tint = if (isFavorite) LocalFarmeezColors.current.statusWarn else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        }
    )
}

@Composable
private fun assetTypeLabel(type: AssetType): String = when (type) {
    AssetType.PLANT -> stringResource(R.string.asset_type_plant)
    AssetType.ANIMAL -> stringResource(R.string.asset_type_animal)
    AssetType.EQUIPMENT -> stringResource(R.string.asset_type_equipment)
    AssetType.INVENTORY_ITEM -> stringResource(R.string.asset_type_inventory)
    AssetType.FIELD -> stringResource(R.string.asset_type_field)
    else -> ""
}

private fun toUtcDateMillis(epochMillis: Long): Long =
    Instant.ofEpochMilli(epochMillis).atZone(FarmDay.zone).toLocalDate()
        .atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

private fun fromUtcDateMillis(utcMillis: Long): Long =
    Instant.ofEpochMilli(utcMillis).atZone(ZoneOffset.UTC).toLocalDate()
        .atStartOfDay(FarmDay.zone).toInstant().toEpochMilli()

private val quickLogDateFormatter: DateTimeFormatter = AppDateFormats.of("d MMM yyyy")

private fun formatDate(epochMillis: Long): String =
    Instant.ofEpochMilli(epochMillis).atZone(FarmDay.zone).format(quickLogDateFormatter)

// build56 — harvest → stock target (docs/02 §5): an optional picker that credits the
// recorded yield into a chosen inventory item (unit-exact via RecordHarvestUseCase).
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HarvestTargetPicker(
    assets: List<AssetEntity>,
    selectedId: String?,
    onSelect: (String?) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = it },
        modifier = Modifier.fillMaxWidth()
    ) {
        OutlinedTextField(
            value = assets.firstOrNull { it.id == selectedId }?.name
                ?: stringResource(R.string.activity_harvest_to_none),
            onValueChange = {},
            readOnly = true,
            label = { Text(stringResource(R.string.activity_harvest_to)) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .menuAnchor()
                .fillMaxWidth()
        )
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.activity_harvest_to_none)) },
                onClick = {
                    onSelect(null)
                    expanded = false
                }
            )
            assets.forEach { item ->
                DropdownMenuItem(
                    text = { Text(item.name) },
                    onClick = {
                        onSelect(item.id)
                        expanded = false
                    }
                )
            }
        }
    }
}

// build49 — quick-log unit picker for harvest yield + inventory-used rows. Preset options
// come from unit_options; the current value is always kept even if it is a custom unit.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun UnitPicker(
    value: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    money: Boolean = false
) {
    val context = LocalContext.current
    val presetOptions = remember(money) {
        if (money) listOf(CURRENCY_CODE)
        else context.resources.getStringArray(R.array.unit_options).toList()
    }
    val options = remember(value) {
        if (value.isBlank() || value in presetOptions) presetOptions else listOf(value) + presetOptions
    }
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = it },
        modifier = modifier
    ) {
        OutlinedTextField(
            value = value,
            onValueChange = {},
            readOnly = true,
            label = { Text(stringResource(R.string.field_unit)) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .menuAnchor()
                .fillMaxWidth()
        )
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option) },
                    onClick = {
                        onSelect(option)
                        expanded = false
                    }
                )
            }
        }
    }
}