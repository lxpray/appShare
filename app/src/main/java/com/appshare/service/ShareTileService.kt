package com.appshare.service

import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.core.content.ContextCompat
import com.appshare.App
import com.appshare.I18n
import com.appshare.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** 快捷设置磁贴：一键开启 / 关闭 appShare 局域网共享服务 */
class ShareTileService : TileService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var runningJob: Job? = null

    override fun onStartListening() {
        super.onStartListening()
        updateTile()
        runningJob?.cancel()
        runningJob = scope.launch {
            (application as App).engine.running.collect { updateTile() }
        }
    }

    override fun onStopListening() {
        super.onStopListening()
        runningJob?.cancel()
        runningJob = null
    }

    override fun onDestroy() {
        super.onDestroy()
        scope.cancel()
    }

    override fun onClick() {
        super.onClick()
        val app = application as App
        if (app.engine.running.value) {
            app.engine.stop()
            try {
                stopService(Intent(this, ShareService::class.java))
            } catch (_: Exception) {
            }
        } else {
            // 同步启动引擎，保证磁贴状态立即刷新；前台服务负责保活与通知
            try {
                app.engine.start()
            } catch (_: Exception) {
            }
            try {
                ContextCompat.startForegroundService(this, Intent(this, ShareService::class.java))
            } catch (_: Exception) {
            }
        }
        updateTile()
    }

    private fun updateTile() {
        val tile = qsTile ?: return
        val running = (application as App).engine.running.value
        tile.state = if (running) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = I18n.t("appShare 互传")
        try {
            tile.icon = Icon.createWithResource(this, R.drawable.ic_tile_appshare)
        } catch (_: Exception) {
        }
        if (Build.VERSION.SDK_INT >= 29) {
            tile.subtitle = if (running) I18n.t("局域网共享已开启") else I18n.t("局域网共享已关闭")
        }
        tile.updateTile()
    }
}
