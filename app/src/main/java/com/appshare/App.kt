package com.appshare

import android.app.Application
import com.appshare.share.LanShareEngine
import com.appshare.util.Notifier
import kotlinx.coroutines.flow.MutableStateFlow

/** 桌面快捷方式/外部入口触发的一次性动作 */
data class ShortcutEvent(val id: Long, val type: String)

class App : Application() {
    lateinit var prefs: Prefs
        private set
    lateinit var engine: LanShareEngine
        private set

    /** Activity onResume 计数：用于返回应用时刷新权限状态并继续挂起的安装 */
    val resumeTick = MutableStateFlow(0)

    /** 外观模式（0 跟随系统 1 浅色 2 深色），切换时界面实时生效 */
    val themeMode = MutableStateFlow(0)

    /** 快捷方式事件（发送文本 / 电脑收件箱 / WLAN 直连） */
    val shortcut = MutableStateFlow<ShortcutEvent?>(null)
    private var shortcutSeq = 0L

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        themeMode.value = prefs.themeMode
        Notifier.ensureChannels(this)
        engine = LanShareEngine(this, prefs)
        // 引擎由 ShareService 启动（前台服务）；快捷设置磁贴关闭后进程复活也不会被意外重新开启
    }

    fun bumpResume() {
        resumeTick.value = resumeTick.value + 1
    }

    fun setThemeMode(mode: Int) {
        prefs.themeMode = mode
        themeMode.value = mode
    }

    fun fireShortcut(type: String) {
        shortcut.value = ShortcutEvent(++shortcutSeq, type)
    }

    fun clearShortcut() {
        shortcut.value = null
    }

    companion object {
        /** 前台可见标记：后台自动接收时无法弹 OBB 选择框，据此降级 */
        @Volatile
        var foreground: Boolean = false
    }
}
