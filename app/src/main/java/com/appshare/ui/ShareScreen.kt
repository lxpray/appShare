package com.appshare.ui


import com.appshare.I18n
import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddLink
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Notes
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.appshare.MainActivity
import androidx.core.content.ContextCompat
import com.appshare.model.FileTransferState
import com.appshare.model.Peer
import com.appshare.model.SessionFile
import com.appshare.model.SessionStatus
import com.appshare.model.ShareBox
import com.appshare.model.SharedFile
import com.appshare.model.TransferDir
import com.appshare.model.TransferSession
import com.appshare.model.TrustedDevice
import com.appshare.net.P2pState
import com.appshare.util.DeviceCaps
import com.appshare.util.QrCodec
import com.appshare.util.formatEta
import com.appshare.util.formatSize
import com.appshare.util.formatSpeed
import com.appshare.util.queryDisplayName
import kotlinx.coroutines.delay

@Composable
fun ShareScreen(
    sessions: List<TransferSession>,
    sharedFiles: List<SharedFile>,
    peers: List<Peer>,
    serverPort: Int,
    ips: List<String>,
    deviceId: String,
    deviceName: String,
    onAddFiles: () -> Unit,
    onSendText: () -> Unit,
    boxes: List<ShareBox>,
    onCreateBox: (List<Uri>, Long, Boolean) -> Unit,
    onRemoveBox: (String) -> Unit,
    onRemoveShared: (SharedFile) -> Unit,
    onShareFile: (SharedFile) -> Unit,
    onSendFilesToPeer: (Peer) -> Unit,
    onAddManualPeer: () -> Unit,
    onRefreshNearby: () -> Unit,
    onAddPeerFromQr: (String) -> Unit,
    trustedDevices: List<TrustedDevice>,
    onRemoveTrusted: (String) -> Unit,
    p2pState: P2pState,
    onP2pDiscover: () -> Unit,
    onP2pStopDiscover: () -> Unit,
    onP2pConnect: (String, String) -> Unit,
    onP2pDisconnect: () -> Unit,
    onCancelSessionFile: (String, String) -> Unit,
    onCancelSessionAll: (String) -> Unit,
    wide: Boolean = false,
    running: Boolean = true,
    onStartService: () -> Unit = {},
    pendingAction: String? = null,
    onActionHandled: () -> Unit = {},
) {
    val context = LocalContext.current
    var nearbyRefreshing by remember { mutableStateOf(false) }
    var showMyQr by remember { mutableStateOf(false) }
    var showScanner by remember { mutableStateOf(false) }
    var showTrusted by remember { mutableStateOf(false) }
    val cameraPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            showScanner = true
        } else {
            Toast.makeText(context, I18n.t("需要相机权限才能扫码"), Toast.LENGTH_SHORT).show()
        }
    }
    val openScanner = {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            showScanner = true
        } else {
            cameraPermLauncher.launch(Manifest.permission.CAMERA)
        }
    }
    // ---- WLAN 直连 ----
    var showP2p by remember { mutableStateOf(false) }
    val p2pPermissions = remember {
        if (Build.VERSION.SDK_INT >= 33) {
            // Android 13+ 需要「附近设备」；部分系统（如小米）搜索 WLAN 直连仍要求精确定位权限
            arrayOf(Manifest.permission.NEARBY_WIFI_DEVICES, Manifest.permission.ACCESS_FINE_LOCATION)
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }
    val p2pHasPermission = p2pPermissions.all {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }
    val p2pPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val granted = p2pPermissions.all {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }
        if (granted) {
            showP2p = true
            onP2pDiscover()
        } else {
            showP2p = true
            Toast.makeText(context, I18n.t("需要授予权限才能搜索 WLAN 直连设备"), Toast.LENGTH_SHORT).show()
        }
    }
    val openP2p = {
        if (p2pPermissions.all {
                ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
            }
        ) {
            showP2p = true
            onP2pDiscover()
        } else {
            p2pPermLauncher.launch(p2pPermissions)
        }
    }
    val openWifiSettings = {
        try {
            context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
        }
    }
    val openLocationSettings = {
        try {
            context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
        }
    }
    val openAppSettings = {
        try {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (_: Exception) {
        }
    }
    // ---- 分享箱 ----
    var pendingBoxUris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var qrBox by remember { mutableStateOf<ShareBox?>(null) }
    var boxTick by remember { mutableStateOf(System.currentTimeMillis()) }
    val boxPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) pendingBoxUris = uris
    }
    val hostIp = ips.firstOrNull()
    fun boxUrl(box: ShareBox): String? =
        hostIp?.takeIf { it.isNotBlank() && serverPort > 0 }?.let { "http://$it:$serverPort/box?code=${box.code}" }
    val copyText: (String, String) -> Unit = { label, text ->
        try {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            cm?.setPrimaryClip(ClipData.newPlainText(label, text))
            Toast.makeText(context, I18n.t("已复制%s", label), Toast.LENGTH_SHORT).show()
        } catch (_: Exception) {
            Toast.makeText(context, I18n.t("复制失败"), Toast.LENGTH_SHORT).show()
        }
    }
    LaunchedEffect(Unit) {
        while (true) {
            delay(15_000)
            boxTick = System.currentTimeMillis()
        }
    }
    LaunchedEffect(nearbyRefreshing) {
        if (nearbyRefreshing) {
            delay(1200)
            nearbyRefreshing = false
        }
    }
    LaunchedEffect(pendingAction) {
        when (pendingAction) {
            MainActivity.SHORTCUT_OPEN_WEB -> {
                showMyQr = true
                onActionHandled()
            }
            MainActivity.SHORTCUT_WIFI_DIRECT -> {
                openP2p()
                onActionHandled()
            }
        }
    }
    val activeSessions = sessions.filter {
        it.status == SessionStatus.WAITING || it.status == SessionStatus.TRANSFERRING
    }
    val serviceCard: @Composable () -> Unit = {
        ServiceCard(
            port = serverPort,
            running = running,
            onStartService = onStartService,
            peerCount = peers.size,
            ips = ips,
            onShowQr = { showMyQr = true },
            onScan = { openScanner() },
            trustedCount = trustedDevices.size,
            onShowTrusted = { showTrusted = true },
            onWifiDirect = { openP2p() }
        )
    }
    val leftItems: LazyListScope.() -> Unit = {
        if (activeSessions.isNotEmpty()) {
            item { SectionHeader(I18n.t("传输中"), count = activeSessions.size) }
            items(activeSessions, key = { it.id }) { s ->
                SessionCard(
                    session = s,
                    onCancelFile = { token -> onCancelSessionFile(s.id, token) },
                    onCancelAll = { onCancelSessionAll(s.id) }
                )
            }
        }
        item {
            SectionHeader(I18n.t("共享文件"), action = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onSendText) {
                        Icon(Icons.Rounded.Notes, contentDescription = null, modifier = Modifier.size(17.dp))
                        Text(I18n.t("发送文本"), fontSize = 13.sp)
                    }
                    TextButton(onClick = onAddFiles) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text(I18n.t("添加文件"), fontSize = 13.sp)
                    }
                }
            })
        }
        if (sharedFiles.isEmpty()) {
            item {
                EmptyCard(
                    Icons.Rounded.FolderOpen,
                    I18n.t("还没有共享文件"),
                    I18n.t("添加任意文件（文档、图片、视频、安装包…）\n即可通过局域网共享给其他 appShare 用户")
                )
            }
        } else {
            items(sharedFiles, key = { it.token }) { f ->
                SharedFileRow(f, onShare = { onShareFile(f) }, onRemove = { onRemoveShared(f) })
            }
        }
        item {
            SectionHeader(I18n.t("分享箱"), action = {
                TextButton(onClick = { boxPicker.launch(arrayOf("*/*")) }) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text(I18n.t("新建分享箱"), fontSize = 13.sp)
                }
            })
        }
        if (boxes.isEmpty()) {
            item {
                EmptyCard(
                    Icons.Rounded.Inbox,
                    I18n.t("还没有分享箱"),
                    I18n.t("把文件放进分享箱并生成 6 位取件码\n电脑或手机浏览器打开本机地址输入取件码即可下载")
                )
            }
        } else {
            items(boxes, key = { it.id }) { b ->
                ShareBoxCard(
                    box = b,
                    now = boxTick,
                    onCopy = { copyText(I18n.t("取件码"), b.code.chunked(3).joinToString(" ")) },
                    onCopyLink = {
                        val url = boxUrl(b)
                        if (url != null) copyText(I18n.t("取件链接"), url)
                        else Toast.makeText(context, I18n.t("未连接 Wi-Fi，无法生成取件链接"), Toast.LENGTH_SHORT).show()
                    },
                    onShowQr = { qrBox = b },
                    onRemove = { onRemoveBox(b.id) }
                )
            }
        }
    }
    val rightItems: LazyListScope.() -> Unit = {
        item {
            SectionHeader(I18n.t("附近设备"), action = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        onClick = {
                            if (!nearbyRefreshing) {
                                nearbyRefreshing = true
                                onRefreshNearby()
                            }
                        }
                    ) {
                        if (nearbyRefreshing) {
                            CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(17.dp))
                        }
                        Spacer(Modifier.width(3.dp))
                        Text(I18n.t("刷新"), fontSize = 13.sp)
                    }
                    TextButton(onClick = onAddManualPeer) {
                        Icon(Icons.Rounded.AddLink, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text(I18n.t("手动连接"), fontSize = 13.sp)
                    }
                }
            })
        }
        if (peers.isEmpty()) {
            item {
                EmptyCard(
                    Icons.Rounded.Wifi,
                    if (nearbyRefreshing) I18n.t("正在搜索附近设备…") else I18n.t("未发现附近设备"),
                    I18n.t("请确保两台设备连接同一 Wi-Fi\n且对方已打开 appShare，然后点上方「刷新」重试")
                )
            }
        } else {
            items(peers, key = { it.id }) { p ->
                PeerRow(p) { onSendFilesToPeer(p) }
            }
        }
    }
    if (wide) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp)) {
                serviceCard()
            }
            Row(Modifier.fillMaxSize()) {
                LazyColumn(
                    Modifier.weight(1f).fillMaxHeight(),
                    contentPadding = PaddingValues(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    leftItems()
                    item { Spacer(Modifier.height(4.dp)) }
                }
                LazyColumn(
                    Modifier.weight(1f).fillMaxHeight(),
                    contentPadding = PaddingValues(start = 8.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    rightItems()
                    item { Spacer(Modifier.height(4.dp)) }
                }
            }
        }
    } else {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item { serviceCard() }
            leftItems()
            rightItems()
            item { Spacer(Modifier.height(8.dp)) }
        }
    }

    if (showMyQr) {
        MyQrDialog(
            host = ips.firstOrNull(),
            port = serverPort,
            deviceId = deviceId,
            deviceName = deviceName,
            onDismiss = { showMyQr = false }
        )
    }
    if (showTrusted) {
        TrustedDevicesDialog(
            devices = trustedDevices,
            onRemove = { onRemoveTrusted(it.id) },
            onDismiss = { showTrusted = false }
        )
    }
    if (pendingBoxUris.isNotEmpty()) {
        val names = remember(pendingBoxUris) {
            pendingBoxUris.map { uri -> queryDisplayName(context, uri) ?: I18n.t("文件") }
        }
        CreateBoxDialog(
            fileNames = names,
            onDismiss = { pendingBoxUris = emptyList() },
            onCreate = { ttlMs, singleUse ->
                onCreateBox(pendingBoxUris, ttlMs, singleUse)
                pendingBoxUris = emptyList()
            }
        )
    }
    qrBox?.let { b ->
        BoxQrDialog(
            box = b,
            url = boxUrl(b),
            onDismiss = { qrBox = null }
        )
    }
    if (showP2p) {
        WifiDirectDialog(
            state = p2pState,
            needsPermission = !p2pHasPermission,
            onRequestPermission = { p2pPermLauncher.launch(p2pPermissions) },
            onStartDiscover = onP2pDiscover,
            onConnect = { d -> onP2pConnect(d.address, d.name) },
            onDisconnect = onP2pDisconnect,
            onOpenWifiSettings = openWifiSettings,
            onOpenLocationSettings = openLocationSettings,
            onOpenAppSettings = openAppSettings,
            onDismiss = {
                showP2p = false
                onP2pStopDiscover()
            }
        )
    }
    if (showScanner) {
        QrScannerDialog(
            onDismiss = { showScanner = false },
            onDecoded = { raw ->
                val peer = QrCodec.parse(raw)
                if (peer == null) {
                    Toast.makeText(context, I18n.t("不是 appShare 连接二维码"), Toast.LENGTH_SHORT).show()
                    false
                } else {
                    showScanner = false
                    onAddPeerFromQr(raw)
                    true
                }
            }
        )
    }
}

