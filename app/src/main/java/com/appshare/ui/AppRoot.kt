package com.appshare.ui


import com.appshare.I18n
import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.appshare.App
import com.appshare.MainActivity
import com.appshare.data.AppItem
import com.appshare.data.InstalledApps
import com.appshare.install.ApkInstaller
import com.appshare.install.InstallCenter
import com.appshare.install.InstallUi
import com.appshare.install.ObbChoice
import com.appshare.install.ObbInstaller
import com.appshare.model.OutgoingStatus
import com.appshare.model.Peer
import com.appshare.model.SharedFile
import com.appshare.model.TransferStatus
import com.appshare.share.CompatLevel
import com.appshare.share.PeerCompat
import com.appshare.util.NetUtils
import com.appshare.util.formatSize
import com.appshare.util.uriListToFiles
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

data class PeerPickerRequest(
    val kind: String,
    val app: AppItem? = null,
    val apps: List<AppItem> = emptyList(),
    val files: List<SharedFile> = emptyList(),
    val text: String? = null,
    val title: String = ""
)

fun openInstallSettings(context: Context) {
    try {
        val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    } catch (_: Exception) {
    }
}

@Composable
fun AppRoot() {
    val context = LocalContext.current
    val app = context.applicationContext as App
    val engine = app.engine
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var tab by rememberSaveable { mutableStateOf(0) }
    var apps by remember { mutableStateOf<List<AppItem>?>(null) }
    var refreshing by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var showSystem by remember { mutableStateOf(false) }
    var selectedApp by remember { mutableStateOf<AppItem?>(null) }
    var extracting by remember { mutableStateOf(false) }
    var exportResult by remember { mutableStateOf<Pair<String, String>?>(null) }
    var peerPicker by remember { mutableStateOf<PeerPickerRequest?>(null) }
    var addPeerDialog by remember { mutableStateOf(false) }
    var showTextDialog by remember { mutableStateOf(false) }
    var renameDialog by remember { mutableStateOf(false) }
    var showPermDialog by remember { mutableStateOf(false) }
    var pendingInstall by remember { mutableStateOf<(() -> Unit)?>(null) }
    var batchStart by remember { mutableStateOf<Long?>(null) }
    var batchTitle by remember { mutableStateOf("") }
    var canInstall by remember { mutableStateOf(ApkInstaller.canInstall(context)) }
    var obbCanWrite by remember { mutableStateOf(ObbInstaller.hasAccess(context)) }
    var peerForFiles by remember { mutableStateOf<Peer?>(null) }
    var deviceName by remember { mutableStateOf(app.prefs.deviceName) }
    var showTheme by remember { mutableStateOf(false) }
    var pendingShareAction by remember { mutableStateOf<String?>(null) }
    val themeMode by app.themeMode.collectAsState()
    val shortcut by app.shortcut.collectAsState()
    val wide = LocalConfiguration.current.screenWidthDp >= 600

    val peers by engine.peers.collectAsState()
    val sessions by engine.sessions.collectAsState()
    val sharedFiles by engine.shared.collectAsState()
    val incoming by engine.incoming.collectAsState()
    val transfers by engine.transfers.collectAsState()
    val outgoing by engine.outgoing.collectAsState()
    val installUi by InstallCenter.ui.collectAsState()
    val obbPrompt by InstallCenter.obbPrompt.collectAsState()
    val resumeTick by app.resumeTick.collectAsState()
    val systemShare by engine.systemShare.collectAsState()
    val pinPrompt by engine.pinPrompt.collectAsState()
    val trustedDevices by engine.trustedDevices.collectAsState()
    val autoDeleteInstall by engine.autoDeleteAfterInstall.collectAsState()
    val p2pState by engine.p2pState.collectAsState()
    val boxes by engine.boxes.collectAsState()
    val running by engine.running.collectAsState()
    val ips = remember { NetUtils.netInfo().ips }
    val serverPort = engine.serverPort

    LaunchedEffect(shortcut?.id) {
        val s = shortcut ?: return@LaunchedEffect
        when (s.type) {
            MainActivity.SHORTCUT_SEND_TEXT -> {
                tab = 1
                showTextDialog = true
                app.clearShortcut()
            }
            MainActivity.SHORTCUT_OPEN_WEB -> {
                tab = 1
                pendingShareAction = MainActivity.SHORTCUT_OPEN_WEB
            }
            MainActivity.SHORTCUT_WIFI_DIRECT -> {
                tab = 1
                pendingShareAction = MainActivity.SHORTCUT_WIFI_DIRECT
            }
            else -> app.clearShortcut()
        }
    }

    LaunchedEffect(systemShare?.id) {
        if (systemShare != null) tab = 1
    }

    LaunchedEffect(Unit) {
        if (apps == null) apps = InstalledApps.load(context)
    }

    fun reloadApps() {
        if (refreshing) return
        scope.launch {
            refreshing = true
            val started = System.currentTimeMillis()
            val loaded = try {
                InstalledApps.load(context)
            } catch (_: Exception) {
                emptyList()
            }
            // 下拉指示器至少停留一小段时间，避免一闪而过
            val elapsed = System.currentTimeMillis() - started
            if (elapsed < 500) delay(500 - elapsed)
            apps = loaded
            refreshing = false
        }
    }

    LaunchedEffect(Unit) {
        engine.events.collect { msg ->
            scope.launch { snackbarHostState.showSnackbar(msg) }
        }
    }

    LaunchedEffect(resumeTick) {
        canInstall = ApkInstaller.canInstall(context)
        obbCanWrite = ObbInstaller.hasAccess(context)
        // 首次安装后去系统授权再返回时，列表若仍为空则自动重载一次
        if (resumeTick > 0 && apps?.isEmpty() == true) reloadApps()
        val pending = pendingInstall
        if (pending != null && canInstall) {
            pendingInstall = null
            pending()
        }
    }

    LaunchedEffect(installUi) {
        val ui = installUi
        if (ui is InstallUi.Done && ui.success) {
            scope.launch { snackbarHostState.showSnackbar(I18n.t("已安装：%s", ui.name)) }
        }
    }

    LaunchedEffect(outgoing, batchStart) {
        val start = batchStart ?: return@LaunchedEffect
        val rel = outgoing.filter { it.time >= start - 1500 }
        if (rel.isNotEmpty() && rel.none { it.status == OutgoingStatus.PENDING }) {
            delay(2600)
            if (batchStart == start) batchStart = null
        }
    }

    fun launchInstall(files: List<File>) {
        if (files.isEmpty()) return
        scope.launch {
            for (f in files) {
                InstallCenter.setUi(InstallUi.Busy(I18n.t("准备安装…"), f.name))
                val res = ApkInstaller.install(context, f)
                InstallCenter.setUi(InstallUi.Done(res.success, f.name, res.message))
            }
        }
    }

    fun startInstall(files: List<File>) {
        if (files.isEmpty()) return
        if (!ApkInstaller.canInstall(context)) {
            pendingInstall = { launchInstall(files) }
            showPermDialog = true
            return
        }
        launchInstall(files)
    }

    val installPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch {
                val dir = File(context.cacheDir, "local_picks/${System.currentTimeMillis()}").apply { mkdirs() }
                val files = uriListToFiles(context, uris, dir)
                if (files.isEmpty()) {
                    snackbarHostState.showSnackbar(I18n.t("读取所选文件失败"))
                } else {
                    startInstall(files)
                }
            }
        }
    }

    val addSharedPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) engine.addSharedUris(uris)
    }

    val writePermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        obbCanWrite = ObbInstaller.hasAccess(context)
        if (granted) app.bumpResume()
    }

    val sendToPeerPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val peer = peerForFiles
        peerForFiles = null
        if (uris.isNotEmpty() && peer != null) {
            batchStart = System.currentTimeMillis()
            batchTitle = I18n.t("发送文件给 %s", peer.name)
            engine.addAndShareUris(uris, listOf(peer.id))
        }
    }

    val activeTransferCount = transfers.count {
        it.status == TransferStatus.DOWNLOADING || it.status == TransferStatus.INSTALLING
    }
    val header: @Composable () -> Unit = {
        AppHeader(
            subtitle = when (tab) {
                0 -> I18n.t("提取 · 一键共享")
                1 -> I18n.t("局域网文件服务")
                else -> I18n.t("文件 · 接收记录")
            },
            deviceName = deviceName,
            onDeviceClick = { renameDialog = true },
            onThemeClick = { showTheme = true }
        )
    }
    val tabContent: @Composable () -> Unit = {
        when (tab) {
            0 -> AppsScreen(
                apps = apps,
                refreshing = refreshing,
                onRefresh = { reloadApps() },
                query = query,
                onQueryChange = { query = it },
                showSystem = showSystem,
                onShowSystemChange = { showSystem = it },
                onSelectApp = { selectedApp = it },
                onBatchShare = { apps ->
                    peerPicker = PeerPickerRequest(
                        kind = "apps",
                        apps = apps,
                        title = I18n.t("一键共享 %s 个应用", apps.size)
                    )
                }
            )

            1 -> ShareScreen(
                sessions = sessions,
                sharedFiles = sharedFiles,
                peers = peers,
                serverPort = serverPort,
                ips = ips,
                deviceId = engine.selfId,
                deviceName = deviceName,
                onAddFiles = { addSharedPicker.launch(arrayOf("*/*")) },
                onSendText = { showTextDialog = true },
                boxes = boxes,
                onCreateBox = { uris, ttlMs, singleUse -> engine.createBoxFromUris(uris, ttlMs, singleUse) },
                onRemoveBox = { boxId -> engine.removeBox(boxId) },
                onRemoveShared = { engine.removeShared(it.token) },
                onShareFile = {
                    peerPicker = PeerPickerRequest(kind = "file", files = listOf(it), title = I18n.t("共享文件"))
                },
                onSendFilesToPeer = { p ->
                    peerForFiles = p
                    sendToPeerPicker.launch(arrayOf("*/*"))
                },
                onAddManualPeer = { addPeerDialog = true },
                onRefreshNearby = { engine.refreshPeers() },
                onAddPeerFromQr = { raw -> engine.addPeerFromQr(raw) },
                trustedDevices = trustedDevices,
                onRemoveTrusted = { engine.removeTrustedDevice(it) },
                p2pState = p2pState,
                onP2pDiscover = { engine.startP2pDiscovery() },
                onP2pStopDiscover = { engine.stopP2pDiscovery() },
                onP2pConnect = { address, name -> engine.connectP2p(address, name) },
                onP2pDisconnect = { engine.disconnectP2p() },
                onCancelSessionFile = { sid, token -> engine.cancelSessionFile(sid, token) },
                onCancelSessionAll = { sid -> engine.cancelSessionAll(sid) },
                wide = wide,
                running = running,
                onStartService = {
                    try {
                        androidx.core.content.ContextCompat.startForegroundService(
                            context, Intent(context, com.appshare.service.ShareService::class.java)
                        )
                    } catch (_: Exception) {
                    }
                },
                pendingAction = pendingShareAction,
                onActionHandled = {
                    pendingShareAction = null
                    app.clearShortcut()
                }
            )

            else -> FilesScreen(
                installUi = installUi,
                canInstall = canInstall,
                transfers = transfers,
                autoDeleteAfterInstall = autoDeleteInstall,
                onAutoDeleteChange = { engine.setAutoDeleteAfterInstall(it) },
                onPickInstall = { installPicker.launch(arrayOf("*/*")) },
                onRetryInstall = { t ->
                    t.localPath?.let { p -> startInstall(listOf(File(p))) }
                },
                onCancelTransfer = { t ->
                    val sid = t.sessionId
                    val token = t.token
                    if (sid != null && token != null) engine.cancelSessionFile(sid, token)
                },
                onOpenInstallSettings = { openInstallSettings(context) }
            )
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            if (!wide) {
                AppBottomBar(
                    tab = tab,
                    onSelect = { tab = it },
                    pendingCount = activeTransferCount,
                    peerCount = peers.size
                )
            }
        }
    ) { padding ->
        if (wide) {
            Row(Modifier.fillMaxSize().padding(padding)) {
                AppNavRail(
                    tab = tab,
                    onSelect = { tab = it },
                    pendingCount = activeTransferCount,
                    peerCount = peers.size
                )
                Box(
                    Modifier.weight(1f).fillMaxHeight(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    Column(Modifier.fillMaxHeight().widthIn(max = 1080.dp)) {
                        header()
                        Box(Modifier.fillMaxSize()) { tabContent() }
                    }
                }
            }
        } else {
            Column(Modifier.fillMaxSize().padding(padding)) {
                header()
                Box(Modifier.fillMaxSize()) { tabContent() }
            }
        }
    }

    selectedApp?.let { item ->
        AppActionSheet(
            app = item,
            extracting = extracting,
            onDismiss = { if (!extracting) selectedApp = null },
            onOneClickShare = {
                peerPicker = PeerPickerRequest(kind = "app", app = item, title = I18n.t("一键共享 · %s", item.label))
                selectedApp = null
            },
            onExport = { asBundle ->
                if (!extracting) {
                    extracting = true
                    scope.launch {
                        val res = engine.exportApp(item.packageName, asBundle)
                        extracting = false
                        if (res != null) {
                            selectedApp = null
                            exportResult = res.outputFile.name to res.outputFile.absolutePath
                        }
                    }
                }
            }
        )
    }

    peerPicker?.let { req ->
        val subtitle = when {
            req.app != null -> I18n.t("应用 · v%s · %s", req.app.versionName.ifEmpty { "-" }, formatSize(req.app.sizeBytes))
            req.apps.isNotEmpty() -> {
                val names = req.apps.take(3).joinToString(I18n.listSep()) { it.label }
                val suffix = if (req.apps.size > 3) I18n.t(" 等 %s 个应用", req.apps.size) else I18n.t(" · %s 个应用", req.apps.size)
                names.let { if (it.length > 30) it.take(30) + "…" else it } + suffix
            }
            req.kind == "text" -> I18n.t("文本 · %s 字 · %s", req.text.orEmpty().length, com.appshare.util.textPreview(req.text.orEmpty(), 24))
            else -> req.files.joinToString(I18n.listSep()) { it.name }.let { if (it.length > 42) it.take(42) + "…" else it }
        }
        PeerPickerSheet(
            title = req.title,
            subtitle = subtitle,
            peers = peers,
            checkPeer = { peer ->
                val pkg = req.app?.packageName
                when {
                    pkg != null -> engine.checkPeerForApp(peer, pkg)
                    req.apps.isNotEmpty() -> {
                        var blocked: PeerCompat? = null
                        for (a in req.apps) {
                            val r = engine.checkPeerForApp(peer, a.packageName)
                            if (r.blocked) {
                                blocked = r
                                break
                            }
                        }
                        blocked ?: PeerCompat(CompatLevel.OK)
                    }
                    else -> PeerCompat(CompatLevel.OK)
                }
            },
            onDismiss = { peerPicker = null },
            onAddManual = { addPeerDialog = true },
            onRefresh = { engine.refreshPeers() },
            onSend = { ids ->
                val start = System.currentTimeMillis()
                peerPicker = null
                batchStart = start
                batchTitle = req.title
                val appItem = req.app
                if (appItem != null) {
                    scope.launch { engine.shareApp(appItem.packageName, ids) }
                } else if (req.apps.isNotEmpty()) {
                    scope.launch { engine.shareApps(req.apps.map { it.packageName }, ids) }
                } else if (req.kind == "text") {
                    engine.shareText(req.text.orEmpty(), ids)
                } else {
                    engine.shareFiles(req.files, ids)
                }
            }
        )
    }

    systemShare?.let { req ->
        PeerPickerSheet(
            title = I18n.t("分享到附近设备"),
            subtitle = if (req.uris.isNotEmpty()) {
                req.title.let { if (it.length > 42) it.take(42) + "…" else it }
            } else {
                I18n.t("文本 · ") + req.text.orEmpty().replace("\n", " ").take(30)
            },
            peers = peers,
            checkPeer = { PeerCompat(CompatLevel.OK) },
            onDismiss = { engine.dismissSystemShare() },
            onAddManual = { addPeerDialog = true },
            onRefresh = { engine.refreshPeers() },
            onSend = { ids ->
                batchStart = System.currentTimeMillis()
                batchTitle = I18n.t("分享 · %s", req.title)
                engine.sendSystemShare(ids)
            }
        )
    }

    batchStart?.let { start ->
        val rel = outgoing.filter { it.time >= start - 1500 }
        SendingDialog(title = batchTitle, items = rel, onDismiss = { batchStart = null })
    }

    incoming?.let { prompt ->
        IncomingShareDialog(
            prompt = prompt,
            onAccept = { trust ->
                engine.acceptIncoming(trust)
                tab = 2
            },
            onDecline = { engine.declineIncoming() }
        )
    }

    pinPrompt?.let { p ->
        PinPromptDialog(
            prompt = p,
            onSubmit = { pin -> engine.submitPin(pin) },
            onCancel = { engine.cancelPin() }
        )
    }

    if (showPermDialog) {
        InstallPermissionDialog(
            onDismiss = {
                showPermDialog = false
                pendingInstall = null
            },
            onOpenSettings = {
                showPermDialog = false
                openInstallSettings(context)
            }
        )
    }

    obbPrompt?.let { prompt ->
        ObbInstallDialog(
            prompt = prompt,
            canWrite = obbCanWrite,
            onRequestAccess = {
                if (Build.VERSION.SDK_INT in 23..28) {
                    writePermLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                } else {
                    ObbInstaller.openAccessSettings(context)
                }
            },
            onWithObb = { InstallCenter.answerObb(ObbChoice.WITH_OBB) },
            onApkOnly = { InstallCenter.answerObb(ObbChoice.APK_ONLY) },
            onCancel = { InstallCenter.answerObb(ObbChoice.CANCEL) }
        )
    }

    if (showTextDialog) {
        SendTextDialog(
            onDismiss = { showTextDialog = false },
            onSend = { text ->
                showTextDialog = false
                peerPicker = PeerPickerRequest(kind = "text", text = text, title = I18n.t("发送文本"))
            }
        )
    }

    if (addPeerDialog) {
        AddPeerDialog(
            onDismiss = { addPeerDialog = false },
            onAdd = { host, port ->
                addPeerDialog = false
                engine.addManualPeer(host, port)
            }
        )
    }

    if (showTheme) {
        AppearanceDialog(
            current = themeMode,
            onSelect = { app.setThemeMode(it) },
            onDismiss = { showTheme = false }
        )
    }

    if (renameDialog) {
        RenameDeviceDialog(
            current = deviceName,
            onDismiss = { renameDialog = false },
            onConfirm = { n ->
                deviceName = n
                engine.renameDevice(n)
                renameDialog = false
            }
        )
    }

    exportResult?.let { pair ->
        ExportResultDialog(
            name = pair.first,
            path = pair.second,
            onDismiss = { exportResult = null }
        )
    }
}
