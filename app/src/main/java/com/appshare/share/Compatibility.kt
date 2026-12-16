package com.appshare.share

import com.appshare.data.AppFacts
import com.appshare.model.Peer
import com.appshare.model.RemoteAppInfo
import com.appshare.util.DeviceCaps
import com.appshare.util.formatSize

enum class CompatLevel { CHECKING, OK, WARN, BLOCKED }

/** 某台附近设备能否接收并安装指定应用 */
data class PeerCompat(
    val level: CompatLevel,
    val reason: String? = null,
    val note: String? = null,
    val tag: String? = null
) {
    val blocked: Boolean get() = level == CompatLevel.BLOCKED

    companion object {
        val CHECKING = PeerCompat(CompatLevel.CHECKING, note = "正在检测 CPU 架构与系统兼容性…")
        val OK = PeerCompat(CompatLevel.OK)
    }
}

/**
 * 发送前的安装可行性预检，尽量把「传完也装不上」的设备提前拦掉：
 * 1. CPU 架构（原生库 ABI 与对方支持架构无交集）
 * 2. 对方系统版本低于应用 minSdk
 * 3. 对方 Android 14+ 且应用 targetSdk < 23（系统直接拒绝安装）
 * 4. 对方存储空间不足
 * 5. 对方已安装同名应用：签名不同（覆盖失败）/ 版本更高（禁止降级）
 */
object Compatibility {
    /** 安装峰值占用约为 APK 的 2 倍（暂存 + 解包落盘） */
    private fun requiredSpace(sizeBytes: Long): Long = sizeBytes * 2 + 32L * 1024 * 1024

    fun check(facts: AppFacts, peer: Peer, remote: RemoteAppInfo?): PeerCompat {
        // 1. CPU 架构：仅当双方信息都已知时判断
        if (facts.abis.isNotEmpty() && peer.abis.isNotEmpty()) {
            if (facts.abis.none { it in peer.abis }) {
                return PeerCompat(
                    CompatLevel.BLOCKED,
                    reason = "CPU 架构不兼容：应用仅含 ${facts.abis.joinToString("/")} 原生库，对方仅支持 ${DeviceCaps.abiShort(peer.abis)}",
                    tag = "架构不符"
                )
            }
        }
        // 2. 最低系统版本
        if (peer.sdk > 0 && facts.minSdk > peer.sdk) {
            return PeerCompat(
                CompatLevel.BLOCKED,
                reason = "系统版本过低：应用要求 Android ${DeviceCaps.sdkToAndroid(facts.minSdk)}+，对方为 Android ${DeviceCaps.sdkToAndroid(peer.sdk)}",
                tag = "系统过低"
            )
        }
        // 3. Android 14+ 拒绝 targetSdk < 23 的应用
        if (peer.sdk >= 34 && facts.targetSdk in 1 until 23) {
            return PeerCompat(
                CompatLevel.BLOCKED,
                reason = "对方为 Android ${DeviceCaps.sdkToAndroid(peer.sdk)}，系统已禁止安装 targetSdk 低于 23 的旧应用",
                tag = "系统限制"
            )
        }
        // 4. 存储空间
        if (peer.freeBytes > 0) {
            val need = requiredSpace(facts.sizeBytes)
            if (peer.freeBytes < need) {
                return PeerCompat(
                    CompatLevel.BLOCKED,
                    reason = "对方存储空间不足：安装需约 ${formatSize(need)}，对方剩余 ${formatSize(peer.freeBytes)}",
                    tag = "空间不足"
                )
            }
        }
        // 5. 对方已安装同名应用
        if (remote != null && remote.installed) {
            if (remote.sigSha256.isNotEmpty() && facts.sigSha256.isNotEmpty() && remote.sigSha256 != facts.sigSha256) {
                return PeerCompat(
                    CompatLevel.BLOCKED,
                    reason = "对方已安装签名不同的同名应用，覆盖安装会失败，需先在对方卸载",
                    tag = "签名冲突"
                )
            }
            if (remote.versionCode > facts.versionCode) {
                return PeerCompat(
                    CompatLevel.BLOCKED,
                    reason = "对方已安装更高版本（versionCode ${remote.versionCode} > ${facts.versionCode}），系统禁止降级安装",
                    tag = "禁止降级"
                )
            }
            if (remote.versionCode == facts.versionCode) {
                return PeerCompat(CompatLevel.OK, note = "对方已安装相同版本，同意后将覆盖安装", tag = "覆盖")
            }
            return PeerCompat(CompatLevel.OK, note = "对方已安装旧版本，同意后将升级覆盖", tag = "升级")
        }
        // 6. 非阻断提示：对方未授权「安装未知应用」
        if (!peer.canInstall) {
            return PeerCompat(
                CompatLevel.WARN,
                note = "对方未开启「安装未知应用」权限，接收后需手动授权一次",
                tag = "需授权"
            )
        }
        // 7. 对方信息缺失（旧版 appShare 未上报架构/系统）
        if (peer.sdk == 0 && peer.abis.isEmpty()) {
            return PeerCompat(CompatLevel.WARN, note = "对方 appShare 版本较旧，未能预检兼容性")
        }
        return PeerCompat(CompatLevel.OK)
    }
}
