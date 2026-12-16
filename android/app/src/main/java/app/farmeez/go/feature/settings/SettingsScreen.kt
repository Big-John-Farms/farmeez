package app.farmeez.go.feature.settings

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Straighten
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import app.farmeez.go.BuildConfig
import app.farmeez.go.R
import app.farmeez.go.data.prefs.UserPrefs
import app.farmeez.go.ui.theme.FarmThemeName
import app.farmeez.go.ui.theme.HarvestAmber
import app.farmeez.go.ui.theme.TextSecondary
import app.farmeez.go.ui.theme.themePreview
import java.util.Locale

// docs/03 §2 — Settings: theme picker (nature themes x dark/light), language
// (EN/TH), units, storage, notification master switch, backup & restore entry,
// about dialog. Simple rows, big touch targets.
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel = hiltViewModel(),
    onBack: () -> Unit,
    onOpenBackupRestore: () -> Unit
) {
    val prefs by viewModel.uiState.collectAsState()
    val mediaBytes by viewModel.mediaBytes.collectAsState()
    var showAbout by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.back)
                )
            }
            Text(
                text = stringResource(R.string.settings_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item { SectionLabel(stringResource(R.string.settings_section_theme)) }
            item {
                SettingsCard {
                    ThemeRow(
                        stringResource(R.string.theme_forest), FarmThemeName.FOREST,
                        prefs.themeName, prefs.darkTheme, viewModel::setTheme
                    )
                    ThemeRow(
                        stringResource(R.string.theme_ocean), FarmThemeName.OCEAN,
                        prefs.themeName, prefs.darkTheme, viewModel::setTheme
                    )
                    ThemeRow(
                        stringResource(R.string.theme_sky), FarmThemeName.SKY,
                        prefs.themeName, prefs.darkTheme, viewModel::setTheme
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.settings_dark_mode),
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(checked = prefs.darkTheme, onCheckedChange = viewModel::setDarkTheme)
                    }
                }
            }
            item { SectionLabel(stringResource(R.string.settings_section_language)) }
            item {
                SettingsCard {
                    LangRow(
                        stringResource(R.string.language_english), "en",
                        prefs.language, viewModel::setLanguage
                    )
                    LangRow(
                        stringResource(R.string.language_thai), "th",
                        prefs.language, viewModel::setLanguage
                    )
                }
            }
            item { SectionLabel(stringResource(R.string.settings_section_units)) }
            item {
                SettingsCard {
                    NumberPrefRow(
                        label = stringResource(R.string.settings_tang_to_kg),
                        initial = prefs.kgPerTang.toString(),
                        onCommit = { s ->
                            s.toDoubleOrNull()?.takeIf { it > 0 }?.let(viewModel::setKgPerTang)
                        }
                    )
                }
            }
            item { SectionLabel(stringResource(R.string.settings_section_storage)) }
            item {
                SettingsCard {
                    StorageRow(mediaBytes = mediaBytes, thresholdMb = prefs.storageThresholdMb)
                    NumberPrefRow(
                        label = stringResource(R.string.settings_storage_threshold),
                        initial = prefs.storageThresholdMb.toString(),
                        onCommit = { s ->
                            s.toIntOrNull()?.takeIf { it > 0 }?.let(viewModel::setStorageThresholdMb)
                        }
                    )
                }
            }
            item { SectionLabel(stringResource(R.string.settings_section_notifications)) }
            item {
                SettingsCard {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Notifications, contentDescription = null, tint = TextSecondary)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.settings_notifications_enabled),
                                style = MaterialTheme.typography.bodyLarge
                            )
                            Text(
                                text = stringResource(R.string.settings_notifications_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                        Switch(
                            checked = prefs.notificationsEnabled,
                            onCheckedChange = viewModel::setNotificationsEnabled
                        )
                    }
                }
            }
            item { SectionLabel(stringResource(R.string.settings_section_data)) }
            item {
                SettingsCard {
                    NavRow(
                        icon = Icons.Rounded.Backup,
                        label = stringResource(R.string.menu_backup_restore),
                        onClick = onOpenBackupRestore
                    )
                }
            }
            item { SectionLabel(stringResource(R.string.settings_about)) }
            item {
                SettingsCard {
                    NavRow(
                        icon = Icons.Rounded.Info,
                        label = stringResource(R.string.settings_version, BuildConfig.VERSION_NAME) + " · " + stringResource(R.string.settings_build_number, BuildConfig.BUILD_NUMBER),
                        onClick = { showAbout = true }
                    )
                }
            }
        }
    }

    if (showAbout) {
        AlertDialog(
            onDismissRequest = { showAbout = false },
            icon = { Icon(Icons.Rounded.Info, contentDescription = null) },
            title = { Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge) },
            text = {
                Column {
                    Text(
                        text = stringResource(R.string.settings_version, BuildConfig.VERSION_NAME),
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.settings_build_number, BuildConfig.BUILD_NUMBER),
                        style = MaterialTheme.typography.titleSmall,
                        color = TextSecondary
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = stringResource(R.string.about_description),
                        style = MaterialTheme.typography.bodyMedium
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
private fun SettingsCard(content: @Composable () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(Modifier.fillMaxWidth()) { content() }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = TextSecondary,
        modifier = Modifier.padding(start = 4.dp, top = 10.dp)
    )
}

@Composable
private fun ThemeRow(
    name: String,
    theme: FarmThemeName,
    selected: FarmThemeName,
    dark: Boolean,
    onClick: (FarmThemeName) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick(theme) }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = theme == selected, onClick = { onClick(theme) })
        themePreview(theme, dark).forEach { color ->
            Box(
                Modifier
                    .padding(start = 4.dp)
                    .size(14.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(color)
            )
        }
        Text(
            text = name,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(start = 12.dp)
        )
    }
}

@Composable
private fun LangRow(
    name: String,
    code: String,
    selected: String,
    onClick: (String) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick(code) }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = code == selected, onClick = { onClick(code) })
        Text(
            text = name,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(start = 12.dp)
        )
    }
}

@Composable
private fun NavRow(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = TextSecondary)
        Spacer(Modifier.width(12.dp))
        Text(text = label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = TextSecondary
        )
    }
}

@Composable
private fun NumberPrefRow(
    label: String,
    initial: String,
    onCommit: (String) -> Unit
) {
    var text by remember(initial) { mutableStateOf(initial) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Rounded.Straighten, contentDescription = null, tint = TextSecondary)
        Spacer(Modifier.width(12.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f)
        )
        OutlinedTextField(
            value = text,
            onValueChange = { text = it.filter { c -> c.isDigit() || c == '.' } },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            keyboardActions = KeyboardActions(onDone = { onCommit(text) }),
            singleLine = true,
            modifier = Modifier
                .width(104.dp)
                .onFocusChanged { if (!it.isFocused) onCommit(text) }
        )
    }
}

@Composable
private fun StorageRow(mediaBytes: Long, thresholdMb: Int) {
    val usedMb = mediaBytes / 1_000_000.0
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Storage, contentDescription = null, tint = TextSecondary)
            Spacer(Modifier.width(12.dp))
            Text(
                text = "${stringResource(R.string.settings_storage_used)}: " +
                    String.format(Locale.US, "%.1f MB", usedMb),
                style = MaterialTheme.typography.bodyLarge
            )
        }
        if (mediaBytes > thresholdMb * 1_000_000L) {
            Text(
                text = stringResource(R.string.settings_storage_warning, thresholdMb),
                style = MaterialTheme.typography.bodyMedium,
                color = HarvestAmber,
                modifier = Modifier.padding(top = 6.dp)
            )
        }
    }
}
