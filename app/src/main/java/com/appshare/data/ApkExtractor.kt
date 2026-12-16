package com.appshare.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class ExtractedApp(
    val packageName: String,
    val label: String,
    val versionName: String,
    val outputFile: File,
    val isBundle: Boolean
)

object ApkExtractor {
    private fun labelOf(context: Context, ai: android.content.pm.ApplicationInfo): String =
        try {
            ai.loadLabel(context.packageManager).toString()
        } catch (_: Exception) {
            ai.packageName
        }

    fun hasSplits(context: Context, packageName: String): Boolean = try {
        context.packageManager.getApplicationInfo(packageName, 0).splitSourceDirs?.isNotEmpty() == true
    } catch (_: Exception) {
        false
    }

    /**
     * 提取应用安装包。
     * asBundle=true 生成 .apks（base.apk + 全部分包打包为 zip）；
     * asBundle=false 仅复制 base.apk。
     */
    suspend fun extract(context: Context, packageName: String, asBundle: Boolean, destDir: File): ExtractedApp =
        withContext(Dispatchers.IO) {
            val pm = context.packageManager
            val ai = pm.getApplicationInfo(packageName, 0)
            val versionName = try {
                pm.getPackageInfo(packageName, 0).versionName ?: ""
            } catch (_: Exception) {
                ""
            }
            val label = labelOf(context, ai)
            val base = File(ai.sourceDir)
            val splits = (ai.splitSourceDirs?.toList() ?: emptyList()).map { File(it) }.filter { it.exists() }
            destDir.mkdirs()
            val safeLabel = sanitize(label)
            val ver = sanitize(versionName).ifEmpty { "1.0" }
            if (asBundle) {
                val out = File(destDir, "${safeLabel}_${ver}.apks")
                ZipOutputStream(FileOutputStream(out)).use { zos ->
                    zos.setLevel(0)
                    val all = listOf(base) + splits
                    for (f in all) {
                        zos.putNextEntry(ZipEntry(f.name))
                        FileInputStream(f).use { it.copyTo(zos) }
                        zos.closeEntry()
                    }
                }
                ExtractedApp(packageName, label, versionName, out, isBundle = true)
            } else {
                val out = File(destDir, "${safeLabel}_${ver}.apk")
                FileInputStream(base).use { input ->
                    FileOutputStream(out).use { output -> input.copyTo(output) }
                }
                ExtractedApp(packageName, label, versionName, out, isBundle = false)
            }
        }

    private fun sanitize(name: String): String =
        name.replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_").trim('_').ifEmpty { "app" }
}
