package com.appshare.ui


import com.appshare.I18n
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.appshare.net.P2pDeviceInfo
import com.appshare.net.P2pState

/** WLAN 直连（Wi-Fi Direct）弹窗：搜索对方手机、一键建立点对点连接、断开 */
@Composable
fun WifiDirectDialog(
    state: P2pState,
    needsPermission: Boolean,
    onRequestPermission: () -> Unit,
    onStartDiscover: () -> Unit,
    onConnect: (P2pDeviceInfo) -> Unit,
    onDisconnect: () -> Unit,
    onOpenWifiSettings: () -> Unit,
    onOpenLocationSettings: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surface) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(20.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(13.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Rounded.Sensors,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(I18n.t("WLAN 直连"), fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        Text(
                            I18n.t("无需路由器 · 两台手机点对点直连互传"),
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(34.dp)) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = I18n.t("关闭"),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Spacer(Modifier.height(14.dp))
                when {
                    !state.supported -> {
                        P2pNotice(I18n.t("此设备不支持 WLAN 直连"), I18n.t("可以改用同一 Wi-Fi、手机热点或「我的二维码」连接"))
                    }

                    needsPermission -> {
                        P2pNotice(
                            I18n.t("需要「附近设备 / 位置信息」权限"),
                            I18n.t("搜索 WLAN 直连设备需要该权限，仅用于发现附近设备并建立点对点连接，不会采集或上传位置信息")
                        )
                        Spacer(Modifier.height(10.dp))
                        Button(
                            onClick = onRequestPermission,
                            modifier = Modifier.fillMaxWidth().height(46.dp),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text(I18n.t("授予权限"))
                        }
                        Spacer(Modifier.height(2.dp))
                        TextButton(onClick = onOpenAppSettings, modifier = Modifier.fillMaxWidth()) {
                            Text(I18n.t("已永久拒绝？前往应用设置手动开启"), fontSize = 11.sp)
                        }
                    }

                    state.connected -> ConnectedContent(state, onDisconnect)

                    else -> SearchContent(
                        state = state,
                        onStartDiscover = onStartDiscover,
                        onConnect = onConnect,
                        onOpenWifiSettings = onOpenWifiSettings,
                        onOpenLocationSettings = onOpenLocationSettings
                    )
                }
                Spacer(Modifier.height(12.dp))
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth().height(44.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text(I18n.t("关闭"))
                }
            }
        }
    }
}

