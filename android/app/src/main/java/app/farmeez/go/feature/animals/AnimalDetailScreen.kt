package app.farmeez.go.feature.animals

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Pets
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import app.farmeez.go.R
import app.farmeez.go.data.local.entity.ActivityType
import app.farmeez.go.data.local.entity.AssetType
import app.farmeez.go.data.local.relation.ActivityWithDetails
import app.farmeez.go.data.local.relation.AssetWithAnimalDetails
import app.farmeez.go.ui.components.QrLabelDialog
import app.farmeez.go.ui.components.QuickActionBar
import app.farmeez.go.ui.components.StatusChip
import app.farmeez.go.ui.components.activityTypeIcon
import app.farmeez.go.ui.components.activityTypeLabel
import app.farmeez.go.ui.components.assetTypeAccent
import app.farmeez.go.ui.components.assetTypeEmoji
import app.farmeez.go.ui.theme.AlertRed
import app.farmeez.go.ui.theme.DarkCardSurface
import app.farmeez.go.ui.theme.FarmGreenPrimary
import app.farmeez.go.ui.theme.TextSecondary
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import app.farmeez.go.utils.AppDateFormats

// docs/03 §8 + docs/02 §6 — animal detail: header (name, status, QR), 72dp quick actions
// (Feed/Vaccinate/Health Check/Weight/Breed/Butcher/Note), information fields, activity timeline.
@Composable
fun AnimalDetailScreen(
    viewModel: AnimalDetailViewModel = hiltViewModel(),
    onBack: () -> Unit,
    onQuickAction: (ActivityType) -> Unit,
    onEdit: () -> Unit = {}
) {
    val uiState by viewModel.uiState.collectAsState()
    var showButcherDialog by remember { mutableStateOf(false) }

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
                text = stringResource(R.string.animal_label),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 4.dp)
            )
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onEdit) {
                Icon(Icons.Rounded.Edit, contentDescription = stringResource(R.string.asset_edit))
            }
        }
        when (val state = uiState) {
            is AnimalDetailUiState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            is AnimalDetailUiState.Error -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(state.message, color = AlertRed)
            }
            is AnimalDetailUiState.Success -> AnimalDetailContent(
                state = state,
                onQuickAction = { type ->
                    if (type == ActivityType.BUTCHER) showButcherDialog = true else onQuickAction(type)
                }
            )
        }
    }

    if (showButcherDialog) {
        AlertDialog(
            onDismissRequest = { showButcherDialog = false },
            title = { Text(stringResource(R.string.animal_butcher_confirm_title)) },
            text = { Text(stringResource(R.string.animal_butcher_confirm_body)) },
            confirmButton = {
                TextButton(onClick = {
                    showButcherDialog = false
                    viewModel.butcher()
                    onQuickAction(ActivityType.BUTCHER)
                }) { Text(stringResource(R.string.action_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { showButcherDialog = false }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }
}

@Composable
private fun AnimalDetailContent(
    state: AnimalDetailUiState.Success,
    onQuickAction: (ActivityType) -> Unit
) {
    val animal = state.animal
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { AnimalHeader(animal) }
        item {
            SectionTitle(stringResource(R.string.section_quick_actions))
            QuickActionBar(
                assetType = AssetType.ANIMAL,
                alwaysInclude = listOf(ActivityType.BUTCHER, ActivityType.NOTE),
                onQuickAction = onQuickAction
            )
        }
        item {
            SectionTitle(stringResource(R.string.section_information))
            AnimalInfoCard(animal)
        }
        item {
            SectionTitle(
                title = stringResource(R.string.section_activities),
                count = state.activities.size
            )
        }
        if (state.activities.isEmpty()) {
            item { MutedText(stringResource(R.string.activity_empty)) }
        } else {
            items(state.activities.take(10)) { activity -> ActivityTimelineRow(activity) }
        }
        animal.asset.notes?.let { notes ->
            item {
                SectionTitle(stringResource(R.string.section_notes))
                Card(
                    colors = CardDefaults.cardColors(containerColor = DarkCardSurface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = notes,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        }
    }
}

// docs/03 §8 — header: name, status chip, QR badge.
@Composable
private fun AnimalHeader(animal: AssetWithAnimalDetails) {
    var showQrLabel by remember { mutableStateOf(false) }
    Card(
        colors = CardDefaults.cardColors(containerColor = DarkCardSurface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = animal.asset.name,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (!animal.asset.qrCodeId.isNullOrBlank()) {
                    IconButton(onClick = { showQrLabel = true }) {
                        Icon(Icons.Rounded.QrCode2, contentDescription = animal.asset.qrCodeId, tint = TextSecondary)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            StatusChip(animal.asset.status, assetTypeEmoji(animal.asset.type), accent = assetTypeAccent(animal.asset.type))
        }
    }

    if (showQrLabel) {
        QrLabelDialog(asset = animal.asset, onDismiss = { showQrLabel = false })
    }
}

// docs/03 §8 — information card: type-specific fields (Individual/Group, dates, weight, health).
@Composable
private fun AnimalInfoCard(animal: AssetWithAnimalDetails) {
    val d = animal.details
    Card(
        colors = CardDefaults.cardColors(containerColor = DarkCardSurface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            InfoRow(stringResource(R.string.field_species), d?.species ?: "—")
            InfoRow(stringResource(R.string.field_breed), d?.breed ?: "—")
            InfoRow(
                label = stringResource(R.string.field_animal_type),
                value = if (d?.isGroup == true) {
                    "${stringResource(R.string.animal_type_group)} (×${d.groupCount})"
                } else {
                    stringResource(R.string.animal_type_individual)
                }
            )
            InfoRow(stringResource(R.string.field_birth_date), d?.birthDate?.let { formatDate(it) } ?: "—")
            InfoRow(stringResource(R.string.field_purchase_date), d?.purchaseDate?.let { formatDate(it) } ?: "—")
            InfoRow(stringResource(R.string.field_expected_butcher), d?.expectedButcherDate?.let { formatDate(it) } ?: "—")
            InfoRow(stringResource(R.string.field_weight), d?.weightKg?.let { "$it kg" } ?: "—")
            InfoRow(stringResource(R.string.field_health), d?.health ?: "—")
        }
    }
    // build61 — bilingual care snapshot captured at add time (stays with this asset).
    val careEn = d?.careScheduleEn
    val careTh = d?.careScheduleTh
    if (!careEn.isNullOrBlank() || !careTh.isNullOrBlank()) {
        val isThai = Locale.getDefault().language.equals("th", ignoreCase = true)
        val careText = if (isThai && !careTh.isNullOrBlank()) careTh else careEn
        val speciesName = d?.species ?: ""
        Card(
            colors = CardDefaults.cardColors(containerColor = DarkCardSurface),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Rounded.Pets,
                        contentDescription = null,
                        tint = FarmGreenPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = stringResource(R.string.species_care_guide) + " · " + speciesName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(start = 8.dp)
                    )
                }
                Text(
                    text = careText.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary,
            modifier = Modifier.width(140.dp)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun ActivityTimelineRow(activity: ActivityWithDetails) {
    Card(
        colors = CardDefaults.cardColors(containerColor = DarkCardSurface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                activityTypeIcon(activity.activity.activityType),
                contentDescription = null,
                tint = FarmGreenPrimary
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = activityTypeLabel(activity.activity.activityType),
                    style = MaterialTheme.typography.bodyLarge
                )
                Text(
                    text = formatDate(activity.activity.startedAt),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
            activity.quantities.firstOrNull()?.let { q ->
                Text(
                    text = "${q.value} ${q.unit}",
                    style = MaterialTheme.typography.labelMedium,
                    color = FarmGreenPrimary
                )
            }
        }
    }
}

@Composable
private fun SectionTitle(title: String, count: Int? = null) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f)
        )
        count?.let {
            Text(it.toString(), style = MaterialTheme.typography.labelLarge, color = TextSecondary)
        }
    }
}

@Composable
private fun MutedText(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = TextSecondary,
        modifier = Modifier.padding(vertical = 4.dp)
    )
}

private val detailDateFormatter: DateTimeFormatter = AppDateFormats.of("d MMM yyyy")

private fun formatDate(epochMillis: Long): String =
    Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).format(detailDateFormatter)
