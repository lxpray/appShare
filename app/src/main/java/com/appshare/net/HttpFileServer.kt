package com.appshare.net

import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

data class HttpRequest(
    val method: String,
    val path: String,
    val query: String,
    val headers: Map<String, String>,
    val body: ByteArray,
    val remoteHost: String,
    /** 大文件流式上传时提供原始输入流（/api/upload），调用方需读取 bodyLength 字节 */
    val bodyStream: InputStream? = null,
    val bodyLength: Long = 0L
)

class HttpResponse(
    val code: Int = 200,
    val contentType: String = "application/json; charset=utf-8",
    val body: ByteArray = ByteArray(0),
    val file: File? = null,
    val fileLength: Long = 0,
    val extraHeaders: Map<String, String> = emptyMap(),
    /** 自定义流式响应体（大文件下载时用于上报进度、检测取消）；fileLength 仍作为 Content-Length */
    val stream: ((OutputStream) -> Unit)? = null
)

/** 极简 HTTP/1.1 文件服务，纯 JDK Socket 实现，不依赖任何三方库 */
class HttpFileServer(private val handler: (HttpRequest) -> HttpResponse) {
    private var serverSocket: ServerSocket? = null
    private val pool: ExecutorService = Executors.newCachedThreadPool()
    @Volatile
    private var running = false

    var port: Int = -1
        private set

    fun start(preferredPort: Int): Int {
        serverSocket = try {
            ServerSocket(preferredPort)
        } catch (_: Exception) {
            ServerSocket(0)
        }
        port = serverSocket?.localPort ?: -1
        running = true
        val acceptThread = Thread {
            while (running) {
                try {
                    val s = serverSocket?.accept() ?: break
                    pool.execute { handleClient(s) }
                } catch (_: Exception) {
                    if (!running) break
                }
            }
        }
        acceptThread.isDaemon = true
        acceptThread.start()
        return port
    }

    fun stop() {
        running = false
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
    }

    private fun handleClient(socket: Socket) {
        try {
            socket.soTimeout = 30000
            val input = BufferedInputStream(socket.getInputStream())
            val requestLine = readLine(input) ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return
            val method = parts[0]
            val target = parts[1]
            val headers = HashMap<String, String>()
            while (true) {
                val line = readLine(input) ?: break
                if (line.isEmpty()) break
                val idx = line.indexOf(':')
                if (idx > 0) {
                    headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
                }
            }
            val bodyLen = headers["content-length"]?.toLongOrNull() ?: 0L
            val qIdx = target.indexOf('?')
            val rawPath = if (qIdx >= 0) target.substring(0, qIdx) else target
            val query = if (qIdx >= 0) target.substring(qIdx + 1) else ""
            val path = try {
                URLDecoder.decode(rawPath, "UTF-8")
            } catch (_: Exception) {
                rawPath
            }
            // 上传接口不把内容读进内存，交由处理函数从流里直接落盘
            val streamUpload = path == "/api/upload"
            val body = if (!streamUpload && bodyLen in 1..(8L * 1024 * 1024)) readN(input, bodyLen.toInt()) else ByteArray(0)
            val req = HttpRequest(
                method, path, query, headers, body, socket.inetAddress?.hostAddress ?: "",
                bodyStream = if (streamUpload && bodyLen > 0) input else null,
                bodyLength = if (streamUpload) bodyLen else 0L
            )
            val resp = try {
                handler(req)
            } catch (_: Exception) {
                HttpResponse(code = 500, body = "{\"error\":\"internal\"}".toByteArray())
            }
            writeResponse(socket.getOutputStream(), resp, method == "HEAD")
        } catch (_: Exception) {
        } finally {
            try {
                socket.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun readLine(input: InputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val b = input.read()
            if (b < 0) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) break
            if (b != '\r'.code) sb.append(b.toChar())
            if (sb.length > 8192) break
        }
        return sb.toString()
    }

    private fun readN(input: InputStream, n: Int): ByteArray {
        val data = ByteArray(n)
        var off = 0
        while (off < n) {
            val r = input.read(data, off, n - off)
            if (r < 0) break
            off += r
        }
        return if (off == n) data else data.copyOf(off)
    }

    private fun writeResponse(out: OutputStream, resp: HttpResponse, headOnly: Boolean) {
        val code = resp.code
        val reason = when (code) {
            200 -> "OK"
            206 -> "Partial Content"
            400 -> "Bad Request"
            404 -> "Not Found"
            405 -> "Method Not Allowed"
            410 -> "Gone"
            416 -> "Range Not Satisfiable"
            500 -> "Internal Server Error"
            else -> "Error"
        }
        val len = when {
            resp.file != null -> resp.fileLength
            resp.stream != null -> resp.fileLength
            else -> resp.body.size.toLong()
        }
        val sb = StringBuilder()
        sb.append("HTTP/1.1 ").append(code).append(' ').append(reason).append("\r\n")
        sb.append("Content-Type: ").append(resp.contentType).append("\r\n")
        sb.append("Content-Length: ").append(len).append("\r\n")
        sb.append("Connection: close\r\n")
        for ((k, v) in resp.extraHeaders) sb.append(k).append(": ").append(v).append("\r\n")
        sb.append("\r\n")
        out.write(sb.toString().toByteArray(Charsets.ISO_8859_1))
        if (!headOnly) {
            if (resp.stream != null) {
                try {
                    resp.stream.invoke(out)
                } catch (_: Exception) {
                }
            } else if (resp.file != null) {
                resp.file.inputStream().use { it.copyTo(out, 64 * 1024) }
            } else {
                out.write(resp.body)
            }
        }
        out.flush()
    }
}
