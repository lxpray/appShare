package com.appshare.data

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipFile

/** 一个应用在目标设备上能否安装的关键特征 */
data class AppFacts(
    val packageName: String,
    val label: String,
    val versionName: String,
    val versionCode: Long,
    val minSdk: Int,
    val targetSdk: Int,
    val abis: List<String>,
    val sigSha256: String,
    val sizeBytes: Long
)

/** 对方设备上已安装同名应用的信息 */
data class InstalledSig(
    val versionCode: Long,
    val sigSha256: String
)

object AppInspector {
    /** 读取本机已安装应用的兼容性特征，失败返回 null（调用方会按「不检测」处理） */
    fun inspect(context: Context, packageName: String): AppFacts? = try {
        val pm = context.packageManager
        val pi = pm.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        val ai = pi.applicationInfo ?: return null
        val splits = ai.splitSourceDirs?.toList() ?: emptyList()
        var size = File(ai.sourceDir).length()
        for (s in splits) size += File(s).length()
        AppFacts(
            packageName = packageName,
            label = try {
                ai.loadLabel(pm).toString()
            } catch (_: Exception) {
                packageName
            },
            versionName = pi.versionName ?: "",
            versionCode = PackageInfoCompat.getLongVersionCode(pi),
            minSdk = ai.minSdkVersion,
            targetSdk = ai.targetSdkVersion,
            abis = resolveAbis(ai, splits),
            sigSha256 = signatureDigest(pi),
            sizeBytes = size
        )
    } catch (_: Exception) {
        null
    }

    /** 查询本机是否已安装某包名及版本/签名（供 /api/appinfo 使用），未安装返回 null */
    fun installedSig(context: Context, packageName: String): InstalledSig? = try {
        val pm = context.packageManager
        val pi = pm.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        InstalledSig(PackageInfoCompat.getLongVersionCode(pi), signatureDigest(pi))
    } catch (_: Exception) {
        null
    }

    /**
     * 应用实际包含的原生库架构：
     * 直接扫描 base.apk 及全部分包的 lib/ 目录，得到「即将被提取并发送的包」真实支持的 ABI；
     * 都没有则返回空（纯 Java/Kotlin 应用，不受架构限制）。
     */
    private fun resolveAbis(ai: ApplicationInfo, splits: List<String>): List<String> {
        val found = LinkedHashSet<String>()
        for (p in listOf(ai.sourceDir) + splits) {
            try {
                ZipFile(p).use { zip ->
                    val entries = zip.entries()
                    while (entries.hasMoreElements()) {
                        val name = entries.nextElement().name
                        if (name.startsWith("lib/")) {
                            val abi = name.substring(4).substringBefore('/')
                            if (abi.isNotEmpty()) found.add(abi)
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }
        if (found.isNotEmpty()) return found.toList()
        // 兜底：从系统解压出的 native 库目录反推
        val dir = ai.nativeLibraryDir?.takeIf { it.isNotBlank() } ?: return emptyList()
        val mapped = when (dir.substringAfterLast('/')) {
            "arm64" -> "arm64-v8a"
            "arm" -> "armeabi-v7a"
            "x86" -> "x86"
            "x86_64" -> "x86_64"
            "mips" -> "mips"
            "mips64" -> "mips64"
            "riscv64" -> "riscv64"
            else -> return emptyList()
        }
        return listOf(mapped)
    }

    private fun signatureDigest(pi: PackageInfo): String {
        val sigs = if (Build.VERSION.SDK_INT >= 28) {
            val si = pi.signingInfo
            when {
                si == null -> null
                si.hasMultipleSigners() -> si.apkContentsSigners
                else -> si.signingCertificateHistory
            }
        } else {
            @Suppress("DEPRECATION")
            pi.signatures
        }
        val first = sigs?.firstOrNull() ?: return ""
        return sha256Hex(first.toByteArray())
    }

    private fun sha256Hex(bytes: ByteArray): String {
        val md = MessageDigest.getInstance("SHA-256")
        return md.digest(bytes).joinToString("") { "%02x".format(it) }
    }
}
