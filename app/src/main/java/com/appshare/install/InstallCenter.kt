package com.appshare.install

import com.appshare.App
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class InstallResult(val success: Boolean, val message: String)

sealed interface InstallUi {
    data object Idle : InstallUi
    data class Busy(val phase: String, val name: String) : InstallUi
    data class Done(val success: Boolean, val name: String, val message: String) : InstallUi
}

/** 检测到安装包内带 OBB 数据时，向用户询问处理方式 */
enum class ObbChoice { WITH_OBB, APK_ONLY, CANCEL }

data class ObbFileInfo(val name: String, val size: Long)

data class ObbPrompt(
    val fileName: String,
    val appLabel: String?,
    val packages: List<String>,
    val files: List<ObbFileInfo>,
    val totalBytes: Long
)

/** 安装会话结果的中转站：ApkInstaller 挂起等待，InstallResultReceiver 收到广播后回填 */
object InstallCenter {
    private val waiters = ConcurrentHashMap<String, CompletableDeferred<Triple<Int, String?, Boolean>>>()
    private val _ui = MutableStateFlow<InstallUi>(InstallUi.Idle)
    val ui: StateFlow<InstallUi> = _ui

    private val _obbPrompt = MutableStateFlow<ObbPrompt?>(null)
    val obbPrompt: StateFlow<ObbPrompt?> = _obbPrompt
    private var obbDeferred: CompletableDeferred<ObbChoice>? = null
    private val obbMutex = Mutex()

    fun newTag(): String = UUID.randomUUID().toString().replace("-", "").take(10)

    fun register(tag: String): CompletableDeferred<Triple<Int, String?, Boolean>> {
        val d = CompletableDeferred<Triple<Int, String?, Boolean>>()
        waiters[tag] = d
        return d
    }

    fun remove(tag: String) {
        waiters.remove(tag)
    }

    fun onPendingUserAction(tag: String) {
        // 系统安装确认界面已弹出，继续等待最终结果
    }

    fun onResult(tag: String, status: Int, message: String?) {
        waiters.remove(tag)?.complete(Triple(status, message, false))
    }

    fun setUi(ui: InstallUi) {
        _ui.value = ui
    }

    /**
     * 弹窗询问 OBB 处理方式并等待用户选择。
     * 应用不在前台（后台自动接收）时无法弹窗，直接按「仅安装 APK」处理，避免流程卡死。
     */
    suspend fun askObb(prompt: ObbPrompt, timeoutMs: Long = 5 * 60 * 1000L): ObbChoice = obbMutex.withLock {
        if (!App.foreground) return@withLock ObbChoice.APK_ONLY
        val d = CompletableDeferred<ObbChoice>()
        obbDeferred = d
        _obbPrompt.value = prompt
        try {
            withTimeoutOrNull(timeoutMs) { d.await() } ?: ObbChoice.APK_ONLY
        } finally {
            _obbPrompt.value = null
            if (obbDeferred === d) obbDeferred = null
        }
    }

    /** UI 选择回调 */
    fun answerObb(choice: ObbChoice) {
        _obbPrompt.value = null
        obbDeferred?.complete(choice)
    }
}
