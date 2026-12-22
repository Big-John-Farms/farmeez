package com.farmos.mobile.feature.workers
import androidx.compose.material.icons.rounded.Groups
import com.farmos.mobile.ui.theme.LocalFarmeezColors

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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import coil.compose.AsyncImage
import com.farmos.mobile.R
import com.farmos.mobile.data.local.entity.WorkerEntity
import com.farmos.mobile.utils.personDisplayName
import java.io.File

// docs/02 §11 — worker list: full CRUD minus hard delete (deactivate = soft flag, docs/01 §5).
// Entry point: Tasks screen top bar (workers are assignable labels, never authenticate).
@Composable
fun WorkerListScreen(
    viewModel: WorkerListViewModel = hiltViewModel(),
    onBack: () -> Unit = {},
    onAddWorker: () -> Unit = {},
    onEditWorker: (String) -> Unit = {},
    onLinkWorkers: (() -> Unit)? = null
) {
    val uiState by viewModel.uiState.collectAsState()
    var pendingDeactivate by remember { mutableStateOf<WorkerEntity?>(null) }

    Column(Modifier.fillMaxSize()) {
        com.farmos.mobile.ui.design5.D5NavBar(
            backLabel = stringResource(R.string.d5_farm),
            title = null,
            onBack = onBack,
            trailing = if (onLinkWorkers != null) {
                {
                    IconButton(onClick = onLinkWorkers) {
                        Icon(
                            Icons.Rounded.Link,
                            contentDescription = stringResource(R.string.link_workers_title),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            } else null
        )
        Column(Modifier.padding(horizontal = 16.dp)) {
            com.farmos.mobile.ui.design5.D5LargeTitle(stringResource(R.string.menu_workers))
        }

        when (val state = uiState) {
            is WorkerListUiState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            is WorkerListUiState.Error -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(state.message, color = MaterialTheme.colorScheme.error)
            }
            is WorkerListUiState.Empty -> com.farmos.mobile.ui.design5.D5EmptyState(
                icon = Icons.Rounded.Groups,
                message = stringResource(R.string.worker_empty),
                buttonText = stringResource(R.string.worker_add),
                onButton = onAddWorker
            )
            is WorkerListUiState.Success -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(state.workers, key = { it.id }) { worker ->
                    WorkerCard(
                        worker = worker,
                        onClick = { onEditWorker(worker.id) },
                        onEdit = { onEditWorker(worker.id) },
                        onDeactivate = { pendingDeactivate = worker }
                    )
                }
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        FloatingActionButton(
            onClick = onAddWorker,
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(20.dp)
        ) {
            Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.worker_add))
        }
    }

    pendingDeactivate?.let { worker ->
        AlertDialog(
            onDismissRequest = { pendingDeactivate = null },
            title = { Text(stringResource(R.string.worker_deactivate_title)) },
            text = { Text(stringResource(R.string.worker_deactivate_body, personDisplayName(worker.name, worker.nickname))) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deactivate(worker.id)
                    pendingDeactivate = null
                }) { Text(stringResource(R.string.action_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeactivate = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@Composable
private fun WorkerCard(
    worker: WorkerEntity,
    onClick: () -> Unit,
    onEdit: () -> Unit,
    onDeactivate: () -> Unit
) {
    Card(
        onClick = onClick,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (worker.photo?.isNotBlank() == true && File(worker.photo).exists()) {
                AsyncImage(
                    model = File(worker.photo),
                    contentDescription = stringResource(R.string.worker_photo),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                )
            } else {
                Icon(
                    Icons.Rounded.Person,
                    contentDescription = null,
                    tint = LocalFarmeezColors.current.statusOk,
                    modifier = Modifier.size(24.dp)
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = personDisplayName(worker.name, worker.nickname),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = buildString {
                        append(listOfNotNull(worker.role, worker.phone).joinToString(" · ")
                            .ifBlank { stringResource(R.string.worker_no_role) })
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = onEdit) {
                Icon(Icons.Rounded.Group, contentDescription = stringResource(R.string.worker_edit), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = onDeactivate) {
                Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.worker_deactivate), tint = MaterialTheme.colorScheme.error)
            }
        }
    }
}
