package com.appshare.util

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
