package com.farmos.mobile.feature.settings

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Straighten
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.farmos.mobile.BuildConfig
import com.farmos.mobile.R
import com.farmos.mobile.data.prefs.UserPrefs
import com.farmos.mobile.ui.design5.D5Group
import com.farmos.mobile.ui.design5.D5IconBadge
import com.farmos.mobile.ui.design5.D5Row
import com.farmos.mobile.ui.design5.D5SectionHeader
import com.farmos.mobile.ui.design5.D5Segmented
import com.farmos.mobile.ui.design5.d5fill
import com.farmos.mobile.ui.design5.d5ink
import com.farmos.mobile.ui.design5.d5line
import com.farmos.mobile.ui.design5.d5ont
import com.farmos.mobile.ui.design5.d5sub
import com.farmos.mobile.ui.design5.d5tint
import com.farmos.mobile.ui.components.formatLatLng
import com.farmos.mobile.data.sync.FailedSyncOp
import com.farmos.mobile.data.sync.HubRefusal
import com.farmos.mobile.ui.theme.FarmeezThemeName
import com.farmos.mobile.ui.theme.LocalFarmText
import com.farmos.mobile.ui.theme.LocalFarmeezColors
import com.farmos.mobile.ui.theme.UiMode
import com.farmos.mobile.ui.theme.themePreview
import java.util.Date
import java.util.Locale
import kotlin.math.abs

