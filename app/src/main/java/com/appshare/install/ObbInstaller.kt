package com.appshare.install


import com.appshare.I18n
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.SystemClock
import android.provider.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipFile

/** 容器（XAPK 等）里的一条 OBB 数据描述；entryName 指向 zip 内原始条目 */
data class ObbSource(
    val pkg: String,
    val relPath: String,
    val entryName: String,
    val size: Long
)

data class ObbResult(val success: Boolean, val message: String)

/**
 * OBB 写入器：把 XAPK 里的 Android/obb/<包名>/ 下的 .obb 文件 写到公共存储 /sdcard/Android/obb/<包名>/。
 * Android 11+ 需要「所有文件访问权限」(MANAGE_EXTERNAL_STORAGE)；低版本尝试直接写，失败会明确报错。
 */
object ObbInstaller {
    private const val MIN_FREE_MARGIN = 64L * 1024 * 1024

    fun hasAccess(context: Context): Boolean {
        return when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> Environment.isExternalStorageManager()
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ->
                context.checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
                    android.content.pm.PackageManager.PERMISSION_GRANTED
            else -> true
        }
    }

    fun openAccessSettings(context: Context) {
        val candidates = ArrayList<Intent>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            candidates.add(
                Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}"))
            )
            candidates.add(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
        }
        candidates.add(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
        for (intent in candidates) {
            try {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                return
            } catch (_: Exception) {
            }
        }
    }

    @Suppress("DEPRECATION")
    fun targetDir(pkg: String): File =
        File(Environment.getExternalStorageDirectory(), "Android/obb/$pkg")

    @Suppress("DEPRECATION")
    fun obbRoot(): File = File(Environment.getExternalStorageDirectory(), "Android/obb")

    /** 把 zip 内的 OBB 条目写到公共 obb 目录，直写不落地缓存；同大小文件跳过 */
    suspend fun install(
        context: Context,
        zipFile: File,
        obbs: List<ObbSource>,
        onProgress: (copied: Long, total: Long) -> Unit
    ): ObbResult = withContext(Dispatchers.IO) {
        if (obbs.isEmpty()) return@withContext ObbResult(true, I18n.t("无 OBB 数据"))
        if (!hasAccess(context)) return@withContext ObbResult(false, I18n.t("未授予「所有文件访问权限」"))

        val total = obbs.sumOf { it.size.coerceAtLeast(0) }
        val root = obbRoot()
        try {
            if (!root.exists()) root.mkdirs()
        } catch (_: Exception) {
        }
        // 目标分区剩余空间检查
        try {
            val stat = StatFs(root.absolutePath)
            val avail = stat.availableBytes
            if (avail < total + MIN_FREE_MARGIN) {
                return@withContext ObbResult(
                    false,
                    I18n.t("存储空间不足：OBB 需要 %s，可用 %s", humanSize(total), humanSize(avail))
                )
            }
        } catch (_: Exception) {
        }

        var copied = 0L
        var lastTick = 0L
        var written = 0
        var skipped = 0
        val buffer = ByteArray(256 * 1024)
        try {
            ZipFile(zipFile).use { zip ->
                for (o in obbs) {
                    val entry = zip.getEntry(o.entryName) ?: continue
                    val dir = File(root, o.pkg)
                    if (!dir.exists() && !dir.mkdirs()) {
                        return@withContext ObbResult(false, I18n.t("无法创建目录 %s", dir.absolutePath))
                    }
                    val dest = File(dir, o.relPath)
                    dest.parentFile?.let { if (!it.exists()) it.mkdirs() }
                    if (dest.exists() && entry.size > 0 && dest.length() == entry.size) {
                        copied += entry.size
                        skipped++
                        lastTick = SystemClock.elapsedRealtime()
                        onProgress(copied, total)
                        continue
                    }
                    val part = File(dest.parentFile, dest.name + ".part")
                    try {
                        zip.getInputStream(entry).use { input ->
                            FileOutputStream(part).use { output ->
                                while (true) {
                                    val n = input.read(buffer)
                                    if (n < 0) break
                                    output.write(buffer, 0, n)
                                    copied += n
                                    val now = SystemClock.elapsedRealtime()
                                    if (now - lastTick > 350) {
                                        lastTick = now
                                        onProgress(copied, total)
                                    }
                                }
                                output.flush()
                            }
                        }
                        if (dest.exists()) dest.delete()
                        if (!part.renameTo(dest)) {
                            part.copyTo(dest, overwrite = true)
                            part.delete()
                        }
                        written++
                        onProgress(copied, total)
                    } catch (e: Exception) {
                        part.delete()
                        return@withContext ObbResult(false, "${o.relPath}：${e.message ?: "写入失败"}")
                    }
                }
            }
        } catch (e: Exception) {
            return@withContext ObbResult(false, e.message ?: I18n.t("读取安装包失败"))
        }
        val msg = buildString {
            append(I18n.t("已写入 %s 个 OBB", written))
            if (skipped > 0) append(I18n.t("（%s 个已存在，跳过）", skipped))
        }
        ObbResult(true, msg)
    }

    private fun humanSize(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val units = arrayOf("KB", "MB", "GB", "TB")
        var v = bytes.toDouble()
        var i = -1
        while (v >= 1024 && i < units.lastIndex) {
            v /= 1024
            i++
        }
        return if (v >= 100) "${v.toInt()} ${units[i]}" else String.format("%.1f %s", v, units[i])
    }
}
