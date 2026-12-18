package com.appshare.net


import com.appshare.I18n
import com.appshare.model.Peer
import com.appshare.model.Protocol
import com.appshare.model.RemoteAppInfo
import com.appshare.model.SharePayload
import com.appshare.util.DeviceProfile
import com.appshare.util.TransferCrypto
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** 需要发送方输入接收端显示的 PIN 后才能继续 */
enum class ShareOutcome { ACCEPTED, REJECTED, FAILED, PIN_REQUIRED }

/** 接收端主动取消或发送端中止时抛出，用于中断下载并标记为已取消 */
class DownloadCancelledException : Exception(I18n.t("传输已取消"))

data class PingResult(
    val id: String,
    val name: String,
    val model: String,
    val caps: DeviceProfile = DeviceProfile(),
    val pubKey: String = ""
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
                    name = o.optString("name", I18n.t("设备")),
                    model = o.optString("model", ""),
                    caps = Protocol.readCaps(o),
                    pubKey = o.optString("pub", "")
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

    /** 发送共享请求；阻塞直到对方接受/拒绝、超时或失败；未知设备时返回 PIN_REQUIRED，需带 pin 重试 */
    fun sendShare(peer: Peer, payload: SharePayload, pin: String? = null): ShareOutcome {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL("http://${peer.host}:${peer.port}/api/share").openConnection() as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 130_000
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
            val json = Protocol.payloadToJson(payload)
            if (!pin.isNullOrBlank()) json.put("pin", pin)
            val bytes = json.toString().toByteArray(Charsets.UTF_8)
            conn.setFixedLengthStreamingMode(bytes.size)
            conn.outputStream.use { it.write(bytes) }
            if (conn.responseCode == 200) {
                val text = conn.inputStream.bufferedReader().use { it.readText() }
                val o = try {
                    JSONObject(text)
                } catch (_: Exception) {
                    JSONObject()
                }
                when {
                    o.optBoolean("accepted", false) -> ShareOutcome.ACCEPTED
                    o.optBoolean("pinRequired", false) -> ShareOutcome.PIN_REQUIRED
                    else -> ShareOutcome.REJECTED
                }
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
     * 下载文件（支持断点续传），返回写入字节总数（含续传前已有部分）；onProgress(done, total) 中为绝对进度。
     * startOffset > 0 时会发送 Range 请求从已有字节继续写（追加写入 dest）；
     * sid 为所属会话 id（发送端据此上报该会话的文件进度）；shouldCancel 返回 true 时立即中断并抛 DownloadCancelledException。
     * 发送端标记取消后返回 HTTP 410，同样抛 DownloadCancelledException。
     * 续传位置与服务端不一致（416/RANGE_MISMATCH）时抛异常，由调用方删除临时文件后重试。
     */
    fun download(
        host: String,
        port: Int,
        token: String,
        dest: File,
        sid: String? = null,
        startOffset: Long = 0L,
        shouldCancel: () -> Boolean = { false },
        onProgress: (Long, Long) -> Unit,
        key: ByteArray? = null,
        plainTotal: Long = 0L
    ): Long {
        if (key != null) {
            return downloadEncrypted(host, port, token, dest, sid, startOffset, shouldCancel, onProgress, key, plainTotal)
        }
        if (shouldCancel()) throw DownloadCancelledException()
        val url = "http://$host:$port/api/file/$token" + if (sid != null) "?sid=$sid" else ""
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000
            // 较短读超时：取消/对端中止时能更快从阻塞的 read 中退出并检测取消标记
            readTimeout = 1500
            requestMethod = "GET"
            if (startOffset > 0) setRequestProperty("Range", "bytes=$startOffset-")
        }
        try {
            val code = conn.responseCode
            if (code == 410) throw DownloadCancelledException()
            if (code == 416) throw RuntimeException("HTTP 416")
            if (code != 200 && code != 206) throw RuntimeException("HTTP $code")
            val offset: Long
            val total: Long
            if (code == 206) {
                val range = conn.getHeaderField("Content-Range")
                val s = parseContentRangeStart(range) ?: startOffset
                val t = parseContentRangeTotal(range) ?: (s + conn.contentLengthLong)
                if (s != startOffset) throw RuntimeException("RANGE_MISMATCH")
                offset = s
                total = t
            } else {
                offset = 0L
                total = conn.contentLengthLong.takeIf { it > 0 } ?: 0L
            }
            dest.parentFile?.mkdirs()
            if (offset == 0L && dest.exists()) dest.delete()
            var done = offset
            onProgress(done, total)
            conn.inputStream.use { inp ->
                FileOutputStream(dest, offset > 0).use { out ->
                    val buf = ByteArray(64 * 1024)
                    var timeouts = 0
                    while (true) {
                        if (shouldCancel()) throw DownloadCancelledException()
                        val n = try {
                            inp.read(buf)
                        } catch (_: java.net.SocketTimeoutException) {
                            if (shouldCancel()) throw DownloadCancelledException()
                            timeouts++
                            if (timeouts > 40) throw RuntimeException(I18n.t("连接超时"))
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
                throw RuntimeException(I18n.t("传输中断"))
            }
            return done
        } finally {
            try {
                conn.disconnect()
            } catch (_: Exception) {
            }
        }
    }

    /**
     * 加密文件下载：密文按 CIPHER_CHUNK 分块（最后一块为明文长度 + TAG），
     * 逐块 AES-256-GCM 解密后写入 dest；startOffset 必须是块边界的密文字节偏移。
     */
    private fun downloadEncrypted(
        host: String,
        port: Int,
        token: String,
        dest: File,
        sid: String?,
        startOffset: Long,
        shouldCancel: () -> Boolean,
        onProgress: (Long, Long) -> Unit,
        key: ByteArray,
        plainTotal: Long
    ): Long {
        if (shouldCancel()) throw DownloadCancelledException()
        if (startOffset % TransferCrypto.CIPHER_CHUNK != 0L) throw RuntimeException("RANGE_MISMATCH")
        val url = "http://$host:$port/api/file/$token" + if (sid != null) "?sid=$sid" else ""
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000
            readTimeout = 1500
            requestMethod = "GET"
            if (startOffset > 0) setRequestProperty("Range", "bytes=$startOffset-")
        }
        try {
            val code = conn.responseCode
            if (code == 410) throw DownloadCancelledException()
            if (code == 416) throw RuntimeException("HTTP 416")
            if (code != 200 && code != 206) throw RuntimeException("HTTP $code")
            val cipherStart: Long
            if (code == 206) {
                val range = conn.getHeaderField("Content-Range")
                val s = parseContentRangeStart(range) ?: startOffset
                if (s != startOffset) throw RuntimeException("RANGE_MISMATCH")
                cipherStart = s
            } else {
                cipherStart = 0L
            }
            if (cipherStart % TransferCrypto.CIPHER_CHUNK != 0L) throw RuntimeException("RANGE_MISMATCH")
            val plainOffset = (cipherStart / TransferCrypto.CIPHER_CHUNK) * TransferCrypto.CHUNK
            dest.parentFile?.mkdirs()
            if (plainOffset == 0L && dest.exists()) dest.delete()
            var done = plainOffset
            onProgress(done, plainTotal)
            val prefix = TransferCrypto.noncePrefix(key)
            var chunkIdx = (cipherStart / TransferCrypto.CIPHER_CHUNK).toInt()
            val buf = ByteArray(TransferCrypto.CIPHER_CHUNK)
            conn.inputStream.use { inp ->
                FileOutputStream(dest, plainOffset > 0).use { out ->
                    var timeouts = 0
                    while (done < plainTotal) {
                        if (shouldCancel()) throw DownloadCancelledException()
                        val expectedPlain = minOf(TransferCrypto.CHUNK.toLong(), plainTotal - done).toInt()
                        val needCipher = expectedPlain + TransferCrypto.TAG
                        var filled = 0
                        while (filled < needCipher) {
                            if (shouldCancel()) throw DownloadCancelledException()
                            val n = try {
                                inp.read(buf, filled, needCipher - filled)
                            } catch (_: java.net.SocketTimeoutException) {
                                if (shouldCancel()) throw DownloadCancelledException()
                                timeouts++
                                if (timeouts > 40) throw RuntimeException(I18n.t("连接超时"))
                                continue
                            }
                            if (n < 0) break
                            timeouts = 0
                            filled += n
                        }
                        if (filled < needCipher) break
                        val plain = try {
                            TransferCrypto.decryptChunk(key, prefix, chunkIdx, buf, needCipher)
                        } catch (_: Exception) {
                            throw RuntimeException("DECRYPT_FAILED")
                        }
                        if (plain.size != expectedPlain) throw RuntimeException("DECRYPT_FAILED")
                        out.write(plain)
                        done += plain.size
                        chunkIdx++
                        onProgress(done, plainTotal)
                    }
                    out.flush()
                }
            }
            if (shouldCancel()) throw DownloadCancelledException()
            if (done < plainTotal) throw RuntimeException(I18n.t("传输中断"))
            return done
        } finally {
            try {
                conn.disconnect()
            } catch (_: Exception) {
            }
        }
    }

    private fun parseContentRangeStart(v: String?): Long? {
        val m = Regex("bytes\\s+(\\d+)-(\\d+)/(\\d+|\\*)").find(v ?: return null) ?: return null
        return m.groupValues[1].toLongOrNull()
    }

    private fun parseContentRangeTotal(v: String?): Long? {
        val m = Regex("bytes\\s+(\\d+)-(\\d+)/(\\d+|\\*)").find(v ?: return null) ?: return null
        return m.groupValues[3].toLongOrNull()
    }

    /** WLAN 直连建立后向组主通告本机信息（供组主把本机加入附近设备）；返回是否送达 */
    fun announce(host: String, port: Int, info: JSONObject, timeoutMs: Int = 3000): Boolean {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL("http://$host:$port/api/announce").openConnection() as HttpURLConnection).apply {
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
            val bytes = info.toString().toByteArray(Charsets.UTF_8)
            conn.setFixedLengthStreamingMode(bytes.size)
            conn.outputStream.use { it.write(bytes) }
            conn.responseCode == 200
        } catch (_: Exception) {
            false
        } finally {
            try {
                conn?.disconnect()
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
