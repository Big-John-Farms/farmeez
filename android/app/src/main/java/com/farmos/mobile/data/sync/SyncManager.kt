package com.farmos.mobile.data.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.hilt.work.HiltWorker
import app.farmeez.sync.SyncBackend
import app.farmeez.sync.SyncEngine
import app.farmeez.sync.SyncStatus
import com.farmos.mobile.data.SeedDataInitializer
import com.farmos.mobile.data.local.FarmDatabase
import com.farmos.mobile.extension.SyncPreflightEntry
import com.farmos.mobile.extension.SyncRowHandler
import com.farmos.mobile.data.media.PhotoStorageManager
import com.farmos.mobile.data.prefs.UserPrefsRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@Singleton
class SyncManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: FarmDatabase,
    private val pairingRepository: PairingRepository,
    private val photoStorage: PhotoStorageManager,
    private val prefsRepository: UserPrefsRepository,
    private val rowHandlers: @JvmSuppressWildcards Set<SyncRowHandler>,
    private val preflightEntries: @JvmSuppressWildcards Set<SyncPreflightEntry>
) {
    private val mutex = Mutex()

    /** Runs the engine once; concurrent callers return after the current run. */
    suspend fun runNow(backend: SyncBackend = buildBackend()): SyncStatus = mutex.withLock {
        SeedDataInitializer.renameLegacySeedIds(database)
        SyncEngine(backend).run()
    }

    /** Production backend: Room plus the DI-wired row handlers and preflight entries. */
    internal fun buildBackend(): SyncBackend = RoomSyncBackend(
        database = database,
        pairingRepository = pairingRepository,
        photoStorage = photoStorage,
        prefsRepository = prefsRepository,
        context = context,
        rowHandlers = rowHandlers,
        preflightEntries = preflightEntries
    )
}

@Singleton
class WorkManagerSyncEnqueuer @Inject constructor(
    @ApplicationContext private val context: Context
) : SyncEnqueuer {
    override fun enqueueNow() {
        SyncScheduler.syncNow(context, immediate = false)
    }
}

object SyncScheduler {
    const val PERIODIC_WORK = "farmeez-sync-periodic"
    const val NOW_WORK = "farmeez-sync-now"

    fun schedulePeriodic(context: Context, wifiOnly: Boolean) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .build()
        val request = PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            PERIODIC_WORK,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }

    fun syncNow(context: Context, immediate: Boolean = false) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(constraints)
            .setInitialDelay(if (immediate) 0L else 5L, TimeUnit.SECONDS)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(NOW_WORK, ExistingWorkPolicy.REPLACE, request)
    }
}

@HiltWorker
class SyncWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val syncManager: SyncManager
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        syncManager.runNow()
        return Result.success()
    }
}
