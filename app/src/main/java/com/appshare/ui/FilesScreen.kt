package com.appshare.ui


import com.appshare.I18n
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.Notes
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.appshare.install.InstallUi
import com.appshare.model.TransferItem
import com.appshare.model.TransferStatus
import com.appshare.util.FileCategory
import com.appshare.util.fileCategory
import com.appshare.util.formatEta
import com.appshare.util.formatSize
import com.appshare.util.formatSpeed
import com.appshare.util.formatTime
import com.appshare.util.isInstallableFile
import com.appshare.util.textPreview

@Composable
fun FilesScreen(
    installUi: InstallUi,
    canInstall: Boolean,
    transfers: List<TransferItem>,
    autoDeleteAfterInstall: Boolean,
    onAutoDeleteChange: (Boolean) -> Unit,
    onPickInstall: () -> Unit,
    onRetryInstall: (TransferItem) -> Unit,
    onCancelTransfer: (TransferItem) -> Unit,
    onOpenInstallSettings: () -> Unit,
) {
    var categoryName by rememberSaveable { mutableStateOf(FileCategory.ALL.name) }
    val category = FileCategory.entries.firstOrNull { it.name == categoryName } ?: FileCategory.ALL
    val filtered = transfers.filter { category == FileCategory.ALL || fileCategory(it.name, it.kind) == category }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            InstallCard(installUi, onPickInstall, autoDeleteAfterInstall, onAutoDeleteChange)
        }
        if (!canInstall) {
            item { PermissionBanner(onOpenInstallSettings) }
        }
        item { SectionHeader(I18n.t("文件记录"), count = transfers.size) }
        item {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FileCategory.entries.forEach { c ->
                    val count = if (c == FileCategory.ALL) transfers.size
                    else transfers.count { fileCategory(it.name, it.kind) == c }
                    FilterChip(
                        selected = category == c,
                        onClick = { categoryName = c.name },
                        label = {
                            Text(
                                if (count > 0) "${c.label} $count" else c.label,
                                fontSize = 12.sp
                            )
                        },
                        shape = RoundedCornerShape(50),
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = MaterialTheme.colorScheme.surface,
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer
                        )
                    )
                }
            }
        }
        if (filtered.isEmpty()) {
            item {
                EmptyCard(
                    Icons.Rounded.Inbox,
                    if (transfers.isEmpty()) I18n.t("还没有文件记录") else I18n.t("该分类下暂无文件"),
                    if (transfers.isEmpty()) I18n.t("附近设备向您共享应用或文件后会显示在这里\nAPK/APKS/XAPK 等安装包可直接点「安装」")
                    else I18n.t("切换到其他分类查看，或让附近设备再发一份")
                )
            }
        } else {
            items(filtered, key = { it.id }) { t ->
                TransferCard(t, onRetryInstall, onCancelTransfer)
            }
        }
        item { Spacer(Modifier.height(8.dp)) }
    }
}

