package com.appshare.util

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

fun queryDisplayName(context: Context, uri: Uri): String? {
    return try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) c.getString(idx) else null
            } else null
        }
    } catch (_: Exception) {
        null
    }
}

/** 把用户选择的 content Uri 列表复制到缓存目录，返回可用 File 列表 */
suspend fun uriListToFiles(context: Context, uris: List<Uri>, dir: File): List<File> =
    withContext(Dispatchers.IO) {
        val out = ArrayList<File>()
        dir.mkdirs()
        uris.forEachIndexed { index, uri ->
            try {
                val raw = queryDisplayName(context, uri) ?: "file_${System.currentTimeMillis()}_$index"
                val safe = sanitizeFileName(raw)
                var dest = File(dir, safe)
                if (dest.exists()) dest = File(dir, "${index}_$safe")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    dest.outputStream().use { output -> input.copyTo(output) }
                }
                if (dest.exists() && dest.length() > 0) out.add(dest)
            } catch (_: Exception) {
            }
        }
        out
    }
