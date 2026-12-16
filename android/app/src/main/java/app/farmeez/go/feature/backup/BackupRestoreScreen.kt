package app.farmeez.go.feature.backup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import app.farmeez.go.R
import app.farmeez.go.data.backup.BackupEntry
import app.farmeez.go.ui.theme.AlertRed
import app.farmeez.go.ui.theme.DarkCardSurface
import app.farmeez.go.ui.theme.FarmGreenPrimary
import app.farmeez.go.ui.theme.TextSecondary

// docs/02 §16 — manual backup (one tap) + restore with an explicit irreversible-confirmation
// dialog. Restore replaces ALL local data and restarts the app (see ViewModel.restore()).
@Composable
fun BackupRestoreScreen(
    viewModel: BackupRestoreViewModel = hiltViewModel(),
    onBack: () -> Unit = {}
) {
    val uiState by viewModel.uiState.collectAsState()
    val isWorking by viewModel.isWorking.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    var confirmEntry by remember { mutableStateOf<BackupEntry?>(null) }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is BackupEvent.BackupCreated ->
                    snackbarHostState.showSnackbar(viewModel.context.getString(R.string.backup_created))
                is BackupEvent.BackupFailed ->
                    snackbarHostState.showSnackbar(viewModel.context.getString(R.string.backup_error, event.message))
                is BackupEvent.RestoreSucceeded ->
                    snackbarHostState.showSnackbar(viewModel.context.getString(R.string.backup_restored))
                is BackupEvent.RestoreFailed ->
                    snackbarHostState.showSnackbar(viewModel.context.getString(R.string.backup_restore_error, event.message))
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.action_back))
                }
                Text(
                    text = stringResource(R.string.menu_backup_restore),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            when (val state = uiState) {
                is BackupUiState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                is BackupUiState.Error -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(state.message, color = AlertRed)
                        TextButton(onClick = viewModel::refresh) {
                            Text(stringResource(R.string.action_retry))
                        }
                    }
                }
                is BackupUiState.Ready -> BackupContent(
                    state = state,
                    isWorking = isWorking,
                    onBackupNow = viewModel::backupNow,
                    onRestoreClick = { confirmEntry = it },
                    formatTimestamp = viewModel::formatTimestamp,
                    formatSize = viewModel::formatSize
                )
            }
        }

        if (isWorking) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(12.dp))
                    Text(stringResource(R.string.backup_restoring), color = TextSecondary)
                }
            }
        }

        SnackbarHost(hostState = snackbarHostState, modifier = Modifier.align(Alignment.BottomCenter))
    }

    confirmEntry?.let { entry ->
        AlertDialog(
            onDismissRequest = { confirmEntry = null },
            title = { Text(stringResource(R.string.backup_restore_confirm_title)) },
            text = { Text(stringResource(R.string.backup_restore_confirm_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmEntry = null
                        viewModel.restore(entry)
                    },
                    colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = AlertRed)
                ) {
                    Text(stringResource(R.string.backup_restore))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmEntry = null }) {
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
    onBackupNow: () -> Unit,
    onRestoreClick: (BackupEntry) -> Unit,
    formatTimestamp: (Long?) -> String,
    formatSize: (Long) -> String
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(colors = CardDefaults.cardColors(containerColor = DarkCardSurface)) {
                Column(Modifier.padding(16.dp)) {
                    Text(
                        text = stringResource(R.string.backup_last, formatTimestamp(state.lastBackupTimestamp)),
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(Modifier.height(12.dp))
                    androidx.compose.material3.Button(
                        onClick = onBackupNow,
                        enabled = !isWorking,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(72.dp)
                    ) {
                        Icon(Icons.Rounded.Backup, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.backup_now), style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }

        item {
            Text(
                text = stringResource(R.string.backup_section),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 8.dp)
            )
        }

        if (state.entries.isEmpty()) {
            item {
                Text(
                    text = stringResource(R.string.backup_none),
                    color = TextSecondary,
                    modifier = Modifier.padding(vertical = 16.dp)
                )
            }
        } else {
            items(state.entries) { entry ->
                BackupRow(
                    entry = entry,
                    onRestoreClick = onRestoreClick,
                    formatSize = formatSize
                )
            }
        }
    }
}

@Composable
private fun BackupRow(
    entry: BackupEntry,
    onRestoreClick: (BackupEntry) -> Unit,
    formatSize: (Long) -> String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(64.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Rounded.Archive, contentDescription = null, tint = FarmGreenPrimary)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(entry.fileName, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(formatSize(entry.sizeBytes), style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        }
        TextButton(onClick = { onRestoreClick(entry) }) {
            Text(stringResource(R.string.backup_restore))
        }
    }
}
