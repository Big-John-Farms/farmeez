package app.farmeez.go.data.notification

import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import app.farmeez.go.data.backup.BackupWorker
import java.time.Duration
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit

// docs/02 §12 — idempotent WorkManager wiring, called on every app start. KEEP policies mean
// re-launching the app never stacks duplicate periodic chains.
object NotificationScheduler {
    private const val CHECK_WORK = "notification_check"
    private const val SUMMARY_WORK = "morning_summary"
    private const val CHECK_INITIAL_WORK = "notification_check_initial"

    fun schedule(context: Context) {
        val workManager = WorkManager.getInstance(context)

        workManager.enqueueUniquePeriodicWork(
            CHECK_WORK,
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<NotificationCheckWorker>(15, TimeUnit.MINUTES)
                // Defer the periodic chain's first fire so it never runs in parallel with the
                // one-time initial check below (they'd race the per-day dedup on launch).
                .setInitialDelay(15, TimeUnit.MINUTES)
                .build()
        )

        workManager.enqueueUniquePeriodicWork(
            SUMMARY_WORK,
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<MorningSummaryWorker>(1, TimeUnit.DAYS)
                .setInitialDelay(msUntilNext8am(), TimeUnit.MILLISECONDS)
                .build()
        )

        // docs/02 §16 — daily silent local backup (Step 22). Initial delay 6h so a fresh
        // install gets its first auto-backup the same day; the worker writes
        // last_backup_timestamp, which the Step 20 Backup Reminder reads (dedup chain closes).
        workManager.enqueueUniquePeriodicWork(
            BackupWorker.WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<BackupWorker>(1, TimeUnit.DAYS)
                .setInitialDelay(6, TimeUnit.HOURS)
                .build()
        )

        // Full check once shortly after first launch (also the emulator-verifiable path).
        workManager.enqueueUniqueWork(
            CHECK_INITIAL_WORK,
            ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<NotificationCheckWorker>().build()
        )
    }

    private fun msUntilNext8am(): Long {
        val zone = ZoneId.systemDefault()
        val now = LocalDateTime.now(zone)
        var next = now.toLocalDate().atTime(LocalTime.of(8, 0))
        if (!next.isAfter(now)) next = next.plusDays(1)
        return Duration.between(now, next).toMillis().coerceAtLeast(0L)
    }
}
