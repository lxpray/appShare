package com.appshare.share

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
import com.appshare.model.OutgoingRequest
import com.appshare.model.OutgoingStatus
import com.appshare.model.Peer
import com.appshare.model.Protocol
import com.appshare.model.ShareItem
import com.appshare.model.SharePayload
import com.appshare.model.SharedFile
import com.appshare.model.TransferItem
import com.appshare.model.TransferStatus
import com.appshare.net.DiscoveryService
import com.appshare.net.HttpFileServer
import com.appshare.net.HttpRequest
import com.appshare.net.HttpResponse
import com.appshare.net.ShareClient
import com.appshare.net.ShareOutcome
import com.appshare.util.DeviceCaps
import com.appshare.util.Notifier
import com.appshare.util.queryDisplayName
import com.appshare.util.sanitizeFileName
import com.appshare.util.guessMime
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLDecoder
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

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
        selfId, { selfName }, selfModel, { serverPort }, { DeviceCaps.snapshot(context) }
    )
    val peers: StateFlow<List<Peer>> = discovery.peers

    private var server: HttpFileServer? = null
    private val started = AtomicBoolean(false)
    private var multicastLock: android.net.wifi.WifiManager.MulticastLock? = null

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
    private val receivedDir = File(context.cacheDir, "received").apply { mkdirs() }
    private val outgoingDir = File(context.cacheDir, "outgoing").apply { mkdirs() }
    private val exportDir: File by lazy {
        context.getExternalFilesDir("extracted") ?: File(context.filesDir, "extracted").apply { mkdirs() }
    }

    private val _shared = MutableStateFlow<List<SharedFile>>(emptyList())
    val shared: StateFlow<List<SharedFile>> = _shared

    private val _incoming = MutableStateFlow<SharePayload?>(null)
    val incoming: StateFlow<SharePayload?> = _incoming
    private val decisions = ConcurrentHashMap<String, CompletableDeferred<Boolean>>()

    private val _transfers = MutableStateFlow<List<TransferItem>>(emptyList())
    val transfers: StateFlow<List<TransferItem>> = _transfers

    private val _outgoing = MutableStateFlow<List<OutgoingRequest>>(emptyList())
    val outgoing: StateFlow<List<OutgoingRequest>> = _outgoing

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 32)
    val events: SharedFlow<String> = _events

    fun start() {
        if (started.getAndSet(true)) return
        acquireMulticastLock()
        cleanupOldFiles()
        registerExistingShared()
        val srv = HttpFileServer { req -> route(req) }
        serverPort = srv.start(DEFAULT_HTTP_PORT)
        server = srv
        discovery.start()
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
            if (added.isNotEmpty()) _events.tryEmit("已添加 ${added.size} 个共享文件")
        }
    }

    /** 选择文件后立即共享给指定设备（来自「附近设备」行的发送文件） */
    fun addAndShareUris(uris: List<Uri>, peerIds: List<String>) {
        scope.launch {
            val files = importSharedUris(uris)
            if (files.isEmpty()) return@launch
            val items = files.map { ShareItem(it.token, it.name, it.size, "file") }
            val title = if (items.size == 1) items[0].name else "${items.size} 个文件"
            shareItems(items, title, peerIds)
        }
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
            _events.tryEmit("提取失败：${e.message}")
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
                _events.tryEmit("所选设备均无法安装该应用，已取消发送")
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
            _events.tryEmit("提取应用失败：${e.message}")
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
        val title = if (items.size == 1) items[0].name else "${items.size} 个文件"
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
                    val entry = OutgoingRequest(
                        id = outId, requestId = reqId, peerId = peer.id, peerName = peer.name,
                        title = title, itemCount = items.size, status = OutgoingStatus.PENDING
                    )
                    _outgoing.update { list -> (listOf(entry) + list).take(30) }
                    val payload = SharePayload(
                        requestId = reqId, fromId = selfId, fromName = selfName, fromModel = selfModel,
                        fromPort = serverPort, fromHost = "", items = items
                    )
                    val outcome = ShareClient.sendShare(peer, payload)
                    val status = when (outcome) {
                        ShareOutcome.ACCEPTED -> OutgoingStatus.ACCEPTED
                        ShareOutcome.REJECTED -> OutgoingStatus.REJECTED
                        ShareOutcome.FAILED -> OutgoingStatus.FAILED
                    }
                    _outgoing.update { list -> list.map { if (it.id == outId) it.copy(status = status) else it } }
                }
            }
        }
    }

    fun addManualPeer(host: String, port: Int) {
        scope.launch {
            val res = ShareClient.ping(host, port)
            if (res != null) {
                discovery.addManual(host, port, res)
                _events.tryEmit("已添加设备：${res.name}")
            } else {
                _events.tryEmit("连接失败：$host:$port 无响应")
            }
        }
    }

    // ---------------- HTTP 服务路由 ----------------

    private fun route(req: HttpRequest): HttpResponse {
        return try {
            when {
                req.method == "GET" && req.path == "/api/ping" ->
                    HttpResponse(body = pingJson().toString().toByteArray(Charsets.UTF_8))
                req.method == "GET" && req.path == "/api/shared" ->
                    HttpResponse(body = sharedJson().toString().toByteArray(Charsets.UTF_8))
                req.method == "GET" && req.path == "/api/appinfo" ->
                    HttpResponse(body = appInfoJson(req.query).toString().toByteArray(Charsets.UTF_8))
                req.method == "POST" && req.path == "/api/share" -> handleShare(req)
                req.method == "GET" && req.path.startsWith("/api/file/") ->
                    handleFile(req.path.removePrefix("/api/file/"))
                else -> HttpResponse(code = 404, body = "{\"error\":\"not found\"}".toByteArray())
            }
        } catch (_: Exception) {
            HttpResponse(code = 500, body = "{\"error\":\"internal\"}".toByteArray())
        }
    }

    private fun pingJson(): JSONObject = JSONObject().apply {
        put("app", "appShare")
        put("ver", APP_PROTO_VERSION)
        put("id", selfId)
        put("name", selfName)
        put("model", selfModel)
        put("port", serverPort)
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
        registry.values.forEach { e ->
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

    private fun handleFile(token: String): HttpResponse {
        val entry = registry[token]
            ?: return HttpResponse(code = 404, body = "{\"error\":\"not found\"}".toByteArray())
        if (!entry.file.exists()) {
            return HttpResponse(code = 404, body = "{\"error\":\"gone\"}".toByteArray())
        }
        val ascii = entry.name.filter { it.code in 32..126 && it != '"' }.ifEmpty { "download" }
        return HttpResponse(
            code = 200,
            contentType = "application/octet-stream",
            file = entry.file,
            fileLength = entry.file.length(),
            extraHeaders = mapOf("Content-Disposition" to "attachment; filename=\"$ascii\"")
        )
    }

    private fun handleShare(req: HttpRequest): HttpResponse {
        val json = try {
            JSONObject(String(req.body, Charsets.UTF_8))
        } catch (_: Exception) {
            null
        }
        val payload = json?.let { Protocol.payloadFromJson(it, req.remoteHost) }
            ?: return HttpResponse(code = 400, body = "{\"accepted\":false,\"reason\":\"bad request\"}".toByteArray())

        val accepted = runBlocking {
            withTimeoutOrNull(120_000L) {
                val deferred = CompletableDeferred<Boolean>()
                decisions[payload.requestId] = deferred
                _incoming.value = payload
                Notifier.showIncoming(context, payload)
                deferred.await()
            } ?: false
        }
        if (_incoming.value?.requestId == payload.requestId) _incoming.value = null
        decisions.remove(payload.requestId)
        Notifier.cancelIncoming(context)
        val body = JSONObject().put("accepted", accepted).toString().toByteArray(Charsets.UTF_8)
        return HttpResponse(body = body)
    }

    fun acceptIncoming() {
        val payload = _incoming.value ?: return
        _incoming.value = null
        Notifier.cancelIncoming(context)
        decisions.remove(payload.requestId)?.complete(true)
        scope.launch { receive(payload) }
    }

    fun declineIncoming() {
        val payload = _incoming.value ?: return
        _incoming.value = null
        Notifier.cancelIncoming(context)
        decisions.remove(payload.requestId)?.complete(false)
    }

    // ---------------- 接收：下载 + 保存 + 自动安装 ----------------

    private suspend fun receive(p: SharePayload) {
        for (item in p.items) {
            val id = UUID.randomUUID().toString()
            val safeName = sanitizeFileName(item.name)
            addTransfer(
                TransferItem(
                    id = id, name = item.name, kind = item.kind, label = item.label,
                    packageName = item.packageName, versionName = item.versionName,
                    peerName = p.fromName, totalBytes = item.size, status = TransferStatus.DOWNLOADING
                )
            )
            val dest = File(receivedDir, "${id.take(6)}_$safeName")
            try {
                val downloaded = ShareClient.download(p.fromHost, p.fromPort, item.token, dest) { got, total ->
                    updateTransfer(id) {
                        it.copy(bytes = got, totalBytes = if (total > 0) total else it.totalBytes)
                    }
                }
                updateTransfer(id) { it.copy(bytes = downloaded, localPath = dest.absolutePath) }
                saveToDownloads(dest, safeName)
                if (item.kind == "app") {
                    updateTransfer(id) { it.copy(status = TransferStatus.INSTALLING, message = "正在安装…") }
                    val res = ApkInstaller.install(context, dest)
                    updateTransfer(id) {
                        it.copy(
                            status = if (res.success) TransferStatus.INSTALLED else TransferStatus.FAILED,
                            message = res.message
                        )
                    }
                    InstallCenter.setUi(InstallUi.Done(res.success, item.label ?: item.name, res.message))
                    if (!res.success) _events.tryEmit("安装失败：${res.message}")
                } else {
                    updateTransfer(id) {
                        it.copy(status = TransferStatus.SAVED, message = "已保存到 下载/appShare")
                    }
                    _events.tryEmit("已接收文件：${item.name}")
                }
            } catch (e: Exception) {
                updateTransfer(id) {
                    it.copy(status = TransferStatus.FAILED, message = e.message ?: "接收失败")
                }
                _events.tryEmit("接收失败：${e.message}")
            }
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
