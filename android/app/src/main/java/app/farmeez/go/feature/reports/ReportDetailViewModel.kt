package app.farmeez.go.feature.reports

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.farmeez.go.data.report.CsvExporter
import app.farmeez.go.data.report.PdfExporter
import app.farmeez.go.data.report.ReportDateRange
import app.farmeez.go.data.report.ReportTable
import app.farmeez.go.data.report.ReportType
import app.farmeez.go.data.report.toLocalDateText
import app.farmeez.go.data.prefs.UserPrefsRepository
import app.farmeez.go.data.repository.ReportRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

// docs/02 §15 — one report at a time: date-filtered table + CSV/PDF export via Share Sheet.
// Loads on init and whenever the filter or custom range changes.
@HiltViewModel
class ReportDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val reportRepository: ReportRepository,
    private val prefsRepository: UserPrefsRepository
) : ViewModel() {

    val reportType: ReportType = savedStateHandle.get<String>("reportType")
        ?.let { name -> ReportType.entries.firstOrNull { it.name == name } }
        ?: ReportType.ACTIVITY_SUMMARY

    private val _uiState = MutableStateFlow<ReportsUiState>(ReportsUiState.Loading)
    val uiState: StateFlow<ReportsUiState> = _uiState.asStateFlow()

    private val _selectedRange = MutableStateFlow(ReportDateRange.TODAY)
    val selectedRange: StateFlow<ReportDateRange> = _selectedRange.asStateFlow()

    private val _farmName = MutableStateFlow<String?>(null)
    val farmName: StateFlow<String?> = _farmName.asStateFlow()

    private val _rangeLabel = MutableStateFlow("")
    val rangeLabel: StateFlow<String> = _rangeLabel.asStateFlow()

    private var customStart: Long? = null
    private var customEnd: Long? = null

    private val _shareEvent = MutableStateFlow<ShareEvent?>(null)
    val shareEvent: StateFlow<ShareEvent?> = _shareEvent.asStateFlow()

    init {
        viewModelScope.launch { _farmName.value = runCatching { reportRepository.farmName() }.getOrNull() }
        load()
    }

    fun selectRange(range: ReportDateRange) {
        _selectedRange.value = range
        load()
    }

    fun setCustomRange(start: Long, end: Long) {
        customStart = start
        customEnd = end
        _selectedRange.value = ReportDateRange.CUSTOM
        load()
    }

    fun load() {
        viewModelScope.launch {
            _uiState.value = ReportsUiState.Loading
            val range = _selectedRange.value
            val (start, end) = if (range == ReportDateRange.CUSTOM && customStart != null && customEnd != null) {
                customStart!! to customEnd!!
            } else {
                range.startEnd()
            }
            _rangeLabel.value = "${start.toLocalDateText()} – ${end.toLocalDateText()}"
            runCatching { reportRepository.buildReport(reportType, start, end) }
                .onSuccess { table ->
                    _uiState.value =
                        if (table.rows.isEmpty()) ReportsUiState.Empty else ReportsUiState.Success(table)
                }
                .onFailure { e ->
                    Timber.e(e, "buildReport failed for %s", reportType.name)
                    _uiState.value = ReportsUiState.Error
                }
        }
    }

    fun shareCsv(context: Context) {
        val state = _uiState.value as? ReportsUiState.Success ?: return
        viewModelScope.launch {
            val intent = withContext(Dispatchers.IO) {
                val csv = CsvExporter.exportCsv(state.table)
                val file = java.io.File(context.cacheDir, "reports/${reportType.name.lowercase()}-${System.currentTimeMillis()}.csv")
                file.parentFile?.mkdirs()
                file.writeText(csv, Charsets.UTF_8)
                shareIntent(context, file, "text/csv")
            }
            _shareEvent.value = ShareEvent(intent)
        }
    }

    fun sharePdf(context: Context) {
        val state = _uiState.value as? ReportsUiState.Success ?: return
        viewModelScope.launch {
            val intent = withContext(Dispatchers.IO) {
                // PDF follows the app theme setting (dark/light) chosen in Settings.
                val dark = runCatching { prefsRepository.prefs.first().darkTheme }.getOrDefault(true)
                val file = PdfExporter.exportPdf(
                    context,
                    state.table,
                    farmName = _farmName.value,
                    rangeLabel = _rangeLabel.value,
                    dark = dark
                )
                shareIntent(context, file, "application/pdf")
            }
            _shareEvent.value = ShareEvent(intent)
        }
    }

    fun consumeShareEvent() {
        _shareEvent.value = null
    }

    private fun shareIntent(context: Context, file: java.io.File, mime: String): Intent {
        val uri = FileProvider.getUriForFile(context, "app.farmeez.go.fileprovider", file)
        return Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}

sealed interface ReportsUiState {
    data object Loading : ReportsUiState
    data object Empty : ReportsUiState
    data object Error : ReportsUiState
    data class Success(val table: ReportTable) : ReportsUiState
}

data class ShareEvent(val intent: Intent)
