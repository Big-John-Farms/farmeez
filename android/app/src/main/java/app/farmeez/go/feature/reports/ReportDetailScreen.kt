package app.farmeez.go.feature.reports

import android.app.DatePickerDialog
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import app.farmeez.go.R
import app.farmeez.go.data.report.ReportDateRange
import app.farmeez.go.data.report.ReportType
import app.farmeez.go.ui.theme.AlertRed
import app.farmeez.go.ui.theme.FarmGreenPrimary
import app.farmeez.go.ui.theme.TextSecondary
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Calendar
import app.farmeez.go.utils.AppDateFormats

// docs/02 §15 — a single report: date-filter chips + generic table + CSV/PDF export.
// The table renders generically from headers/rows so all 8 report shapes share one screen.
@Composable
fun ReportDetailScreen(
    viewModel: ReportDetailViewModel = hiltViewModel(),
    onBack: () -> Unit = {}
) {
    val uiState by viewModel.uiState.collectAsState()
    val selectedRange by viewModel.selectedRange.collectAsState()
    val shareEvent by viewModel.shareEvent.collectAsState()
    val farmName by viewModel.farmName.collectAsState()
    val rangeLabel by viewModel.rangeLabel.collectAsState()
    val context = LocalContext.current

    shareEvent?.let { event ->
        context.startActivity(android.content.Intent.createChooser(event.intent, context.getString(R.string.report_share_title)))
        viewModel.consumeShareEvent()
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = context.getString(R.string.action_back))
            }
            Text(
                text = stringResource(reportTitleRes(viewModel.reportType)),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
        }

        FarmHeaderBlock(farmName = farmName, rangeLabel = rangeLabel)

        FilterRow(
            selected = selectedRange,
            onSelect = { range ->
                if (range == ReportDateRange.CUSTOM) {
                    showCustomRangePicker(context, viewModel)
                } else {
                    viewModel.selectRange(range)
                }
            }
        )

        when (val state = uiState) {
            is ReportsUiState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            is ReportsUiState.Error -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(context.getString(R.string.report_load_error), color = AlertRed)
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = viewModel::load) { Text(context.getString(R.string.report_retry)) }
                }
            }
            is ReportsUiState.Empty -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.Rounded.Description,
                        contentDescription = null,
                        tint = TextSecondary,
                        modifier = Modifier.size(64.dp)
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = context.getString(R.string.report_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                }
            }
            is ReportsUiState.Success -> ReportTableContent(
                headers = state.table.headers,
                rows = state.table.rows,
                onExportCsv = { viewModel.shareCsv(context) },
                onExportPdf = { viewModel.sharePdf(context) }
            )
        }
    }
}

