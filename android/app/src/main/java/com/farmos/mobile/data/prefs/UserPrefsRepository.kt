package com.farmos.mobile.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.farmos.mobile.ui.components.formatLatLng
import com.farmos.mobile.ui.components.parseLatLng
import com.farmos.mobile.ui.theme.FarmeezThemeName
import com.farmos.mobile.ui.theme.UiMode
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.userDataStore: DataStore<Preferences> by preferencesDataStore(name = "user_prefs")

// Display preferences (build plan 5b): ten themes (Farmeez default, Pond,
// Mango, Orchid, Black and white, Fun, Songkran, Loy Krathong, Night Market,
// Muay Thai), mode (Dark default / Light / Follow phone), and text size scale
// (1.0 normal / 1.15 large / 1.3 extra large). Language is re-applied on
// activity recreate via MainActivity.attachBaseContext.
data class UserPrefs(
    val themeName: FarmeezThemeName = FarmeezThemeName.FARMEZZ,
    val uiMode: UiMode = UiMode.DARK,
    val textScale: Float = 1f,
    val language: String = "en",
    val kgPerTang: Double = 15.0,
    val storageThresholdMb: Int = 500,
    val notificationsEnabled: Boolean = true,
    val hubWifiOnly: Boolean = true,
    val farmLat: Double? = null,
    val farmLng: Double? = null,
    val hubCardDismissed: Boolean = false,
    val demoMode: Boolean = false,
    // A2.7 (G31) phone-only backup: the folder the farmer chose, its shown name and the
    // last successful backup into it. DataStore, not Room, so no schema change is needed.
    val backupFolderUri: String? = null,
    val backupFolderName: String? = null,
    val phoneBackupAt: Long = 0L
)

