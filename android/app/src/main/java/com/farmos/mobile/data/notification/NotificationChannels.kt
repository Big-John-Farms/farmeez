package com.farmos.mobile.data.notification

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import com.farmos.mobile.R

// docs/02 §12 — single alert channel for every WorkManager-driven notification (Step 20).
object NotificationChannels {
    const val ALERTS_ID = "farm_alerts"

    fun create(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            ALERTS_ID,
            context.getString(R.string.notif_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = context.getString(R.string.notif_channel_desc)
        }
        manager.createNotificationChannel(channel)
    }
}