@Composable
private fun MyQrDialog(
    host: String?,
    port: Int,
    deviceId: String,
    deviceName: String,
    onDismiss: () -> Unit
) {
    val qr = remember(host, port, deviceId, deviceName) {
        if (host == null || port <= 0) null else QrCodec.encode(QrCodec.connectUri(host, port, deviceId, deviceName), 720)
    }
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surface) {
            Column(
                Modifier.fillMaxWidth().padding(22.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(I18n.t("我的连接二维码"), fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(3.dp))
                Text(
                    I18n.t("%s · 局域网互传", deviceName),
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(16.dp))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color.White)
                        .padding(10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (qr != null) {
                        Image(
                            bitmap = qr,
                            contentDescription = I18n.t("连接二维码"),
                            modifier = Modifier.size(232.dp)
                        )
                    } else {
                        Text(
                            I18n.t("未连接 Wi-Fi，无法生成二维码"),
                            color = Color.Black,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(horizontal = 24.dp, vertical = 40.dp)
                        )
                    }
                }
                Spacer(Modifier.height(14.dp))
                Text(
                    if (host != null && port > 0) I18n.t("本机地址  %s:%s", host, port) else I18n.t("请先连接 Wi-Fi 或热点"),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    I18n.t("让对方打开 appShare →「共享」→「扫码连接」\n扫描此二维码即可直接添加本机"),
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    lineHeight = 16.sp
                )
                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth().height(46.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text(I18n.t("关闭"))
                }
            }
        }
    }
}

