package com.farmos.mobile.data.backup

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import timber.log.Timber

// docs/02 §16 — daily silent local backup. Runs the same createBackup() the manual button
// triggers; on success writes farm_prefs.last_backup_timestamp, which silences the Step 20
// Backup Reminder (see NotificationCheckWorker.checkBackupReminder). Retry on failure so a
// transient IO hiccup gets another chance at the next backoff window.
@HiltWorker
class BackupWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val repository: BackupRepository
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result =
        if (repository.createBackup().isSuccess) {
            Result.success()
        } else {
            Timber.w("daily backup failed — scheduling retry")
            Result.retry()
        }

    companion object {
        const val WORK_NAME = "daily_backup"
    }
}