// docs/03 §2 — Settings: language, theme (12 colors), dark/light/follow phone,
// text size, units, storage, notification master switch, Hub pairing/sync,
// backup & restore entry, extension sections, about dialog.
// Design 5: glass inset groups, section headers, segmented choices, token fields.
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel = hiltViewModel(),
    onBack: () -> Unit,
    onOpenBackupRestore: () -> Unit,
    onOpenHubPairing: () -> Unit = {},
    // L2 G1: extension settings sections, rendered before About.
    settingsEntries: List<app.farmeez.model.SettingsEntry> = emptyList(),
    onNavigateRoute: (String) -> Unit = {}
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs by viewModel.uiState.collectAsState()
    val previewDark = when (prefs.uiMode) {
        UiMode.DARK -> true
        UiMode.LIGHT -> false
        UiMode.SYSTEM -> androidx.compose.foundation.isSystemInDarkTheme()
    }
    val mediaBytes by viewModel.mediaBytes.collectAsState()
    val photoCacheBytes by viewModel.photoCacheBytes.collectAsState()
    val hub by viewModel.hubStatus.collectAsState()
    val syncStatus by viewModel.syncStatus.collectAsState()
    val failedOps by viewModel.failedOps.collectAsState()
    // SRP A3.3: an open typed dialog (farm location) stays open when the device is turned.
    var showAbout by rememberSaveable { mutableStateOf(false) }
    var showUnpairConfirm by rememberSaveable { mutableStateOf(false) }
    var showFailed by rememberSaveable { mutableStateOf(false) }
    var showFarmLocation by rememberSaveable { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        com.farmos.mobile.ui.design5.D5NavBar(
            backLabel = stringResource(R.string.d5_farm),
            title = null,
            onBack = onBack
        )
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                com.farmos.mobile.ui.design5.D5LargeTitle(stringResource(R.string.settings_title))
            }
            item { D5SectionHeader(stringResource(R.string.settings_section_language)) }
            item {
                D5Group {
                    Box(Modifier.padding(10.dp)) {
                        D5Segmented(
                            options = listOf(
                                stringResource(R.string.language_english),
                                stringResource(R.string.language_thai)
                            ),
                            selectedIndex = if (prefs.language == "th") 1 else 0,
                            onSelect = { index -> viewModel.setLanguage(if (index == 0) "en" else "th") }
                        )
                    }
                }
            }
            item { D5SectionHeader(stringResource(R.string.settings_section_theme)) }
            item {
                D5Group {
                    ThemeSelectRow(
                        selected = prefs.themeName,
                        dark = previewDark,
                        onSelect = viewModel::setTheme
                    )
                }
            }
            item { D5SectionHeader(stringResource(R.string.settings_mode)) }
            item {
                D5Group {
                    Box(Modifier.padding(10.dp)) {
                        val modeIndex = when (prefs.uiMode) {
                            UiMode.DARK -> 0
                            UiMode.LIGHT -> 1
                            UiMode.SYSTEM -> 2
                        }
                        D5Segmented(
                            options = listOf(
                                stringResource(R.string.mode_dark),
                                stringResource(R.string.mode_light),
                                stringResource(R.string.mode_follow_phone)
                            ),
                            selectedIndex = modeIndex,
                            onSelect = { index ->
                                viewModel.setUiMode(
                                    when (index) {
                                        0 -> UiMode.DARK
                                        1 -> UiMode.LIGHT
                                        else -> UiMode.SYSTEM
                                    }
                                )
                            }
                        )
                    }
                }
            }
            item { D5SectionHeader(stringResource(R.string.settings_text_size)) }
            item {
                D5Group {
                    Box(Modifier.padding(10.dp)) {
                        val sizeIndex = when {
                            abs(prefs.textScale - 1f) < 0.01f -> 0
                            abs(prefs.textScale - 1.15f) < 0.01f -> 1
                            else -> 2
                        }
                        D5Segmented(
                            options = listOf(
                                stringResource(R.string.text_size_normal),
                                stringResource(R.string.text_size_large),
                                stringResource(R.string.text_size_extra_large)
                            ),
                            selectedIndex = sizeIndex,
                            onSelect = { index ->
                                viewModel.setTextScale(
                                    when (index) {
                                        0 -> 1f
                                        1 -> 1.15f
                                        else -> 1.3f
                                    }
                                )
                            }
                        )
                    }
                }
            }
            item { D5SectionHeader(stringResource(R.string.settings_section_units)) }
            item {
                D5Group {
                    NumberPrefRow(
                        icon = Icons.Rounded.Straighten,
                        label = stringResource(R.string.settings_tang_to_kg),
                        initial = prefs.kgPerTang.toString(),
                        divider = false,
                        onCommit = { s ->
                            s.toDoubleOrNull()?.takeIf { it > 0 }?.let(viewModel::setKgPerTang)
                        }
                    )
                }
            }
            item { D5SectionHeader(stringResource(R.string.settings_section_storage)) }
            item {
                D5Group {
                    StorageRow(mediaBytes = mediaBytes, thresholdMb = prefs.storageThresholdMb)
                    NumberPrefRow(
                        icon = Icons.Rounded.Storage,
                        label = stringResource(R.string.settings_storage_threshold),
                        initial = prefs.storageThresholdMb.toString(),
                        divider = false,
                        onCommit = { s ->
                            s.toIntOrNull()?.takeIf { it > 0 }?.let(viewModel::setStorageThresholdMb)
                        }
                    )
                }
            }
            item { D5SectionHeader(stringResource(R.string.settings_section_location)) }
            item {
                D5Group {
                    val farmLat = prefs.farmLat
                    val farmLng = prefs.farmLng
                    D5Row(
                        title = stringResource(R.string.settings_farm_location),
                        subtitle = if (farmLat != null && farmLng != null) {
                            formatLatLng(farmLat, farmLng)
                        } else {
                            stringResource(R.string.settings_farm_location_not_set)
                        },
                        icon = Icons.Rounded.MyLocation,
                        chevron = true,
                        divider = false,
                        onClick = { showFarmLocation = true }
                    )
                }
            }
            item { D5SectionHeader(stringResource(R.string.settings_section_notifications)) }
            item {
                D5Group {
                    ToggleRow(
                        icon = Icons.Rounded.Notifications,
                        title = stringResource(R.string.settings_notifications_enabled),
                        subtitle = stringResource(R.string.settings_notifications_desc),
                        checked = prefs.notificationsEnabled,
                        divider = false,
                        onCheckedChange = viewModel::setNotificationsEnabled
                    )
                }
            }
            if (prefs.demoMode) {
                item { D5SectionHeader(stringResource(R.string.demo_section_title)) }
                item {
                    D5Group {
                        D5Row(
                            title = stringResource(R.string.demo_mode_title),
                            subtitle = stringResource(R.string.demo_mode_subtitle),
                            icon = Icons.Rounded.Info,
                            divider = true
                        )
                        D5Row(
                            title = stringResource(R.string.demo_reset),
                            icon = Icons.Rounded.Refresh,
                            chevron = true,
                            divider = true,
                            onClick = { viewModel.resetDemo() }
                        )
                        D5Row(
                            title = stringResource(R.string.demo_exit),
                            icon = Icons.Rounded.Close,
                            chevron = true,
                            divider = false,
                            onClick = { viewModel.exitDemo() }
                        )
                    }
                }
            }
            item { D5SectionHeader(stringResource(R.string.settings_section_hub)) }
            item {
                D5Group {
                    D5Row(
                        title = stringResource(if (hub.paired) R.string.hub_pair_again else R.string.hub_pair_with),
                        icon = Icons.Rounded.Link,
                        chevron = true,
                        divider = true,
                        onClick = onOpenHubPairing
                    )

                    D5Row(
                        title = if (hub.paired) hub.hubName ?: stringResource(R.string.hub_pairing_title)
                        else stringResource(R.string.hub_not_paired),
                        subtitle = when {
                            hub.paired && !hub.hubUrl.isNullOrBlank() -> hub.hubUrl
                            !hub.paired && hub.unpairedByHub -> stringResource(R.string.hub_unpaired_by_hub)
                            else -> null
                        },
                        icon = Icons.Rounded.Sync,
                        divider = hub.paired
                    )
                    if (hub.paired) {
                        val lastSync = syncStatus.lastSyncAt
                        val lastSyncText = if (lastSync != null) {
                            stringResource(
                                R.string.hub_last_sync,
                                DateFormat.getDateFormat(context).format(Date(lastSync)) + " " +
                                    DateFormat.getTimeFormat(context).format(Date(lastSync))
                            )
                        } else stringResource(R.string.hub_never_synced)
                        HubInfoBlock(
                            lastSyncText = lastSyncText,
                            waitingFailedText = stringResource(R.string.hub_waiting_count, syncStatus.waiting) + " · " +
                                stringResource(R.string.hub_failed_count, syncStatus.failed),
                            photoCacheText = stringResource(
                                R.string.hub_photo_cache,
                                String.format(Locale.US, "%.1f MB", photoCacheBytes / 1_000_000.0)
                            )
                        )
                        D5Row(
                            title = stringResource(R.string.hub_sync_now),
                            icon = Icons.Rounded.Refresh,
                            chevron = true,
                            onClick = { viewModel.syncNow() }
                        )
                        if (syncStatus.failed > 0) {
                            D5Row(
                                title = stringResource(R.string.hub_failed_count, syncStatus.failed) + " · " +
                                    stringResource(R.string.hub_show),
                                icon = Icons.Rounded.WarningAmber,
                                iconColor = LocalFarmeezColors.current.statusWarn,
                                chevron = true,
                                onClick = { showFailed = true }
                            )
                        }
                        ToggleRow(
                            icon = Icons.Rounded.Wifi,
                            title = stringResource(R.string.hub_wifi_only),
                            checked = prefs.hubWifiOnly,
                            onCheckedChange = viewModel::setHubWifiOnly
                        )
                    }
                    if (hub.paired) {
                        D5Row(
                            title = stringResource(R.string.hub_unpair),
                            icon = Icons.Rounded.Close,
                            iconColor = LocalFarmeezColors.current.statusOverdue,
                            chevron = true,
                            divider = false,
                            onClick = { showUnpairConfirm = true }
                        )
                    }
                }
            }
            item { D5SectionHeader(stringResource(R.string.settings_section_data)) }
            item {
                D5Group {
                    D5Row(
                        title = stringResource(R.string.menu_backup_restore),
                        icon = Icons.Rounded.Backup,
                        chevron = true,
                        divider = false,
                        onClick = onOpenBackupRestore
                    )
                }
            }
            // L2 G1: extension settings entries.
            settingsEntries.forEach { entry ->
                item { entry.Content(onNavigateRoute) }
            }
            item { D5SectionHeader(stringResource(R.string.settings_about)) }
            item {
                D5Group {
                    D5Row(
                        title = stringResource(R.string.settings_version, BuildConfig.VERSION_NAME) + " · " +
                            stringResource(R.string.settings_build_number, BuildConfig.BUILD_NUMBER),
                        icon = Icons.Rounded.Info,
                        chevron = true,
                        divider = false,
                        onClick = { showAbout = true }
                    )
                }
            }
        }
    }

    if (showFarmLocation) {
        FarmLocationDialog(
            savedLat = prefs.farmLat,
            savedLng = prefs.farmLng,
            onDismiss = { showFarmLocation = false },
            onSave = { lat, lng ->
                viewModel.setFarmLocation(lat, lng)
                showFarmLocation = false
            },
            onRequestGps = viewModel::captureFarmGps
        )
    }

    if (showFailed) {
        AlertDialog(
            onDismissRequest = { showFailed = false },
            title = { Text(stringResource(R.string.hub_failed_title)) },
            text = {
                FailedSyncOpsList(failedOps, onRetry = viewModel::retryFailed)
            },
            confirmButton = {
                TextButton(onClick = { showFailed = false }) {
                    Text(stringResource(R.string.action_close))
                }
            }
        )
    }

    if (showUnpairConfirm) {
        AlertDialog(
            onDismissRequest = { showUnpairConfirm = false },
            title = { Text(stringResource(R.string.hub_unpair)) },
            text = { Text(stringResource(R.string.hub_unpair_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    showUnpairConfirm = false
                    viewModel.unpair()
                }) {
                    Text(stringResource(R.string.hub_unpair_confirm_button))
                }
            },
            dismissButton = {
                TextButton(onClick = { showUnpairConfirm = false }) {
                    Text(stringResource(R.string.hub_pair_cancel))
                }
            }
        )
    }

    if (showAbout) {
        AlertDialog(
            onDismissRequest = { showAbout = false },
            icon = { Icon(Icons.Rounded.Info, contentDescription = null) },
            title = { Text(stringResource(R.string.app_name)) },
            text = {
                Column {
                    Text(
                        text = stringResource(R.string.settings_version, BuildConfig.VERSION_NAME),
                        style = LocalFarmText.current.RowName,
                        color = LocalFarmeezColors.current.d5ink
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.settings_build_number, BuildConfig.BUILD_NUMBER),
                        style = LocalFarmText.current.Detail,
                        color = LocalFarmeezColors.current.d5sub
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = stringResource(R.string.about_description),
                        style = LocalFarmText.current.Detail,
                        color = LocalFarmeezColors.current.d5ink
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showAbout = false }) {
                    Text(stringResource(R.string.action_close))
                }
            }
        )
    }
}

