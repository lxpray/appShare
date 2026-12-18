package com.appshare.ui


import com.appshare.I18n
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.appshare.data.AppItem
import com.appshare.model.Peer
import com.appshare.share.CompatLevel
import com.appshare.share.PeerCompat
import com.appshare.util.DeviceCaps
import com.appshare.util.formatSize
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppActionSheet(
    app: AppItem,
    extracting: Boolean,
    onDismiss: () -> Unit,
    onOneClickShare: () -> Unit,
    onExport: (Boolean) -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surface) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 20.dp, bottom = 28.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon(app.icon, app.label, 60.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        app.label,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        app.packageName,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "v${app.versionName.ifEmpty { "-" }} · ${formatSize(app.sizeBytes)}",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (app.hasSplits) {
                            Spacer(Modifier.width(6.dp))
                            Tag(I18n.t("分包"))
                        }
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
            Button(
                onClick = onOneClickShare,
                enabled = !extracting,
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = RoundedCornerShape(16.dp)
            ) {
                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(I18n.t("一键共享"), fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            }
            Spacer(Modifier.height(6.dp))
            Text(
                I18n.t("提取应用并发送给附近设备，对方同意后自动接收安装，可选择多台设备"),
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = { onExport(false) },
                    enabled = !extracting,
                    modifier = Modifier.weight(1f).height(46.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text(I18n.t("提取 APK"), fontSize = 13.sp)
                }
                OutlinedButton(
                    onClick = { onExport(true) },
                    enabled = !extracting,
                    modifier = Modifier.weight(1f).height(46.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text(I18n.t("提取 APKS"), fontSize = 13.sp)
                }
            }
            if (extracting) {
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(I18n.t("正在提取，请稍候…"), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PeerPickerSheet(
    title: String,
    subtitle: String,
    peers: List<Peer>,
    checkPeer: suspend (Peer) -> PeerCompat,
    onDismiss: () -> Unit,
    onAddManual: () -> Unit,
    onRefresh: () -> Unit,
    onSend: (List<String>) -> Unit,
) {
    val selected = remember { mutableStateListOf<String>() }
    val compat = remember { mutableStateMapOf<String, PeerCompat>() }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var refreshing by remember { mutableStateOf(false) }
    // 打开选择设备弹窗时立即刷新一次附近设备
    LaunchedEffect(Unit) {
        onRefresh()
        refreshing = true
    }
    // 仅在设备集合变化时重新检测（UDP 每 2 秒刷新 lastSeen，不触发重复检测）
    val peerKey = peers.joinToString("|") { "${it.id}@${it.host}:${it.port}" }
    LaunchedEffect(peerKey) {
        val ids = peers.map { it.id }.toSet()
        compat.keys.toList().filter { it !in ids }.forEach { compat.remove(it) }
        selected.retainAll(ids)
        coroutineScope {
            peers.forEach { p ->
                if (compat[p.id] == null) {
                    compat[p.id] = PeerCompat.CHECKING
                    launch {
                        val r = try {
                            checkPeer(p)
                        } catch (_: Exception) {
                            PeerCompat.OK
                        }
                        compat[p.id] = r
                        if (r.blocked) selected.remove(p.id)
                    }
                }
            }
        }
    }

    // 可选的排前面，被拦截的沉底
    val ordered = peers.sortedWith(
        compareBy({ if (compat[it.id]?.blocked == true) 1 else 0 }, { it.name.lowercase() })
    )
    val blockedCount = peers.count { compat[it.id]?.blocked == true }
    val checkingCount = peers.count { compat[it.id] == null || compat[it.id]?.level == CompatLevel.CHECKING }
    val blockedIds = peers.filter { compat[it.id]?.blocked == true }.map { it.id }.toSet()
    val selectableCount = peers.size - blockedCount - checkingCount

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 28.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        subtitle,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(8.dp))
                TextButton(
                    onClick = {
                        if (!refreshing) {
                            refreshing = true
                            onRefresh()
                        }
                    },
                    shape = RoundedCornerShape(50)
                ) {
                    if (refreshing) {
                        CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(
                            Icons.Rounded.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                    Text(if (refreshing) I18n.t("搜索中…") else I18n.t("刷新设备"), fontSize = 13.sp)
                }
            }
            LaunchedEffect(refreshing) {
                if (refreshing) {
                    delay(1200)
                    refreshing = false
                }
            }
            if (blockedCount > 0) {
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.error.copy(alpha = 0.10f))
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Rounded.Block,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        I18n.t("已自动屏蔽 %s 台无法安装的设备，已置灰不可选，原因见下方红色标注", blockedCount),
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            if (peers.isEmpty()) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(I18n.t("没有发现附近的 appShare 设备"), fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        I18n.t("请确认对方已打开 appShare 且在同一 Wi-Fi；\n也可以手动输入对方 IP 连接"),
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        lineHeight = 16.sp
                    )
                }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = onAddManual,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text(I18n.t("手动添加设备"))
                }
            } else {
                Column(
                    Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ordered.forEach { p ->
                        val c = compat[p.id] ?: PeerCompat.CHECKING
                        val blocked = c.blocked
                        val checking = c.level == CompatLevel.CHECKING
                        val checked = p.id in selected
                        PeerCompatRow(
                            peer = p,
                            compat = c,
                            checked = checked,
                            blocked = blocked,
                            checking = checking,
                            onToggle = { on ->
                                if (on) {
                                    if (!blocked && !checking && p.id !in selected) selected.add(p.id)
                                } else {
                                    selected.remove(p.id)
                                }
                            }
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onAddManual) {
                        Text(I18n.t("找不到设备？手动添加"), fontSize = 12.sp)
                    }
                    Spacer(Modifier.weight(1f))
                    if (blockedCount > 0) {
                        Text(
                            I18n.t("不可选设备已置灰"),
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(Modifier.height(2.dp))
                Button(
                    onClick = { onSend(selected.filter { it !in blockedIds }) },
                    enabled = selected.any { it !in blockedIds },
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Text(
                        when {
                            selected.isNotEmpty() -> I18n.t("发送给 %s 台设备", selected.count { it !in blockedIds })
                            checkingCount > 0 -> I18n.t("正在检测设备兼容性…")
                            selectableCount == 0 -> I18n.t("附近设备均无法安装此应用")
                            else -> I18n.t("请选择接收设备")
                        },
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun PeerCompatRow(
    peer: Peer,
    compat: PeerCompat,
    checked: Boolean,
    blocked: Boolean,
    checking: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    val enabled = !blocked && !checking
    val bg = when {
        blocked -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
        checked -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val dim = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(bg)
            .clickable(enabled = enabled) { onToggle(!checked) }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(if (blocked) MaterialTheme.colorScheme.outline.copy(alpha = 0.25f) else MaterialTheme.colorScheme.surface),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Rounded.PhoneAndroid,
                contentDescription = null,
                tint = if (blocked) dim.copy(alpha = 0.6f) else MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    peer.name,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (blocked) dim else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (blocked) {
                    Spacer(Modifier.width(6.dp))
                    BlockedTag(compat.tag ?: I18n.t("不可安装"))
                } else if (!checking && !compat.tag.isNullOrBlank()) {
                    Spacer(Modifier.width(6.dp))
                    Tag(compat.tag!!)
                }
            }
            Text(
                peerInfoText(peer),
                fontSize = 10.sp,
                lineHeight = 13.sp,
                color = if (blocked) dim.copy(alpha = 0.7f) else dim,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (blocked && !compat.reason.isNullOrBlank()) {
                Spacer(Modifier.height(3.dp))
                Row(verticalAlignment = Alignment.Top) {
                    Icon(
                        Icons.Rounded.Block,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        compat.reason!!,
                        fontSize = 11.sp,
                        lineHeight = 14.sp,
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            } else if (!checking && !compat.note.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    compat.note!!,
                    fontSize = 10.sp,
                    lineHeight = 13.sp,
                    color = if (compat.level == CompatLevel.WARN) MaterialTheme.colorScheme.tertiary else dim
                )
            } else if (checking && !compat.note.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(compat.note!!, fontSize = 10.sp, lineHeight = 13.sp, color = dim)
            }
        }
        Spacer(Modifier.width(8.dp))
        when {
            blocked -> Icon(
                Icons.Rounded.Block,
                contentDescription = I18n.t("不可安装"),
                tint = MaterialTheme.colorScheme.error.copy(alpha = 0.75f),
                modifier = Modifier.size(22.dp)
            )

            checking -> CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)

            else -> Checkbox(checked = checked, onCheckedChange = { on -> onToggle(on) })
        }
    }
}

@Composable
private fun BlockedTag(text: String) {
    Box(
        Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(MaterialTheme.colorScheme.error.copy(alpha = 0.14f))
            .padding(horizontal = 6.dp, vertical = 1.5.dp)
    ) {
        Text(
            text,
            fontSize = 9.5.sp,
            color = MaterialTheme.colorScheme.error,
            fontWeight = FontWeight.SemiBold
        )
    }
}

private fun peerInfoText(p: Peer): String {
    val parts = ArrayList<String>()
    // 关键兼容性信息在前，机型名放最后（宽度不足时只截断机型）
    if (p.abis.isNotEmpty()) parts.add(DeviceCaps.abiShort(p.abis))
    if (p.sdk > 0) parts.add("Android ${DeviceCaps.sdkToAndroid(p.sdk)}")
    if (p.abis.isEmpty() && p.sdk == 0) parts.add(I18n.t("旧版 appShare（未上报架构）"))
    if (p.model.isNotBlank()) parts.add(p.model)
    return parts.joinToString(" · ")
}
