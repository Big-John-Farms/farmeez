package com.farmos.mobile.data.backup

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import timber.log.Timber

// A2.7 (G31) — the weekly folder backup. Scheduled every 7 days with KEEP (NotificationScheduler);
// it writes a file only when the newest one in the farmer's folder is a week old, so a re-run or a
// restored phone never stacks files. A missing folder is not a retry: the 7-day reminder in
// NotificationCheckWorker tells the farmer instead.
@HiltWorker
class BackupFolderWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val repository: PhoneBackupRepository
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val result = repository.weeklyBackupIfDue()
        return when {
            result.isSuccess -> Result.success()
            (result.exceptionOrNull() as? PhoneBackupException)?.problem == PhoneBackupProblem.FOLDER_GONE ->
                Result.success()
            else -> {
                Timber.w(result.exceptionOrNull(), "weekly folder backup failed — retrying")
                Result.retry()
            }
        }
    }

    companion object {
        const val WORK_NAME = "weekly_folder_backup"
    }
}
