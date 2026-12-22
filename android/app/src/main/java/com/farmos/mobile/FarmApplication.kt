package com.farmos.mobile

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.farmos.mobile.data.SeedDataInitializer
import com.farmos.mobile.data.notification.NotificationChannels
import com.farmos.mobile.data.notification.NotificationScheduler
import com.farmos.mobile.data.prefs.UserPrefsRepository
import com.farmos.mobile.data.sync.SyncScheduler
import com.farmos.mobile.extension.StartupEntry
import kotlinx.coroutines.flow.first
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import timber.log.Timber

// docs/04 §2 — app entry: Hilt graph root + WorkManager factory (Step 20 @HiltWorker support)
// + first-launch seed. Scheduler runs after seeding so the initial check sees real data.
@HiltAndroidApp
class FarmApplication : Application(), Configuration.Provider {
    @Inject lateinit var seedDataInitializer: SeedDataInitializer
    @Inject lateinit var workerFactory: HiltWorkerFactory
    @Inject lateinit var prefsRepository: UserPrefsRepository
    @Inject lateinit var startupEntries: @JvmSuppressWildcards Set<StartupEntry>
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

    override fun onCreate() {
        super.onCreate()
        // Debug-only logging; stripped in release per docs/05 §1.
        if (BuildConfig.DEBUG) Timber.plant(Timber.DebugTree())
        NotificationChannels.create(this)
        appScope.launch {
            try {
                seedDataInitializer.seedIfEmpty()
                NotificationScheduler.schedule(this@FarmApplication)
                // Optional extensions register their own background work here;
                // without extensions there are no startup entries.
                startupEntries.forEach { entry -> runCatching { entry.onAppStart(this@FarmApplication) } }
                SyncScheduler.schedulePeriodic(
                    this@FarmApplication,
                    prefsRepository.prefs.first().hubWifiOnly
                )
            } catch (e: Exception) {
                Timber.e(e, "First-launch seed failed")
            }
        }
    }
}
