package com.appshare.util


import com.appshare.I18n
import android.content.Context
import android.os.Build
import android.os.StatFs

/** 设备侧与「能否安装」相关的静态能力快照 */
data class DeviceProfile(
    val abis: List<String> = emptyList(),
    val sdk: Int = 0,
    val freeBytes: Long = -1L,
    val canInstall: Boolean = true
)

object DeviceCaps {
    fun snapshot(context: Context): DeviceProfile {
        val abis = try {
            Build.SUPPORTED_ABIS?.filter { it.isNotBlank() } ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
        val free = try {
            StatFs(context.filesDir.absolutePath).availableBytes
        } catch (_: Exception) {
            -1L
        }
        val canInstall = try {
            context.packageManager.canRequestPackageInstalls()
        } catch (_: Exception) {
            true
        }
        return DeviceProfile(abis, Build.VERSION.SDK_INT, free, canInstall)
    }

    /** 主架构简写，优先 64 位 */
    fun abiShort(abis: List<String>): String {
        if (abis.isEmpty()) return I18n.t("未知架构")
        return abis.firstOrNull { it.contains("64") } ?: abis.first()
    }

    fun sdkToAndroid(sdk: Int): String = when (sdk) {
        26 -> "8.0"
        27 -> "8.1"
        28 -> "9"
        29 -> "10"
        30 -> "11"
        31 -> "12"
        32 -> "12L"
        33 -> "13"
        34 -> "14"
        35 -> "15"
        36 -> "16"
        else -> if (sdk <= 0) I18n.t("未知") else sdk.toString()
    }
}
