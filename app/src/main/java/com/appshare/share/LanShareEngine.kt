package com.appshare.share


import com.appshare.I18n
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.appshare.Prefs
import com.appshare.data.ApkExtractor
import com.appshare.data.AppFacts
import com.appshare.data.AppInspector
import com.appshare.data.ExtractedApp
import com.appshare.install.ApkInstaller
import com.appshare.install.InstallCenter
import com.appshare.install.InstallUi
import com.appshare.model.APP_PROTO_VERSION
import com.appshare.model.DEFAULT_HTTP_PORT
import com.appshare.model.FileTransferState
import com.appshare.model.IncomingPrompt
import com.appshare.model.OutgoingRequest
import com.appshare.model.OutgoingStatus
import com.appshare.model.Peer
import com.appshare.model.PinPrompt
import com.appshare.model.Protocol
import com.appshare.model.SessionFile
import com.appshare.model.SessionStatus
import com.appshare.model.ShareBox
import com.appshare.model.ShareBoxFile
import com.appshare.model.ShareItem
import com.appshare.model.SharePayload
import com.appshare.model.SharedFile
import com.appshare.model.TransferDir
import com.appshare.model.TransferItem
import com.appshare.model.TransferSession
import com.appshare.model.TransferStatus
import com.appshare.model.TrustedDevice
import com.appshare.net.DiscoveryService
import com.appshare.net.DownloadCancelledException
import com.appshare.net.HttpFileServer
import com.appshare.net.HttpRequest
import com.appshare.net.HttpResponse
import com.appshare.net.ShareClient
import com.appshare.net.ShareOutcome
import com.appshare.util.DeviceCaps
import com.appshare.util.Notifier
import com.appshare.util.TransferCrypto
import com.appshare.util.queryDisplayName
import com.appshare.util.sanitizeFileName
import com.appshare.util.textPreview
import com.appshare.util.guessMime
import com.appshare.web.WebInbox
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStream
import java.io.File
import java.net.URLDecoder
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/** 从系统分享菜单（ACTION_SEND / ACTION_SEND_MULTIPLE）进入 appShare 的待发送内容 */
data class SystemShareRequest(
    val id: Long,
    val uris: List<Uri>,
    val names: List<String>,
    val text: String?,
    val title: String
)

/**
 * 局域网共享引擎：
 * - UDP 发现附近设备
 * - HTTP 文件服务（/api/ping /api/shared /api/share /api/file/{token}）
 * - 共享文件注册表（通用文件共享模块）
 * - 一键共享：提取应用 → 注册临时文件 → 并发向多台设备发起请求
 * - 接收：下载 → 保存到下载目录 → 应用自动安装
 */