@Composable
private fun ThemeSelectRow(
    selected: FarmeezThemeName,
    dark: Boolean,
    onSelect: (FarmeezThemeName) -> Unit
) {
    val c = LocalFarmeezColors.current
    val t = LocalFarmText.current
    var expanded by remember { mutableStateOf(false) }
    Box {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 60.dp)
                .clickable { expanded = true }
                .padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            D5IconBadge(Icons.Rounded.Palette, c.d5tint)
            Text(
                text = stringResource(themeLabelRes(selected)),
                style = t.RowName,
                color = c.d5ink,
                modifier = Modifier.weight(1f)
            )
            ThemeSwatch(theme = selected, dark = dark)
            Icon(
                Icons.Rounded.ExpandMore,
                contentDescription = null,
                tint = c.d5sub,
                modifier = Modifier.size(24.dp)
            )
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            FarmeezThemeName.entries.forEach { theme ->
                DropdownMenuItem(
                    text = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            ThemeSwatch(theme = theme, dark = dark)
                            Text(
                                text = stringResource(themeLabelRes(theme)),
                                style = t.Body,
                                color = c.d5ink
                            )
                        }
                    },
                    trailingIcon = {
                        if (theme == selected) {
                            Icon(
                                Icons.Rounded.Check,
                                contentDescription = null,
                                tint = c.d5tint,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    },
                    onClick = {
                        onSelect(theme)
                        expanded = false
                    }
                )
            }
        }
    }
}