@Singleton
class UserPrefsRepository @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val dataStore = context.userDataStore

    val prefs: Flow<UserPrefs> = dataStore.data.map { p ->
        UserPrefs(
            // Stored names from the old twelve-theme phone builds map to the
            // nearest current theme (same mapping as the web console).
            themeName = normalizeTheme(p[KEY_THEME]),
            uiMode = runCatching { UiMode.valueOf(p[KEY_UI_MODE] ?: "") }
                .getOrElse {
                    // Read the pre-T1 boolean once: true -> DARK, false -> LIGHT.
                    if (p[KEY_DARK_LEGACY] == false) UiMode.LIGHT else UiMode.DARK
                },
            textScale = p[KEY_TEXT_SCALE]?.takeIf { it in 1f..1.3f } ?: 1f,
            language = p[KEY_LANG] ?: "en",
            kgPerTang = (p[KEY_KG_PER_TANG] ?: 15.0f).toDouble(),
            storageThresholdMb = p[KEY_STORAGE_MB] ?: 500,
            notificationsEnabled = p[KEY_NOTIFICATIONS] ?: true,
            hubWifiOnly = p[KEY_HUB_WIFI_ONLY] ?: true,
            farmLat = p[KEY_FARM_LOCATION]?.let { parseLatLng(it)?.lat },
            farmLng = p[KEY_FARM_LOCATION]?.let { parseLatLng(it)?.lng },
            hubCardDismissed = p[KEY_HUB_CARD_DISMISSED] ?: false,
            demoMode = p[KEY_DEMO_MODE] ?: false,
            backupFolderUri = p[KEY_BACKUP_FOLDER_URI],
            backupFolderName = p[KEY_BACKUP_FOLDER_NAME],
            phoneBackupAt = p[KEY_PHONE_BACKUP_AT] ?: 0L
        )
    }

    suspend fun setTheme(name: FarmeezThemeName) {
        dataStore.edit { it[KEY_THEME] = name.name }
    }


    suspend fun setUiMode(mode: UiMode) {
        dataStore.edit { it[KEY_UI_MODE] = mode.name }
    }

    suspend fun setTextScale(scale: Float) {
        dataStore.edit { it[KEY_TEXT_SCALE] = scale }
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

    suspend fun setHubWifiOnly(enabled: Boolean) {
        dataStore.edit { it[KEY_HUB_WIFI_ONLY] = enabled }
    }

    suspend fun setHubCardDismissed(dismissed: Boolean) {
        dataStore.edit { it[KEY_HUB_CARD_DISMISSED] = dismissed }
    }

    suspend fun setFarmLocation(lat: Double, lng: Double) {
        dataStore.edit { it[KEY_FARM_LOCATION] = formatLatLng(lat, lng) }
    }

    suspend fun setDemoMode(enabled: Boolean) {
        dataStore.edit { it[KEY_DEMO_MODE] = enabled }
    }

    // A2.7 (G31) — the chosen backup folder (SAF tree URI) and the last backup written there.
    suspend fun setBackupFolder(uri: String?, name: String?) {
        dataStore.edit { prefs ->
            if (uri == null) {
                prefs.remove(KEY_BACKUP_FOLDER_URI)
                prefs.remove(KEY_BACKUP_FOLDER_NAME)
            } else {
                prefs[KEY_BACKUP_FOLDER_URI] = uri
                prefs[KEY_BACKUP_FOLDER_NAME] = name.orEmpty()
            }
        }
    }

    suspend fun setPhoneBackupAt(at: Long) {
        dataStore.edit { it[KEY_PHONE_BACKUP_AT] = at }
    }

    companion object {
        /** Legacy-name map for old saved names, matching the Hub console. */
        private val LEGACY_THEMES: Map<String, FarmeezThemeName> = mapOf(
            "TUKTUK" to FarmeezThemeName.FUN,
            "LOTUS" to FarmeezThemeName.ORCHID,
            "RAINFOREST" to FarmeezThemeName.FARMEZZ,
            "BANANA" to FarmeezThemeName.FARMEZZ,
            "BAMBOO" to FarmeezThemeName.FARMEZZ,
            "LEMONGRASS" to FarmeezThemeName.FARMEZZ,
            "TEA" to FarmeezThemeName.FARMEZZ,
            "PADDY" to FarmeezThemeName.FARMEZZ,
            "FOREST" to FarmeezThemeName.FARMEZZ,
            "DURIAN" to FarmeezThemeName.MANGO,
            "TEAK" to FarmeezThemeName.MANGO,
            "SOIL" to FarmeezThemeName.MANGO,
            "BUFFALO" to FarmeezThemeName.CHALK,
            // Older pre-T1 phone names (kept on old installs) fall back safely.
            "OCEAN" to FarmeezThemeName.POND,
            "OREAN" to FarmeezThemeName.POND,
            "SKY" to FarmeezThemeName.POND,
        )

        fun normalizeTheme(name: String?): FarmeezThemeName {
            val raw = name?.trim()?.uppercase() ?: return FarmeezThemeName.FARMEZZ
            LEGACY_THEMES[raw]?.let { return it }
            return runCatching { FarmeezThemeName.valueOf(raw) }
                .getOrDefault(FarmeezThemeName.FARMEZZ)
        }

        private val KEY_THEME = stringPreferencesKey("theme_name")
        private val KEY_UI_MODE = stringPreferencesKey("ui_mode")
        private val KEY_DARK_LEGACY = androidx.datastore.preferences.core.booleanPreferencesKey("dark_theme")
        private val KEY_TEXT_SCALE = floatPreferencesKey("text_scale")
        private val KEY_LANG = stringPreferencesKey("language")
        private val KEY_KG_PER_TANG = floatPreferencesKey("kg_per_tang")
        private val KEY_STORAGE_MB = intPreferencesKey("storage_threshold_mb")
        private val KEY_NOTIFICATIONS = booleanPreferencesKey("notifications_enabled")
        private val KEY_HUB_WIFI_ONLY = booleanPreferencesKey("hub_wifi_only")
        private val KEY_FARM_LOCATION = stringPreferencesKey("farm_location")
        private val KEY_HUB_CARD_DISMISSED = booleanPreferencesKey("hub_card_dismissed")
        private val KEY_DEMO_MODE = booleanPreferencesKey("demo_mode")
        private val KEY_BACKUP_FOLDER_URI = stringPreferencesKey("backup_folder_uri")
        private val KEY_BACKUP_FOLDER_NAME = stringPreferencesKey("backup_folder_name")
        private val KEY_PHONE_BACKUP_AT = longPreferencesKey("phone_backup_at")
    }
}