class LanShareEngine(private val context: Context, private val prefs: Prefs) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val selfId: String get() = prefs.deviceId
    val selfName: String get() = prefs.deviceName
    val selfModel: String = Build.MODEL ?: "Android"

    @Volatile
    var serverPort: Int = -1
        private set

    private val discovery = DiscoveryService(
        selfId, { selfName }, selfModel, { serverPort }, { DeviceCaps.snapshot(context) },
        selfPub = { prefs.publicKeyBase64() }
    )
    val peers: StateFlow<List<Peer>> = discovery.peers

    // ---------------- 免路由器直连：WLAN 直连（Wi-Fi Direct） ----------------
    private val p2pHosts: MutableSet<String> =
        java.util.Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())
    val wifiDirect = com.appshare.net.WifiDirectManager(
        context.applicationContext,
        onConnected = { isOwner, ownerAddress -> onP2pConnected(isOwner, ownerAddress) },
        onDisconnected = { onP2pDisconnected() }
    )
    val p2pState: StateFlow<com.appshare.net.P2pState> = wifiDirect.state

    private var server: HttpFileServer? = null
    private val started = AtomicBoolean(false)
    private var multicastLock: android.net.wifi.WifiManager.MulticastLock? = null

    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running


    private data class FileEntry(
        val token: String,
        val file: File,
        val name: String,
        val size: Long,
        val kind: String,
        val label: String?,
        val packageName: String?,
        val versionName: String?,
        val persistent: Boolean
    )

    private val registry = ConcurrentHashMap<String, FileEntry>()

    private val sharedDir = File(context.filesDir, "shared").apply { mkdirs() }
    private val boxDir = File(context.filesDir, "boxes").apply { mkdirs() }
    private val boxesFile = File(context.filesDir, "boxes.json")
    private val boxLock = Any()
    private val _boxes = MutableStateFlow<List<ShareBox>>(emptyList())
    val boxes: StateFlow<List<ShareBox>> = _boxes
    private val receivedDir = File(context.cacheDir, "received").apply { mkdirs() }
    private val outgoingDir = File(context.cacheDir, "outgoing").apply { mkdirs() }
    private val exportDir: File by lazy {
        context.getExternalFilesDir("extracted") ?: File(context.filesDir, "extracted").apply { mkdirs() }
    }

    private val _shared = MutableStateFlow<List<SharedFile>>(emptyList())
    val shared: StateFlow<List<SharedFile>> = _shared

    private val _incoming = MutableStateFlow<IncomingPrompt?>(null)
    val incoming: StateFlow<IncomingPrompt?> = _incoming
    private val decisions = ConcurrentHashMap<String, CompletableDeferred<Boolean>>()

    // ---------------- 接收安全：动态 PIN + 信任设备 ----------------

    private val _autoDeleteAfterInstall = MutableStateFlow(prefs.autoDeleteAfterInstall)
    val autoDeleteAfterInstall: StateFlow<Boolean> = _autoDeleteAfterInstall

    fun setAutoDeleteAfterInstall(enabled: Boolean) {
        prefs.autoDeleteAfterInstall = enabled
        _autoDeleteAfterInstall.value = enabled
    }

    private val _trusted = MutableStateFlow(prefs.loadTrusted())
    val trustedDevices: StateFlow<List<TrustedDevice>> = _trusted

    private val _pinPrompt = MutableStateFlow<PinPrompt?>(null)
    val pinPrompt: StateFlow<PinPrompt?> = _pinPrompt
    private val pinMutex = Mutex()
    @Volatile
    private var pinDeferred: CompletableDeferred<String?>? = null

    private class PinChallenge(
        val payload: SharePayload,
        val pin: String,
        var attempts: Int = 0,
        val createdAt: Long = System.currentTimeMillis(),
        var job: Job? = null
    )

    private val pinChallenges = ConcurrentHashMap<String, PinChallenge>()
    private val recentlyDeclined = ConcurrentHashMap<String, Long>()

    private fun addTrustedDevice(d: TrustedDevice) {
        val list = _trusted.value.filterNot { it.id == d.id } + d
        prefs.saveTrusted(list)
        _trusted.value = list
    }

    fun removeTrustedDevice(id: String) {
        val list = _trusted.value.filterNot { it.id == id }
        prefs.saveTrusted(list)
        _trusted.value = list
        _events.tryEmit(I18n.t("已移除信任设备"))
    }

    private fun challengeKey(p: SharePayload): String = p.fromId.ifBlank { p.fromHost }

    private fun clearChallenge(key: String) {
        pinChallenges.remove(key)?.job?.cancel()
    }

    private fun clearChallengesFor(payload: SharePayload) {
        val key = challengeKey(payload)
        val ch = pinChallenges[key]
        if (ch != null && ch.payload.requestId == payload.requestId) clearChallenge(key)
    }

    private val _transfers = MutableStateFlow<List<TransferItem>>(emptyList())
    val transfers: StateFlow<List<TransferItem>> = _transfers

    private val _outgoing = MutableStateFlow<List<OutgoingRequest>>(emptyList())
    val outgoing: StateFlow<List<OutgoingRequest>> = _outgoing

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 32)
    val events: SharedFlow<String> = _events

    private val _systemShare = MutableStateFlow<SystemShareRequest?>(null)
    val systemShare: StateFlow<SystemShareRequest?> = _systemShare

    // ---------------- 传输会话（发送/接收双方的传输中卡片与取消） ----------------

    private class SessionRuntime {
        val cancelledTokens = ConcurrentHashMap<String, Boolean>()
        val cancelAll = AtomicBoolean(false)
        @Volatile
        var peerHost: String? = null
        @Volatile
        var peerPort: Int = 0

        /** 本次会话的文件传输加密密钥（null 表示明文） */
        @Volatile
        var key: ByteArray? = null

        fun isCancelled(token: String?): Boolean =
            cancelAll.get() || (token != null && cancelledTokens.containsKey(token))
    }

    /** 滑动平均传输速度（字节/秒） */
    private class SpeedMeter {
        private var lastTime = 0L
        private var lastBytes = 0L
        private var speed = 0.0

        fun update(bytes: Long): Long {
            val now = System.currentTimeMillis()
            if (lastTime == 0L) {
                lastTime = now
                lastBytes = bytes
                return 0L
            }
            val dt = now - lastTime
            if (dt < 100) return speed.toLong()
            val inst = ((bytes - lastBytes) * 1000.0 / dt).coerceAtLeast(0.0)
            speed = if (speed <= 0.0) inst else speed * 0.6 + inst * 0.4
            lastTime = now
            lastBytes = bytes
            return speed.toLong()
        }
    }

    private val speedMeters = ConcurrentHashMap<String, SpeedMeter>()

    private fun speedOf(key: String, bytes: Long): Long =
        speedMeters.getOrPut(key) { SpeedMeter() }.update(bytes)

    private fun clearSpeed(key: String) {
        speedMeters.remove(key)
    }

    private val runtimes = ConcurrentHashMap<String, SessionRuntime>()
    private val removalJobs = ConcurrentHashMap<String, Job>()
    private val lastProgressAt = ConcurrentHashMap<String, Long>()

    private val _sessions = MutableStateFlow<List<TransferSession>>(emptyList())
    val sessions: StateFlow<List<TransferSession>> = _sessions

    private var lastTransferNotifyAt = 0L

    init {
        scope.launch {
            while (true) {
                delay(15_000)
                pruneBoxes()
            }
        }
        scope.launch {
            _sessions.collect { list ->
                val active = list.any { it.status == SessionStatus.WAITING || it.status == SessionStatus.TRANSFERRING }
                val now = System.currentTimeMillis()
                if (active && now - lastTransferNotifyAt < 300) return@collect
                lastTransferNotifyAt = now
                try {
                    Notifier.updateTransferNotification(context, list)
                } catch (_: Exception) {
                }
            }
        }
    }

    /** 刷新附近设备：立即再广播一次 hello */
    fun refreshPeers(onDone: (() -> Unit)? = null) {
        discovery.refreshNow(onDone)
    }

    private fun progressThrottleOk(key: String): Boolean {
        val now = System.currentTimeMillis()
        val last = lastProgressAt[key] ?: 0L
        if (now - last < 120) return false
        lastProgressAt[key] = now
        return true
    }

    private fun addSession(session: TransferSession) {
        _sessions.update { list -> (listOf(session) + list).take(20) }
    }

    private fun updateSessionFile(
        sid: String,
        token: String,
        transform: (SessionFile) -> SessionFile
    ) {
        _sessions.update { list ->
            list.map { s ->
                if (s.id != sid) s else s.copy(
                    files = s.files.map { f -> if (f.token == token) transform(f) else f }
                )
            }
        }
    }

    private fun markSessionFile(sid: String, token: String, state: FileTransferState, bytes: Long? = null) {
        updateSessionFile(sid, token) { f ->
            if (f.terminal && state != FileTransferState.DONE) f
            else f.copy(
                state = state,
                bytes = when {
                    bytes != null -> bytes
                    state == FileTransferState.DONE -> f.size
                    else -> f.bytes
                },
                speedBps = if (state == FileTransferState.TRANSFERRING) f.speedBps else 0L
            )
        }
    }

    private fun settleSession(sid: String, cancelledAll: Boolean = false) {
        var finalStatus: SessionStatus? = null
        _sessions.update { list ->
            list.map { s ->
                if (s.id != sid) return@map s
                if (s.status == SessionStatus.WAITING) return@map s
                if (!s.files.all { it.terminal }) return@map s
                val st = when {
                    cancelledAll -> SessionStatus.CANCELLED
                    s.files.all { it.state == FileTransferState.CANCELLED } -> SessionStatus.CANCELLED
                    s.files.any { it.state == FileTransferState.DONE } -> SessionStatus.COMPLETED
                    else -> SessionStatus.FAILED
                }
                finalStatus = st
                s.copy(status = st)
            }
        }
        if (finalStatus != null) scheduleRemoveSession(sid)
    }

    private fun scheduleRemoveSession(sid: String, delayMs: Long = 2600) {
        removalJobs.remove(sid)?.cancel()
        removalJobs[sid] = scope.launch {
            delay(delayMs)
            _sessions.update { list -> list.filterNot { it.id == sid } }
            runtimes.remove(sid)
            removalJobs.remove(sid)
        }
    }

    /** 取消会话中的单个文件（发送端/接收端均可调用），并通知对端中断 */
    fun cancelSessionFile(sessionId: String, token: String) {
        val session = _sessions.value.firstOrNull { it.id == sessionId } ?: return
        val file = session.files.firstOrNull { it.token == token } ?: return
        if (file.state != FileTransferState.PENDING && file.state != FileTransferState.TRANSFERRING) return
        val runtime = runtimes.getOrPut(sessionId) { SessionRuntime() }
        runtime.cancelledTokens[token] = true
        markSessionFile(sessionId, token, FileTransferState.CANCELLED)
        _transfers.update { list ->
            list.map { t ->
                if (t.sessionId == sessionId && t.token == token &&
                    (t.status == TransferStatus.DOWNLOADING || t.status == TransferStatus.INSTALLING)
                ) t.copy(status = TransferStatus.CANCELLED, message = I18n.t("已取消")) else t
            }
        }
        val host = runtime.peerHost
        val port = runtime.peerPort
        if (!host.isNullOrBlank() && port > 0) {
            scope.launch(Dispatchers.IO) { ShareClient.cancel(host, port, sessionId, token = token, all = false) }
        }
        settleSession(sessionId)
    }

    /** 取消整个会话（全部文件），并通知对端中断 */
    fun cancelSessionAll(sessionId: String) {
        val session = _sessions.value.firstOrNull { it.id == sessionId } ?: return
        if (session.status == SessionStatus.COMPLETED || session.status == SessionStatus.CANCELLED ||
            session.status == SessionStatus.REJECTED || session.status == SessionStatus.FAILED
        ) return
        val runtime = runtimes.getOrPut(sessionId) { SessionRuntime() }
        runtime.cancelAll.set(true)
        _sessions.update { list ->
            list.map { s ->
                if (s.id != sessionId) s else s.copy(
                    status = SessionStatus.CANCELLED,
                    files = s.files.map { f ->
                        if (f.terminal) f else f.copy(state = FileTransferState.CANCELLED)
                    }
                )
            }
        }
        _transfers.update { list ->
            list.map { t ->
                if (t.sessionId == sessionId &&
                    (t.status == TransferStatus.DOWNLOADING || t.status == TransferStatus.INSTALLING)
                ) t.copy(status = TransferStatus.CANCELLED, message = I18n.t("已取消")) else t
            }
        }
        val host = runtime.peerHost
        val port = runtime.peerPort
        if (!host.isNullOrBlank() && port > 0) {
            scope.launch(Dispatchers.IO) { ShareClient.cancel(host, port, sessionId, all = true) }
        }
        scheduleRemoveSession(sessionId, 1800)
    }

    fun start() {
        if (started.getAndSet(true)) return
        acquireMulticastLock()
        cleanupOldFiles()
        registerExistingShared()
        loadBoxes()
        val srv = HttpFileServer { req -> route(req) }
        serverPort = srv.start(DEFAULT_HTTP_PORT)
        server = srv
        discovery.start()
        wifiDirect.register()
        _running.value = true
        requestTileUpdate()
    }

    /** 通知系统刷新快捷设置磁贴的显示状态 */
    private fun requestTileUpdate() {
        try {
            android.service.quicksettings.TileService.requestListeningState(
                context.applicationContext,
                android.content.ComponentName(context.applicationContext, com.appshare.service.ShareTileService::class.java)
            )
        } catch (_: Exception) {
        }
    }

    /** 停止局域网共享：关闭 HTTP 服务、UDP 发现与 WLAN 直连监听（快捷设置磁贴可一键启停） */
    fun stop() {
        if (!started.getAndSet(false)) return
        try {
            wifiDirect.disconnect()
            wifiDirect.unregister()
        } catch (_: Exception) {
        }
        try {
            discovery.stop()
        } catch (_: Exception) {
        }
        try {
            server?.stop()
        } catch (_: Exception) {
        }
        server = null
        serverPort = -1
        try {
            multicastLock?.release()
        } catch (_: Exception) {
        }
        multicastLock = null
        p2pHosts.clear()
        _running.value = false
        requestTileUpdate()
    }

    /** 取消当前所有进行中的传输会话（通知栏「全部取消」/ App 内统一取消） */
    fun cancelAllActiveSessions() {
        val active = _sessions.value.filter {
            it.status == SessionStatus.WAITING || it.status == SessionStatus.TRANSFERRING
        }
        active.forEach { cancelSessionAll(it.id) }
    }

    /** 部分路由/省电策略会过滤 UDP 广播包，持有 MulticastLock 提升发现成功率 */
    private fun acquireMulticastLock() {
        try {
            val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? android.net.wifi.WifiManager ?: return
            val lock = wifi.createMulticastLock("appshare-discovery").apply {
                setReferenceCounted(false)
                acquire()
            }
            multicastLock = lock
        } catch (_: Exception) {
        }
    }

    fun renameDevice(name: String) {
        prefs.deviceName = name.trim().ifEmpty { selfModel }
    }

    // ---------------- 共享文件（通用模块） ----------------

    fun addSharedUris(uris: List<Uri>) {
        scope.launch {
            val added = importSharedUris(uris)
            if (added.isNotEmpty()) _events.tryEmit(I18n.t("已添加 %s 个共享文件", added.size))
        }
    }

    /** 选择文件后立即共享给指定设备（来自「附近设备」行的发送文件） */
    fun addAndShareUris(uris: List<Uri>, peerIds: List<String>) {
        scope.launch {
            val files = importSharedUris(uris)
            if (files.isEmpty()) return@launch
            val items = files.map { ShareItem(it.token, it.name, it.size, "file") }
            val title = if (items.size == 1) items[0].name else I18n.t("%s 个文件", items.size)
            shareItems(items, title, peerIds)
        }
    }

    // ---------------- 系统分享入口（其他应用 → appShare） ----------------

    /** 记录其他 App 分享进来的文件/文本，等待用户在 App 里选择目标设备 */
    fun queueSystemShare(uris: List<Uri>, names: List<String>, text: String?) {
        val t = text?.trim()?.takeIf { it.isNotEmpty() }
        if (uris.isEmpty() && t == null) return
        val title = when {
            uris.size > 1 -> I18n.t("%s 个文件", uris.size)
            uris.size == 1 -> names.firstOrNull()?.takeIf { it.isNotBlank() } ?: I18n.t("文件")
            else -> I18n.t("文本")
        }
        _systemShare.value = SystemShareRequest(System.currentTimeMillis(), uris, names, t, title)
    }

    fun dismissSystemShare() {
        _systemShare.value = null
    }

    /** 把系统分享进来的文件/文本发送给选中的设备（文件会进入共享列表） */
    fun sendSystemShare(peerIds: List<String>) {
        val req = _systemShare.value ?: return
        _systemShare.value = null
        if (peerIds.isEmpty()) return
        scope.launch {
            val items = ArrayList<ShareItem>()
            if (req.uris.isNotEmpty()) {
                val shared = importSharedUris(req.uris)
                shared.forEach { items.add(ShareItem(it.token, it.name, it.size, "file")) }
            }
            val t = req.text
            if (!t.isNullOrBlank()) {
                items.add(newTextItem(t))
            }
            if (items.isEmpty()) {
                _events.tryEmit(I18n.t("没有可分享的内容"))
                return@launch
            }
            val title = if (items.size == 1) items[0].name else I18n.t("%s 个文件", items.size)
            shareItems(items, title, peerIds)
        }
    }

    // ---------------- 文本快速发送 ----------------

    private fun newTextItem(text: String): ShareItem {
        val t = text.trim()
        return ShareItem(
            token = UUID.randomUUID().toString(),
            name = textPreview(t, 40),
            size = t.toByteArray(Charsets.UTF_8).size.toLong(),
            kind = "text",
            label = null,
            text = t
        )
    }

    /** 直接发送一段文本给指定设备（对方同意后出现在「文件」页，可复制） */
    fun shareText(text: String, peerIds: List<String>) {
        val t = text.trim()
        if (t.isEmpty()) {
            _events.tryEmit(I18n.t("文本内容为空"))
            return
        }
        if (t.length > 20000) {
            _events.tryEmit(I18n.t("文本过长（最多 20000 字）"))
            return
        }
        val item = newTextItem(t)
        shareItems(listOf(item), textPreview(t, 24), peerIds)
    }

    private suspend fun importSharedUris(uris: List<Uri>): List<SharedFile> {
        val added = ArrayList<SharedFile>()
        for (uri in uris) {
            try {
                val rawName = queryDisplayName(context, uri) ?: "file_${System.currentTimeMillis()}"
                val dest = uniqueFile(sharedDir, sanitizeFileName(rawName))
                var ok = false
                context.contentResolver.openInputStream(uri)?.use { input ->
                    dest.outputStream().use { output -> input.copyTo(output) }
                    ok = true
                }
                if (ok && dest.length() > 0) {
                    val token = UUID.randomUUID().toString()
                    registry[token] = FileEntry(token, dest, dest.name, dest.length(), "file", null, null, null, persistent = true)
                    added.add(SharedFile(token, dest.name, dest.length(), dest.absolutePath))
                } else {
                    dest.delete()
                }
            } catch (_: Exception) {
            }
        }
        refreshShared()
        return added
    }

    fun removeShared(token: String) {
        val entry = registry.remove(token) ?: return
        if (entry.persistent) {
            try {
                entry.file.delete()
            } catch (_: Exception) {
            }
        }
        refreshShared()
    }

    private fun registerExistingShared() {
        try {
            sharedDir.listFiles()?.filter { it.isFile }?.forEach { f ->
                val token = UUID.randomUUID().toString()
                registry[token] = FileEntry(token, f, f.name, f.length(), "file", null, null, null, persistent = true)
            }
        } catch (_: Exception) {
        }
        refreshShared()
    }

    private fun refreshShared() {
        _shared.value = registry.values
            .filter { it.persistent && it.file.exists() }
            .map { SharedFile(it.token, it.name, it.size, it.file.absolutePath) }
            .sortedBy { it.name.lowercase() }
    }

    // ---------------- 独立分享箱与取件码 ----------------

    /** 用选中的文件创建分享箱；ttlMs 为有效期（0 表示永久），singleUse 为一次性取件 */
    fun createBoxFromUris(uris: List<Uri>, ttlMs: Long, singleUse: Boolean) {
        if (uris.isEmpty()) return
        scope.launch {
            val id = UUID.randomUUID().toString().substring(0, 8)
            val dir = File(boxDir, id).apply { mkdirs() }
            val files = ArrayList<ShareBoxFile>()
            for (uri in uris) {
                try {
                    val rawName = queryDisplayName(context, uri) ?: "file_${System.currentTimeMillis()}"
                    val dest = uniqueFile(dir, sanitizeFileName(rawName))
                    var ok = false
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        dest.outputStream().use { output -> input.copyTo(output) }
                        ok = true
                    }
                    if (ok && dest.length() > 0) {
                        val token = UUID.randomUUID().toString()
                        registry[token] = FileEntry(
                            token, dest, dest.name, dest.length(), "file", null, null, null, persistent = false
                        )
                        files.add(ShareBoxFile(token, dest.name, dest.length()))
                    } else {
                        dest.delete()
                    }
                } catch (_: Exception) {
                }
            }
            if (files.isEmpty()) {
                try {
                    dir.deleteRecursively()
                } catch (_: Exception) {
                }
                _events.tryEmit(I18n.t("没有可放入分享箱的文件"))
                return@launch
            }
            val now = System.currentTimeMillis()
            val title = if (files.size == 1) files[0].name else I18n.t("%s 个文件", files.size)
            var created: ShareBox? = null
            synchronized(boxLock) {
                removeExpiredLocked(now)
                var code: String
                val used = _boxes.value.map { it.code }.toSet()
                do {
                    code = (100000..999999).random().toString()
                } while (code in used)
                val box = ShareBox(
                    id = id,
                    code = code,
                    title = title,
                    createdAt = now,
                    expiresAt = if (ttlMs > 0) now + ttlMs else 0L,
                    singleUse = singleUse,
                    files = files
                )
                created = box
                _boxes.value = listOf(box) + _boxes.value
                saveBoxesLocked()
            }
            _events.tryEmit(I18n.t("分享箱已创建，取件码 %s", created!!.code.chunked(3).joinToString(" ")))
        }
    }

    /** 停止分享（手动失效），删除分享箱内文件 */
    fun removeBox(boxId: String) {
        val removed = synchronized(boxLock) {
            removeBoxLocked(boxId)
        }
        if (removed) _events.tryEmit(I18n.t("已停止分享箱，取件码已失效"))
    }

    private fun removeBoxLocked(boxId: String): Boolean {
        val box = _boxes.value.firstOrNull { it.id == boxId } ?: return false
        _boxes.value = _boxes.value.filterNot { it.id == boxId }
        box.files.forEach { registry.remove(it.token) }
        try {
            File(boxDir, box.id).deleteRecursively()
        } catch (_: Exception) {
        }
        saveBoxesLocked()
        return true
    }

    private fun removeExpiredLocked(now: Long): Boolean {
        val expired = _boxes.value.filter { it.expiresAt > 0 && now >= it.expiresAt }
        if (expired.isEmpty()) return false
        _boxes.value = _boxes.value.filterNot { b -> expired.any { it.id == b.id } }
        expired.forEach { b ->
            b.files.forEach { registry.remove(it.token) }
            try {
                File(boxDir, b.id).deleteRecursively()
            } catch (_: Exception) {
            }
        }
        saveBoxesLocked()
        return true
    }

    private fun pruneBoxes() {
        val changed = synchronized(boxLock) {
            removeExpiredLocked(System.currentTimeMillis())
        }
        if (changed) _events.tryEmit(I18n.t("分享箱已过期并自动清理"))
    }

    private fun saveBoxesLocked() {
        try {
            val arr = JSONArray()
            _boxes.value.forEach { b ->
                arr.put(JSONObject().apply {
                    put("id", b.id)
                    put("code", b.code)
                    put("title", b.title)
                    put("createdAt", b.createdAt)
                    put("expiresAt", b.expiresAt)
                    put("singleUse", b.singleUse)
                    put("files", JSONArray().apply {
                        b.files.forEach { f ->
                            put(JSONObject().apply {
                                put("name", f.name)
                                put("size", f.size)
                                put("downloaded", f.downloaded)
                            })
                        }
                    })
                })
            }
            boxesFile.writeText(arr.toString(), Charsets.UTF_8)
        } catch (_: Exception) {
        }
    }

    private fun loadBoxes() {
        try {
            if (!boxesFile.exists()) return
            val arr = JSONArray(boxesFile.readText(Charsets.UTF_8))
            val now = System.currentTimeMillis()
            val loaded = ArrayList<ShareBox>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id").takeIf { it.isNotBlank() } ?: continue
                val dir = File(boxDir, id)
                val expiresAt = o.optLong("expiresAt", 0L)
                if (expiresAt > 0 && now >= expiresAt) {
                    try {
                        dir.deleteRecursively()
                    } catch (_: Exception) {
                    }
                    continue
                }
                val filesArr = o.optJSONArray("files") ?: JSONArray()
                val files = ArrayList<ShareBoxFile>()
                for (j in 0 until filesArr.length()) {
                    val fo = filesArr.optJSONObject(j) ?: continue
                    val name = fo.optString("name").takeIf { it.isNotBlank() } ?: continue
                    val f = File(dir, name)
                    if (!f.exists()) continue
                    val token = UUID.randomUUID().toString()
                    registry[token] = FileEntry(
                        token, f, name, f.length(), "file", null, null, null, persistent = false
                    )
                    files.add(ShareBoxFile(token, name, f.length(), fo.optBoolean("downloaded", false)))
                }
                if (files.isEmpty()) {
                    try {
                        dir.deleteRecursively()
                    } catch (_: Exception) {
                    }
                    continue
                }
                val code = o.optString("code").takeIf { it.length == 6 } ?: continue
                loaded.add(
                    ShareBox(
                        id = id,
                        code = code,
                        title = o.optString("title", I18n.t("分享箱")),
                        createdAt = o.optLong("createdAt", now),
                        expiresAt = expiresAt,
                        singleUse = o.optBoolean("singleUse", false),
                        files = files
                    )
                )
            }
            synchronized(boxLock) {
                _boxes.value = loaded.sortedByDescending { it.createdAt }
                saveBoxesLocked()
            }
        } catch (_: Exception) {
        }
    }

    private fun boxJson(o: JSONObject): HttpResponse = HttpResponse(
        contentType = "application/json; charset=utf-8",
        body = o.toString().toByteArray(Charsets.UTF_8)
    )

    private fun boxError(code: Int, msg: String): HttpResponse = HttpResponse(
        code = code,
        contentType = "text/plain; charset=utf-8",
        body = msg.toByteArray(Charsets.UTF_8)
    )

    private fun reqLocale(en: Boolean): java.util.Locale =
        if (en) java.util.Locale.ENGLISH else java.util.Locale.CHINESE

    /** 浏览器输入取件码后打开分享箱：返回分享箱信息与文件列表 */
    private fun handleBoxOpen(req: HttpRequest): HttpResponse {
        val en = wantsEnglish(req)
        val json = try {
            JSONObject(String(req.body, Charsets.UTF_8))
        } catch (_: Exception) {
            null
        }
        val code = json?.optString("code").orEmpty().trim()
        val box = _boxes.value.firstOrNull { it.code == code }
            ?: return boxJson(
                JSONObject().put("ok", false).put("error", "invalid")
                    .put("message", I18n.t(reqLocale(en), "取件码不正确，或分享箱已停止分享"))
            )
        if (box.expiresAt > 0 && System.currentTimeMillis() >= box.expiresAt) {
            synchronized(boxLock) {
                removeExpiredLocked(System.currentTimeMillis())
            }
            return boxJson(
                JSONObject().put("ok", false).put("error", "expired").put("message", I18n.t(reqLocale(en), "分享箱已过期"))
            )
        }
        val now = System.currentTimeMillis()
        val arr = JSONArray()
        box.files.forEach { f ->
            if (registry[f.token]?.file?.exists() != true) return@forEach
            arr.put(JSONObject().apply {
                put("token", f.token)
                put("name", f.name)
                put("size", f.size)
                put("downloaded", f.downloaded)
            })
        }
        return boxJson(JSONObject().apply {
            put("ok", true)
            put("device", selfName)
            put("title", if (en && box.files.size > 1) I18n.t(reqLocale(true), "%s 个文件", box.files.size) else box.title)
            put("code", box.code)
            put("expiresAt", box.expiresAt)
            put("remainingMs", if (box.expiresAt > 0) (box.expiresAt - now).coerceAtLeast(0) else -1L)
            put("singleUse", box.singleUse)
            put("files", arr)
        })
    }

    /** 分享箱文件下载：必须校验取件码；一次性取件模式下记录已取文件并在全部取完后失效 */
    private fun handleBoxFile(token: String, query: String, rangeHeader: String?, en: Boolean = false): HttpResponse {
        val code = queryParam(query, "code").orEmpty()
        val box = _boxes.value.firstOrNull { it.code == code }
            ?: return boxError(404, I18n.t(reqLocale(en), "取件码不正确，或分享箱已停止分享"))
        if (box.expiresAt > 0 && System.currentTimeMillis() >= box.expiresAt) {
            synchronized(boxLock) {
                removeExpiredLocked(System.currentTimeMillis())
            }
            return boxError(410, I18n.t(reqLocale(en), "分享箱已过期"))
        }
        val bf = box.files.firstOrNull { it.token == token }
            ?: return boxError(404, I18n.t(reqLocale(en), "文件不存在"))
        if (box.singleUse && bf.downloaded) return boxError(410, I18n.t(reqLocale(en), "该文件已被取走"))
        return handleFile(token, query, rangeHeader) {
            onBoxFileDownloaded(box.id, token)
        }
    }

    private fun onBoxFileDownloaded(boxId: String, token: String) {
        var finishedCode: String? = null
        synchronized(boxLock) {
            val box = _boxes.value.firstOrNull { it.id == boxId } ?: return
            val updatedFiles = box.files.map { f -> if (f.token == token) f.copy(downloaded = true) else f }
            if (box.singleUse && updatedFiles.all { it.downloaded }) {
                removeBoxLocked(boxId)
                finishedCode = box.code
            } else {
                _boxes.value = _boxes.value.map { if (it.id == boxId) box.copy(files = updatedFiles) else it }
                saveBoxesLocked()
            }
        }
        finishedCode?.let {
            _events.tryEmit(I18n.t("分享箱 %s 已全部取件，取件码已失效", it.chunked(3).joinToString(" ")))
        }
    }

    private fun uniqueFile(dir: File, name: String): File {
        var candidate = File(dir, name)
        if (!candidate.exists()) return candidate
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var i = 1
        while (candidate.exists()) {
            candidate = File(dir, "${base}_$i$ext")
            i++
        }
        return candidate
    }

    // ---------------- 提取 / 导出 / 共享应用 ----------------

    /** 导出到 Android/data/com.appshare/files/extracted */
    suspend fun exportApp(packageName: String, asBundle: Boolean): ExtractedApp? {
        return try {
            ApkExtractor.extract(context, packageName, asBundle, exportDir)
        } catch (e: Exception) {
            _events.tryEmit(I18n.t("提取失败：%s", e.message))
            null
        }
    }

    /** 一键共享：提取应用（有分包则打成 .apks，否则单 .apk），注册临时 token 并发给多台设备 */
    suspend fun shareApp(packageName: String, peerIds: List<String>): Boolean {
        return try {
            // 发送前再兜底过滤一次不兼容设备，避免选中后状态变化导致白传
            val candidates = peers.value.filter { it.id in peerIds }
            val allowedIds = if (candidates.isNotEmpty() && appFacts(packageName) != null) {
                coroutineScope {
                    candidates.map { p ->
                        async { p.id to checkPeerForApp(p, packageName).blocked }
                    }.awaitAll()
                }.filter { !it.second }.map { it.first }
            } else candidates.map { it.id }
            if (allowedIds.isEmpty() && candidates.isNotEmpty()) {
                _events.tryEmit(I18n.t("所选设备均无法安装该应用，已取消发送"))
                return false
            }
            val dir = File(outgoingDir, "app_${System.currentTimeMillis()}")
            val asBundle = ApkExtractor.hasSplits(context, packageName)
            val extracted = ApkExtractor.extract(context, packageName, asBundle, dir)
            val token = UUID.randomUUID().toString()
            val item = ShareItem(
                token = token,
                name = extracted.outputFile.name,
                size = extracted.outputFile.length(),
                kind = "app",
                label = extracted.label,
                packageName = extracted.packageName,
                versionName = extracted.versionName
            )
            registry[token] = FileEntry(
                token, extracted.outputFile, item.name, item.size, "app",
                extracted.label, extracted.packageName, extracted.versionName, persistent = false
            )
            shareItems(listOf(item), extracted.label, allowedIds)
            true
        } catch (e: Exception) {
            _events.tryEmit(I18n.t("提取应用失败：%s", e.message))
            false
        }
    }

    /** 多应用批量一键共享：逐个提取应用并合并为一次共享请求发送给所选设备 */
    suspend fun shareApps(packages: List<String>, peerIds: List<String>): Boolean {
        if (packages.isEmpty() || peerIds.isEmpty()) return false
        return try {
            val candidates = peers.value.filter { it.id in peerIds }
            val allowedIds = if (candidates.isNotEmpty()) {
                coroutineScope {
                    candidates.map { p ->
                        async {
                            var ok = true
                            for (pkg in packages) {
                                if (appFacts(pkg) != null && checkPeerForApp(p, pkg).blocked) {
                                    ok = false
                                    break
                                }
                            }
                            p.id to ok
                        }
                    }.awaitAll()
                }.filter { it.second }.map { it.first }
            } else emptyList()
            if (allowedIds.isEmpty()) {
                _events.tryEmit(I18n.t("所选设备无法安装所选应用，已取消发送"))
                return false
            }
            val items = ArrayList<ShareItem>()
            val baseDir = File(outgoingDir, "apps_${System.currentTimeMillis()}")
            for (pkg in packages) {
                try {
                    val asBundle = ApkExtractor.hasSplits(context, pkg)
                    val extracted = ApkExtractor.extract(context, pkg, asBundle, File(baseDir, pkg))
                    if (!extracted.outputFile.exists() || extracted.outputFile.length() <= 0) continue
                    val token = UUID.randomUUID().toString()
                    val item = ShareItem(
                        token = token,
                        name = extracted.outputFile.name,
                        size = extracted.outputFile.length(),
                        kind = "app",
                        label = extracted.label,
                        packageName = extracted.packageName,
                        versionName = extracted.versionName
                    )
                    registry[token] = FileEntry(
                        token, extracted.outputFile, item.name, item.size, "app",
                        extracted.label, extracted.packageName, extracted.versionName, persistent = false
                    )
                    items.add(item)
                } catch (_: Exception) {
                }
            }
            if (items.isEmpty()) {
                _events.tryEmit(I18n.t("提取应用失败"))
                return false
            }
            val title = if (items.size == 1) (items[0].label ?: items[0].name) else I18n.t("%s 个应用", items.size)
            shareItems(items, title, allowedIds)
            true
        } catch (e: Exception) {
            _events.tryEmit(I18n.t("批量共享失败：%s", e.message))
            false
        }
    }

    // ---------------- 发送前兼容性预检 ----------------

    private val factsCache = ConcurrentHashMap<String, AppFacts>()

    /** 读取应用兼容性特征（带缓存） */
    suspend fun appFacts(packageName: String): AppFacts? = withContext(Dispatchers.IO) {
        factsCache[packageName] ?: AppInspector.inspect(context, packageName)?.also { factsCache[packageName] = it }
    }

    /** 预检某台设备能否安装该应用：架构 / 系统版本 / 空间 / 签名冲突 / 降级 */
    suspend fun checkPeerForApp(peer: Peer, packageName: String): PeerCompat {
        val facts = appFacts(packageName) ?: return PeerCompat.OK
        val remote = withContext(Dispatchers.IO) { ShareClient.appInfo(peer.host, peer.port, packageName) }
        return Compatibility.check(facts, peer, remote)
    }

    fun shareFiles(files: List<SharedFile>, peerIds: List<String>) {
        if (files.isEmpty()) return
        val items = files.map { ShareItem(it.token, it.name, it.size, "file") }
        val title = if (items.size == 1) items[0].name else I18n.t("%s 个文件", items.size)
        shareItems(items, title, peerIds)
    }

    private fun shareItems(items: List<ShareItem>, title: String, peerIds: List<String>) {
        val targets = peers.value.filter { it.id in peerIds }
        if (targets.isEmpty() || items.isEmpty()) return
        scope.launch {
            for (peer in targets) {
                launch {
                    val reqId = UUID.randomUUID().toString()
                    val outId = UUID.randomUUID().toString()
                    val hasFileItems = items.any { it.kind != "text" }
                    val encKey = if (hasFileItems && peer.pubKey.isNotBlank()) {
                        TransferCrypto.deriveKey(prefs.privateKey(), peer.pubKey, reqId)
                    } else null
                    runtimes[reqId] = SessionRuntime().apply {
                        peerHost = peer.host
                        peerPort = peer.port
                        key = encKey
                    }
                    addSession(
                        TransferSession(
                            id = reqId,
                            dir = TransferDir.OUTGOING,
                            peerName = peer.name,
                            title = title,
                            files = items.map {
                                SessionFile(it.token, it.label ?: it.name, it.kind, it.size)
                            },
                            status = SessionStatus.WAITING,
                            encrypted = encKey != null
                        )
                    )
                    val entry = OutgoingRequest(
                        id = outId, requestId = reqId, peerId = peer.id, peerName = peer.name,
                        title = title, itemCount = items.size, status = OutgoingStatus.PENDING
                    )
                    _outgoing.update { list -> (listOf(entry) + list).take(30) }
                    val payload = SharePayload(
                        requestId = reqId, fromId = selfId, fromName = selfName, fromModel = selfModel,
                        fromPort = serverPort, fromHost = "", items = items,
                        fromPub = if (encKey != null) prefs.publicKeyBase64() else "",
                        enc = encKey != null
                    )
                    var pin: String? = null
                    var outcome: ShareOutcome
                    while (true) {
                        outcome = ShareClient.sendShare(peer, payload, pin)
                        if (outcome != ShareOutcome.PIN_REQUIRED) break
                        val entered = requestPin(peer, wrong = pin != null)
                        if (entered == null) break
                        pin = entered
                    }
                    val status = when (outcome) {
                        ShareOutcome.ACCEPTED -> OutgoingStatus.ACCEPTED
                        ShareOutcome.REJECTED -> OutgoingStatus.REJECTED
                        ShareOutcome.FAILED, ShareOutcome.PIN_REQUIRED -> OutgoingStatus.FAILED
                    }
                    _outgoing.update { list -> list.map { if (it.id == outId) it.copy(status = status) else it } }
                    when (outcome) {
                        ShareOutcome.ACCEPTED -> {
                            _sessions.update { list ->
                                list.map { s ->
                                    if (s.id == reqId && s.status == SessionStatus.WAITING)
                                        s.copy(status = SessionStatus.TRANSFERRING) else s
                                }
                            }
                            // 文本随共享请求一起送达，无需再下载文件，直接标记完成
                            val textItems = items.filter { it.kind == "text" }
                            if (textItems.isNotEmpty()) {
                                textItems.forEach { markSessionFile(reqId, it.token, FileTransferState.DONE) }
                                settleSession(reqId)
                            }
                        }
                        ShareOutcome.REJECTED -> {
                            _sessions.update { list ->
                                list.map { s ->
                                    if (s.id == reqId && s.status == SessionStatus.WAITING)
                                        s.copy(status = SessionStatus.REJECTED, message = I18n.t("对方已拒绝")) else s
                                }
                            }
                            scheduleRemoveSession(reqId, 2000)
                            runtimes.remove(reqId)
                        }
                        ShareOutcome.FAILED -> {
                            _sessions.update { list ->
                                list.map { s ->
                                    if (s.id == reqId && s.status == SessionStatus.WAITING)
                                        s.copy(status = SessionStatus.FAILED, message = I18n.t("发送失败")) else s
                                }
                            }
                            scheduleRemoveSession(reqId, 2000)
                            runtimes.remove(reqId)
                        }
                        ShareOutcome.PIN_REQUIRED -> {
                            // 用户取消了 PIN 输入
                            _sessions.update { list ->
                                list.map { s ->
                                    if (s.id == reqId && s.status == SessionStatus.WAITING)
                                        s.copy(status = SessionStatus.REJECTED, message = I18n.t("已取消 PIN 验证")) else s
                                }
                            }
                            scheduleRemoveSession(reqId, 2000)
                            runtimes.remove(reqId)
                        }
                    }
                }
            }
        }
    }

    /** 发送端：请求用户输入对方屏幕上显示的 PIN（阻塞当前发送协程直到提交/取消/超时） */
    private suspend fun requestPin(peer: Peer, wrong: Boolean): String? = pinMutex.withLock {
        val d = CompletableDeferred<String?>()
        pinDeferred = d
        _pinPrompt.value = PinPrompt(peer.id, peer.name, wrong)
        try {
            withTimeoutOrNull(120_000L) { d.await() }
        } finally {
            if (pinDeferred === d) pinDeferred = null
            if (_pinPrompt.value?.peerId == peer.id) _pinPrompt.value = null
        }
    }

    fun submitPin(pin: String) {
        val p = pin.trim()
        if (p.isEmpty()) return
        val d = pinDeferred ?: return
        pinDeferred = null
        _pinPrompt.value = null
        d.complete(p)
    }

    fun cancelPin() {
        val d = pinDeferred ?: return
        pinDeferred = null
        _pinPrompt.value = null
        d.complete(null)
    }

    fun addManualPeer(host: String, port: Int) {
        scope.launch {
            val res = ShareClient.ping(host, port)
            if (res != null) {
                discovery.addManual(host, port, res)
                _events.tryEmit(I18n.t("已添加设备：%s", res.name))
            } else {
                _events.tryEmit(I18n.t("连接失败：%s:%s 无响应", host, port))
            }
        }
    }

    /** 扫描对方「我的二维码」后添加设备：解析 host:port 并 ping 校验 */
    fun addPeerFromQr(raw: String) {
        val peer = com.appshare.util.QrCodec.parse(raw)
        if (peer == null) {
            _events.tryEmit(I18n.t("不是 appShare 连接二维码"))
            return
        }
        addManualPeer(peer.host, peer.port)
    }

    // ---------------- 免路由器直连（WLAN 直连） ----------------

    fun startP2pDiscovery() {
        wifiDirect.startDiscovery()
    }

    fun stopP2pDiscovery() {
        wifiDirect.stopDiscovery()
    }

    fun connectP2p(address: String, name: String) {
        wifiDirect.connect(address, name)
    }

    fun disconnectP2p() {
        wifiDirect.disconnect()
    }

    /** 直连组网成功：连接端把组主加为附近设备并通告自己；组主等待对方通告 */
    private fun onP2pConnected(isOwner: Boolean, ownerAddress: String?) {
        scope.launch {
            if (isOwner) {
                _events.tryEmit(I18n.t("WLAN 直连已建立，等待对方设备就绪…"))
                return@launch
            }
            val host = ownerAddress
            if (host.isNullOrBlank()) {
                _events.tryEmit(I18n.t("WLAN 直连已建立，但未获取到对方地址"))
                return@launch
            }
            var ping: com.appshare.net.PingResult? = null
            for (i in 0 until 8) {
                ping = ShareClient.ping(host, DEFAULT_HTTP_PORT, 1500)
                if (ping != null) break
                delay(500)
            }
            if (ping == null) {
                _events.tryEmit(I18n.t("WLAN 直连已建立，但对方 appShare 未响应，请确认对方已打开 appShare"))
                return@launch
            }
            discovery.addManual(host, DEFAULT_HTTP_PORT, ping)
            p2pHosts.add(host)
            var announced = false
            for (i in 0 until 5) {
                if (ShareClient.announce(host, DEFAULT_HTTP_PORT, pingJson(), 2000)) {
                    announced = true
                    break
                }
                delay(400)
            }
            _events.tryEmit(
                if (announced) I18n.t("WLAN 直连成功：已连接 %s，可直接互传文件", ping.name)
                else I18n.t("WLAN 直连成功：已连接 %s（对方可能未及时识别本机）", ping.name)
            )
        }
    }

    private fun onP2pDisconnected() {
        val hosts = p2pHosts.toList()
        p2pHosts.clear()
        hosts.forEach { discovery.removeManualByHost(it) }
        if (hosts.isNotEmpty()) _events.tryEmit(I18n.t("WLAN 直连已断开"))
    }

    /** 直连对端通告本机信息：校验后把对端加入附近设备（组主侧 / 对端主动通告时使用） */
    private fun handleAnnounce(req: HttpRequest): HttpResponse {
        val json = try {
            JSONObject(String(req.body, Charsets.UTF_8))
        } catch (_: Exception) {
            null
        }
        if (json == null || json.optString("app") != "appShare") {
            return HttpResponse(code = 400, body = "{\"error\":\"bad request\"}".toByteArray())
        }
        val host = req.remoteHost
        val port = json.optInt("port", DEFAULT_HTTP_PORT).let { if (it in 1..65535) it else DEFAULT_HTTP_PORT }
        if (host.isNotBlank()) {
            scope.launch {
                val ping = ShareClient.ping(host, port, 2500)
                if (ping != null) {
                    discovery.addManual(host, port, ping)
                    p2pHosts.add(host)
                    _events.tryEmit(I18n.t("WLAN 直连成功：已连接 %s，可直接互传文件", ping.name))
                }
            }
        }
        return jsonResponse(JSONObject().put("ok", true))
    }

    // ---------------- HTTP 服务路由 ----------------

    private fun route(req: HttpRequest): HttpResponse {
        return try {
            when {
                req.method == "GET" && (req.path == "/" || req.path == "/index.html") -> handleWebIndex(req)
                req.method == "GET" && (req.path == "/box" || req.path == "/box/") -> handleBoxPage(req)
                req.method == "POST" && req.path == "/api/upload" -> handleUpload(req)
                req.method == "POST" && req.path == "/api/box/open" -> handleBoxOpen(req)
                req.method == "GET" && req.path.startsWith("/api/box/file/") ->
                    handleBoxFile(req.path.removePrefix("/api/box/file/"), req.query, req.headers["range"], wantsEnglish(req))
                req.method == "GET" && req.path == "/api/ping" ->
                    HttpResponse(body = pingJson().toString().toByteArray(Charsets.UTF_8))
                req.method == "GET" && req.path == "/api/shared" ->
                    HttpResponse(body = sharedJson().toString().toByteArray(Charsets.UTF_8))
                req.method == "GET" && req.path == "/api/appinfo" ->
                    HttpResponse(body = appInfoJson(req.query).toString().toByteArray(Charsets.UTF_8))
                req.method == "POST" && req.path == "/api/share" -> handleShare(req)
                req.method == "POST" && req.path == "/api/cancel" -> handleCancel(req)
                req.method == "POST" && req.path == "/api/announce" -> handleAnnounce(req)
                req.method == "GET" && req.path.startsWith("/api/file/") ->
                    handleFile(req.path.removePrefix("/api/file/"), req.query, req.headers["range"])
                else -> HttpResponse(code = 404, body = "{\"error\":\"not found\"}".toByteArray())
            }
        } catch (_: Exception) {
            HttpResponse(code = 500, body = "{\"error\":\"internal\"}".toByteArray())
        }
    }

    // ---------------- 网页收件箱（电脑浏览器访问） ----------------

    /** 浏览器首选语言为英文时返回英文页面（中文优先则返回中文） */
    private fun wantsEnglish(req: HttpRequest): Boolean {
        val h = req.headers["accept-language"] ?: return false
        for (part in h.split(",")) {
            val tag = part.trim().substringBefore(";").trim().lowercase()
            if (tag.isEmpty()) continue
            if (tag.startsWith("zh")) return false
            if (tag.startsWith("en")) return true
            return false
        }
        return false
    }

    private fun handleWebIndex(req: HttpRequest): HttpResponse = HttpResponse(
        contentType = "text/html; charset=utf-8",
        body = WebInbox.html(selfName, wantsEnglish(req)).toByteArray(Charsets.UTF_8)
    )

    private fun handleBoxPage(req: HttpRequest): HttpResponse = HttpResponse(
        contentType = "text/html; charset=utf-8",
        body = com.appshare.web.BoxWeb.html(selfName, wantsEnglish(req)).toByteArray(Charsets.UTF_8)
    )

    private fun handleUpload(req: HttpRequest): HttpResponse {
        fun errorResp(code: Int, msg: String): HttpResponse = HttpResponse(
            code = code,
            contentType = "application/json; charset=utf-8",
            body = JSONObject().put("ok", false).put("error", msg).toString().toByteArray(Charsets.UTF_8)
        )
        val name = sanitizeFileName(queryParam(req.query, "name") ?: "upload.bin")
        val length = req.bodyLength
        if (length <= 0) return errorResp(400, I18n.t("文件为空"))
        try {
            val stat = android.os.StatFs(receivedDir.absolutePath)
            if (stat.availableBytes < length + 32L * 1024 * 1024) return errorResp(507, I18n.t("手机存储空间不足"))
        } catch (_: Exception) {
        }
        val dest = uniqueFile(receivedDir, name)
        return try {
            dest.outputStream().use { out ->
                val input = req.bodyStream
                if (input != null) {
                    val buf = ByteArray(64 * 1024)
                    var remain = length
                    while (remain > 0) {
                        val n = input.read(buf, 0, minOf(buf.size.toLong(), remain).toInt())
                        if (n < 0) break
                        out.write(buf, 0, n)
                        remain -= n
                    }
                    if (remain > 0) throw java.io.IOException(I18n.t("上传中断"))
                } else {
                    out.write(req.body)
                }
            }
            val size = dest.length()
            if (size < length) throw java.io.IOException(I18n.t("上传不完整"))
            saveToDownloads(dest, dest.name)
            addTransfer(
                TransferItem(
                    id = UUID.randomUUID().toString(),
                    name = dest.name,
                    kind = "file",
                    peerName = I18n.t("网页上传"),
                    totalBytes = size,
                    bytes = size,
                    status = TransferStatus.SAVED,
                    message = I18n.t("已保存到 下载/appShare"),
                    localPath = dest.absolutePath
                )
            )
            _events.tryEmit(I18n.t("已接收网页上传：%s", dest.name))
            HttpResponse(
                contentType = "application/json; charset=utf-8",
                body = JSONObject().put("ok", true).put("name", dest.name).put("size", size)
                    .toString().toByteArray(Charsets.UTF_8)
            )
        } catch (e: Exception) {
            try {
                dest.delete()
            } catch (_: Exception) {
            }
            errorResp(500, e.message ?: I18n.t("上传失败"))
        }
    }

    private fun pingJson(): JSONObject = JSONObject().apply {
        put("app", "appShare")
        put("ver", APP_PROTO_VERSION)
        put("id", selfId)
        put("name", selfName)
        put("model", selfModel)
        put("port", serverPort)
        put("pub", prefs.publicKeyBase64())
        Protocol.putCaps(this, DeviceCaps.snapshot(context))
    }

    /** 上报本机是否已安装指定包名及其版本/签名，供发送方做覆盖/降级预检 */
    private fun appInfoJson(query: String): JSONObject {
        val pkg = query.split('&')
            .firstOrNull { it.startsWith("pkg=") }
            ?.substringAfter("=")
            ?.let {
                try {
                    URLDecoder.decode(it, "UTF-8")
                } catch (_: Exception) {
                    it
                }
            }
            .orEmpty()
        val out = JSONObject()
        val info = if (pkg.isBlank()) null else AppInspector.installedSig(context, pkg)
        if (info == null) {
            out.put("installed", false)
        } else {
            out.put("installed", true)
            out.put("versionCode", info.versionCode)
            out.put("sig", info.sigSha256)
        }
        return out
    }

    private fun sharedJson(): JSONArray {
        val arr = JSONArray()
        // 仅暴露用户在「共享文件」中添加的文件，不暴露分享箱/临时共享条目
        registry.values.filter { it.persistent }.forEach { e ->
            arr.put(JSONObject().apply {
                put("token", e.token)
                put("name", e.name)
                put("size", e.size)
                put("kind", e.kind)
                e.label?.let { put("label", it) }
                e.packageName?.let { put("packageName", it) }
                e.versionName?.let { put("versionName", it) }
            })
        }
        return arr
    }

    private fun queryParam(query: String, key: String): String? =
        query.split('&')
            .firstOrNull { it.startsWith("$key=") }
            ?.substringAfter("=")
            ?.let {
                try {
                    URLDecoder.decode(it, "UTF-8")
                } catch (_: Exception) {
                    it
                }
            }
            ?.takeIf { it.isNotBlank() }

    /** 解析 Range 请求头，返回 [start, end]（end 为闭区间；无法解析返回 null） */
    private fun parseRange(header: String?, length: Long): Pair<Long, Long>? {
        val h = header?.trim().orEmpty()
        if (!h.startsWith("bytes=")) return null
        val spec = h.removePrefix("bytes=").substringBefore(',').trim()
        if (!spec.contains('-')) return null
        val left = spec.substringBefore('-').trim()
        val right = spec.substringAfter('-').trim()
        val start: Long
        var end: Long
        if (left.isEmpty()) {
            // 后缀范围：最后 N 字节
            val n = right.toLongOrNull() ?: return null
            if (n <= 0) return null
            start = (length - n).coerceAtLeast(0L)
            end = length - 1
        } else {
            start = left.toLongOrNull() ?: return null
            end = right.toLongOrNull() ?: (length - 1)
        }
        if (start < 0 || start >= length) return null
        end = end.coerceAtMost(length - 1)
        if (end < start) return null
        return start to end
    }

    private fun handleFile(
        token: String,
        query: String,
        rangeHeader: String?,
        onComplete: (() -> Unit)? = null
    ): HttpResponse {
        val entry = registry[token]
            ?: return HttpResponse(code = 404, body = "{\"error\":\"not found\"}".toByteArray())
        if (!entry.file.exists()) {
            return HttpResponse(code = 404, body = "{\"error\":\"gone\"}".toByteArray())
        }
        val sid = queryParam(query, "sid")
        val runtime = sid?.let { runtimes[it] }
        if (sid != null && runtime?.isCancelled(token) == true) {
            return HttpResponse(code = 410, body = "{\"error\":\"cancelled\"}".toByteArray())
        }
        val encKey = runtime?.key
        val plainLen = entry.file.length()
        val length = if (encKey != null) TransferCrypto.cipherLength(plainLen) else plainLen
        val hasRange = !rangeHeader.isNullOrBlank() && rangeHeader.trim().startsWith("bytes=")
        val range = if (hasRange) parseRange(rangeHeader, length) else null
        if (hasRange && range == null) {
            return HttpResponse(
                code = 416,
                body = "{\"error\":\"range\"}".toByteArray(),
                extraHeaders = mapOf("Content-Range" to "bytes */$length")
            )
        }
        val start = range?.first ?: 0L
        val end = range?.second ?: (length - 1)
        val partial = range != null
        if (encKey != null && start % TransferCrypto.CIPHER_CHUNK != 0L) {
            return HttpResponse(
                code = 416,
                body = "{\"error\":\"range\"}".toByteArray(),
                extraHeaders = mapOf("Content-Range" to "bytes */$length")
            )
        }
        val respLength = if (length == 0L) 0L else end - start + 1
        val ascii = entry.name.filter { it.code in 32..126 && it != '"' }.ifEmpty { "download" }
        val plainStart = if (encKey != null) (start / TransferCrypto.CIPHER_CHUNK) * TransferCrypto.CHUNK else start
        val stream: ((OutputStream) -> Unit)? = if (sid == null && !partial && onComplete == null) null else { out ->
            if (sid == null || runtime?.isCancelled(token) != true) {
                if (sid != null) {
                    updateSessionFile(sid, token) { f ->
                        val st = if (f.state == FileTransferState.PENDING) FileTransferState.TRANSFERRING else f.state
                        f.copy(state = st, bytes = maxOf(f.bytes, plainStart))
                    }
                    _sessions.update { list ->
                        list.map { s ->
                            if (s.id == sid && s.status == SessionStatus.WAITING) s.copy(status = SessionStatus.TRANSFERRING) else s
                        }
                    }
                }
                java.io.RandomAccessFile(entry.file, "r").use { raf ->
                    val buf = ByteArray(64 * 1024)
                    var done = plainStart
                    var remaining = respLength
                    var cancelled = false
                    if (encKey != null) {
                        // 加密分支：按 64KB 明文块 AES-256-GCM 加密后发送，Range 偏移对应密文块边界
                        val prefix = TransferCrypto.noncePrefix(encKey)
                        var chunkIdx = (start / TransferCrypto.CIPHER_CHUNK).toInt()
                        raf.seek(chunkIdx.toLong() * TransferCrypto.CHUNK)
                        while (remaining > 0) {
                            if (sid != null && runtime?.isCancelled(token) == true) {
                                cancelled = true
                                break
                            }
                            val want = minOf(TransferCrypto.CHUNK.toLong(), plainLen - raf.filePointer).toInt()
                            if (want <= 0) break
                            var filled = 0
                            while (filled < want) {
                                val n = raf.read(buf, filled, want - filled)
                                if (n < 0) break
                                filled += n
                            }
                            if (filled <= 0) break
                            val ct = TransferCrypto.encryptChunk(encKey, prefix, chunkIdx, buf, filled)
                            val toSend = minOf(ct.size.toLong(), remaining).toInt()
                            if (toSend > 0) out.write(ct, 0, toSend)
                            remaining -= toSend
                            done += filled
                            chunkIdx++
                            if (sid != null && progressThrottleOk("s:$sid:$token")) {
                                val spd = speedOf("s:$sid:$token", done)
                                updateSessionFile(sid, token) { f ->
                                    f.copy(
                                        bytes = done.coerceAtMost(plainLen),
                                        state = FileTransferState.TRANSFERRING,
                                        speedBps = spd
                                    )
                                }
                            }
                            if (toSend < ct.size) break
                        }
                    } else {
                        raf.seek(start)
                        while (remaining > 0) {
                            if (sid != null && runtime?.isCancelled(token) == true) {
                                cancelled = true
                                break
                            }
                            val n = raf.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
                            if (n < 0) break
                            out.write(buf, 0, n)
                            done += n
                            remaining -= n
                            if (sid != null && progressThrottleOk("s:$sid:$token")) {
                                val spd = speedOf("s:$sid:$token", done)
                                updateSessionFile(sid, token) { f ->
                                    f.copy(
                                        bytes = done.coerceAtMost(plainLen),
                                        state = FileTransferState.TRANSFERRING,
                                        speedBps = spd
                                    )
                                }
                            }
                        }
                    }
                    try {
                        out.flush()
                    } catch (_: Exception) {
                    }
                    if (sid != null) {
                        clearSpeed("s:$sid:$token")
                        when {
                            cancelled || runtime?.isCancelled(token) == true ->
                                markSessionFile(sid, token, FileTransferState.CANCELLED)
                            plainLen > 0 && done >= plainLen -> {
                                markSessionFile(sid, token, FileTransferState.DONE, bytes = plainLen)
                                settleSession(sid)
                            }
                            else -> {
                                markSessionFile(sid, token, FileTransferState.FAILED)
                                settleSession(sid)
                            }
                        }
                    }
                    if (onComplete != null && !cancelled && plainLen > 0 && done >= plainLen) {
                        try {
                            onComplete()
                        } catch (_: Exception) {
                        }
                    }
                }
            }
        }
        val extra = HashMap<String, String>()
        extra["Content-Disposition"] = "attachment; filename=\"$ascii\""
        extra["Accept-Ranges"] = "bytes"
        if (partial && length > 0) extra["Content-Range"] = "bytes $start-$end/$length"
        return HttpResponse(
            code = if (partial) 206 else 200,
            contentType = "application/octet-stream",
            file = if (stream == null) entry.file else null,
            fileLength = respLength,
            extraHeaders = extra,
            stream = stream
        )
    }

    private fun handleCancel(req: HttpRequest): HttpResponse {
        val json = try {
            JSONObject(String(req.body, Charsets.UTF_8))
        } catch (_: Exception) {
            null
        }
        val sid = json?.optString("sid").orEmpty()
        val all = json?.optBoolean("all", false) ?: false
        val token = json?.optString("token")?.takeIf { it.isNotBlank() }
        if (sid.isNotBlank()) applyRemoteCancel(sid, token, all)
        return HttpResponse(body = "{\"ok\":true}".toByteArray(Charsets.UTF_8))
    }

    /** 处理对端发来的取消通知：更新本机会话/记录状态，并让正在进行的下载或等待确认立即中断 */
    private fun applyRemoteCancel(sid: String, token: String?, all: Boolean) {
        val pending = _incoming.value
        if (pending != null && pending.payload.requestId == sid) {
            if (all || token == null) {
                _incoming.value = null
                Notifier.cancelIncoming(context)
                clearChallengesFor(pending.payload)
                decisions.remove(pending.payload.requestId)?.complete(false)
            }
            return
        }
        val runtime = runtimes.getOrPut(sid) { SessionRuntime() }
        if (all) runtime.cancelAll.set(true) else if (token != null) runtime.cancelledTokens[token] = true
        val exists = _sessions.value.any { it.id == sid }
        if (!exists) return
        var hasActive = false
        _sessions.update { list ->
            list.map { s ->
                if (s.id != sid) return@map s
                val files = s.files.map { f ->
                    when {
                        f.terminal -> f
                        all -> f.copy(state = FileTransferState.CANCELLED)
                        token != null && f.token == token -> f.copy(state = FileTransferState.CANCELLED)
                        else -> f
                    }
                }
                hasActive = files.any { !it.terminal }
                s.copy(
                    files = files,
                    status = if (all) SessionStatus.CANCELLED else s.status
                )
            }
        }
        _transfers.update { list ->
            list.map { t ->
                val match = t.sessionId == sid && (all || t.token == token)
                if (match && (t.status == TransferStatus.DOWNLOADING || t.status == TransferStatus.INSTALLING)) {
                    t.copy(status = TransferStatus.CANCELLED, message = I18n.t("对方已取消"))
                } else t
            }
        }
        if (all) {
            scheduleRemoveSession(sid, 1800)
        } else if (!hasActive) {
            settleSession(sid)
        }
    }

    private fun jsonResponse(obj: JSONObject): HttpResponse =
        HttpResponse(body = obj.toString().toByteArray(Charsets.UTF_8))

    /**
     * 未知设备（不在信任列表）的 PIN 校验：
     * - 未带 PIN：生成 4 位动态 PIN 并弹窗展示，立即返回 pinRequired（等待发送方输入后重试）
     * - 带 PIN：校验通过返回 null，由 handleShare 继续进入确认流程；错误/过期/次数过多直接返回响应
     */
    private fun handleUnknownShare(payload: SharePayload, pin: String?): HttpResponse? {
        val key = challengeKey(payload)
        val existing = pinChallenges[key]?.takeIf {
            System.currentTimeMillis() - it.createdAt < 180_000L
        }
        if (pin == null) {
            clearChallenge(key)
            val code = (1000..9999).random().toString()
            val challenge = PinChallenge(payload, code)
            pinChallenges[key] = challenge
            _incoming.value = IncomingPrompt(payload, pin = code, trusted = false)
            Notifier.showIncoming(context, payload, needPin = true)
            challenge.job = scope.launch {
                delay(180_000)
                if (pinChallenges[key] === challenge) {
                    pinChallenges.remove(key)
                    val cur = _incoming.value
                    if (cur?.payload?.requestId == payload.requestId && cur.pin != null) {
                        _incoming.value = null
                        Notifier.cancelIncoming(context)
                    }
                }
            }
            return jsonResponse(JSONObject().put("accepted", false).put("pinRequired", true))
        }
        if (existing == null) {
            // 挑战不存在或已过期：重新发放 PIN（但若接收方刚拒绝过，则直接拒绝）
            val declinedAt = recentlyDeclined[key]
            if (declinedAt != null && System.currentTimeMillis() - declinedAt < 60_000L) {
                recentlyDeclined.remove(key)
                return jsonResponse(JSONObject().put("accepted", false).put("pinRequired", false).put("reason", "declined"))
            }
            return handleUnknownShare(payload, null)
        }
        if (existing.pin != pin) {
            existing.attempts++
            if (existing.attempts >= 3) {
                clearChallenge(key)
                val cur = _incoming.value
                if (cur?.payload?.requestId == existing.payload.requestId && cur.pin != null) {
                    _incoming.value = null
                    Notifier.cancelIncoming(context)
                }
                _events.tryEmit(I18n.t("%s PIN 验证失败次数过多，已拒绝", payload.fromName))
                return jsonResponse(JSONObject().put("accepted", false).put("pinRequired", false).put("reason", "too many attempts"))
            }
            return jsonResponse(JSONObject().put("accepted", false).put("pinRequired", true).put("pinError", true))
        }
        // PIN 正确：进入确认阶段（由用户选择 仅本次接收 / 信任并接收 / 拒绝）
        _incoming.value = IncomingPrompt(payload, pin = null, trusted = false)
        return null
    }

    private fun handleShare(req: HttpRequest): HttpResponse {
        val json = try {
            JSONObject(String(req.body, Charsets.UTF_8))
        } catch (_: Exception) {
            null
        }
        val payload = json?.let { Protocol.payloadFromJson(it, req.remoteHost) }
            ?: return HttpResponse(code = 400, body = "{\"accepted\":false,\"reason\":\"bad request\"}".toByteArray())
        val pin = json.optString("pin").takeIf { it.isNotBlank() }
        val wasTrusted = payload.fromId.isNotBlank() && prefs.isTrustedId(payload.fromId)

        if (!wasTrusted) {
            val resp = handleUnknownShare(payload, pin)
            if (resp != null) return resp
        }

        val accepted = runBlocking {
            withTimeoutOrNull(120_000L) {
                val deferred = CompletableDeferred<Boolean>()
                decisions[payload.requestId] = deferred
                if (wasTrusted) {
                    _incoming.value = IncomingPrompt(payload, pin = null, trusted = true)
                    Notifier.showIncoming(context, payload)
                }
                deferred.await()
            } ?: false
        }
        val cur = _incoming.value
        if (cur?.payload?.requestId == payload.requestId) _incoming.value = null
        clearChallengesFor(payload)
        decisions.remove(payload.requestId)
        Notifier.cancelIncoming(context)
        return jsonResponse(JSONObject().put("accepted", accepted))
    }

    /** 接收方同意共享；trust=true 时把该设备加入信任列表（下次免 PIN） */
    fun acceptIncoming(trust: Boolean = false) {
        val prompt = _incoming.value ?: return
        if (prompt.pin != null) return // PIN 尚未验证，不能直接接受
        val payload = prompt.payload
        _incoming.value = null
        Notifier.cancelIncoming(context)
        clearChallengesFor(payload)
        if (trust && payload.fromId.isNotBlank() && !prefs.isTrustedId(payload.fromId)) {
            addTrustedDevice(TrustedDevice(payload.fromId, payload.fromName, payload.fromModel))
        }
        decisions.remove(payload.requestId)?.complete(true)
        scope.launch { receive(payload) }
    }

    fun declineIncoming() {
        val prompt = _incoming.value ?: return
        val payload = prompt.payload
        _incoming.value = null
        Notifier.cancelIncoming(context)
        if (prompt.pin != null) recentlyDeclined[challengeKey(payload)] = System.currentTimeMillis()
        clearChallengesFor(payload)
        decisions.remove(payload.requestId)?.complete(false)
    }

    // ---------------- 接收：下载 + 保存 + 自动安装 ----------------

    private suspend fun receive(p: SharePayload) {
        val sid = p.requestId
        val encKey = if (p.enc && p.fromPub.isNotBlank()) {
            TransferCrypto.deriveKey(prefs.privateKey(), p.fromPub, sid)
        } else null
        val runtime = SessionRuntime().apply {
            peerHost = p.fromHost
            peerPort = p.fromPort
            key = encKey
        }
        runtimes[sid] = runtime
        val title = if (p.items.size == 1) (p.items[0].label ?: p.items[0].name) else I18n.t("%s 个文件", p.items.size)
        addSession(
            TransferSession(
                id = sid,
                dir = TransferDir.INCOMING,
                peerName = p.fromName,
                title = title,
                files = p.items.map {
                    SessionFile(it.token, it.label ?: it.name, it.kind, it.size, state = FileTransferState.PENDING)
                },
                status = SessionStatus.TRANSFERRING,
                encrypted = encKey != null
            )
        )
        try {
            for (item in p.items) {
                val id = UUID.randomUUID().toString()
                val safeName = sanitizeFileName(item.name)
                val cancelledBeforeStart = runtime.isCancelled(item.token)
                if (item.kind == "text") {
                    val body = item.text.orEmpty()
                    val size = if (item.size > 0) item.size else body.toByteArray(Charsets.UTF_8).size.toLong()
                    val ok = body.isNotBlank()
                    addTransfer(
                        TransferItem(
                            id = id, name = item.name, kind = "text", label = item.label,
                            peerName = p.fromName, totalBytes = size,
                            bytes = if (ok) size else 0,
                            status = when {
                                cancelledBeforeStart -> TransferStatus.CANCELLED
                                ok -> TransferStatus.SAVED
                                else -> TransferStatus.FAILED
                            },
                            message = when {
                                cancelledBeforeStart -> I18n.t("已取消")
                                ok -> I18n.t("已保存文本")
                                else -> I18n.t("文本内容为空")
                            },
                            sessionId = sid, token = item.token,
                            text = if (ok) body else null
                        )
                    )
                    when {
                        cancelledBeforeStart -> markSessionFile(sid, item.token, FileTransferState.CANCELLED)
                        ok -> {
                            markSessionFile(sid, item.token, FileTransferState.DONE, bytes = size)
                            _events.tryEmit(I18n.t("已收到文本"))
                        }
                        else -> markSessionFile(sid, item.token, FileTransferState.FAILED)
                    }
                    continue
                }
                addTransfer(
                    TransferItem(
                        id = id, name = item.name, kind = item.kind, label = item.label,
                        packageName = item.packageName, versionName = item.versionName,
                        peerName = p.fromName, totalBytes = item.size,
                        status = if (cancelledBeforeStart) TransferStatus.CANCELLED else TransferStatus.DOWNLOADING,
                        message = if (cancelledBeforeStart) I18n.t("已取消") else null,
                        sessionId = sid, token = item.token,
                        encrypted = encKey != null
                    )
                )
                if (cancelledBeforeStart) {
                    markSessionFile(sid, item.token, FileTransferState.CANCELLED)
                    continue
                }
                val dest = File(receivedDir, "${id.take(6)}_$safeName")
                val part = File(receivedDir, "${id.take(6)}_$safeName.part")
                updateSessionFile(sid, item.token) { it.copy(state = FileTransferState.TRANSFERRING) }
                try {
                    var downloaded = 0L
                    var attempt = 0
                    while (true) {
                        attempt++
                        try {
                            val partLen = if (part.exists()) part.length() else 0L
                            // 加密传输按块续传：.part 是已解密的明文，丢弃不完整的最后一块，
                            // Range 起点换算成对应的密文块边界偏移
                            val startOffset: Long = if (encKey != null) {
                                val alignedPlain = (partLen / TransferCrypto.CHUNK) * TransferCrypto.CHUNK
                                if (alignedPlain != partLen) {
                                    try {
                                        java.io.RandomAccessFile(part, "rw").use { it.setLength(alignedPlain) }
                                    } catch (_: Exception) {
                                    }
                                }
                                if (alignedPlain <= 0L) 0L
                                else (alignedPlain / TransferCrypto.CHUNK) * TransferCrypto.CIPHER_CHUNK
                            } else partLen
                            downloaded = ShareClient.download(
                                host = p.fromHost,
                                port = p.fromPort,
                                token = item.token,
                                dest = part,
                                sid = sid,
                                startOffset = startOffset,
                                shouldCancel = { runtime.isCancelled(item.token) },
                                onProgress = { got, total ->
                                    val totalKnown = if (total > 0) total else item.size
                                    if (progressThrottleOk("r:$id")) {
                                        val spd = speedOf("r:$id", got)
                                        updateTransfer(id) {
                                            it.copy(
                                                bytes = got,
                                                totalBytes = if (totalKnown > 0) totalKnown else it.totalBytes,
                                                speedBps = spd,
                                                message = if (attempt > 1) I18n.t("正在续传…") else it.message
                                            )
                                        }
                                    }
                                    if (progressThrottleOk("s:$sid:${item.token}")) {
                                        val spd = speedOf("s:$sid:${item.token}", got)
                                        updateSessionFile(sid, item.token) { f ->
                                            f.copy(
                                                bytes = got.coerceAtMost(if (f.size > 0) f.size else got),
                                                state = FileTransferState.TRANSFERRING,
                                                speedBps = spd
                                            )
                                        }
                                    }
                                },
                                key = encKey,
                                plainTotal = if (item.size > 0) item.size else 0L
                            )
                            break
                        } catch (e: DownloadCancelledException) {
                            throw e
                        } catch (e: Exception) {
                            if (runtime.isCancelled(item.token)) throw DownloadCancelledException()
                            val msg = e.message.orEmpty()
                            if (attempt >= 3) throw e
                            if (msg.contains("416") || msg.contains("RANGE_MISMATCH")) {
                                try {
                                    part.delete()
                                } catch (_: Exception) {
                                }
                            }
                            updateTransfer(id) {
                                it.copy(message = I18n.t("连接中断，正在续传…"))
                            }
                            delay(1000)
                        }
                    }
                    clearSpeed("r:$id")
                    clearSpeed("s:$sid:${item.token}")
                    if (!part.renameTo(dest)) {
                        try {
                            part.copyTo(dest, overwrite = true)
                            part.delete()
                        } catch (_: Exception) {
                        }
                    }
                    updateTransfer(id) {
                        it.copy(
                            bytes = downloaded,
                            totalBytes = if (item.size > 0) item.size else downloaded,
                            speedBps = 0,
                            message = null,
                            localPath = dest.absolutePath
                        )
                    }
                    markSessionFile(sid, item.token, FileTransferState.DONE, bytes = if (item.size > 0) item.size else downloaded)
                    saveToDownloads(dest, safeName)
                    if (item.kind == "app") {
                        updateTransfer(id) { it.copy(status = TransferStatus.INSTALLING, message = I18n.t("正在安装…")) }
                        val res = ApkInstaller.install(context, dest)
                        if (res.success && prefs.autoDeleteAfterInstall) {
                            // 安装成功后自动清理安装包（缓存副本 + 下载目录副本）
                            try {
                                dest.delete()
                            } catch (_: Exception) {
                            }
                            deleteDownloadedCopy(safeName)
                            updateTransfer(id) {
                                it.copy(
                                    status = TransferStatus.INSTALLED,
                                    message = I18n.t("已安装 · 已自动删除安装包"),
                                    localPath = null
                                )
                            }
                            InstallCenter.setUi(InstallUi.Done(true, item.label ?: item.name, res.message + I18n.t("，已自动删除安装包")))
                        } else {
                            updateTransfer(id) {
                                it.copy(
                                    status = if (res.success) TransferStatus.INSTALLED else TransferStatus.FAILED,
                                    message = res.message
                                )
                            }
                            InstallCenter.setUi(InstallUi.Done(res.success, item.label ?: item.name, res.message))
                            if (!res.success) _events.tryEmit(I18n.t("安装失败：%s", res.message))
                        }
                    } else {
                        updateTransfer(id) {
                            it.copy(
                                status = TransferStatus.SAVED,
                                message = if (encKey != null) I18n.t("已保存到 下载/appShare · 已加密传输") else I18n.t("已保存到 下载/appShare")
                            )
                        }
                        _events.tryEmit(I18n.t("已接收文件：%s", item.name))
                    }
                } catch (_: DownloadCancelledException) {
                    clearSpeed("r:$id")
                    clearSpeed("s:$sid:${item.token}")
                    dest.delete()
                    part.delete()
                    updateTransfer(id) {
                        it.copy(status = TransferStatus.CANCELLED, message = I18n.t("已取消"), localPath = null, speedBps = 0)
                    }
                    markSessionFile(sid, item.token, FileTransferState.CANCELLED)
                } catch (e: Exception) {
                    clearSpeed("r:$id")
                    clearSpeed("s:$sid:${item.token}")
                    // 对端取消会关闭连接，稍等取消通知到达再判定是取消还是失败
                    if (!runtime.isCancelled(item.token)) delay(350)
                    if (runtime.isCancelled(item.token)) {
                        dest.delete()
                        part.delete()
                        updateTransfer(id) {
                            it.copy(status = TransferStatus.CANCELLED, message = I18n.t("对方已取消"), localPath = null, speedBps = 0)
                        }
                        markSessionFile(sid, item.token, FileTransferState.CANCELLED)
                    } else {
                        updateTransfer(id) {
                            it.copy(status = TransferStatus.FAILED, message = e.message ?: I18n.t("接收失败"), speedBps = 0)
                        }
                        markSessionFile(sid, item.token, FileTransferState.FAILED)
                        _events.tryEmit(I18n.t("接收失败：%s", e.message))
                    }
                }
            }
        } finally {
            settleSession(sid, cancelledAll = runtime.cancelAll.get())
        }
    }

    private fun addTransfer(item: TransferItem) {
        _transfers.update { list -> (listOf(item) + list).take(40) }
    }

    private fun updateTransfer(id: String, transform: (TransferItem) -> TransferItem) {
        _transfers.update { list -> list.map { if (it.id == id) transform(it) else it } }
    }

    private fun saveToDownloads(src: File, name: String): String? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, name)
                    put(MediaStore.Downloads.MIME_TYPE, guessMime(name))
                    put(MediaStore.Downloads.RELATIVE_PATH, "Download/appShare")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
                resolver.openOutputStream(uri)?.use { out ->
                    src.inputStream().use { input -> input.copyTo(out) }
                }
                val done = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
                resolver.update(uri, done, null, null)
                "下载/appShare/$name"
            } else {
                val dir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                    "appShare"
                ).apply { mkdirs() }
                src.copyTo(File(dir, name), overwrite = true)
                "下载/appShare/$name"
            }
        } catch (_: Exception) {
            null
        }
    }

    /** 删除保存到「下载/appShare」的同名副本（安装后自动删包用） */
    private fun deleteDownloadedCopy(name: String) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                val uri = MediaStore.Downloads.EXTERNAL_CONTENT_URI
                val ids = ArrayList<Long>()
                resolver.query(
                    uri,
                    arrayOf(MediaStore.Downloads._ID, MediaStore.Downloads.DISPLAY_NAME, MediaStore.Downloads.RELATIVE_PATH),
                    null, null, null
                )?.use { c ->
                    while (c.moveToNext()) {
                        val n = c.getString(1)
                        val rel = c.getString(2) ?: ""
                        if (n == name && rel.contains("appShare")) ids.add(c.getLong(0))
                    }
                }
                for (id in ids) {
                    try {
                        resolver.delete(android.content.ContentUris.withAppendedId(uri, id), null, null)
                    } catch (_: Exception) {
                    }
                }
            } else {
                val dir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                    "appShare"
                )
                File(dir, name).delete()
            }
        } catch (_: Exception) {
        }
    }

    private fun cleanupOldFiles() {
        try {
            val cutoff = System.currentTimeMillis() - 24 * 3600_000L
            listOf(outgoingDir, File(context.cacheDir, "install"), File(context.cacheDir, "local_picks")).forEach { dir ->
                dir.listFiles()?.forEach { f ->
                    if (f.lastModified() < cutoff) f.deleteRecursively()
                }
            }
            receivedDir.listFiles()?.forEach { it.deleteRecursively() }
        } catch (_: Exception) {
        }
    }
}