@Composable
private fun ThemeSwatch(theme: FarmeezThemeName, dark: Boolean) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(7.dp))
            .background(LocalFarmeezColors.current.d5fill)
    ) {
        themePreview(theme, dark).forEach { color ->
            Box(
                Modifier
                    .size(width = 11.dp, height = 24.dp)
                    .background(color)
            )
        }
    }
}

@Composable
private fun HubInfoBlock(lastSyncText: String, waitingFailedText: String, photoCacheText: String) {
    val c = LocalFarmeezColors.current
    val t = LocalFarmText.current
    Column(Modifier.fillMaxWidth().padding(start = 68.dp, end = 14.dp, bottom = 8.dp)) {
        Text(text = lastSyncText, style = t.Detail, color = c.d5sub)
        Text(text = waitingFailedText, style = t.Detail, color = c.d5sub)
        Text(text = photoCacheText, style = t.Detail, color = c.d5sub)
    }
}

@Composable
private fun ToggleRow(
    icon: ImageVector,
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    subtitle: String? = null,
    divider: Boolean = true
) {
    val c = LocalFarmeezColors.current
    val t = LocalFarmText.current
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 60.dp)
                .padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            D5IconBadge(icon = icon, color = c.d5tint)
            Column(Modifier.weight(1f)) {
                Text(text = title, style = t.RowName, color = c.d5ink)
                if (subtitle != null) {
                    Text(text = subtitle, style = t.Detail, color = c.d5sub)
                }
            }
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = c.d5ont,
                    checkedTrackColor = c.d5tint,
                    checkedBorderColor = c.d5tint,
                    uncheckedThumbColor = c.d5sub,
                    uncheckedTrackColor = c.d5fill,
                    uncheckedBorderColor = c.d5line
                )
            )
        }
        if (divider) {
            HorizontalDivider(
                modifier = Modifier.padding(start = 14.dp),
                thickness = 1.dp,
                color = c.d5line
            )
        }
    }
}

