package com.sniperoftdm.emberfrost.storage.darkroom

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat

/**
 * Builds the ForegroundService notification channel and live stage progress notification
 * for the isolated :darkroom process (R5 relies on Android ForegroundService first).
 */
object DarkroomNotificationHelper {

    const val CHANNEL_ID = "emberfrost_darkroom_queue"
    const val NOTIFICATION_ID = 4102

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val existing = manager.getNotificationChannel(CHANNEL_ID)
        if (existing == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "EmberFrost Darkroom Processing",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Offline HDR rendering and scene processing queue"
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }
    }

    fun buildNotification(context: Context, title: String, detail: String): Notification {
        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(detail)
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }
}
