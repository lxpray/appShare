package com.appshare.install


import com.appshare.I18n
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipFile

/**
 * 安装入口：
 * - .apk 单包
 * - .apks / .xapk / .apkm / .zip 等 zip 容器（内部包含 base + split APK）→ 会话一次写入全部 APK
 * - XAPK 自带 Android/obb/<包名>/ 下的 .obb 文件 时先弹窗询问：一并写入 OBB / 仅装 APK / 取消
 * 使用 PackageInstaller 会话安装，非系统应用会弹出一次系统安装确认。
 */
object ApkInstaller {
    const val ACTION_INSTALL_RESULT = "com.appshare.action.INSTALL_RESULT"

    private data class Prepared(
        val apks: List<File>,
        val obbs: List<ObbSource>
    )

    fun canInstall(context: Context): Boolean =
        context.packageManager.canRequestPackageInstalls()

    suspend fun install(context: Context, file: File): InstallResult {
        val name = file.name
        if (!canInstall(context)) {
            return InstallResult(false, I18n.t("未开启「安装未知应用」权限"))
        }
        if (!file.exists() || file.length() == 0L) {
            return InstallResult(false, I18n.t("安装包不存在或为空"))
        }
        InstallCenter.setUi(InstallUi.Busy(I18n.t("正在解析安装包…"), name))
        val workDir = File(context.cacheDir, "install/${System.currentTimeMillis()}")
        val prepared: Prepared = try {
            withContext(Dispatchers.IO) { prepare(file, workDir) }
        } catch (e: Exception) {
            return InstallResult(false, I18n.t("解析安装包失败：%s", e.message))
        }
        val apks = prepared.apks
        if (apks.isEmpty()) return InstallResult(false, I18n.t("安装包内没有 APK 文件"))

        // ---- OBB 处理：先询问用户 ----
        var obbChoice = ObbChoice.APK_ONLY
        var obbBlockedByAccess = false
        if (prepared.obbs.isNotEmpty()) {
            InstallCenter.setUi(InstallUi.Busy(I18n.t("等待选择 OBB 处理方式…"), name))
            val prompt = ObbPrompt(
                fileName = name,
                appLabel = resolveAppLabel(context, apks.firstOrNull()),
                packages = prepared.obbs.map { it.pkg }.distinct(),
                files = prepared.obbs.map { ObbFileInfo("${it.pkg}/${it.relPath}", it.size.coerceAtLeast(0)) },
                totalBytes = prepared.obbs.sumOf { it.size.coerceAtLeast(0) }
            )
            obbChoice = InstallCenter.askObb(prompt)
            if (obbChoice == ObbChoice.CANCEL) {
                return InstallResult(false, I18n.t("已取消安装"))
            }
            if (obbChoice == ObbChoice.WITH_OBB && !ObbInstaller.hasAccess(context)) {
                obbChoice = ObbChoice.APK_ONLY
                obbBlockedByAccess = true
            }
        }

        val installer = context.packageManager.packageInstaller
        var sessionId = -1
        return try {
            val total = apks.sumOf { it.length() }
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setSize(total)
            }
            sessionId = installer.createSession(params)
            val session = installer.openSession(sessionId)
            try {
                withContext(Dispatchers.IO) {
                    for ((index, apk) in apks.withIndex()) {
                        val streamName = if (index == 0) "base.apk" else apk.name
                        FileInputStream(apk).use { input ->
                            session.openWrite(streamName, 0, apk.length()).use { output ->
                                input.copyTo(output, 64 * 1024)
                                session.fsync(output)
                            }
                        }
                    }
                }
                InstallCenter.setUi(InstallUi.Busy(I18n.t("等待系统确认…"), name))
                val tag = InstallCenter.newTag()
                val deferred = InstallCenter.register(tag)
                val callback = Intent(context, InstallResultReceiver::class.java)
                    .setAction(ACTION_INSTALL_RESULT)
                    .putExtra("tag", tag)
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                val pending = PendingIntent.getBroadcast(context, sessionId, callback, flags)
                session.commit(pending.intentSender)
                session.close()

                val result = withTimeoutOrNull(6 * 60 * 1000L) { deferred.await() }
                if (result == null) {
                    InstallCenter.remove(tag)
                    InstallResult(false, I18n.t("等待安装确认超时"))
                } else {
                    val (status, msg, _) = result
                    if (status == PackageInstaller.STATUS_SUCCESS) {
                        finishAfterInstall(context, name, file, prepared.obbs, obbChoice, obbBlockedByAccess)
                    } else {
                        InstallResult(false, msg?.takeIf { it.isNotBlank() } ?: statusText(status))
                    }
                }
            } finally {
                try {
                    session.close()
                } catch (_: Exception) {
                }
            }
        } catch (e: Exception) {
            if (sessionId != -1) {
                try {
                    installer.abandonSession(sessionId)
                } catch (_: Exception) {
                }
            }
            InstallResult(false, e.message ?: I18n.t("安装失败"))
        }
    }

    /** APK 安装成功后的收尾：按用户选择写 OBB 或给出提示 */
    private suspend fun finishAfterInstall(
        context: Context,
        name: String,
        container: File,
        obbs: List<ObbSource>,
        choice: ObbChoice,
        blockedByAccess: Boolean
    ): InstallResult {
        if (obbs.isEmpty()) return InstallResult(true, I18n.t("安装成功"))
        if (choice == ObbChoice.WITH_OBB) {
            InstallCenter.setUi(InstallUi.Busy(I18n.t("正在写入 OBB 数据 0%"), name))
            val res = ObbInstaller.install(context, container, obbs) { copied, total ->
                val pct = if (total > 0) ((copied * 100) / total).toInt().coerceIn(0, 100) else 0
                InstallCenter.setUi(InstallUi.Busy(I18n.t("正在写入 OBB 数据 %s%%", pct), name))
            }
            return if (res.success) {
                InstallResult(true, I18n.t("安装成功，%s", res.message))
            } else {
                InstallResult(false, I18n.t("APK 已安装，但 OBB 写入失败：%s", res.message))
            }
        }
        val note = if (blockedByAccess) {
            I18n.t("（未授予所有文件访问权限，OBB 未写入，应用可能无法正常运行）")
        } else {
            I18n.t("（仅安装 APK，未写入 OBB 数据，应用可能无法正常运行）")
        }
        return InstallResult(true, I18n.t("安装成功%s", note))
    }

    /** 把安装包准备好：单 apk 直接用；zip 类容器解出全部 .apk 并按 base 优先排序，同时收集 OBB 条目 */
    private fun prepare(file: File, workDir: File): Prepared {
        val lower = file.name.lowercase()
        if (lower.endsWith(".apk")) return Prepared(listOf(file), emptyList())
        workDir.mkdirs()
        val out = ArrayList<File>()
        val obbs = ArrayList<ObbSource>()
        ZipFile(file).use { zip ->
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                if (entry.isDirectory) continue
                val entryName = entry.name.replace('\\', '/')
                val low = entryName.lowercase()
                if (low.endsWith(".apk")) {
                    var outName = File(entryName).name
                    if (outName.isBlank()) outName = "split_${out.size}.apk"
                    var outFile = File(workDir, outName)
                    if (outFile.exists()) outFile = File(workDir, "${out.size}_$outName")
                    zip.getInputStream(entry).use { input ->
                        FileOutputStream(outFile).use { output -> input.copyTo(output, 64 * 1024) }
                    }
                    if (outFile.length() > 0) out.add(outFile)
                } else if (low.endsWith(".obb")) {
                    val parsed = parseObbPath(entryName) ?: continue
                    obbs.add(ObbSource(parsed.first, parsed.second, entry.name, entry.size))
                }
            }
        }
        val sorted = out.sortedWith(
            compareBy(
                { if (isBaseName(it.name)) 0 else 1 },
                { it.name }
            )
        )
        return Prepared(sorted, obbs)
    }

    /** 从 Android/obb/<包名>/<相对路径> 解析出包名与相对路径；不匹配返回 null */
    private fun parseObbPath(entryName: String): Pair<String, String>? {
        val parts = entryName.split('/').filter { it.isNotEmpty() }
        for (i in 0 until parts.size - 2) {
            if (parts[i].equals("android", true) && parts[i + 1].equals("obb", true)) {
                val pkg = parts[i + 2]
                val rel = parts.subList(i + 3, parts.size).joinToString("/")
                if (pkg.isBlank() || rel.isBlank()) return null
                if (pkg == "." || pkg == ".." || rel.split('/').any { it == ".." || it == "." }) return null
                return pkg to rel
            }
        }
        return null
    }

    private fun resolveAppLabel(context: Context, baseApk: File?): String? {
        if (baseApk == null) return null
        return try {
            val pm = context.packageManager
            val info = pm.getPackageArchiveInfo(baseApk.absolutePath, 0) ?: return null
            val ai = info.applicationInfo ?: return null
            ai.sourceDir = baseApk.absolutePath
            ai.publicSourceDir = baseApk.absolutePath
            ai.loadLabel(pm)?.toString()?.takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }

    private fun isBaseName(name: String): Boolean {
        val n = name.lowercase()
        if (n == "base.apk") return true
        if (n.startsWith("base-") || n.startsWith("base_")) return true
        if (n.contains("split") || n.startsWith("config.")) return false
        return true
    }

    private fun statusText(status: Int): String = when (status) {
        PackageInstaller.STATUS_FAILURE_BLOCKED -> I18n.t("安装被系统阻止")
        PackageInstaller.STATUS_FAILURE_ABORTED -> I18n.t("安装被取消")
        PackageInstaller.STATUS_FAILURE_INVALID -> I18n.t("安装包无效")
        PackageInstaller.STATUS_FAILURE_CONFLICT -> I18n.t("与已安装版本冲突（签名不一致或版本更低）")
        PackageInstaller.STATUS_FAILURE_STORAGE -> I18n.t("存储空间不足")
        PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> I18n.t("与当前系统不兼容")
        PackageInstaller.STATUS_FAILURE_TIMEOUT -> I18n.t("安装超时")
        else -> I18n.t("安装失败（%s）", status)
    }
}
