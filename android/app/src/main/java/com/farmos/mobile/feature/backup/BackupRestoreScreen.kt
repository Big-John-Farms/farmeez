package com.farmos.mobile.feature.backup

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.farmos.mobile.R
import com.farmos.mobile.data.backup.BackupEntry
import com.farmos.mobile.data.backup.FolderBackupFile
import com.farmos.mobile.ui.design5.D5Group
import com.farmos.mobile.ui.design5.D5IconBadge
import com.farmos.mobile.ui.design5.D5MainButton
import com.farmos.mobile.ui.design5.D5Row
import com.farmos.mobile.ui.design5.D5ScreenHeader
import com.farmos.mobile.ui.design5.D5SectionHeader
import com.farmos.mobile.ui.design5.D5ToolbarTextButton
import com.farmos.mobile.ui.design5.d5bg
import com.farmos.mobile.ui.design5.d5card
import com.farmos.mobile.ui.design5.d5ink
import com.farmos.mobile.ui.design5.d5line
import com.farmos.mobile.ui.design5.d5ont
import com.farmos.mobile.ui.design5.d5red
import com.farmos.mobile.ui.design5.d5sub
import com.farmos.mobile.ui.design5.d5tint
import com.farmos.mobile.ui.theme.LocalFarmText
import com.farmos.mobile.ui.theme.LocalFarmeezColors

