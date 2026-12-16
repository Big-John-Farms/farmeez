package app.farmeez.go

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import app.farmeez.go.data.SeedDataInitializer
import app.farmeez.go.data.notification.NotificationChannels
import app.farmeez.go.data.notification.NotificationScheduler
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
            } catch (e: Exception) {
                Timber.e(e, "First-launch seed failed")
            }
        }
    }
}
