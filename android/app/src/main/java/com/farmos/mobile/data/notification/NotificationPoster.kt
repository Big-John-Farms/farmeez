package com.farmos.mobile.data.notification

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.farmos.mobile.MainActivity
import com.farmos.mobile.R
import com.farmos.mobile.data.local.dao.NotificationDao
import com.farmos.mobile.data.local.entity.NotificationEntity
import com.farmos.mobile.data.local.entity.NotificationType
import com.farmos.mobile.ui.navigation.NAV_NOTIFICATIONS
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton
import timber.log.Timber

// docs/02 §12 — single posting path for status-bar + in-app rows. Per-day dedup on
// (type + related entity) so the 15-minute periodic check never spams the farmer.
@Singleton
class NotificationPoster @Inject constructor(
    @ApplicationContext private val context: Context,
    private val notificationDao: NotificationDao
) {
    // Distinct from the launcher's app-icon PendingIntent (requestCode 0): a shared
    // requestCode can make the shade tap resolve to the launcher intent, dropping the
    // deep-link extra (E2E #4b, 2026-08-13).
    private companion object {
        const val REQUEST_CODE_DEEP_LINK = 0x464D53 // "FMS"
    }
    suspend fun post(
        type: NotificationType,
        title: String,
        body: String,
        relatedAssetId: String? = null,
        relatedTaskId: String? = null
    ) {
        val startOfToday = Instant.ofEpochMilli(System.currentTimeMillis())
            .atZone(ZoneId.systemDefault()).toLocalDate()
            .atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val inserted = notificationDao.insertIfNotPostedToday(
            NotificationEntity(
                title = title,
                body = body,
                type = type,
                relatedAssetId = relatedAssetId,
                relatedTaskId = relatedTaskId
            ),
            startOfToday
        )
        if (!inserted) {
            Timber.d("Skipped %s (%s) — already posted today", type, relatedAssetId ?: relatedTaskId)
            return
        }
        notifyStatusBar(type, title, body, relatedAssetId, relatedTaskId)
    }

    // Public so MorningSummaryWorker can reuse the same status-bar styling without a DB row.
    fun notifyStatusBar(
        type: NotificationType,
        title: String,
        body: String,
        relatedAssetId: String? = null,
        relatedTaskId: String? = null,
        notificationId: Int? = null
    ) {
        val stableId = notificationId
            ?: type.ordinal * 1000 + (relatedAssetId ?: relatedTaskId ?: "").hashCode()
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(MainActivity.EXTRA_DEEP_LINK_TAB, NAV_NOTIFICATIONS)
        val pendingIntent = PendingIntent.getActivity(
            context, REQUEST_CODE_DEEP_LINK, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, NotificationChannels.ALERTS_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(stableId, notification)
        } catch (e: SecurityException) {
            Timber.e(e, "POST_NOTIFICATIONS not granted")
        }
    }
}
