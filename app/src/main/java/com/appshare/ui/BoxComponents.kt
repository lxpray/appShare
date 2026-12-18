package com.appshare.ui


import com.appshare.I18n
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.appshare.model.ShareBox
import com.appshare.util.QrCodec
import com.appshare.util.formatSize

/** 分享箱倒计时文案 */
internal fun boxRemainText(box: ShareBox, now: Long): String {
    if (box.expiresAt <= 0L) return I18n.t("永久有效")
    val ms = box.expiresAt - now
    if (ms <= 0L) return I18n.t("已过期")
    val s = ms / 1000
    return when {
        s < 60 -> I18n.t("剩余 %s 秒", s + 1)
        s < 3600 -> I18n.t("剩余 %s 分钟", s / 60)
        s < 86400 -> I18n.t("剩余 %s 小时 %s 分", s / 3600, (s % 3600) / 60)
        else -> I18n.t("剩余 %s 天 %s 小时", s / 86400, (s % 86400) / 3600)
    }
}

/** 共享页「分享箱」卡片：取件码、剩余时间、复制/二维码/停止分享 */
@Composable
fun ShareBoxCard(
    box: ShareBox,
    now: Long,
    onCopy: () -> Unit,
    onCopyLink: () -> Unit,
    onShowQr: () -> Unit,
    onRemove: () -> Unit
) {
    val expired = box.expiresAt in 1..now
    val codeText = box.code.chunked(3).joinToString(" ")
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
                    .size(40.dp)
                    .clip(RoundedCornerShape(13.dp))
                    .background(MaterialTheme.colorScheme.secondaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Rounded.Inbox,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(21.dp)
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    box.title,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    box.files.joinToString(I18n.listSep()) { it.name },
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = onShowQr, modifier = Modifier.size(36.dp)) {
                Icon(
                    Icons.Rounded.QrCode2,
                    contentDescription = I18n.t("取件二维码"),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            }
            IconButton(onClick = onRemove, modifier = Modifier.size(36.dp)) {
                Icon(
                    Icons.Rounded.DeleteOutline,
                    contentDescription = I18n.t("停止分享"),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Text(I18n.t("取件码"), fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    codeText,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 2.sp,
                    color = if (expired) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    boxRemainText(box, now),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (expired) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(2.dp))
                val downloaded = box.files.count { it.downloaded }
                Text(
                    buildString {
                        append(I18n.t("%s 个文件", box.files.size))
                        if (box.singleUse) append(I18n.t(" · 一次性 已取 %s/%s", downloaded, box.files.size))
                        else append(I18n.t(" · 可重复下载"))
                    },
                    fontSize = 10.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onCopy) {
                Text(I18n.t("复制取件码"), fontSize = 12.sp)
            }
            TextButton(onClick = onCopyLink) {
                Text(I18n.t("复制取件链接"), fontSize = 12.sp)
            }
        }
    }
}

/** 新建分享箱对话框：确认文件、选择有效期与是否一次性取件 */
@Composable
fun CreateBoxDialog(
    fileNames: List<String>,
    onDismiss: () -> Unit,
    onCreate: (ttlMs: Long, singleUse: Boolean) -> Unit
) {
    val options = remember {
        listOf(
            10 * 60_000L to I18n.t("10 分钟"),
            60 * 60_000L to I18n.t("1 小时"),
            24 * 60 * 60_000L to I18n.t("24 小时"),
            0L to I18n.t("永久")
        )
    }
    var selectedIndex by remember { mutableStateOf(1) }
    var singleUse by remember { mutableStateOf(false) }
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxWidth().padding(20.dp)) {
                Text(I18n.t("新建分享箱"), fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(3.dp))
                Text(
                    I18n.t("生成 6 位取件码后，在电脑或手机浏览器打开本机地址输入取件码即可下载"),
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 132.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    fileNames.forEach { name ->
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Rounded.Inbox,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                name,
                                fontSize = 12.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text(I18n.t("有效期"), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    options.forEachIndexed { idx, (_, label) ->
                        val sel = idx == selectedIndex
                        Box(
                            Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(50))
                                .background(
                                    if (sel) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.surfaceVariant
                                )
                                .clickable { selectedIndex = idx }
                                .padding(vertical = 7.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                label,
                                fontSize = 11.sp,
                                fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (sel) MaterialTheme.colorScheme.onPrimary
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(I18n.t("一次性取件"), fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Text(
                            I18n.t("每个文件仅可下载一次，全部取完后取件码自动失效"),
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(checked = singleUse, onCheckedChange = { singleUse = it })
                }
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f).height(46.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text(I18n.t("取消"))
                    }
                    Button(
                        onClick = { onCreate(options[selectedIndex].first, singleUse) },
                        modifier = Modifier.weight(1f).height(46.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text(I18n.t("生成取件码"))
                    }
                }
            }
        }
    }
}

/** 分享箱取件二维码弹窗 */
@Composable
fun BoxQrDialog(
    box: ShareBox,
    url: String?,
    onDismiss: () -> Unit
) {
    val qr = remember(url) {
        url?.let { QrCodec.encode(it, 720) }
    }
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surface) {
            Column(
                Modifier.fillMaxWidth().padding(22.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(I18n.t("分享箱取件码"), fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(3.dp))
                Text(
                    box.title,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    box.code.chunked(3).joinToString(" "),
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 4.sp,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.height(12.dp))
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
                            contentDescription = I18n.t("取件二维码"),
                            modifier = Modifier.size(210.dp)
                        )
                    } else {
                        Text(
                            I18n.t("未连接 Wi-Fi，无法生成取件链接二维码"),
                            color = Color.Black,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(horizontal = 24.dp, vertical = 32.dp)
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    url ?: I18n.t("连接 Wi-Fi / 热点后可在浏览器输入取件码取件"),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    lineHeight = 17.sp
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    I18n.t("用电脑或手机浏览器扫码/打开链接，或直接访问本机地址输入取件码即可下载，无需安装 appShare"),
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    lineHeight = 16.sp
                )
                Spacer(Modifier.height(14.dp))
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