@Composable
private fun InstallCard(
    installUi: InstallUi,
    onPickInstall: () -> Unit,
    autoDeleteAfterInstall: Boolean,
    onAutoDeleteChange: (Boolean) -> Unit
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(MaterialTheme.colorScheme.surface)
            .padding(18.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Rounded.InstallMobile,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(I18n.t("本地安装"), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    I18n.t("APK · APKS · XAPK · APKM · ZIP，支持分卷多选"),
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("APK", "APKS", "XAPK", "APKM").forEach { FmtChip(it) }
        }
        Spacer(Modifier.height(14.dp))
        Button(
            onClick = onPickInstall,
            modifier = Modifier.fillMaxWidth().height(50.dp),
            shape = RoundedCornerShape(16.dp)
        ) {
            Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(I18n.t("选择安装包"), fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(I18n.t("安装后自动删除安装包"), fontSize = 13.sp, fontWeight = FontWeight.Medium)
                Text(
                    I18n.t("安装成功后自动清理手机里的安装包副本"),
                    fontSize = 10.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(checked = autoDeleteAfterInstall, onCheckedChange = onAutoDeleteChange)
        }
        Spacer(Modifier.height(10.dp))
        when (installUi) {
            is InstallUi.Busy -> {
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "${installUi.phase} ${installUi.name}",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            is InstallUi.Done -> {
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        if (installUi.success) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = if (installUi.success) SuccessGreen else MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "${installUi.name}：${installUi.message}",
                        fontSize = 12.sp,
                        color = if (installUi.success) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            else -> {}
        }
    }
}

@Composable
private fun FmtChip(text: String) {
    Box(
        Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 9.dp, vertical = 4.dp)
    ) {
        Text(text, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun PermissionBanner(onOpenSettings: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFFFFFBEB))
            .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = Color(0xFFD97706), modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(
            I18n.t("未开启「安装未知应用」，应用将无法安装"),
            fontSize = 12.sp,
            color = Color(0xFF92400E),
            modifier = Modifier.weight(1f)
        )
        TextButton(onClick = onOpenSettings) {
            Text(I18n.t("去开启"), fontSize = 12.sp, color = Color(0xFFD97706), fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun TransferCard(
    t: TransferItem,
    onRetryInstall: (TransferItem) -> Unit,
    onCancelTransfer: (TransferItem) -> Unit
) {
    val context = LocalContext.current
    val isText = t.kind == "text"
    val installable = !isText && isInstallableFile(t.name)
    val isApp = !isText && (t.kind == "app" || installable)
    val hasFile = !t.localPath.isNullOrBlank()
    val canShowInstall = installable && hasFile &&
        (t.status == TransferStatus.SAVED || t.status == TransferStatus.INSTALLED || t.status == TransferStatus.FAILED)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surface)
            .padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    when {
                        isText -> Icons.Rounded.Notes
                        isApp -> Icons.Rounded.Android
                        else -> Icons.Rounded.Description
                    },
                    contentDescription = null,
                    tint = when {
                        isText -> MaterialTheme.colorScheme.primary
                        isApp -> MaterialTheme.colorScheme.tertiary
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(22.dp)
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    if (isText) textPreview(t.text.orEmpty().ifEmpty { t.name }, 40) else (t.label ?: t.name),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = if (isText) 2 else 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    buildString {
                        append(I18n.t("来自 %s · %s", t.peerName, formatTime(t.time)))
                        if (isText) {
                            append(I18n.t(" · 文本 %s 字", t.text.orEmpty().length))
                        } else {
                            if (isApp && !t.versionName.isNullOrBlank()) append(" · v${t.versionName}")
                            if (t.label != null && t.name != t.label) append(" · ${t.name}")
                            append(if (t.encrypted) I18n.t(" · 已加密") else I18n.t(" · 未加密"))
                        }
                    },
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (isText) {
                if (t.status == TransferStatus.SAVED) {
                    TextButton(
                        onClick = {
                            val content = t.text.orEmpty()
                            if (content.isNotEmpty()) {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                cm?.setPrimaryClip(ClipData.newPlainText("appShare", content))
                                Toast.makeText(context, I18n.t("已复制文本"), Toast.LENGTH_SHORT).show()
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(3.dp))
                        Text(I18n.t("复制"), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            } else if (t.status == TransferStatus.DOWNLOADING) {
                TextButton(
                    onClick = { onCancelTransfer(t) },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(I18n.t("取消"), fontSize = 12.sp, color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
                }
            } else if (canShowInstall) {
                TextButton(
                    onClick = { onRetryInstall(t) },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        when (t.status) {
                            TransferStatus.FAILED -> I18n.t("重试安装")
                            TransferStatus.INSTALLED -> I18n.t("重新安装")
                            else -> I18n.t("安装")
                        },
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        if (isText) {
            val content = t.text.orEmpty()
            if (content.isNotEmpty()) {
                SelectionContainer {
                    Text(
                        content,
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                            .padding(12.dp)
                    )
                }
                Spacer(Modifier.height(6.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    if (t.status == TransferStatus.FAILED) Icons.Rounded.ErrorOutline else Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = if (t.status == TransferStatus.FAILED) MaterialTheme.colorScheme.error else SuccessGreen,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    t.message ?: I18n.t("已收到文本"),
                    fontSize = 12.sp,
                    color = if (t.status == TransferStatus.FAILED) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else when (t.status) {
            TransferStatus.DOWNLOADING -> {
                val progress = if (t.totalBytes > 0) (t.bytes.toFloat() / t.totalBytes).coerceIn(0f, 1f) else 0f
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(50)),
                )
                Spacer(Modifier.height(6.dp))
                val eta = formatEta(t.totalBytes - t.bytes, t.speedBps)
                Text(
                    buildString {
                        append(I18n.t("正在接收 %s / %s · %s%%", formatSize(t.bytes), formatSize(t.totalBytes), (progress * 100).toInt()))
                        if (t.speedBps > 0) append(" · ${formatSpeed(t.speedBps)}")
                        if (eta.isNotEmpty()) append(" · $eta")
                        if (!t.message.isNullOrBlank()) append(" · ${t.message}")
                    },
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            TransferStatus.INSTALLING -> {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(50)))
                Spacer(Modifier.height(6.dp))
                Text(I18n.t("正在安装%s…", t.label?.let { I18n.t("「%s」", it) } ?: ""), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TransferStatus.INSTALLED -> Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = SuccessGreen, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(5.dp))
                Text(t.message ?: I18n.t("已安装"), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TransferStatus.SAVED -> Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = SuccessGreen, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(5.dp))
                Text(t.message ?: I18n.t("已保存到 下载/appShare"), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TransferStatus.FAILED -> Text(
                t.message ?: I18n.t("失败"),
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.error
            )
            TransferStatus.CANCELLED -> Text(
                t.message ?: I18n.t("已取消"),
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
