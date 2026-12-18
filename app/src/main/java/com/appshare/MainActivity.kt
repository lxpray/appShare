package com.appshare

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import com.appshare.service.ShareService
import com.appshare.ui.AppRoot
import com.appshare.ui.AppShareTheme
import com.appshare.util.queryDisplayName

class MainActivity : ComponentActivity() {
    private val notifPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        I18n.refresh(resources.configuration.locales[0])
        enableEdgeToEdge()
        startShareService()
        handleSystemShareIntent(intent)
        handleShortcutIntent(intent)
        setContent {
            val app = application as App
            val mode by app.themeMode.collectAsState()
            val dark = when (mode) {
                1 -> false
                2 -> true
                else -> isSystemInDarkTheme()
            }
            AppShareTheme(dark = dark) {
                AppRoot()
            }
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleSystemShareIntent(intent)
        handleShortcutIntent(intent)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        I18n.refresh(resources.configuration.locales[0])
    }

    override fun onResume() {
        super.onResume()
        App.foreground = true
        (application as App).bumpResume()
    }

    override fun onPause() {
        super.onPause()
        App.foreground = false
    }

    /** 桌面快捷方式入口：读取 extra 并通知界面执行对应动作 */
    private fun handleShortcutIntent(intent: Intent?) {
        if (intent == null) return
        val type = intent.getStringExtra(EXTRA_SHORTCUT) ?: return
        intent.removeExtra(EXTRA_SHORTCUT)
        (application as App).fireShortcut(type)
    }

    /** 接收其他 App 通过系统分享菜单（ACTION_SEND / ACTION_SEND_MULTIPLE）传来的文件或文本 */
    private fun handleSystemShareIntent(intent: Intent?) {
        if (intent == null) return
        val action = intent.action
        if (action != Intent.ACTION_SEND && action != Intent.ACTION_SEND_MULTIPLE) return
        val uris: List<Uri> = if (action == Intent.ACTION_SEND) {
            streamUri(intent)?.let { listOf(it) } ?: emptyList()
        } else {
            streamUris(intent)
        }
        val text = intent.getStringExtra(Intent.EXTRA_TEXT)
        if (uris.isEmpty() && text.isNullOrBlank()) return
        val names = uris.map { queryDisplayName(this, it)?.takeIf { n -> n.isNotBlank() } ?: I18n.t("文件") }
        (application as App).engine.queueSystemShare(uris, names, text)
    }

    @Suppress("DEPRECATION")
    private fun streamUri(intent: Intent): Uri? =
        if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }

    @Suppress("DEPRECATION")
    private fun streamUris(intent: Intent): List<Uri> =
        if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
        } else {
            intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
        }

    private fun startShareService() {
        try {
            ContextCompat.startForegroundService(this, Intent(this, ShareService::class.java))
        } catch (_: Exception) {
        }
    }

    companion object {
        const val EXTRA_SHORTCUT = "com.appshare.extra.SHORTCUT"
        const val SHORTCUT_SEND_TEXT = "send_text"
        const val SHORTCUT_OPEN_WEB = "open_web"
        const val SHORTCUT_WIFI_DIRECT = "wifi_direct"
    }
}
