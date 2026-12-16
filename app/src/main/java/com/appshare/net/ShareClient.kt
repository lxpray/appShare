package com.appshare.net

import com.appshare.model.Peer
import com.appshare.model.Protocol
import com.appshare.model.RemoteAppInfo
import com.appshare.model.SharePayload
import com.appshare.util.DeviceProfile
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

enum class ShareOutcome { ACCEPTED, REJECTED, FAILED }

/** 接收端主动取消或发送端中止时抛出，用于中断下载并标记为已取消 */
class DownloadCancelledException : Exception("传输已取消")

data class PingResult(
    val id: String,
    val name: String,
    val model: String,
    val caps: DeviceProfile = DeviceProfile()
)

object ShareClient {
    fun ping(host: String, port: Int, timeoutMs: Int = 3000): PingResult? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL("http://$host:$port/api/ping").openConnection() as HttpURLConnection).apply {
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                requestMethod = "GET"
            }
            if (conn.responseCode == 200) {
                val text = conn.inputStream.bufferedReader().use { it.readText() }
                val o = JSONObject(text)
                PingResult(
                    id = o.optString("id"),
                    name = o.optString("name", "设备"),
                    model = o.optString("model", ""),
                    caps = Protocol.readCaps(o)
                )
            } else null
        } catch (_: Exception) {
            null
        } finally {
            try {
                conn?.disconnect()
            } catch (_: Exception) {
            }
        }
    }

    /** 查询对方设备上是否已安装某应用（用于签名冲突/降级预检）；失败返回 null（视为未知） */
    fun appInfo(host: String, port: Int, pkg: String, timeoutMs: Int = 2500): RemoteAppInfo? {
        var conn: HttpURLConnection? = null
        return try {
            val q = URLEncoder.encode(pkg, "UTF-8")
            conn = (URL("http://$host:$port/api/appinfo?pkg=$q").openConnection() as HttpURLConnection).apply {
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                requestMethod = "GET"
            }
            if (conn.responseCode == 200) {
                val text = conn.inputStream.bufferedReader().use { it.readText() }
                val o = JSONObject(text)
                RemoteAppInfo(
                    installed = o.optBoolean("installed", false),
                    versionCode = o.optLong("versionCode", 0L),
                    sigSha256 = o.optString("sig", "")
                )
            } else null
        } catch (_: Exception) {
            null
        } finally {
            try {
                conn?.disconnect()
            } catch (_: Exception) {
            }
        }
    }

    /** 发送共享请求；阻塞直到对方接受/拒绝、超时或失败 */
    fun sendShare(peer: Peer, payload: SharePayload): ShareOutcome {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL("http://${peer.host}:${peer.port}/api/share").openConnection() as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 130_000
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
            val bytes = Protocol.payloadToJson(payload).toString().toByteArray(Charsets.UTF_8)
            conn.setFixedLengthStreamingMode(bytes.size)
            conn.outputStream.use { it.write(bytes) }
            if (conn.responseCode == 200) {
                val text = conn.inputStream.bufferedReader().use { it.readText() }
                val accepted = try {
                    JSONObject(text).optBoolean("accepted", false)
                } catch (_: Exception) {
                    false
                }
                if (accepted) ShareOutcome.ACCEPTED else ShareOutcome.REJECTED
            } else ShareOutcome.FAILED
        } catch (_: Exception) {
            ShareOutcome.FAILED
        } finally {
            try {
                conn?.disconnect()
            } catch (_: Exception) {
            }
        }
    }

    /**
     * 下载文件，返回写入字节数；onProgress(done, total)。
     * sid 为所属会话 id（发送端据此上报该会话的文件进度）；shouldCancel 返回 true 时立即中断并抛 DownloadCancelledException。
     * 发送端标记取消后返回 HTTP 410，同样抛 DownloadCancelledException。
     */
    fun download(
        host: String,
        port: Int,
        token: String,
        dest: File,
        sid: String? = null,
        shouldCancel: () -> Boolean = { false },
        onProgress: (Long, Long) -> Unit
    ): Long {
        if (shouldCancel()) throw DownloadCancelledException()
        val url = "http://$host:$port/api/file/$token" + if (sid != null) "?sid=$sid" else ""
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000
            // 较短读超时：取消/对端中止时能更快从阻塞的 read 中退出并检测取消标记
            readTimeout = 1500
            requestMethod = "GET"
        }
        try {
            if (conn.responseCode == 410) throw DownloadCancelledException()
            if (conn.responseCode != 200) throw RuntimeException("HTTP ${conn.responseCode}")
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: 0L
            dest.parentFile?.mkdirs()
            var done = 0L
            conn.inputStream.use { inp ->
                FileOutputStream(dest).use { out ->
                    val buf = ByteArray(64 * 1024)
                    var timeouts = 0
                    while (true) {
                        if (shouldCancel()) throw DownloadCancelledException()
                        val n = try {
                            inp.read(buf)
                        } catch (_: java.net.SocketTimeoutException) {
                            if (shouldCancel()) throw DownloadCancelledException()
                            timeouts++
                            if (timeouts > 40) throw RuntimeException("连接超时")
                            continue
                        }
                        if (n < 0) break
                        timeouts = 0
                        out.write(buf, 0, n)
                        done += n
                        onProgress(done, total)
                    }
                    out.flush()
                }
            }
            if (shouldCancel()) throw DownloadCancelledException()
            // 连接提前关闭（字节数不足）时：本地已取消则按取消处理，否则视为传输中断
            if (total > 0 && done < total) {
                if (shouldCancel()) throw DownloadCancelledException()
                throw RuntimeException("传输中断")
            }
            return done
        } finally {
            try {
                conn.disconnect()
            } catch (_: Exception) {
            }
        }
    }

    /** 通知对端取消某会话的单个文件或整个会话（发送端/接收端双向使用） */
    fun cancel(host: String, port: Int, sid: String, token: String? = null, all: Boolean = false) {
        if (host.isBlank() || port <= 0) return
        var conn: HttpURLConnection? = null
        try {
            conn = (URL("http://$host:$port/api/cancel").openConnection() as HttpURLConnection).apply {
                connectTimeout = 2500
                readTimeout = 2500
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
            val body = JSONObject().apply {
                put("sid", sid)
                put("all", all)
                if (token != null) put("token", token)
            }.toString().toByteArray(Charsets.UTF_8)
            conn.setFixedLengthStreamingMode(body.size)
            conn.outputStream.use { it.write(body) }
            conn.responseCode
        } catch (_: Exception) {
        } finally {
            try {
                conn?.disconnect()
            } catch (_: Exception) {
            }
        }
    }
}
