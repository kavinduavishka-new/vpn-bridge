package com.vpnbridge.android.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat

object BridgeNotification {
    const val CHANNEL_ID = "vpnbridge_active"
    const val HOTSPOT_NOTIFICATION_ID = 1001
    const val V2RAY_NOTIFICATION_ID = 1002

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                "VpnBridge Active Tunnel",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows when VpnBridge hotspot proxy or V2Ray tunnel is active"
            }
            nm.createNotificationChannel(channel)
        }
    }

    fun build(context: Context, title: String, text: String): Notification {
        ensureChannel(context)
        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_upload_done)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }
}
