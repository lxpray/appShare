package com.appshare.service

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import com.appshare.App
import com.appshare.util.Notifier

/** 前台服务：保持进程存活，让局域网共享在后台也能被附近设备发现 */
class ShareService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Notifier.ensureChannels(this)
        val app = application as App
        app.engine.start()
        val notif = Notifier.serviceNotification(this)
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(Notifier.SERVICE_NOTIFICATION_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                startForeground(Notifier.SERVICE_NOTIFICATION_ID, notif)
            }
        } catch (_: Exception) {
            try {
                startForeground(Notifier.SERVICE_NOTIFICATION_ID, notif)
            } catch (_: Exception) {
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        super.onDestroy()
        try {
            (application as App).engine.stop()
        } catch (_: Exception) {
        }
    }
}