@Composable
private fun SessionCard(
    session: TransferSession,
    onCancelFile: (String) -> Unit,
    onCancelAll: () -> Unit
) {
    val outgoing = session.dir == TransferDir.OUTGOING
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(MaterialTheme.colorScheme.surface)
            .padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        if (outgoing) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.secondaryContainer
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    if (outgoing) Icons.Rounded.Upload else Icons.Rounded.Download,
                    contentDescription = null,
                    tint = if (outgoing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(19.dp)
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    session.title,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    buildString {
                        append(if (outgoing) I18n.t("目标设备：") else I18n.t("来源设备："))
                        append(session.peerName)
                        if (session.files.any { it.kind != "text" }) {
                            append(if (session.encrypted) I18n.t(" · 已加密") else I18n.t(" · 未加密"))
                        }
                        append(" · ")
                        append(
                            when (session.status) {
                                SessionStatus.WAITING -> I18n.t("等待对方确认…")
                                SessionStatus.TRANSFERRING -> I18n.t("传输中")
                                SessionStatus.COMPLETED -> I18n.t("已完成")
                                SessionStatus.CANCELLED -> I18n.t("已取消")
                                SessionStatus.REJECTED -> session.message ?: I18n.t("对方已拒绝")
                                SessionStatus.FAILED -> session.message ?: I18n.t("传输失败")
                            }
                        )
                        if (session.status == SessionStatus.TRANSFERRING) {
                            append(" · ${session.files.count { it.state == FileTransferState.DONE }}/${session.files.size}")
                        }
                    },
                    fontSize = 11.sp,
                    color = if (session.status == SessionStatus.FAILED || session.status == SessionStatus.REJECTED)
                        MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            TextButton(onClick = onCancelAll) {
                Text(I18n.t("全部取消"), fontSize = 12.sp, color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
            }
        }
        Spacer(Modifier.height(8.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            session.files.forEach { f ->
                SessionFileRow(f, onCancel = { onCancelFile(f.token) })
            }
        }
    }
}

@Composable
private fun SessionFileRow(f: SessionFile, onCancel: () -> Unit) {
    val progress = when {
        f.state == FileTransferState.DONE -> 1f
        f.size > 0 -> (f.bytes.toFloat() / f.size).coerceIn(0f, 1f)
        else -> 0f
    }
    val pct = (progress * 100).toInt()
    val statusText = when (f.state) {
        FileTransferState.PENDING -> I18n.t("等待中")
        FileTransferState.TRANSFERRING -> "$pct%"
        FileTransferState.DONE -> I18n.t("已完成 · %s", formatSize(f.size))
        FileTransferState.CANCELLED -> I18n.t("已取消")
        FileTransferState.FAILED -> I18n.t("失败")
    }
    val barColor = when (f.state) {
        FileTransferState.DONE -> SuccessGreen
        FileTransferState.CANCELLED -> MaterialTheme.colorScheme.outlineVariant
        FileTransferState.FAILED -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.primary
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    f.name,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = if (f.state == FileTransferState.CANCELLED) MaterialTheme.colorScheme.onSurfaceVariant
                    else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    statusText,
                    fontSize = 10.5.sp,
                    color = if (f.state == FileTransferState.FAILED) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
            Spacer(Modifier.height(4.dp))
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(50)),
                color = barColor,
                trackColor = MaterialTheme.colorScheme.surfaceVariant
            )
            if (f.state == FileTransferState.TRANSFERRING) {
                val eta = formatEta(f.size - f.bytes, f.speedBps)
                val detail = buildString {
                    append(formatSize(f.bytes))
                    append(" / ")
                    append(formatSize(f.size))
                    if (f.speedBps > 0) append(" · ${formatSpeed(f.speedBps)}")
                    if (eta.isNotEmpty()) append(" · $eta")
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    detail,
                    fontSize = 10.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
        if (f.state == FileTransferState.PENDING || f.state == FileTransferState.TRANSFERRING) {
            IconButton(onClick = onCancel, modifier = Modifier.size(32.dp)) {
                Icon(
                    Icons.Rounded.Close,
                    contentDescription = I18n.t("取消 %s", f.name),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(17.dp)
                )
            }
        } else {
            Spacer(Modifier.width(8.dp))
        }
    }
}

@Composable
private fun ServiceCard(
    port: Int,
    running: Boolean,
    onStartService: () -> Unit,
    peerCount: Int,
    ips: List<String>,
    onShowQr: () -> Unit,
    onScan: () -> Unit,
    trustedCount: Int,
    onShowTrusted: () -> Unit,
    onWifiDirect: () -> Unit
) {
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(Brush.linearGradient(listOf(BrandIndigo, BrandSky, BrandCyan)))
    ) {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(I18n.t("局域网共享服务"), color = Color.White.copy(alpha = 0.82f), fontSize = 12.sp)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        if (!running) I18n.t("已停止")
                        else if (port > 0) I18n.t("运行中 · 端口 %s", port)
                        else I18n.t("正在启动…"),
                        color = Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Row(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color.White.copy(alpha = 0.18f))
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(Color(if (running) 0xFF4ADE80 else 0xFFCBD5E1)))
                    Spacer(Modifier.width(6.dp))
                    Text(if (running) I18n.t("在线") else I18n.t("离线"), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }
            }
            Spacer(Modifier.height(14.dp))
            if (running) {
                Text(
                    I18n.t("本机地址  %s%s", ips.firstOrNull() ?: "-", if (port > 0) ":$port" else ""),
                    color = Color.White.copy(alpha = 0.9f),
                    fontSize = 12.sp
                )
                if (port > 0 && ips.firstOrNull() != null) {
                    Text(
                        I18n.t("电脑浏览器打开 http://%s:%s 可互传文件", ips.first(), port),
                        color = Color.White.copy(alpha = 0.72f),
                        fontSize = 11.sp
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    I18n.t("已发现 %s 台附近设备 · 支持任意文件互传", peerCount),
                    color = Color.White.copy(alpha = 0.78f),
                    fontSize = 12.sp
                )
            } else {
                Text(
                    I18n.t("局域网共享已关闭，可在下拉快捷设置中打开 appShare 磁贴开启"),
                    color = Color.White.copy(alpha = 0.9f),
                    fontSize = 12.sp
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color.White.copy(alpha = 0.22f))
                        .clickable { onStartService() }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Rounded.PowerSettingsNew,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(I18n.t("开启共享"), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color.White.copy(alpha = 0.2f))
                        .clickable { onShowQr() }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Rounded.QrCode2,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(I18n.t("我的二维码"), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }
                Row(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color.White.copy(alpha = 0.2f))
                        .clickable { onScan() }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Rounded.QrCodeScanner,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(I18n.t("扫码连接"), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color.White.copy(alpha = 0.2f))
                        .clickable { onShowTrusted() }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Rounded.Shield,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        if (trustedCount > 0) I18n.t("信任设备 %s", trustedCount) else I18n.t("信任设备"),
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
                Row(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color.White.copy(alpha = 0.2f))
                        .clickable { onWifiDirect() }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Rounded.Sensors,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(I18n.t("WLAN 直连"), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}

@Composable
private fun SharedFileRow(file: SharedFile, onShare: () -> Unit, onRemove: () -> Unit) {
    val isPackage = file.name.lowercase().let { it.endsWith(".apk") || it.endsWith(".apks") || it.endsWith(".xapk") || it.endsWith(".apkm") }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surface)
            .padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        FileBadge(if (isPackage) Icons.Rounded.Android else Icons.Rounded.InsertDriveFile)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(file.name, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "${formatSize(file.size)} · ${if (isPackage) "安装包" else "普通文件"}",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        IconButton(onClick = onShare, modifier = Modifier.size(38.dp)) {
            Icon(Icons.Rounded.Share, contentDescription = I18n.t("共享给附近设备"), tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        }
        IconButton(onClick = onRemove, modifier = Modifier.size(38.dp)) {
            Icon(Icons.Rounded.DeleteOutline, contentDescription = I18n.t("移除"), tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun FileBadge(icon: ImageVector) {
    Box(
        Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(13.dp))
            .background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun PeerRow(peer: Peer, onSend: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surface)
            .padding(start = 12.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(13.dp))
                .background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.PhoneAndroid, contentDescription = null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(peer.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(
                    peer.model.ifBlank { "Android" },
                    peer.abis.takeIf { it.isNotEmpty() }?.let { DeviceCaps.abiShort(it) },
                    peer.sdk.takeIf { it > 0 }?.let { "Android ${DeviceCaps.sdkToAndroid(it)}" },
                    "${peer.host}:${peer.port}"
                ).joinToString(" · "),
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Row(
            Modifier
                .clip(RoundedCornerShape(50))
                .background(MaterialTheme.colorScheme.primaryContainer)
                .clickable { onSend() }
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Rounded.Send, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(4.dp))
            Text(I18n.t("发送文件"), fontSize = 12.sp, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Medium)
        }
    }
}
