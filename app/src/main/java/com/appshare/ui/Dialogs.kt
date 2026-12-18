package com.appshare.ui


import com.appshare.I18n
import androidx.compose.foundation.background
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.HourglassEmpty
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Notes
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.appshare.install.ObbPrompt
import com.appshare.model.IncomingPrompt
import com.appshare.model.OutgoingRequest
import com.appshare.model.OutgoingStatus
import com.appshare.model.PinPrompt
import com.appshare.model.SharePayload
import com.appshare.model.TrustedDevice
import com.appshare.util.formatSize
import com.appshare.util.textPreview
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun IncomingShareDialog(prompt: IncomingPrompt, onAccept: (Boolean) -> Unit, onDecline: () -> Unit) {
    val payload = prompt.payload
    val pinStage = prompt.pin != null
    Dialog(onDismissRequest = {}) {
        Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxWidth().padding(22.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            if (pinStage) Icons.Rounded.Lock else Icons.Rounded.SwapHoriz,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (pinStage) I18n.t("未知设备请求共享") else I18n.t("收到共享请求"),
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            I18n.t("来自 %s", payload.fromName) + if (payload.fromModel.isBlank()) "" else " · ${payload.fromModel}",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    payload.items.take(4).forEach { item ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier
                                    .size(36.dp)
                                    .clip(RoundedCornerShape(11.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    when (item.kind) {
                                        "app" -> Icons.Rounded.Android
                                        "text" -> Icons.Rounded.Notes
                                        else -> Icons.Rounded.Description
                                    },
                                    contentDescription = null,
                                    tint = if (item.kind == "text") MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    item.label ?: item.name,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    buildString {
                                        when (item.kind) {
                                            "app" -> {
                                                append(I18n.t("应用"))
                                                if (!item.versionName.isNullOrBlank()) append(" v${item.versionName}")
                                                append(" · ")
                                                append(formatSize(item.size))
                                            }
                                            "text" -> {
                                                val body = item.text.orEmpty()
                                                append(I18n.t("文本 · %s 字", body.length))
                                                val preview = textPreview(body, 24)
                                                if (preview.isNotEmpty()) append(" · $preview")
                                            }
                                            else -> append(formatSize(item.size))
                                        }
                                    },
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    if (payload.items.size > 4) {
                        Text(
                            I18n.t("… 等共 %s 项", payload.items.size),
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (pinStage) {
                    Spacer(Modifier.height(14.dp))
                    Column(
                        Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            I18n.t("PIN 验证码"),
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(6.dp))
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(MaterialTheme.colorScheme.primaryContainer)
                                .padding(vertical = 14.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                prompt.pin ?: "",
                                fontSize = 34.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 10.sp,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(
                            I18n.t("请让发送方在手机上输入此 PIN\n验证通过后再由你确认是否接收"),
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            lineHeight = 17.sp
                        )
                    }
                } else {
                    Spacer(Modifier.height(14.dp))
                    Text(
                        buildString {
                            append(
                                when {
                                    payload.items.any { it.kind == "app" } ->
                                        I18n.t("同意后将自动接收并安装应用，整个流程无需其他操作。")
                                    payload.items.all { it.kind == "text" } ->
                                        I18n.t("同意后将接收文本并保存到文件记录，可随时复制。")
                                    payload.items.any { it.kind == "text" } ->
                                        I18n.t("同意后文件将保存到 下载/appShare，文本会保存到文件记录。")
                                    else -> I18n.t("同意后将自动接收文件并保存到 下载/appShare。")
                                }
                            )
                            if (!prompt.trusted) {
                                append(I18n.t("\nPIN 验证已通过：选择「信任并接收」后该设备下次共享免 PIN，可随时在共享页「信任设备」中移除。"))
                            }
                        },
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        lineHeight = 17.sp
                    )
                    if (payload.items.any { it.kind != "text" }) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            if (payload.enc) I18n.t("文件传输已加密 · AES-256-GCM")
                            else I18n.t("文件传输未加密（对方版本较旧）"),
                            fontSize = 11.sp,
                            color = if (payload.enc) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.error
                        )
                    }
                }
                Spacer(Modifier.height(18.dp))
                when {
                    pinStage -> {
                        OutlinedButton(
                            onClick = onDecline,
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text(I18n.t("拒绝"))
                        }
                    }
                    prompt.trusted -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(
                                onClick = onDecline,
                                modifier = Modifier.weight(1f).height(48.dp),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Text(I18n.t("拒绝"))
                            }
                            Button(
                                onClick = { onAccept(false) },
                                modifier = Modifier.weight(1f).height(48.dp),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Text(I18n.t("同意并接收"), fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                    else -> {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = { onAccept(true) },
                                modifier = Modifier.fillMaxWidth().height(48.dp),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Text(I18n.t("信任并接收"), fontWeight = FontWeight.SemiBold)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedButton(
                                    onClick = onDecline,
                                    modifier = Modifier.weight(1f).height(46.dp),
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Text(I18n.t("拒绝"))
                                }
                                OutlinedButton(
                                    onClick = { onAccept(false) },
                                    modifier = Modifier.weight(1f).height(46.dp),
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Text(I18n.t("仅本次接收"))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun PinPromptDialog(prompt: PinPrompt, onSubmit: (String) -> Unit, onCancel: () -> Unit) {
    var pin by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(I18n.t("PIN 验证"), fontWeight = FontWeight.Bold, fontSize = 17.sp) },
        text = {
            Column {
                Text(
                    I18n.t("%s 首次向您共享，请输入对方屏幕上显示的 4 位 PIN", prompt.peerName),
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 19.sp
                )
                if (prompt.wrong && pin.isEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        I18n.t("PIN 不正确，请重新输入"),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = pin,
                    onValueChange = { v -> pin = v.filter { it.isDigit() }.take(4) },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text(I18n.t("4 位数字 PIN"), fontSize = 14.sp) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    textStyle = LocalTextStyle.current.copy(fontSize = 22.sp, letterSpacing = 8.sp),
                    visualTransformation = PasswordVisualTransformation()
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSubmit(pin) },
                enabled = pin.length == 4
            ) { Text(I18n.t("验证")) }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text(I18n.t("取消")) } }
    )
}

@Composable
fun TrustedDevicesDialog(
    devices: List<TrustedDevice>,
    onRemove: (TrustedDevice) -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxWidth().padding(22.dp)) {
                Text(I18n.t("信任设备"), fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(3.dp))
                Text(
                    I18n.t("通过 PIN 验证并信任的设备，下次共享无需再输入 PIN"),
                    fontSize = 11.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(14.dp))
                if (devices.isEmpty()) {
                    Text(
                        I18n.t("还没有信任设备\n未知设备首次共享时选择「信任并接收」即可加入"),
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        lineHeight = 19.sp,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 22.dp)
                    )
                } else {
                    Column(
                        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        devices.sortedByDescending { it.addedAt }.forEach { d ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                                    .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        d.name,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        buildString {
                                            if (d.model.isNotBlank()) append("${d.model} · ")
                                            append(I18n.t("添加于 %s", SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date(d.addedAt))))
                                        },
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(onClick = { onRemove(d) }, modifier = Modifier.size(36.dp)) {
                                    Icon(
                                        Icons.Rounded.DeleteOutline,
                                        contentDescription = I18n.t("移除 %s", d.name),
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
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
fun SendTextDialog(onDismiss: () -> Unit, onSend: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(I18n.t("发送文本"), fontWeight = FontWeight.Bold, fontSize = 17.sp) },
        text = {
            Column {
                Text(
                    I18n.t("对方同意后会直接出现在「文件」页，可长按选择或一键复制"),
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.take(20000) },
                    modifier = Modifier.fillMaxWidth().height(150.dp),
                    placeholder = { Text(I18n.t("输入要发送的文本…"), fontSize = 14.sp) },
                    supportingText = if (text.isNotEmpty()) {
                        { Text(I18n.t("%s 字", text.length), fontSize = 11.sp) }
                    } else null
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSend(text.trim()) },
                enabled = text.isNotBlank()
            ) { Text(I18n.t("选择设备")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(I18n.t("取消")) } }
    )
}

@Composable
fun SendingDialog(title: String, items: List<OutgoingRequest>, onDismiss: () -> Unit) {
    val allDone = items.isNotEmpty() && items.none { it.status == OutgoingStatus.PENDING }
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxWidth().padding(22.dp)) {
                Text(
                    if (allDone) I18n.t("发送结果") else I18n.t("正在共享"),
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    title,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(14.dp))
                if (items.isEmpty()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(I18n.t("正在提取应用并发送…"), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        items.forEach { item ->
                            val icon = when (item.status) {
                                OutgoingStatus.PENDING -> Icons.Rounded.HourglassEmpty
                                OutgoingStatus.ACCEPTED -> Icons.Rounded.CheckCircle
                                OutgoingStatus.REJECTED -> Icons.Rounded.Cancel
                                OutgoingStatus.FAILED -> Icons.Rounded.ErrorOutline
                            }
                            val color = when (item.status) {
                                OutgoingStatus.PENDING -> MaterialTheme.colorScheme.onSurfaceVariant
                                OutgoingStatus.ACCEPTED -> SuccessGreen
                                OutgoingStatus.REJECTED, OutgoingStatus.FAILED -> MaterialTheme.colorScheme.error
                            }
                            val label = when (item.status) {
                                OutgoingStatus.PENDING -> I18n.t("等待对方确认…")
                                OutgoingStatus.ACCEPTED -> I18n.t("对方已接受")
                                OutgoingStatus.REJECTED -> I18n.t("对方已拒绝")
                                OutgoingStatus.FAILED -> I18n.t("发送失败")
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        item.peerName,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(label, fontSize = 11.sp, color = color)
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(18.dp))
                Button(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth().height(46.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text(I18n.t("收起"))
                }
            }
        }
    }
}

@Composable
fun AddPeerDialog(onDismiss: () -> Unit, onAdd: (String, Int) -> Unit) {
    var host by remember { mutableStateOf("") }
    var port by remember { mutableStateOf("47891") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text(I18n.t("手动添加设备"), fontWeight = FontWeight.Bold, fontSize = 17.sp) },
        text = {
            Column {
                Text(
                    I18n.t("输入对方「共享」页面显示的本机地址与端口"),
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = host,
                    onValueChange = { host = it.trim() },
                    label = { Text(I18n.t("IP 地址")) },
                    placeholder = { Text("192.168.1.20") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = port,
                    onValueChange = { input -> port = input.filter { it.isDigit() } },
                    label = { Text(I18n.t("端口")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val p = port.toIntOrNull() ?: 47891
                    if (host.isNotBlank()) onAdd(host, p)
                },
                enabled = host.isNotBlank()
            ) { Text(I18n.t("连接")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(I18n.t("取消")) } }
    )
}

@Composable
fun RenameDeviceDialog(current: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text(I18n.t("设备名称"), fontWeight = FontWeight.Bold, fontSize = 17.sp) },
        text = {
            Column {
                Text(I18n.t("附近设备看到的名字"), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text(I18n.t("例如：我的 nova8")) }
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { if (name.isNotBlank()) onConfirm(name.trim()) },
                enabled = name.isNotBlank()
            ) { Text(I18n.t("保存")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(I18n.t("取消")) } }
    )
}

@Composable
fun ExportResultDialog(name: String, path: String, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxWidth().padding(22.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = SuccessGreen,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(I18n.t("提取完成"), fontSize = 17.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    name,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(8.dp))
                SelectionContainer {
                    Text(
                        path,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        lineHeight = 16.sp
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    I18n.t("可在 文件管理 中进入 Android/data/com.appshare/files/extracted 查看"),
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 16.sp
                )
                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth().height(46.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text(I18n.t("好的"))
                }
            }
        }
    }
}

@Composable
fun ObbInstallDialog(
    prompt: ObbPrompt,
    canWrite: Boolean,
    onRequestAccess: () -> Unit,
    onWithObb: () -> Unit,
    onApkOnly: () -> Unit,
    onCancel: () -> Unit
) {
    Dialog(onDismissRequest = onCancel) {
        Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxWidth().padding(22.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Rounded.FolderZip,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(I18n.t("检测到 OBB 数据包"), fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        Text(
                            prompt.appLabel?.let { "$it · ${prompt.fileName}" } ?: prompt.fileName,
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    I18n.t("OBB 是应用的大型资源数据。只安装 APK 而不写入 OBB，应用可能黑屏、闪退或卡在资源下载。"),
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(12.dp)
                ) {
                    prompt.files.take(3).forEach { f ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                f.name,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                formatSize(f.size),
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    if (prompt.files.size > 3) {
                        Text(
                            I18n.t("… 等共 %s 个文件", prompt.files.size),
                            fontSize = 10.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        I18n.t("共 %s · 写入 /sdcard/Android/obb/%s/", formatSize(prompt.totalBytes), prompt.packages.first()),
                        fontSize = 10.5.sp,
                        lineHeight = 15.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (!canWrite) {
                    Spacer(Modifier.height(10.dp))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.tertiary.copy(alpha = 0.12f))
                            .padding(10.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            I18n.t("写入 Android/obb 需要「所有文件访问权限」。点下方去授权，开启后返回即可继续。"),
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                            color = MaterialTheme.colorScheme.tertiary,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
                if (canWrite) {
                    Button(
                        onClick = onWithObb,
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text(I18n.t("安装 APK + OBB（推荐）"), fontWeight = FontWeight.SemiBold)
                    }
                } else {
                    Button(
                        onClick = onRequestAccess,
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text(I18n.t("去授权：所有文件访问权限"), fontWeight = FontWeight.SemiBold)
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onApkOnly,
                    modifier = Modifier.fillMaxWidth().height(46.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text(I18n.t("仅安装 APK（可能无法运行）"), fontSize = 12.5.sp)
                }
                Spacer(Modifier.height(2.dp))
                TextButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) {
                    Text(I18n.t("取消安装"))
                }
            }
        }
    }
}

@Composable
fun InstallPermissionDialog(onDismiss: () -> Unit, onOpenSettings: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text(I18n.t("需要安装权限"), fontWeight = FontWeight.Bold, fontSize = 17.sp) },
        text = {
            Text(
                I18n.t("appShare 需要「安装未知应用」权限才能安装 APK / APKS。请在设置中允许，返回后将自动继续安装。"),
                fontSize = 13.sp,
                lineHeight = 19.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        confirmButton = { TextButton(onClick = onOpenSettings) { Text(I18n.t("去设置")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(I18n.t("取消")) } }
    )
}
