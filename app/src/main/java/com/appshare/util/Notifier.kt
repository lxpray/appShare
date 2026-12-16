package com.appshare.util

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.appshare.MainActivity
import com.appshare.R
import com.appshare.model.SharePayload

object Notifier {
    private const val CHANNEL_SERVICE = "share_service"
    private const val CHANNEL_GENERAL = "general"
    const val SERVICE_NOTIFICATION_ID = 1001
    private const val INCOMING_ID = 1002

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_SERVICE, "局域网共享", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "保持局域网共享服务运行"
                    setShowBadge(false)
                }
            )
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_GENERAL, "共享与安装", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "收到共享请求、安装结果通知"
                }
            )
        }
    }

    private fun canNotify(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun serviceNotification(context: Context): Notification {
        val pi = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(context, CHANNEL_SERVICE)
            .setSmallIcon(R.drawable.ic_stat_share)
            .setContentTitle("appShare 局域网共享运行中")
            .setContentText("附近设备可以发现并向您共享应用与文件")
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(pi)
            .build()
    }

    fun showIncoming(context: Context, payload: SharePayload) {
        if (!canNotify(context)) return
        val title = if (payload.items.size == 1) {
            payload.items[0].label ?: payload.items[0].name
        } else {
            "${payload.items.size} 个文件"
        }
        val pi = PendingIntent.getActivity(
            context, 101,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(context, CHANNEL_GENERAL)
            .setSmallIcon(R.drawable.ic_stat_share)
            .setContentTitle("${payload.fromName} 想向您共享")
            .setContentText(title)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(INCOMING_ID, n)
        } catch (_: Exception) {
        }
    }

    fun cancelIncoming(context: Context) {
        try {
            NotificationManagerCompat.from(context).cancel(INCOMING_ID)
        } catch (_: Exception) {
        }
    }
}