@Composable
private fun NumberPrefRow(
    icon: ImageVector,
    label: String,
    initial: String,
    onCommit: (String) -> Unit,
    divider: Boolean = true
) {
    val c = LocalFarmeezColors.current
    val t = LocalFarmText.current
    // SRP A3.3: typed number keeps its value when the device is turned.
    var text by rememberSaveable(initial) { mutableStateOf(initial) }
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 60.dp)
                .padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            D5IconBadge(icon = icon, color = c.d5tint)
            Text(
                text = label,
                style = t.RowName,
                color = c.d5ink,
                modifier = Modifier.weight(1f)
            )
            BasicTextField(
                value = text,
                onValueChange = { text = it.filter { ch -> ch.isDigit() || ch == '.' } },
                textStyle = t.Body.copy(color = c.d5ink),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                keyboardActions = KeyboardActions(onDone = { onCommit(text) }),
                singleLine = true,
                cursorBrush = SolidColor(c.d5tint),
                modifier = Modifier
                    .width(96.dp)
                    .onFocusChanged { if (!it.isFocused) onCommit(text) },
                decorationBox = { innerTextField ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(c.d5fill)
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        contentAlignment = Alignment.CenterEnd
                    ) { innerTextField() }
                }
            )
        }
        if (divider) {
            HorizontalDivider(
                modifier = Modifier.padding(start = 14.dp),
                thickness = 1.dp,
                color = c.d5line
            )
        }
    }
}

@Composable
private fun StorageRow(mediaBytes: Long, thresholdMb: Int) {
    val c = LocalFarmeezColors.current
    val t = LocalFarmText.current
    val usedMb = mediaBytes / 1_000_000.0
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 60.dp)
                .padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            D5IconBadge(icon = Icons.Rounded.Storage, color = c.d5tint)
            Column(Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.settings_storage_used),
                    style = t.RowName,
                    color = c.d5ink
                )
                Text(
                    text = String.format(Locale.US, "%.1f MB", usedMb),
                    style = t.Detail,
                    color = c.d5sub
                )
                if (mediaBytes > thresholdMb * 1_000_000L) {
                    Text(
                        text = stringResource(R.string.settings_storage_warning, thresholdMb),
                        style = t.Detail,
                        color = c.statusWarn,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }
        }
        HorizontalDivider(
            modifier = Modifier.padding(start = 14.dp),
            thickness = 1.dp,
            color = c.d5line
        )
    }
}

/** Localized theme names for the ten design-5 themes. */
internal fun themeLabelRes(theme: FarmeezThemeName): Int = when (theme) {
    FarmeezThemeName.FARMEZZ -> R.string.theme_farmeez
    FarmeezThemeName.POND -> R.string.theme_pond
    FarmeezThemeName.MANGO -> R.string.theme_mango
    FarmeezThemeName.ORCHID -> R.string.theme_orchid
    FarmeezThemeName.CHALK -> R.string.theme_chalk
    FarmeezThemeName.FUN -> R.string.theme_fun
    FarmeezThemeName.SONGKRAN -> R.string.theme_songkran
    FarmeezThemeName.LOYKRATHONG -> R.string.theme_loykrathong
    FarmeezThemeName.NIGHTMARKET -> R.string.theme_nightmarket
    FarmeezThemeName.MUAYTHAI -> R.string.theme_muaythai
}

/**
 * G26: the Settings "Failed sync items" list. Each failed outbox op shows its plain-word
 * refusal sentence (the raw "code: detail" lastError never reaches the screen) and exactly
 * one "Try again" button, which puts that op back to PENDING so the next sync retries it.
 */
@Composable
fun FailedSyncOpsList(
    failedOps: List<FailedSyncOp>,
    onRetry: (String) -> Unit
) {
    Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
        failedOps.forEach { op ->
            Text(
                text = "${op.entity} ${op.action} ${op.entityId.take(8)} — " +
                    stringResource(HubRefusal.sentenceRes(op.code)),
                style = LocalFarmText.current.Detail,
                color = LocalFarmeezColors.current.d5ink,
                modifier = Modifier.padding(vertical = 4.dp)
            )
            TextButton(onClick = { onRetry(op.opId) }) {
                Text(stringResource(R.string.action_retry))
            }
        }
    }
}
