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

/** 快捷设置磁贴：一键开启 / 关闭 appShare 局域网共享服务 */
class ShareTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        updateTile()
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
            try {
                ContextCompat.startForegroundService(this, Intent(this, ShareService::class.java))
            } catch (_: Exception) {
                app.engine.start()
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
            tile.subtitle = I18n.t(if (running) I18n.t("局域网共享已开启") else I18n.t("局域网共享已关闭"))
        }
        tile.updateTile()
    }
}
