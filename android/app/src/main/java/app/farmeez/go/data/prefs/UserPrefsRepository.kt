package app.farmeez.go.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.farmeez.go.ui.theme.FarmThemeName
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.userDataStore: DataStore<Preferences> by preferencesDataStore(name = "user_prefs")

// docs/03 §2 — user-selectable appearance + language (simple-first; language is
// re-applied on activity recreate via MainActivity.attachBaseContext). Step 24:
// kg-per-tang (docs/02 §19 — yield varies with moisture/variety, must be editable)
// and the media-storage warning threshold (docs/02 §18).
data class UserPrefs(
    val themeName: FarmThemeName = FarmThemeName.FOREST,
    val darkTheme: Boolean = true,
    val language: String = "en",
    val kgPerTang: Double = 15.0,
    val storageThresholdMb: Int = 500,
    val notificationsEnabled: Boolean = true
)

@Singleton
class UserPrefsRepository @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val dataStore = context.userDataStore

    val prefs: Flow<UserPrefs> = dataStore.data.map { p ->
        UserPrefs(
            themeName = runCatching { FarmThemeName.valueOf(p[KEY_THEME] ?: "FOREST") }
                .getOrDefault(FarmThemeName.FOREST),
            darkTheme = p[KEY_DARK] ?: true,
            language = p[KEY_LANG] ?: "en",
            kgPerTang = (p[KEY_KG_PER_TANG] ?: 15.0f).toDouble(),
            storageThresholdMb = p[KEY_STORAGE_MB] ?: 500,
            notificationsEnabled = p[KEY_NOTIFICATIONS] ?: true
        )
    }

    suspend fun setTheme(name: FarmThemeName) {
        dataStore.edit { it[KEY_THEME] = name.name }
    }

    suspend fun setDarkTheme(dark: Boolean) {
        dataStore.edit { it[KEY_DARK] = dark }
    }

    suspend fun setLanguage(lang: String) {
        dataStore.edit { it[KEY_LANG] = lang }
    }

    suspend fun setKgPerTang(value: Double) {
        dataStore.edit { it[KEY_KG_PER_TANG] = value.toFloat() }
    }

    suspend fun setStorageThresholdMb(mb: Int) {
        dataStore.edit { it[KEY_STORAGE_MB] = mb }
    }

    // docs/02 §12 — master switch for all notification triggers (Step 24). Workers
    // still run on schedule but early-return when disabled, so toggling is reversible
    // without rescheduling WorkManager chains.
    suspend fun setNotificationsEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_NOTIFICATIONS] = enabled }
    }

    companion object {
        private val KEY_THEME = stringPreferencesKey("theme_name")
        private val KEY_DARK = booleanPreferencesKey("dark_theme")
        private val KEY_LANG = stringPreferencesKey("language")
        private val KEY_KG_PER_TANG = floatPreferencesKey("kg_per_tang")
        private val KEY_STORAGE_MB = intPreferencesKey("storage_threshold_mb")
        private val KEY_NOTIFICATIONS = booleanPreferencesKey("notifications_enabled")
    }
}
