package com.appshare.model


import com.appshare.I18n
import com.appshare.util.DeviceProfile
import org.json.JSONArray
import org.json.JSONObject

const val DISCOVERY_PORT = 47890
const val DEFAULT_HTTP_PORT = 47891
const val APP_PROTO_VERSION = 3

/** 局域网内发现的一台设备（abis/sdk/freeBytes/canInstall 用于发送前兼容性预检，旧版对端缺省为未知） */
data class Peer(
    val id: String,
    val name: String,
    val model: String,
    val host: String,
    val port: Int,
    val lastSeen: Long,
    val manual: Boolean = false,
    val abis: List<String> = emptyList(),
    val sdk: Int = 0,
    val freeBytes: Long = -1L,
    val canInstall: Boolean = true,
    /** 设备加密公钥（Base64 X.509），旧版对端为空表示不支持加密 */
    val pubKey: String = ""
)

/** 对方设备上同名应用的安装状态（/api/appinfo 返回） */
data class RemoteAppInfo(
    val installed: Boolean,
    val versionCode: Long = 0L,
    val sigSha256: String = ""
)

/** 一次共享中的单个文件/应用条目 */
data class ShareItem(
    val token: String,
    val name: String,
    val size: Long,
    val kind: String, // "app" | "file" | "text"
    val label: String? = null,
    val packageName: String? = null,
    val versionName: String? = null,
    /** kind == "text" 时的文本内容 */
    val text: String? = null
)

/** 共享请求（发送方 -> 接收方） */
data class SharePayload(
    val requestId: String,
    val fromId: String,
    val fromName: String,
    val fromModel: String,
    val fromPort: Int,
    val fromHost: String,
    val items: List<ShareItem>,
    /** 发送方加密公钥（Base64），enc=true 时用于协商文件传输密钥 */
    val fromPub: String = "",
    /** 本次传输的文件是否加密（双方都支持时启用，否则降级明文） */
    val enc: Boolean = false
)

enum class OutgoingStatus { PENDING, ACCEPTED, REJECTED, FAILED }

/** 发送记录（发送方 UI） */
data class OutgoingRequest(
    val id: String,
    val requestId: String,
    val peerId: String,
    val peerName: String,
    val title: String,
    val itemCount: Int,
    val status: OutgoingStatus,
    val time: Long = System.currentTimeMillis()
)

enum class TransferStatus { DOWNLOADING, INSTALLING, INSTALLED, SAVED, FAILED, CANCELLED }

/** 接收记录（文件页面） */
data class TransferItem(
    val id: String,
    val name: String,
    val kind: String,
    val label: String? = null,
    val packageName: String? = null,
    val versionName: String? = null,
    val peerName: String,
    val totalBytes: Long,
    val bytes: Long = 0,
    /** 当前传输速度（字节/秒），仅下载中有效 */
    val speedBps: Long = 0,
    val status: TransferStatus = TransferStatus.DOWNLOADING,
    val message: String? = null,
    val localPath: String? = null,
    val time: Long = System.currentTimeMillis(),
    /** 所属传输会话与文件 token，用于传输中取消 */
    val sessionId: String? = null,
    val token: String? = null,
    /** kind == "text" 时的文本内容 */
    val text: String? = null,
    /** 文件是否经 AES-256-GCM 加密传输（否则为降级明文） */
    val encrypted: Boolean = false
)

/** 传输中卡片：单个文件的状态 */
enum class FileTransferState { PENDING, TRANSFERRING, DONE, CANCELLED, FAILED }

/** 传输中卡片：整体方向与状态 */
enum class TransferDir { OUTGOING, INCOMING }

enum class SessionStatus { WAITING, TRANSFERRING, COMPLETED, CANCELLED, REJECTED, FAILED }

data class SessionFile(
    val token: String,
    val name: String,
    val kind: String,
    val size: Long,
    val bytes: Long = 0,
    /** 当前传输速度（字节/秒），仅传输中有效 */
    val speedBps: Long = 0,
    val state: FileTransferState = FileTransferState.PENDING
) {
    val terminal: Boolean
        get() = state == FileTransferState.DONE || state == FileTransferState.CANCELLED || state == FileTransferState.FAILED
}

/** 传输会话（发送方 / 接收方共用同一 id，双方都能看到进度并取消） */
data class TransferSession(
    val id: String,
    val dir: TransferDir,
    val peerName: String,
    val title: String,
    val files: List<SessionFile>,
    val status: SessionStatus,
    val time: Long = System.currentTimeMillis(),
    val message: String? = null,
    /** 文件是否加密传输（仅对含文件/应用的会话有意义） */
    val encrypted: Boolean = false
)

