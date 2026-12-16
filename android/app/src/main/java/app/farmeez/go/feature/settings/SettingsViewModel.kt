package app.farmeez.go.feature.settings

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.farmeez.go.data.prefs.UserPrefs
import app.farmeez.go.data.prefs.UserPrefsRepository
import app.farmeez.go.ui.theme.FarmThemeName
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
    private val prefsRepository: UserPrefsRepository
) : ViewModel() {

    val uiState: StateFlow<UserPrefs> = prefsRepository.prefs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UserPrefs())

    private val _mediaBytes = MutableStateFlow(0L)
    val mediaBytes: StateFlow<Long> = _mediaBytes.asStateFlow()

    init {
        refreshMediaSize()
    }

    fun setTheme(name: FarmThemeName) = viewModelScope.launch { prefsRepository.setTheme(name) }

    fun setDarkTheme(dark: Boolean) = viewModelScope.launch { prefsRepository.setDarkTheme(dark) }

    fun setLanguage(lang: String) = viewModelScope.launch { prefsRepository.setLanguage(lang) }

    fun setKgPerTang(value: Double) = viewModelScope.launch { prefsRepository.setKgPerTang(value) }

    fun setStorageThresholdMb(mb: Int) =
        viewModelScope.launch { prefsRepository.setStorageThresholdMb(mb) }

    fun setNotificationsEnabled(enabled: Boolean) =
        viewModelScope.launch { prefsRepository.setNotificationsEnabled(enabled) }

    // docs/02 §18 — media is bounded by device space; surface usage vs. threshold.
    fun refreshMediaSize() {
        viewModelScope.launch(Dispatchers.IO) {
            val base = File(context.filesDir, "FarmData")
            val bytes = listOf("Photos", "Documents")
                .map { File(base, it) }
                .filter { it.isDirectory }
                .sumOf { dir -> dir.walkTopDown().filter { it.isFile }.sumOf { it.length() } }
            _mediaBytes.value = bytes
        }
    }
}
