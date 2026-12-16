package app.farmeez.go.feature.reports

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Agriculture
import androidx.compose.material.icons.rounded.Assessment
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Paid
import androidx.compose.material.icons.rounded.Pets
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.farmeez.go.R
import app.farmeez.go.data.report.ReportType
import app.farmeez.go.ui.theme.DarkCardSurface
import app.farmeez.go.ui.theme.FarmGreenPrimary
import app.farmeez.go.ui.theme.TextSecondary

// docs/02 §15 — report picker: one tappable card per report type (64dp+ rows), leading
// to the shared ReportDetailScreen with date filters + CSV/PDF export.
@Composable
fun ReportsScreen(
    onOpenReport: (ReportType) -> Unit
) {
    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Text(
            text = stringResource(R.string.report_title),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
        )
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(ReportType.entries, key = { it.name }) { type ->
                ReportCard(type, onOpenReport)
            }
        }
    }
}

@Composable
private fun ReportCard(type: ReportType, onOpen: (ReportType) -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = DarkCardSurface),
        shape = RoundedCornerShape(12.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onOpen(type) }
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                reportTypeIcon(type),
                contentDescription = null,
                tint = FarmGreenPrimary,
                modifier = Modifier.size(28.dp)
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = stringResource(reportTitleRes(type)),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = stringResource(reportTitleDescRes(type)),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = TextSecondary
            )
        }
    }
}

private fun reportTypeIcon(type: ReportType): ImageVector = when (type) {
    ReportType.ACTIVITY_SUMMARY -> Icons.Rounded.Assessment
    ReportType.HARVEST_SUMMARY -> Icons.Rounded.Agriculture
    ReportType.INVENTORY_LEVELS -> Icons.Rounded.Inventory2
    ReportType.EQUIPMENT_SERVICE -> Icons.Rounded.Build
    ReportType.ASSET_REGISTER -> Icons.Rounded.Pets
    ReportType.TASK_COMPLETION -> Icons.Rounded.TaskAlt
    ReportType.EXPENSE_SUMMARY -> Icons.Rounded.Paid
    ReportType.WORKER_ACTIVITY -> Icons.Rounded.Groups
}

// Shared with ReportDetailScreen (same package): title + description resources per report.
fun reportTitleRes(type: ReportType): Int = when (type) {
    ReportType.ACTIVITY_SUMMARY -> R.string.report_activity_summary
    ReportType.HARVEST_SUMMARY -> R.string.report_harvest_summary
    ReportType.INVENTORY_LEVELS -> R.string.report_inventory_levels
    ReportType.EQUIPMENT_SERVICE -> R.string.report_equipment_service
    ReportType.ASSET_REGISTER -> R.string.report_asset_register
    ReportType.TASK_COMPLETION -> R.string.report_task_completion
    ReportType.EXPENSE_SUMMARY -> R.string.report_expense_summary
    ReportType.WORKER_ACTIVITY -> R.string.report_worker_activity
}

private fun reportTitleDescRes(type: ReportType): Int = when (type) {
    ReportType.ACTIVITY_SUMMARY -> R.string.report_activity_summary_desc
    ReportType.HARVEST_SUMMARY -> R.string.report_harvest_summary_desc
    ReportType.INVENTORY_LEVELS -> R.string.report_inventory_levels_desc
    ReportType.EQUIPMENT_SERVICE -> R.string.report_equipment_service_desc
    ReportType.ASSET_REGISTER -> R.string.report_asset_register_desc
    ReportType.TASK_COMPLETION -> R.string.report_task_completion_desc
    ReportType.EXPENSE_SUMMARY -> R.string.report_expense_summary_desc
    ReportType.WORKER_ACTIVITY -> R.string.report_worker_activity_desc
}
