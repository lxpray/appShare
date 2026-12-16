package com.appshare

import android.app.Application
import com.appshare.share.LanShareEngine
import com.appshare.util.Notifier
import kotlinx.coroutines.flow.MutableStateFlow

class App : Application() {
    lateinit var prefs: Prefs
        private set
    lateinit var engine: LanShareEngine
        private set

    /** Activity onResume 计数：用于返回应用时刷新权限状态并继续挂起的安装 */
    val resumeTick = MutableStateFlow(0)

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        Notifier.ensureChannels(this)
        engine = LanShareEngine(this, prefs)
        engine.start()
    }

    fun bumpResume() {
        resumeTick.value = resumeTick.value + 1
    }

    companion object {
        /** 前台可见标记：后台自动接收时无法弹 OBB 选择框，据此降级 */
        @Volatile
        var foreground: Boolean = false
    }
}
