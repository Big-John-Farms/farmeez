package app.farmeez.go.feature.workers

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
import app.farmeez.go.R
import app.farmeez.go.data.local.entity.WorkerEntity
import app.farmeez.go.ui.theme.AlertRed
import app.farmeez.go.ui.theme.DarkCardSurface
import app.farmeez.go.ui.theme.FarmGreenPrimary
import app.farmeez.go.ui.theme.FarmSandOnPrimary
import app.farmeez.go.ui.theme.FarmSandPrimary
import app.farmeez.go.ui.theme.TextSecondary
import java.io.File

// docs/02 §11 — worker list: full CRUD minus hard delete (deactivate = soft flag, docs/01 §5).
// Entry point: Tasks screen top bar (workers are assignable labels, never authenticate).
@Composable
fun WorkerListScreen(
    viewModel: WorkerListViewModel = hiltViewModel(),
    onBack: () -> Unit = {},
    onAddWorker: () -> Unit = {},
    onEditWorker: (String) -> Unit = {}
) {
    val uiState by viewModel.uiState.collectAsState()
    var pendingDeactivate by remember { mutableStateOf<WorkerEntity?>(null) }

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
                text = stringResource(R.string.menu_workers),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 4.dp)
            )
        }

        when (val state = uiState) {
            is WorkerListUiState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            is WorkerListUiState.Error -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(state.message, color = AlertRed)
            }
            is WorkerListUiState.Empty -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = stringResource(R.string.worker_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
            }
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
            containerColor = FarmSandPrimary,
            contentColor = FarmSandOnPrimary,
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
            text = { Text(stringResource(R.string.worker_deactivate_body, worker.name)) },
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
        colors = CardDefaults.cardColors(containerColor = DarkCardSurface)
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
                    tint = FarmGreenPrimary,
                    modifier = Modifier.size(24.dp)
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = worker.name,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = buildString {
                        append(listOfNotNull(worker.role, worker.phone).joinToString(" · ")
                            .ifBlank { stringResource(R.string.worker_no_role) })
                        worker.payType?.let { payType ->
                            append(" · ")
                            append(payTypeSummary(payType, worker.payRate))
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = onEdit) {
                Icon(Icons.Rounded.Group, contentDescription = stringResource(R.string.worker_edit), tint = TextSecondary)
            }
            IconButton(onClick = onDeactivate) {
                Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.worker_deactivate), tint = AlertRed)
            }
        }
    }
}

@Composable
private fun payTypeSummary(payType: String, payRate: Double?): String = when (payType) {
    "DAILY" -> stringResource(R.string.worker_pay_type_daily)
    "HOURLY" -> stringResource(R.string.worker_pay_type_hourly)
    "PER_PIECE" -> stringResource(R.string.worker_pay_type_per_piece)
    "MONTHLY" -> stringResource(R.string.worker_pay_type_monthly)
    else -> payType
}.let { label ->
    payRate?.let { rate -> "$label · ${formatRate(rate)}" } ?: label
}

private fun formatRate(rate: Double): String =
    if (rate % 1.0 == 0.0) rate.toLong().toString() else rate.toString()