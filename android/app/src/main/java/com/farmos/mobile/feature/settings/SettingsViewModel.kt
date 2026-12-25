package com.farmos.mobile.feature.settings

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.app.ActivityCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.farmos.mobile.data.SeedDataInitializer
import com.farmos.mobile.data.gps.FarmLocationManager
import com.farmos.mobile.data.prefs.UserPrefs
import com.farmos.mobile.data.prefs.UserPrefsRepository
import app.farmeez.sync.SyncStatus
import com.farmos.mobile.data.sync.FailedSyncOp
import com.farmos.mobile.data.sync.HubStatus
import com.farmos.mobile.data.sync.PairingRepository
import com.farmos.mobile.data.sync.SyncScheduler
import com.farmos.mobile.data.sync.SyncStatusRepository
import com.farmos.mobile.ui.theme.FarmeezThemeName
import com.farmos.mobile.ui.theme.UiMode
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val prefsRepository: UserPrefsRepository,
    private val pairingRepository: PairingRepository,
    private val syncStatusRepository: SyncStatusRepository,
    private val seedDataInitializer: SeedDataInitializer
) : ViewModel() {
    private val locationManager = FarmLocationManager(context)

    val uiState: StateFlow<UserPrefs> = prefsRepository.prefs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UserPrefs())

    private val _mediaBytes = MutableStateFlow(0L)
    val mediaBytes: StateFlow<Long> = _mediaBytes.asStateFlow()

    private val _photoCacheBytes = MutableStateFlow(0L)
    val photoCacheBytes: StateFlow<Long> = _photoCacheBytes.asStateFlow()

    val syncStatus: StateFlow<SyncStatus> = syncStatusRepository.status
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SyncStatus())

    val failedOps: StateFlow<List<FailedSyncOp>> = syncStatusRepository.failedOps
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** G26: "Try again" on a failed item puts that op back to PENDING (next sync retries it). */
    fun retryFailed(opId: String) = viewModelScope.launch {
        syncStatusRepository.retryFailed(opId)
    }

    val hubStatus: StateFlow<HubStatus> = pairingRepository.observeStatus()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HubStatus())

    init {
        refreshMediaSize()
    }

    fun setTheme(name: FarmeezThemeName) = viewModelScope.launch { prefsRepository.setTheme(name) }

    fun setUiMode(mode: UiMode) = viewModelScope.launch { prefsRepository.setUiMode(mode) }

    fun setTextScale(scale: Float) = viewModelScope.launch { prefsRepository.setTextScale(scale) }

    fun setLanguage(lang: String) = viewModelScope.launch { prefsRepository.setLanguage(lang) }

    fun setKgPerTang(value: Double) = viewModelScope.launch { prefsRepository.setKgPerTang(value) }

    fun setStorageThresholdMb(mb: Int) =
        viewModelScope.launch { prefsRepository.setStorageThresholdMb(mb) }

    fun setNotificationsEnabled(enabled: Boolean) =
        viewModelScope.launch { prefsRepository.setNotificationsEnabled(enabled) }

    fun setFarmLocation(lat: Double, lng: Double) =
        viewModelScope.launch { prefsRepository.setFarmLocation(lat, lng) }

    fun captureFarmGps(onResult: (Pair<Double, Double>?) -> Unit) {
        viewModelScope.launch {
            val granted = ActivityCompat.checkSelfPermission(
                context, Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
            val location = if (granted) {
                runCatching { locationManager.getCurrentLocation() }.getOrNull()
            } else null
            onResult(location?.let { it.latitude to it.longitude })
        }
    }

    fun unpair() = viewModelScope.launch { pairingRepository.unpair() }

    /** clear and re-seed sample data while demo mode is on. */
    fun resetDemo() = viewModelScope.launch {
        seedDataInitializer.resetDemo()
        refreshMediaSize()
    }

    /** leave demo mode and clear the local sample database. */
    fun exitDemo() = viewModelScope.launch {
        seedDataInitializer.clearDemoData()
        prefsRepository.setDemoMode(false)
        prefsRepository.setHubCardDismissed(false)
        refreshMediaSize()
    }

    fun setHubWifiOnly(enabled: Boolean) = viewModelScope.launch {
        prefsRepository.setHubWifiOnly(enabled)
        SyncScheduler.schedulePeriodic(context, enabled)
    }

    fun syncNow() {
        SyncScheduler.syncNow(context, immediate = true)
    }

    // docs/02 §18 — media is bounded by device space; surface usage vs. threshold.
    fun refreshMediaSize() {
        viewModelScope.launch(Dispatchers.IO) {
            val base = File(context.filesDir, "FarmData")
            val bytes = listOf("Photos", "Documents")
                .map { File(base, it) }
                .filter { it.isDirectory }
                .sumOf { dir -> dir.walkTopDown().filter { it.isFile }.sumOf { it.length() } }
            _mediaBytes.value = bytes
            val cacheDir = File(context.filesDir, "FarmData/PhotoCache")
            _photoCacheBytes.value = if (cacheDir.isDirectory) {
                cacheDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
            } else 0L
        }
    }
}
