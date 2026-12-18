package com.appshare.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.appshare.App
import com.appshare.util.Notifier

/** 传输通知栏「全部取消」按钮：中断当前所有进行中的传输会话 */
class TransferActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Notifier.ACTION_CANCEL_ALL_TRANSFERS) return
        val app = context.applicationContext as? App ?: return
        app.engine.cancelAllActiveSessions()
    }
}
