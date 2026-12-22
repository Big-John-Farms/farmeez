package com.farmos.mobile.feature.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.farmos.mobile.data.gps.FarmLocationManager
import com.farmos.mobile.data.local.dao.AssetDao
import com.farmos.mobile.data.local.dao.FarmProfileDao
import com.farmos.mobile.data.local.dao.NotificationDao
import com.farmos.mobile.data.local.dao.TypeCount
import com.farmos.mobile.data.local.entity.AssetType
import com.farmos.mobile.data.local.entity.FarmProfileEntity
import com.farmos.mobile.data.local.entity.TaskEntity
import com.farmos.mobile.data.local.relation.ActivityWithDetails
import com.farmos.mobile.data.prefs.UserPrefsRepository
import com.farmos.mobile.data.repository.ReportRepository
import app.farmeez.sync.SyncStatus
import com.farmos.mobile.data.repository.TaskRepository
import com.farmos.mobile.data.sync.SyncStatusRepository
import com.farmos.mobile.ui.theme.UiMode
import com.farmos.mobile.data.weather.WeatherRepository
import com.farmos.mobile.data.weather.WeatherSnapshot
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

// docs/03 §7 — home screen data: farm name, per-type asset counts, today's tasks, overdue tasks,
// today's activity, low-stock count. UI state only — no SQL, no direct DAO access from the screen.
@HiltViewModel
class DashboardViewModel @Inject constructor(
    @dagger.hilt.android.qualifiers.ApplicationContext private val context: android.content.Context,
    private val reportRepository: ReportRepository,
    private val taskRepository: TaskRepository,
    private val farmProfileDao: FarmProfileDao,
    private val notificationDao: NotificationDao,
    private val assetDao: AssetDao,
    private val weatherRepository: WeatherRepository,
    private val prefsRepository: UserPrefsRepository,
    syncStatusRepository: SyncStatusRepository
) : ViewModel() {

    private val locationManager = FarmLocationManager(context)

    private val _uiState = MutableStateFlow<DashboardUiState>(DashboardUiState.Loading)
    val uiState: StateFlow<DashboardUiState> = _uiState.asStateFlow()

    private val _unreadCount = MutableStateFlow(0)
    val unreadCount: StateFlow<Int> = _unreadCount.asStateFlow()

    // Weather card (docs/02 §11 — build phase): starts from the last cached snapshot
    // so the card renders instantly, then refreshes in the background.
    private val _weather = MutableStateFlow<WeatherUiState>(WeatherUiState.Loading)
    val weather: StateFlow<WeatherUiState> = _weather.asStateFlow()

    // One-tap Dark/Light toggle in the top bar (build plan 5b.5): flips the
    // stored mode, resolving Follow-phone against the current system setting.
    private fun systemDark(): Boolean =
        (context.resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES

    fun effectiveDark(mode: UiMode): Boolean = when (mode) {
        UiMode.DARK -> true
        UiMode.LIGHT -> false
        UiMode.SYSTEM -> systemDark()
    }

    fun toggleDarkLight(currentMode: UiMode) = viewModelScope.launch {
        prefsRepository.setUiMode(if (effectiveDark(currentMode)) UiMode.LIGHT else UiMode.DARK)
    }

    val uiMode: StateFlow<UiMode> = prefsRepository.prefs
        .map { it.uiMode }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UiMode.DARK)

    val syncStatus: StateFlow<SyncStatus> = syncStatusRepository.status
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SyncStatus())

    private var dashboardJob: kotlinx.coroutines.Job? = null

    init {
        refresh()
        refreshWeather()
        viewModelScope.launch {
            notificationDao.getUnread().collect { _unreadCount.value = it.size }
        }
        // Midnight rollover: Today/Overdue partitions are baked into the DAO query windows,
        // so rebuild them when the day changes instead of freezing until process restart.
        viewModelScope.launch {
            val zone = ZoneId.systemDefault()
            while (true) {
                val now = java.time.LocalTime.now(zone)
                val tomorrow = Instant.now().atZone(zone).toLocalDate().plusDays(1)
                val nextMidnight = tomorrow.atStartOfDay(zone).toInstant().toEpochMilli()
                kotlinx.coroutines.delay(nextMidnight - System.currentTimeMillis())
                refresh()
            }
        }
    }

    fun refresh() {
        // Cancel any previous collector tree: each refresh builds new Flow combines, and
        // stacked collectors would all write _uiState out of order.
        dashboardJob?.cancel()
        dashboardJob = viewModelScope.launch {
            val now = System.currentTimeMillis()
            val (start, end) = todayWindow(now)
            _uiState.value = DashboardUiState.Loading
            runCatching {
                // Typed combine overloads cap at 5 flows, so the four task lists are merged
                // first (all Flow<List<TaskEntity>>), then joined with the rest.
                val taskBundle = combine(
                    taskRepository.getToday(start, end),
                    taskRepository.getOverdue(now),
                    taskRepository.getUpcoming(end),
                    taskRepository.getUrgentActive()
                ) { todayTasks, overdueTasks, upcomingTasks, urgent ->
                    TaskBundle(todayTasks, overdueTasks, upcomingTasks, urgent)
                }
                val core = combine(
                    reportRepository.countActiveByTypeFlow(),
                    farmProfileDao.getProfileFlow(),
                    taskBundle,
                    reportRepository.todayActivities(start, end)
                ) { counts, profile, tasks, todayActivities ->
                    DashboardCore(
                        counts, profile,
                        tasks.todayTasks, tasks.overdueTasks, tasks.upcomingTasks,
                        tasks.urgent.size, todayActivities
                    )
                }
                combine(core, reportRepository.lowStockAssets()) { c, lowStock ->
                    val success = DashboardUiState.Success(
                        farmName = c.profile?.name,
                        counts = c.counts.associate { it.type to it.count },
                        todayTasks = c.todayTasks,
                        overdueTasks = c.overdueTasks,
                        upcomingTasks = c.upcomingTasks,
                        urgentCount = c.urgentCount,
                        todayActivities = c.todayActivities,
                        lowStockCount = lowStock.size
                    )
                    val isEmpty = c.profile == null && c.todayTasks.isEmpty() && c.overdueTasks.isEmpty() &&
                        c.todayActivities.isEmpty() && lowStock.isEmpty() && c.counts.isEmpty()
                    if (isEmpty) DashboardUiState.Empty else success
                }.collect { _uiState.value = it }
            }.onFailure { e ->
                _uiState.value = DashboardUiState.Error(e.message ?: "Unknown error")
            }
        }
    }

    fun refreshWeather() {
        viewModelScope.launch {
            // build61 — never blank the card to Loading on a manual refresh: keep the last
            // snapshot visible until fresh data arrives (owner feedback: chips "flash").
            if (_weather.value !is WeatherUiState.Loaded) {
                _weather.value = WeatherUiState.Loading
            }
            val coord = firstFieldCoordinate() ?: deviceCoordinate()
            if (coord == null) {
                _weather.value = WeatherUiState.NoLocation
                return@launch
            }
            weatherRepository.cached()?.let { _weather.value = WeatherUiState.Loaded(it) }
            val fresh = runCatching {
                weatherRepository.fetch(coord.first, coord.second)
            }.getOrNull()
            _weather.value = if (fresh != null) {
                WeatherUiState.Loaded(fresh)
            } else if (_weather.value is WeatherUiState.Loaded) {
                _weather.value
            } else {
                WeatherUiState.Failed
            }
        }
    }

    // docs/02 §2 — weather is geo-anchored to the first field that has coordinates, falling
    // back to the device's own GPS fix when no field has been mapped yet.
    private suspend fun firstFieldCoordinate(): Pair<Double, Double>? =
        assetDao.getActiveByType(AssetType.FIELD).first()
            .firstNotNullOfOrNull { a ->
                val lat = a.latitude
                val lng = a.longitude
                if (lat != null && lng != null) lat to lng else null
            }

    // Device-location fallback (owner request): a fresh high-accuracy fix via
    // FarmLocationManager; null when permission is missing or no fix comes back.
    private suspend fun deviceCoordinate(): Pair<Double, Double>? {
        val granted = androidx.core.content.ContextCompat.checkSelfPermission(
            context, android.Manifest.permission.ACCESS_FINE_LOCATION
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (!granted) return null
        return locationManager.getCurrentLocation()?.let { it.latitude to it.longitude }
    }

    private data class TaskBundle(
        val todayTasks: List<TaskEntity>,
        val overdueTasks: List<TaskEntity>,
        val upcomingTasks: List<TaskEntity>,
        val urgent: List<TaskEntity>
    )

    private data class DashboardCore(
        val counts: List<TypeCount>,
        val profile: FarmProfileEntity?,
        val todayTasks: List<TaskEntity>,
        val overdueTasks: List<TaskEntity>,
        val upcomingTasks: List<TaskEntity>,
        val urgentCount: Int,
        val todayActivities: List<ActivityWithDetails>
    )

    private fun todayWindow(now: Long): Pair<Long, Long> {
        val zone = ZoneId.systemDefault()
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val start = today.atStartOfDay(zone).toInstant().toEpochMilli()
        val end = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        return start to end
    }
}

sealed interface DashboardUiState {
    data object Loading : DashboardUiState
    data object Empty : DashboardUiState
    data class Success(
        val farmName: String?,
        val counts: Map<AssetType, Int>,
        val todayTasks: List<TaskEntity>,
        val overdueTasks: List<TaskEntity>,
        val upcomingTasks: List<TaskEntity>,
        val urgentCount: Int,
        val todayActivities: List<ActivityWithDetails>,
        val lowStockCount: Int
    ) : DashboardUiState
    data class Error(val message: String) : DashboardUiState
}

sealed interface WeatherUiState {
    data object Loading : WeatherUiState
    data object NoLocation : WeatherUiState
    data object Failed : WeatherUiState
    data class Loaded(val snapshot: WeatherSnapshot) : WeatherUiState
}