// docs/02 §16 — manual backup (one tap) + restore with an explicit irreversible-confirmation
// dialog. Restore replaces ALL local data and restarts the app (see ViewModel.restore()).
@Composable
fun BackupRestoreScreen(
    viewModel: BackupRestoreViewModel = hiltViewModel(),
    onBack: () -> Unit = {}
) {
    val uiState by viewModel.uiState.collectAsState()
    val isWorking by viewModel.isWorking.collectAsState()
    val restoreInspect by viewModel.restoreInspect.collectAsState()
    val phoneBackup by viewModel.phoneBackup.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    var confirmEntry by remember { mutableStateOf<BackupEntry?>(null) }
    var pendingSave by remember { mutableStateOf<BackupEntry?>(null) }
    val chooseBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) viewModel.importBackup(uri) }
    val saveCopyLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        val entry = pendingSave
        pendingSave = null
        if (uri != null && entry != null) viewModel.saveCopy(entry, uri)
    }
    // A2.7 (G31) — the Android folder picker; the app keeps this permission for good.
    val chooseFolderLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri -> if (uri != null) viewModel.chooseFolder(uri) }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is BackupEvent.BackupCreated ->
                    snackbarHostState.showSnackbar(viewModel.context.getString(R.string.backup_created))
                is BackupEvent.BackupImported ->
                    snackbarHostState.showSnackbar(viewModel.context.getString(R.string.backup_imported))
                is BackupEvent.BackupSaved ->
                    snackbarHostState.showSnackbar(viewModel.context.getString(R.string.backup_saved))
                is BackupEvent.BackupVerified ->
                    snackbarHostState.showSnackbar(
                        viewModel.context.getString(
                            R.string.backup_verified,
                            event.check.fileName,
                            event.check.tables,
                            event.check.photos
                        )
                    )
                is BackupEvent.BackupVerifyFailed ->
                    snackbarHostState.showSnackbar(
                        viewModel.context.getString(R.string.backup_verify_error, event.message)
                    )
                is BackupEvent.BackupFailed ->
                    snackbarHostState.showSnackbar(viewModel.context.getString(R.string.backup_error, event.message))
                is BackupEvent.BackupImportFailed ->
                    snackbarHostState.showSnackbar(viewModel.context.getString(R.string.backup_import_error, event.message))
                is BackupEvent.BackupSaveFailed ->
                    snackbarHostState.showSnackbar(viewModel.context.getString(R.string.backup_save_error, event.message))
                is BackupEvent.RestoreSucceeded ->
                    snackbarHostState.showSnackbar(viewModel.context.getString(R.string.backup_restored))
                is BackupEvent.RestoreFailed ->
                    snackbarHostState.showSnackbar(viewModel.context.getString(R.string.backup_restore_error, event.message))
                is BackupEvent.PhoneFolderChosen ->
                    snackbarHostState.showSnackbar(viewModel.context.getString(R.string.phone_backup_folder_chosen, event.name))
                is BackupEvent.PhoneBackupCreated ->
                    snackbarHostState.showSnackbar(viewModel.context.getString(R.string.phone_backup_created))
                is BackupEvent.PhoneBackupFailed ->
                    snackbarHostState.showSnackbar(event.message)
                is BackupEvent.PhoneRestoreReady -> {
                    confirmEntry = event.entry
                    viewModel.inspectForRestore(event.entry)
                }
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            D5ScreenHeader(
                title = stringResource(R.string.menu_backup_restore),
                backLabel = stringResource(R.string.d5_farm),
                onBack = onBack
            )

            when (val state = uiState) {
                is BackupUiState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = LocalFarmeezColors.current.d5tint)
                }
                is BackupUiState.Error -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            state.message,
                            style = LocalFarmText.current.Body,
                            color = LocalFarmeezColors.current.d5red,
                            modifier = Modifier.padding(horizontal = 24.dp)
                        )
                        D5ToolbarTextButton(
                            text = stringResource(R.string.action_retry),
                            onClick = viewModel::refresh
                        )
                    }
                }
                is BackupUiState.Ready -> BackupContent(
                    state = state,
                    isWorking = isWorking,
                    phoneBackup = phoneBackup,
                    onBackupNow = viewModel::backupNow,
                    onChooseFile = { chooseBackupLauncher.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) },
                    onSaveCopy = { entry ->
                        pendingSave = entry
                        saveCopyLauncher.launch(entry.fileName)
                    },
                    onVerify = viewModel::verify,
                    onRestoreClick = { confirmEntry = it; viewModel.inspectForRestore(it) },
                    onChooseFolder = { chooseFolderLauncher.launch(null) },
                    onBackupToFolder = viewModel::backupToFolder,
                    onRestoreFolderFile = viewModel::restoreFromFolder,
                    formatTimestamp = viewModel::formatTimestamp,
                    formatSize = viewModel::formatSize
                )
            }
        }

        if (isWorking) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(LocalFarmeezColors.current.d5bg.copy(alpha = 0.72f)),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .clip(androidx.compose.foundation.shape.RoundedCornerShape(20.dp))
                        .background(LocalFarmeezColors.current.d5card)
                        .padding(horizontal = 28.dp, vertical = 22.dp)
                ) {
                    CircularProgressIndicator(color = LocalFarmeezColors.current.d5tint)
                    Spacer(Modifier.height(12.dp))
                    Text(
                        stringResource(R.string.backup_restoring),
                        style = LocalFarmText.current.Body,
                        color = LocalFarmeezColors.current.d5sub
                    )
                }
            }
        }

        SnackbarHost(hostState = snackbarHostState, modifier = Modifier.align(Alignment.BottomCenter))
    }

    confirmEntry?.let { entry ->
        val c = LocalFarmeezColors.current
        val t = LocalFarmText.current
        AlertDialog(
            onDismissRequest = { confirmEntry = null; viewModel.cancelRestoreInspect() },
            title = { Text(stringResource(R.string.backup_restore_confirm_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    when (val inspect = restoreInspect) {
                        is RestoreInspect.Loading ->
                            Text(
                                stringResource(R.string.backup_restore_checking),
                                style = t.Detail,
                                color = c.d5sub
                            )
                        is RestoreInspect.Failed ->
                            Text(
                                stringResource(R.string.backup_restore_refused, inspect.message),
                                style = t.Body,
                                color = c.d5red
                            )
                        is RestoreInspect.Ready -> {
                            Text(
                                stringResource(
                                    R.string.backup_restore_contents,
                                    inspect.check.items,
                                    inspect.check.records,
                                    viewModel.formatTimestamp(inspect.check.madeAt)
                                ),
                                style = t.Body,
                                color = c.d5ink
                            )
                            if (inspect.check.records == 0) {
                                Text(
                                    stringResource(R.string.backup_restore_zero_records),
                                    style = t.Body,
                                    color = c.d5red
                                )
                            }
                            Text(
                                stringResource(R.string.backup_restore_confirm_body),
                                style = t.Detail,
                                color = c.d5sub
                            )
                        }
                        RestoreInspect.Idle -> Unit
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmEntry = null
                        viewModel.cancelRestoreInspect()
                        viewModel.restore(entry)
                    },
                    enabled = restoreInspect is RestoreInspect.Ready,
                    colors = ButtonDefaults.textButtonColors(contentColor = LocalFarmeezColors.current.d5red)
                ) {
                    Text(stringResource(R.string.backup_restore))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmEntry = null; viewModel.cancelRestoreInspect() }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@Composable
private fun BackupContent(
    state: BackupUiState.Ready,
    isWorking: Boolean,
    phoneBackup: PhoneBackupUi,
    onBackupNow: () -> Unit,
    onChooseFile: () -> Unit,
    onSaveCopy: (BackupEntry) -> Unit,
    onVerify: (BackupEntry) -> Unit,
    onRestoreClick: (BackupEntry) -> Unit,
    onChooseFolder: () -> Unit,
    onBackupToFolder: () -> Unit,
    onRestoreFolderFile: (FolderBackupFile) -> Unit,
    formatTimestamp: (Long?) -> String,
    formatSize: (Long) -> String
) {
    val c = LocalFarmeezColors.current
    val t = LocalFarmText.current
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            D5Group {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    D5IconBadge(Icons.Rounded.Backup, c.d5tint)
                    Text(
                        text = stringResource(R.string.backup_last, formatTimestamp(state.lastBackupTimestamp)),
                        style = t.RowName,
                        color = c.d5ink
                    )
                }
                Box(Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
                    Column {
                        Text(
                            text = state.lastVerifiedTimestamp?.let {
                                stringResource(
                                    R.string.backup_last_verified,
                                    formatTimestamp(it),
                                    state.lastVerifiedBackup ?: ""
                                )
                            } ?: stringResource(R.string.backup_never_verified),
                            style = t.Detail,
                            color = c.d5sub,
                            modifier = Modifier.padding(bottom = 6.dp)
                        )
                        D5MainButton(
                            text = stringResource(R.string.backup_now),
                            icon = Icons.Rounded.Backup,
                            enabled = !isWorking,
                            modifier = Modifier.padding(top = 0.dp),
                            onClick = onBackupNow
                        )
                        D5MainButton(
                            text = stringResource(R.string.backup_choose_file),
                            secondary = true,
                            enabled = !isWorking,
                            onClick = onChooseFile
                        )
                    }
                }
            }
        }

        // A2.7 (G31) — the farmer's own folder (SD card or USB drive): remembered, weekly file,
        // restore from it on another phone.
        item { D5SectionHeader(stringResource(R.string.phone_backup_section)) }
        item {
            D5Group {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        D5IconBadge(Icons.Rounded.Save, c.d5tint)
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = phoneBackup.folderName?.let {
                                    stringResource(R.string.phone_backup_folder, it)
                                } ?: stringResource(R.string.phone_backup_no_folder),
                                style = t.RowName,
                                color = c.d5ink,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = phoneBackup.lastBackupAt?.let {
                                    stringResource(R.string.phone_backup_last, formatTimestamp(it))
                                } ?: stringResource(R.string.phone_backup_never),
                                style = t.Detail,
                                color = c.d5sub
                            )
                        }
                    }
                    if (phoneBackup.folderGone) {
                        Text(
                            text = stringResource(R.string.phone_backup_folder_gone),
                            style = t.Body,
                            color = c.d5red,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                    } else if (phoneBackup.folderName == null) {
                        Text(
                            text = stringResource(R.string.phone_backup_hint),
                            style = t.Detail,
                            color = c.d5sub,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                    }
                    D5MainButton(
                        text = if (phoneBackup.folderName == null) {
                            stringResource(R.string.phone_backup_choose_folder)
                        } else {
                            stringResource(R.string.phone_backup_change_folder)
                        },
                        secondary = phoneBackup.folderName != null,
                        enabled = !isWorking,
                        onClick = onChooseFolder
                    )
                    if (phoneBackup.folderName != null) {
                        D5MainButton(
                            text = stringResource(R.string.phone_backup_now),
                            secondary = true,
                            enabled = !isWorking,
                            onClick = onBackupToFolder
                        )
                    }
                }
                if (phoneBackup.files.isEmpty()) {
                    Text(
                        text = stringResource(R.string.phone_backup_empty),
                        style = t.Detail,
                        color = c.d5sub,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                    )
                } else {
                    phoneBackup.files.forEach { file ->
                        D5Row(
                            title = file.name,
                            subtitle = file.lastModified.takeIf { it > 0 }?.let(formatTimestamp),
                            value = stringResource(R.string.backup_restore),
                            icon = Icons.Rounded.Archive,
                            chevron = true,
                            onClick = { onRestoreFolderFile(file) }
                        )
                    }
                }
            }
        }

        item { D5SectionHeader(stringResource(R.string.backup_section)) }

        if (state.entries.isEmpty()) {
            item {
                Text(
                    text = stringResource(R.string.backup_none),
                    style = t.Body,
                    color = c.d5sub,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp)
                )
            }
        } else {
            item {
                D5Group {
                    state.entries.forEachIndexed { index, entry ->
                        BackupRow(
                            entry = entry,
                            divider = index < state.entries.lastIndex,
                            onRestoreClick = onRestoreClick,
                            onSaveCopy = onSaveCopy,
                            onVerify = onVerify,
                            formatSize = formatSize
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BackupRow(
    entry: BackupEntry,
    divider: Boolean,
    onRestoreClick: (BackupEntry) -> Unit,
    onSaveCopy: (BackupEntry) -> Unit,
    onVerify: (BackupEntry) -> Unit,
    formatSize: (Long) -> String
) {
    val c = LocalFarmeezColors.current
    val t = LocalFarmText.current
    Column(Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 14.dp, top = 10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                D5IconBadge(Icons.Rounded.Archive, c.d5tint)
                Column(Modifier.weight(1f)) {
                    Text(
                        entry.fileName,
                        style = t.RowName,
                        color = c.d5ink,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        formatSize(entry.sizeBytes),
                        style = t.Detail,
                        color = c.d5sub
                    )
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp, bottom = 4.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                D5ToolbarTextButton(
                    text = stringResource(R.string.backup_check),
                    onClick = { onVerify(entry) }
                )
                D5ToolbarTextButton(
                    text = stringResource(R.string.backup_save_copy),
                    onClick = { onSaveCopy(entry) }
                )
                Box(
                    modifier = Modifier
                        .heightIn(min = 44.dp)
                        .clip(androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
                        .clickable { onRestoreClick(entry) }
                        .padding(horizontal = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.backup_restore),
                        style = t.Button,
                        color = c.d5red
                    )
                }
            }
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
