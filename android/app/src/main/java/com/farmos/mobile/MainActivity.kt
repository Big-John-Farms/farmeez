package com.farmos.mobile

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.farmos.mobile.data.prefs.UserPrefs
import com.farmos.mobile.data.prefs.UserPrefsRepository
import com.farmos.mobile.data.sync.SyncScheduler
import com.farmos.mobile.feature.alarms.AlarmHost
import com.farmos.mobile.ui.navigation.FarmApp
import com.farmos.mobile.ui.theme.FarmTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import timber.log.Timber
import java.util.Locale
import javax.inject.Inject

// docs/03 §2 — single activity; POST_NOTIFICATIONS requested once at launch (API 33+; the
// manifest permission already exists from Step 01) so Step 20 alerts can surface.
// Theme + language come from DataStore-backed UserPrefs (Settings screen); language is
// re-applied via attachBaseContext on the recreate triggered when the pref changes.
@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject lateinit var prefsRepository: UserPrefsRepository

    override fun attachBaseContext(newBase: Context) {
        val locale = Locale(language)
        Locale.setDefault(locale)
        val config = Configuration(newBase.resources.configuration)
        config.setLocale(locale)
        super.attachBaseContext(newBase.createConfigurationContext(config))
    }

    override fun onStart() {
        super.onStart()
        SyncScheduler.syncNow(this, immediate = false)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val initialPrefs = runBlocking { prefsRepository.prefs.first() }
        // Design 5: system bars are transparent and their icons follow the app
        // theme (dark default -> light icons; light mode -> dark icons).
        val barStyle = if (initialPrefs.uiMode == com.farmos.mobile.ui.theme.UiMode.LIGHT) {
            androidx.activity.SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        } else {
            androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        }
        enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)
        deepLinkTab.value = intent.getStringExtra(EXTRA_DEEP_LINK_TAB)
        Timber.d("onCreate deepLinkTab=%s intent=%s", deepLinkTab.value, intent)
        setContent {
            val prefs by prefsRepository.prefs.collectAsState(initial = initialPrefs)
            LaunchedEffect(prefs.language) {
                if (prefs.language != language) {
                    language = prefs.language
                    recreate()
                }
            }
            FarmTheme(theme = prefs.themeName, uiMode = prefs.uiMode, textScale = prefs.textScale) {
                val context = LocalContext.current
                val permissionLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission()
                ) { /* result is informational; workers already guard on SecurityException */ }
                LaunchedEffect(Unit) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        ContextCompat.checkSelfPermission(
                            context, Manifest.permission.POST_NOTIFICATIONS
                        ) != PackageManager.PERMISSION_GRANTED
                    ) {
                        permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
                androidx.compose.foundation.layout.Box {
                    FarmApp()
                    // Urgent alarms sit over every screen while the app is open.
                    AlarmHost()
                }
            }
        }
    }

    /** A notification tap while the activity is already running (CLEAR_TOP re-delivers the
     *  intent here); surfacing the new target re-triggers FarmApp's deep-link effect. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        deepLinkTab.value = intent.getStringExtra(EXTRA_DEEP_LINK_TAB)
        Timber.d("onNewIntent deepLinkTab=%s intent=%s", deepLinkTab.value, intent)
    }

    companion object {
        /** Cached language tag used by attachBaseContext before DataStore is readable. */
        @Volatile
        var language: String = "en"

        /** Deep-link target surfaced by status-bar notifications. FarmApp observes this
         *  flow and switches to the matching bottom tab (cold start: consumed by the Splash
         *  effect after the Dashboard landing; warm tap: consumed immediately). */
        val deepLinkTab = MutableStateFlow<String?>(null)

        const val EXTRA_DEEP_LINK_TAB = "farm_deep_link_tab"

        /** Build56: notification taps now land on the Notifications screen instead of a
         *  random tab (only the app itself sets this extra). */
        fun consumeDeepLink() {
            deepLinkTab.value = null
        }
    }
}