@Composable
private fun ConnectedContent(state: P2pState, onDisconnect: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f))
            .padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Rounded.CheckCircle,
                contentDescription = null,
                tint = SuccessGreen,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(I18n.t("WLAN 直连已建立"), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            if (state.isOwner) I18n.t("本机为热点端（对方连接本机）") else I18n.t("本机为连接端（已连接对方热点）"),
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (state.ownName.isNotBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(
                I18n.t("本机直连名称：%s", state.ownName),
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
    Spacer(Modifier.height(10.dp))
    Text(
        I18n.t("双方会自动加入彼此的「附近设备」列表，关闭本窗口后直接点对方设备即可发送文件、应用或文本。"),
        fontSize = 12.sp,
        lineHeight = 17.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Spacer(Modifier.height(10.dp))
    OutlinedButton(
        onClick = onDisconnect,
        modifier = Modifier.fillMaxWidth().height(44.dp),
        shape = RoundedCornerShape(14.dp)
    ) {
        Text(I18n.t("断开直连"), color = MaterialTheme.colorScheme.error)
    }
}

@Composable
private fun SearchContent(
    state: P2pState,
    onStartDiscover: () -> Unit,
    onConnect: (P2pDeviceInfo) -> Unit,
    onOpenWifiSettings: () -> Unit,
    onOpenLocationSettings: () -> Unit
) {
    if (!state.enabled) {
        P2pNotice(I18n.t("系统 WLAN 未开启"), I18n.t("请先打开 WLAN，再回到这里搜索附近的直连设备；也可以改用手机热点或同一 Wi-Fi"))
        Spacer(Modifier.height(10.dp))
        Button(
            onClick = onOpenWifiSettings,
            modifier = Modifier.fillMaxWidth().height(46.dp),
            shape = RoundedCornerShape(14.dp)
        ) {
            Text(I18n.t("打开 WLAN 设置"))
        }
        return
    }

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(14.dp)
    ) {
        if (state.discovering) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.2.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(I18n.t("正在搜索附近设备…"), fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    Text(
                        I18n.t("请让对方打开 appShare →「共享」→「WLAN 直连」并保持页面打开"),
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            Text(
                I18n.t("点下方按钮搜索附近已开启 WLAN 直连的设备"),
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    if (state.connectingAddress != null) {
        Spacer(Modifier.height(8.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(8.dp))
            Text(
                state.message ?: I18n.t("正在建立直连…"),
                fontSize = 12.sp,
                lineHeight = 16.sp,
                modifier = Modifier.weight(1f)
            )
        }
    }

    state.error?.let { err ->
        Spacer(Modifier.height(8.dp))
        Text(err, color = MaterialTheme.colorScheme.error, fontSize = 12.sp, lineHeight = 17.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (err.contains(I18n.t("位置"))) {
                TextButton(
                    onClick = onOpenLocationSettings,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                ) {
                    Text(I18n.t("开启位置信息"), fontSize = 12.sp)
                }
            }
            if (err.contains("WLAN") || err.contains(I18n.t("权限"))) {
                TextButton(
                    onClick = onOpenWifiSettings,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                ) {
                    Text(I18n.t("打开 WLAN 设置"), fontSize = 12.sp)
                }
            }
        }
    }

    state.message?.let { msg ->
        if (!state.discovering && state.connectingAddress == null) {
            Spacer(Modifier.height(6.dp))
            Text(msg, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }

    if (state.devices.isNotEmpty()) {
        Spacer(Modifier.height(10.dp))
        Text(
            I18n.t("发现的设备（%s）", state.devices.size),
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(6.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            state.devices.forEach { d ->
                P2pDeviceRow(
                    device = d,
                    connecting = state.connectingAddress == d.address,
                    enabled = state.connectingAddress == null,
                    onConnect = { onConnect(d) }
                )
            }
        }
    } else if (!state.discovering && state.connectingAddress == null) {
        Spacer(Modifier.height(10.dp))
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(14.dp)
        ) {
            Text(I18n.t("还没有发现设备"), fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(4.dp))
            Text(
                I18n.t("1. 确认对方已打开 appShare，并进入「共享 → WLAN 直连」\n2. 两台手机的 WLAN 均已开启\n3. 点下方「重新搜索」"),
                fontSize = 11.sp,
                lineHeight = 16.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    Spacer(Modifier.height(10.dp))
    Button(
        onClick = onStartDiscover,
        enabled = !state.discovering && state.connectingAddress == null,
        modifier = Modifier.fillMaxWidth().height(46.dp),
        shape = RoundedCornerShape(14.dp)
    ) {
        if (state.discovering) {
            CircularProgressIndicator(
                Modifier.size(16.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.onPrimary
            )
            Spacer(Modifier.width(6.dp))
            Text(I18n.t("搜索中…"))
        } else {
            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(17.dp))
            Spacer(Modifier.width(4.dp))
            Text(if (state.devices.isEmpty()) I18n.t("搜索附近设备") else I18n.t("重新搜索"))
        }
    }
    Spacer(Modifier.height(8.dp))
    Text(
        I18n.t("连接时系统可能弹出确认框，请点「同意」；若失败可重试，或改用同一 Wi-Fi / 热点。"),
        fontSize = 10.5.sp,
        lineHeight = 15.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Spacer(Modifier.height(2.dp))
    TextButton(onClick = onOpenWifiSettings, contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp)) {
        Text(I18n.t("打开系统 WLAN 设置"), fontSize = 11.sp)
    }
}

@Composable
private fun P2pDeviceRow(
    device: P2pDeviceInfo,
    connecting: Boolean,
    enabled: Boolean,
    onConnect: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(
                if (connecting) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
                else MaterialTheme.colorScheme.surfaceVariant
            )
            .padding(start = 12.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Rounded.PhoneAndroid,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.size(19.dp)
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                device.name,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                device.statusText.ifBlank { device.address },
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (connecting) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(4.dp))
                Text(I18n.t("连接中…"), fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
            }
        } else {
            Button(
                onClick = onConnect,
                enabled = enabled,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                modifier = Modifier.height(36.dp),
                shape = RoundedCornerShape(50)
            ) {
                Text(I18n.t("连接"), fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun P2pNotice(title: String, body: String) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(14.dp)
    ) {
        Text(title, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        Text(
            body,
            fontSize = 11.5.sp,
            lineHeight = 16.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
