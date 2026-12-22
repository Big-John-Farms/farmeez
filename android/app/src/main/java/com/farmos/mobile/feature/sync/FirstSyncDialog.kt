package com.farmos.mobile.feature.sync

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import com.farmos.mobile.R

/** Plan 5.8: ask before uploading existing phone data on first pairing / after restore. */
@Composable
fun FirstSyncDialogHost(viewModel: FirstSyncViewModel = hiltViewModel()) {
    val prompt by viewModel.prompt.collectAsState()
    if (!prompt.visible) return
    LaunchedEffect(prompt.visible, prompt.total) {
        if (prompt.total == 0) viewModel.notNow()
    }
    AlertDialog(
        onDismissRequest = { viewModel.notNow() },
        title = { Text(stringResource(R.string.hub_first_sync_title)) },
        text = {
            Text(
                stringResource(
                    R.string.hub_first_sync_body,
                    prompt.items,
                    prompt.activities,
                    prompt.tasks,
                    prompt.photos
                )
            )
        },
        confirmButton = {
            TextButton(onClick = { viewModel.uploadAll() }) {
                Text(stringResource(R.string.hub_first_sync_upload))
            }
        },
        dismissButton = {
            TextButton(onClick = { viewModel.notNow() }) {
                Text(stringResource(R.string.hub_first_sync_not_now))
            }
        }
    )
}