/** 受信任设备（首次 PIN 验证并信任后保存，下次共享免验证） */
data class TrustedDevice(
    val id: String,
    val name: String,
    val model: String = "",
    val addedAt: Long = System.currentTimeMillis()
)

/** 接收端当前待处理的共享请求：pin 非空表示等待发送方输入 PIN；trusted 表示发送方已受信任 */
data class IncomingPrompt(
    val payload: SharePayload,
    val pin: String? = null,
    val trusted: Boolean = false
)

/** 发送端提示输入对方设备屏幕上显示的 PIN */
data class PinPrompt(
    val peerId: String,
    val peerName: String,
    val wrong: Boolean = false
)

/** 共享文件夹中的文件（通用局域网文件共享模块） */
data class SharedFile(
    val token: String,
    val name: String,
    val size: Long,
    val path: String
)

/** 分享箱内的文件（token 用于 /api/box/file 取件） */
data class ShareBoxFile(
    val token: String,
    val name: String,
    val size: Long,
    val downloaded: Boolean = false
)

/** 独立分享箱：生成 6 位取件码，浏览器输入取件码即可下载 */
data class ShareBox(
    val id: String,
    val code: String,
    val title: String,
    val createdAt: Long,
    /** 失效时间戳；0 表示永久有效直到手动停止 */
    val expiresAt: Long,
    /** 一次性取件：每个文件仅能下载一次，全部取完后分享箱自动失效 */
    val singleUse: Boolean,
    val files: List<ShareBoxFile>
)

object Protocol {
    fun optStr(o: JSONObject, key: String): String? =
        if (o.has(key) && !o.isNull(key)) o.getString(key) else null

    /** 写入设备能力字段（hello / ping 共用） */
    fun putCaps(o: JSONObject, caps: DeviceProfile) {
        o.put("abis", JSONArray().apply { caps.abis.forEach { put(it) } })
        o.put("sdk", caps.sdk)
        o.put("free", caps.freeBytes)
        o.put("install", caps.canInstall)
    }

    /** 读取设备能力字段；旧版对端缺省为未知（不参与拦截） */
    fun readCaps(o: JSONObject): DeviceProfile {
        val arr = o.optJSONArray("abis")
        val abis = if (arr != null) {
            ArrayList<String>().also { list ->
                for (i in 0 until arr.length()) arr.optString(i).takeIf { it.isNotBlank() }?.let { list.add(it) }
            }
        } else emptyList()
        return DeviceProfile(
            abis = abis,
            sdk = o.optInt("sdk", 0),
            freeBytes = o.optLong("free", -1L),
            canInstall = o.optBoolean("install", true)
        )
    }

    fun itemToJson(item: ShareItem): JSONObject = JSONObject().apply {
        put("token", item.token)
        put("name", item.name)
        put("size", item.size)
        put("kind", item.kind)
        item.label?.let { put("label", it) }
        item.packageName?.let { put("packageName", it) }
        item.versionName?.let { put("versionName", it) }
        item.text?.let { put("text", it) }
    }

    fun itemFromJson(o: JSONObject): ShareItem = ShareItem(
        token = o.getString("token"),
        name = o.getString("name"),
        size = o.optLong("size"),
        kind = o.optString("kind", "file"),
        label = optStr(o, "label"),
        packageName = optStr(o, "packageName"),
        versionName = optStr(o, "versionName"),
        text = optStr(o, "text")
    )

    fun payloadToJson(p: SharePayload): JSONObject = JSONObject().apply {
        put("requestId", p.requestId)
        put("from", JSONObject().apply {
            put("id", p.fromId)
            put("name", p.fromName)
            put("model", p.fromModel)
            put("port", p.fromPort)
            if (p.fromPub.isNotBlank()) put("pub", p.fromPub)
        })
        if (p.enc) put("enc", true)
        put("items", JSONArray().apply { p.items.forEach { put(itemToJson(it)) } })
    }

    fun payloadFromJson(o: JSONObject, host: String): SharePayload? {
        return try {
            val from = o.getJSONObject("from")
            val arr = o.getJSONArray("items")
            val items = ArrayList<ShareItem>()
            for (i in 0 until arr.length()) items.add(itemFromJson(arr.getJSONObject(i)))
            if (items.isEmpty()) return null
            SharePayload(
                requestId = o.getString("requestId"),
                fromId = from.optString("id"),
                fromName = from.optString("name", I18n.t("未知设备")),
                fromModel = from.optString("model", ""),
                fromPort = from.optInt("port", DEFAULT_HTTP_PORT),
                fromHost = host,
                items = items,
                fromPub = from.optString("pub", ""),
                enc = o.optBoolean("enc", false)
            )
        } catch (e: Exception) {
            null
        }
    }
}
