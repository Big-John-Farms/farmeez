package com.farmos.mobile.feature.workers

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import app.farmeez.model.NavEntry
import com.farmos.mobile.R
import com.farmos.mobile.extension.ActionTile
import com.farmos.mobile.extension.AssetHubEntry
import com.farmos.mobile.extension.ExtraTilesEntry
import com.farmos.mobile.extension.TopBarEntry
import com.farmos.mobile.ui.theme.LocalFarmeezColors

/** Workers/helpers destination (list ⇄ add/edit inside one entry). */
object WorkersNavEntry : NavEntry {
    const val ROUTE: String = "team-workers"

    override val route: String = ROUTE

    @Composable
    override fun Content(onNavigate: (String) -> Unit, onBack: () -> Unit) {
        // SRP A3.3: keep the open editor (and its typing) when the device is turned.
        var showEditor by rememberSaveable { mutableStateOf(false) }
        var editingId by rememberSaveable { mutableStateOf<String?>(null) }
        var showLink by rememberSaveable { mutableStateOf(false) }
        val linkViewModel: WorkersLinkViewModel = hiltViewModel()
        val paired by linkViewModel.paired.collectAsState()

        if (showLink) {
            WorkersLinkScreen(onBack = { showLink = false })
        } else if (showEditor) {
            AddWorkerScreen(
                workerId = editingId,
                onBack = { showEditor = false },
                onSaved = { showEditor = false }
            )
        } else {
            WorkerListScreen(
                onBack = onBack,
                onLinkWorkers = if (paired) { { showLink = true } } else null,
                onAddWorker = {
                    editingId = null
                    showEditor = true
                },
                onEditWorker = { workerId ->
                    editingId = workerId
                    showEditor = true
                }
            )
        }
    }
}

/** Helpers card on the asset hub (same card the core screen hosts). */
object WorkersAssetHubEntry : AssetHubEntry {

    @Composable
    override fun Content(onNavigate: (String) -> Unit) {
        Card(
            onClick = { onNavigate(WorkersNavEntry.ROUTE) },
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = LocalFarmeezColors.current.statusOk.copy(alpha = 0.10f)
            )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 18.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(LocalFarmeezColors.current.statusOk.copy(alpha = 0.18f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Rounded.Group,
                        contentDescription = null,
                        tint = LocalFarmeezColors.current.statusOk,
                        modifier = Modifier.size(26.dp)
                    )
                }
                Spacer(Modifier.width(16.dp))
                Column {
                    Text(
                        text = stringResource(R.string.menu_workers),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = stringResource(R.string.workers_hub_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

/** Helpers button in the task list top bar. */
object WorkersTopBarEntry : TopBarEntry {

    @Composable
    override fun Content(onNavigate: (String) -> Unit) {
        IconButton(onClick = { onNavigate(WorkersNavEntry.ROUTE) }) {
            Icon(
                Icons.Rounded.Group,
                contentDescription = stringResource(R.string.menu_workers)
            )
        }
    }
}

/** Helpers tile in the quick actions / farm launcher. */
object WorkersTileEntry : ExtraTilesEntry {

    override fun tiles(context: Context): List<ActionTile> = listOf(
        ActionTile(
            icon = Icons.Rounded.Person,
            label = context.getString(R.string.menu_workers),
            accent = Color(0xFF95CB05),
            route = WorkersNavEntry.ROUTE
        )
    )
}