@Composable
private fun FarmHeaderBlock(
    farmName: String?,
    rangeLabel: String
) {
    val generatedAt = remember {
        AppDateFormats.of("d MMM yyyy HH:mm")
            .withZone(ZoneId.systemDefault())
            .format(Instant.now())
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Image(
            painter = painterResource(R.drawable.ic_launcher_foreground),
            contentDescription = null,
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(FarmGreenPrimary)
                .padding(8.dp)
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = farmName ?: stringResource(R.string.app_name),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = stringResource(R.string.report_range, rangeLabel),
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
            Text(
                text = stringResource(R.string.report_generated_at, generatedAt),
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
        }
    }
}

@Composable
private fun FilterRow(
    selected: ReportDateRange,
    onSelect: (ReportDateRange) -> Unit
) {
    val context = LocalContext.current
    val labels = mapOf(
        ReportDateRange.TODAY to context.getString(R.string.report_filter_today),
        ReportDateRange.WEEK to context.getString(R.string.report_filter_week),
        ReportDateRange.MONTH to context.getString(R.string.report_filter_month),
        ReportDateRange.YEAR to context.getString(R.string.report_filter_year),
        ReportDateRange.CUSTOM to context.getString(R.string.report_filter_custom)
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        ReportDateRange.entries.forEach { range ->
            FilterChip(
                selected = range == selected,
                onClick = { onSelect(range) },
                label = { Text(labels.getValue(range)) }
            )
        }
    }
}

@Composable
private fun ReportTableContent(
    headers: List<String>,
    rows: List<List<String>>,
    onExportCsv: () -> Unit,
    onExportPdf: () -> Unit
) {
    val context = LocalContext.current
    // One shared scroll state so the header and every data row pan together — otherwise
    // each row scrolls independently and the columns drift out of alignment (build62 fix).
    val hScroll = rememberScrollState()
    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Button(
                onClick = onExportCsv,
                modifier = Modifier.weight(1f)
            ) { Text(context.getString(R.string.report_export_csv)) }
            Button(
                onClick = onExportPdf,
                modifier = Modifier.weight(1f)
            ) { Text(context.getString(R.string.report_export_pdf)) }
        }

        LazyColumn(Modifier.fillMaxSize()) {
            item {
                Row(
                    modifier = Modifier
                        .horizontalScroll(hScroll)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    headers.forEach { header ->
                        Text(
                            text = header,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = FarmGreenPrimary,
                            modifier = Modifier.widthIn(min = 72.dp, max = 140.dp)
                        )
                    }
                }
            }
            itemsIndexed(rows) { index, row ->
                Row(
                    modifier = Modifier
                        .horizontalScroll(hScroll)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    row.forEach { cell ->
                        Text(
                            text = decorateCell(cell).ifEmpty { "—" },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (index % 2 == 0) MaterialTheme.colorScheme.onSurface else TextSecondary,
                            modifier = Modifier.widthIn(min = 72.dp, max = 140.dp),
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

// Emoji shorthand for status/priority/type/health cells keeps reports scannable without
// new columns: exact keyword match first, then health-text keyword sniffing (animal/plant
// register health is free text — "healthy"/"unhealthy"/"sick").
private val cellEmojis = mapOf(
    "ACTIVE" to "✅", "ARCHIVED" to "📦", "HEALTHY" to "😊", "UNHEALTHY" to "😞",
    "PENDING" to "🕒", "COMPLETED" to "✅", "OVERDUE" to "🔴", "CANCELLED" to "⛔",
    "URGENT" to "🔴", "HIGH" to "🟠", "MEDIUM" to "🟡", "LOW" to "🟡", "OK" to "✅",
    "ANIMAL" to "🐄", "PLANT" to "🌱", "EQUIPMENT" to "🚜", "INVENTORY_ITEM" to "📦",
    "FIELD" to "🌾", "BUILDING" to "🏠", "INFRASTRUCTURE" to "🔧", "LOCATION" to "📍"
)

private fun decorateCell(cell: String): String {
    val exact = cellEmojis[cell.uppercase()]
    if (exact != null) return "$exact $cell"
    val lower = cell.lowercase()
    return when {
        lower.contains("healthy") -> "😊 $cell"
        lower.contains("unhealthy") || lower.contains("sick") || lower.contains("poor") -> "😞 $cell"
        else -> cell
    }
}

private fun showCustomRangePicker(context: android.content.Context, viewModel: ReportDetailViewModel) {
    val zone = ZoneId.systemDefault()
    val now = Calendar.getInstance()
    val startDialog = DatePickerDialog(
        context,
        { _, y, m, d ->
            val start = Instant.ofEpochSecond(
                java.time.LocalDate.of(y, m + 1, d)
                    .atStartOfDay(zone).toEpochSecond()
            ).toEpochMilli()
            val endDialog = DatePickerDialog(
                context,
                { _, ye, me, de ->
                    val end = Instant.ofEpochSecond(
                        java.time.LocalDate.of(ye, me + 1, de)
                            .atStartOfDay(zone).plusDays(1).toEpochSecond() - 1
                    ).toEpochMilli()
                    if (end >= start) viewModel.setCustomRange(start, end)
                },
                now.get(Calendar.YEAR), now.get(Calendar.MONTH), now.get(Calendar.DAY_OF_MONTH)
            )
            endDialog.setTitle(context.getString(R.string.report_pick_date_end))
            endDialog.show()
        },
        now.get(Calendar.YEAR), now.get(Calendar.MONTH), now.get(Calendar.DAY_OF_MONTH)
    )
    startDialog.setTitle(context.getString(R.string.report_pick_date_start))
    startDialog.show()
}
