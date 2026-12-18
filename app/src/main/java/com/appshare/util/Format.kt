package com.appshare.util

import com.appshare.I18n
import java.net.URLConnection
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun formatSize(bytes: Long): String {
    if (bytes < 0) return "0 B"
    if (bytes < 1024) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024) return String.format(Locale.US, "%.0f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024) return String.format(Locale.US, "%.1f MB", mb)
    return String.format(Locale.US, "%.2f GB", mb / 1024.0)
}

fun formatTime(ts: Long): String = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ts))

/** 传输速度：B/s、KB/s、MB/s */
fun formatSpeed(bytesPerSec: Long): String {
    if (bytesPerSec <= 0) return "0 B/s"
    if (bytesPerSec < 1024) return "$bytesPerSec B/s"
    val kb = bytesPerSec / 1024.0
    if (kb < 1024) return String.format(Locale.US, "%.1f KB/s", kb)
    return String.format(Locale.US, "%.1f MB/s", kb / 1024.0)
}

/** 剩余时间：不足 1 分钟显示秒，否则显示「x 分 y 秒」；未知返回空串 */
fun formatEta(remainingBytes: Long, speedBps: Long): String {
    if (remainingBytes <= 0 || speedBps <= 0) return ""
    val sec = (remainingBytes.toDouble() / speedBps).coerceAtLeast(1.0).toLong()
    return when {
        sec < 60 -> I18n.t("剩 %s 秒", sec)
        sec < 3600 -> I18n.t("剩 %s 分 %s 秒", sec / 60, sec % 60)
        else -> I18n.t("剩 %s 小时 %s 分", sec / 3600, (sec % 3600) / 60)
    }
}

fun sanitizeFileName(name: String): String =
    name.replace(Regex("[\\\\/:*?\"<>|\\r\\n\\t]+"), "_").trim().ifEmpty { "file" }

fun guessMime(name: String): String {
    val lower = name.lowercase()
    return when {
        lower.endsWith(".apk") -> "application/vnd.android.package-archive"
        lower.endsWith(".apks") || lower.endsWith(".xapk") || lower.endsWith(".apkm") -> "application/octet-stream"
        else -> URLConnection.guessContentTypeFromName(name) ?: "*/*"
    }
}

/** 文件类型分类（文件页面筛选用） */
enum class FileCategory(private val labelKey: String) {
    ALL("全部"), PACKAGE("安装包"), DOCUMENT("文档"), IMAGE("图片"),
    VIDEO("视频"), AUDIO("音频"), ARCHIVE("压缩包"), OTHER("其他"), TEXT("文本");

    val label: String get() = I18n.t(labelKey)
}

private val PACKAGE_EXT = setOf("apk", "apks", "xapk", "apkm")
private val DOCUMENT_EXT = setOf(
    "doc", "docx", "xls", "xlsx", "ppt", "pptx", "pdf", "txt", "md", "csv", "rtf", "epub", "log", "json", "xml"
)
private val IMAGE_EXT = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif", "svg", "tif", "tiff")
private val VIDEO_EXT = setOf("mp4", "mkv", "avi", "mov", "3gp", "webm", "flv", "m4v", "ts", "wmv")
private val AUDIO_EXT = setOf("mp3", "wav", "flac", "aac", "ogg", "m4a", "amr", "opus", "wma")
private val ARCHIVE_EXT = setOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz")

fun fileExtension(name: String): String {
    val dot = name.lastIndexOf('.')
    return if (dot > 0 && dot < name.length - 1) name.substring(dot + 1).lowercase() else ""
}

/** 是否是可安装的安装包文件（apk / apks / xapk / apkm） */
fun isInstallableFile(name: String): Boolean = fileExtension(name) in PACKAGE_EXT

/** 文本摘要：合并空白并截断，用于标题/预览 */
fun textPreview(text: String, max: Int = 40): String {
    val oneLine = text.trim().replace(Regex("\\s+"), " ")
    return if (oneLine.length > max) oneLine.take(max) + "…" else oneLine
}

fun fileCategory(name: String, kind: String? = null): FileCategory {
    if (kind == "text") return FileCategory.TEXT
    val ext = fileExtension(name)
    return when {
        ext in PACKAGE_EXT -> FileCategory.PACKAGE
        ext in DOCUMENT_EXT -> FileCategory.DOCUMENT
        ext in IMAGE_EXT -> FileCategory.IMAGE
        ext in VIDEO_EXT -> FileCategory.VIDEO
        ext in AUDIO_EXT -> FileCategory.AUDIO
        ext in ARCHIVE_EXT -> FileCategory.ARCHIVE
        else -> FileCategory.OTHER
    }
}
