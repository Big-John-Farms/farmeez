package com.farmos.mobile.data.notification

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.farmos.mobile.R
import com.farmos.mobile.data.local.dao.EquipmentDetailsDao
import com.farmos.mobile.data.local.dao.InventoryDetailsDao
import com.farmos.mobile.data.local.dao.TaskDao
import com.farmos.mobile.data.local.entity.NotificationType
import com.farmos.mobile.data.prefs.UserPrefsRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import timber.log.Timber

// docs/02 §12 — 08:00 daily digest: ONE status-bar notification with today's numbers.
// build63 — the digest ALSO writes an in-app row (owner QA: "nothing ever appears in
// Notifications" — the daily summary now always shows there, not just the status bar).
@HiltWorker
class MorningSummaryWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val taskDao: TaskDao,
    private val equipmentDetailsDao: EquipmentDetailsDao,
    private val inventoryDetailsDao: InventoryDetailsDao,
    private val poster: NotificationPoster,
    private val prefsRepository: UserPrefsRepository
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        // docs/02 §12 (Step 24) — master notifications switch; skip the digest when off.
        if (!prefsRepository.prefs.first().notificationsEnabled) return Result.success()
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        val startOfDay = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
            .atStartOfDay(zone).toInstant().toEpochMilli()
        val endOfDay = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
            .plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val horizon = now + HORIZON_MS

        val todayCount = runCatching { taskDao.getToday(startOfDay, endOfDay).first().size }
            .getOrDefault(0)
        val overdueCount = runCatching { taskDao.getOverdue(now).first().size }.getOrDefault(0)
        val lowStockCount = runCatching { inventoryDetailsDao.getLowStockAssets().first().size }
            .getOrDefault(0)
        val maintCount = runCatching { equipmentDetailsDao.getMaintenanceDue(horizon).first().size }
            .getOrDefault(0)

        if (todayCount + overdueCount + lowStockCount + maintCount == 0) return Result.success()

        // build63 — post() writes the in-app row AND fires the status bar (was notifyStatusBar
        // only, so the digest never reached the Notifications screen).
        poster.post(
            type = NotificationType.TASK_DUE,
            title = applicationContext.getString(R.string.notif_summary_title),
            body = applicationContext.getString(
                R.string.notif_summary_body,
                todayCount, overdueCount, lowStockCount, maintCount
            )
        )
        Timber.d("Morning summary posted: %d today, %d overdue, %d low, %d maintenance",
            todayCount, overdueCount, lowStockCount, maintCount)
        return Result.success()
    }

    private companion object {
        const val HORIZON_MS = 3L * 24 * 60 * 60 * 1000
    }
}
