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

    /** 下载文件，返回写入字节数；onProgress(done, total) */
    fun download(
        host: String,
        port: Int,
        token: String,
        dest: File,
        onProgress: (Long, Long) -> Unit
    ): Long {
        val conn = (URL("http://$host:$port/api/file/$token").openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000
            readTimeout = 60_000
            requestMethod = "GET"
        }
        try {
            if (conn.responseCode != 200) throw RuntimeException("HTTP ${conn.responseCode}")
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: 0L
            dest.parentFile?.mkdirs()
            var done = 0L
            conn.inputStream.use { inp ->
                FileOutputStream(dest).use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = inp.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        onProgress(done, total)
                    }
                    out.flush()
                }
            }
            return done
        } finally {
            try {
                conn.disconnect()
            } catch (_: Exception) {
            }
        }
    }
}
