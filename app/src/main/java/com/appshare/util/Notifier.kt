package com.appshare.util


import com.appshare.I18n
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
import com.appshare.model.FileTransferState
import com.appshare.model.SessionStatus
import com.appshare.model.SharePayload
import com.appshare.model.TransferDir
import com.appshare.model.TransferSession
import com.appshare.service.TransferActionReceiver

object Notifier {
    private const val CHANNEL_SERVICE = "share_service"
    private const val CHANNEL_GENERAL = "general"
    private const val CHANNEL_TRANSFER = "transfer"
    const val SERVICE_NOTIFICATION_ID = 1001
    private const val INCOMING_ID = 1002
    private const val TRANSFER_ID = 1003
    const val ACTION_CANCEL_ALL_TRANSFERS = "com.appshare.action.CANCEL_ALL_TRANSFERS"

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_SERVICE, I18n.t("局域网共享"), NotificationManager.IMPORTANCE_LOW).apply {
                    description = I18n.t("保持局域网共享服务运行")
                    setShowBadge(false)
                }
            )
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_GENERAL, I18n.t("共享与安装"), NotificationManager.IMPORTANCE_HIGH).apply {
                    description = I18n.t("收到共享请求、安装结果通知")
                }
            )
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_TRANSFER, I18n.t("传输进度"), NotificationManager.IMPORTANCE_LOW).apply {
                    description = I18n.t("文件传输进度与取消操作")
                    setShowBadge(false)
                    setSound(null, null)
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
            .setContentTitle(I18n.t("appShare 局域网共享运行中"))
            .setContentText(I18n.t("附近设备可以发现并向您共享应用与文件"))
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(pi)
            .build()
    }

    fun showIncoming(context: Context, payload: SharePayload, needPin: Boolean = false) {
        if (!canNotify(context)) return
        val title = if (payload.items.size == 1) {
            payload.items[0].label ?: payload.items[0].name
        } else {
            I18n.t("%s 个文件", payload.items.size)
        }
        val pi = PendingIntent.getActivity(
            context, 101,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(context, CHANNEL_GENERAL)
            .setSmallIcon(R.drawable.ic_stat_share)
            .setContentTitle(
                if (needPin) I18n.t("未知设备 %s 请求共享（需 PIN 验证）", payload.fromName)
                else I18n.t("%s 想向您共享", payload.fromName)
            )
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

    /** 根据进行中的传输会话刷新通知栏进度；无活动会话时移除通知 */
    fun updateTransferNotification(context: Context, sessions: List<TransferSession>) {
        if (!canNotify(context)) return
        val nm = NotificationManagerCompat.from(context)
        val active = sessions.filter {
            it.status == SessionStatus.WAITING || it.status == SessionStatus.TRANSFERRING
        }
        if (active.isEmpty()) {
            try {
                nm.cancel(TRANSFER_ID)
            } catch (_: Exception) {
            }
            return
        }
        var total = 0L
        var done = 0L
        var transferring = false
        active.forEach { s ->
            if (s.status == SessionStatus.TRANSFERRING) transferring = true
            s.files.forEach { f ->
                total += f.size.coerceAtLeast(0L)
                done += if (f.state == FileTransferState.DONE) f.size.coerceAtLeast(0L)
                else f.bytes.coerceIn(0L, maxOf(f.size, 0L))
                if (f.state == FileTransferState.TRANSFERRING) transferring = true
            }
        }
        val pct = if (total > 0) ((done * 100) / total).toInt().coerceIn(0, 100) else 0
        val single = active.singleOrNull()
        val title = when {
            single == null -> I18n.t("%s 个传输进行中", active.size)
            single.dir == TransferDir.OUTGOING -> I18n.t("正在发送给 %s", single.peerName)
            else -> I18n.t("正在接收来自 %s 的文件", single.peerName)
        }
        val text = when {
            single == null -> I18n.t("已完成 %s%% · %s / %s", pct, formatSize(done), formatSize(total))
            single.status == SessionStatus.WAITING -> I18n.t("%s · 等待对方确认…", single.title)
            else -> buildString {
                append(single.title)
                if (single.files.size > 1) {
                    append(" · ${single.files.count { it.state == FileTransferState.DONE }}/${single.files.size}")
                }
                append(" · $pct%")
                if (total > 0) append(" · ${formatSize(done)} / ${formatSize(total)}")
            }
        }
        val pi = PendingIntent.getActivity(
            context, 102,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val cancelPi = PendingIntent.getBroadcast(
            context, 103,
            Intent(context, TransferActionReceiver::class.java).setAction(ACTION_CANCEL_ALL_TRANSFERS),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = NotificationCompat.Builder(context, CHANNEL_TRANSFER)
            .setSmallIcon(R.drawable.ic_stat_share)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(pi)
            .addAction(0, I18n.t("全部取消"), cancelPi)
        if (total > 0 && transferring) {
            builder.setProgress(100, pct, false)
        } else {
            builder.setProgress(0, 0, true)
        }
        try {
            nm.notify(TRANSFER_ID, builder.build())
        } catch (_: Exception) {
        }
    }
}
