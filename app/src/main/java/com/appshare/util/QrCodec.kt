package com.appshare.util

import android.graphics.Bitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder

/** 扫码得到的设备连接信息 */
data class QrPeer(val host: String, val port: Int, val id: String? = null, val name: String? = null)

object QrCodec {
    /** 生成本机连接二维码内容：appshare://connect?host=..&port=..&id=..&name=.. */
    fun connectUri(host: String, port: Int, id: String, name: String): String {
        val n = try {
            URLEncoder.encode(name, "UTF-8")
        } catch (_: Exception) {
            name
        }
        return "appshare://connect?host=$host&port=$port&id=$id&name=$n"
    }

    /** 解析二维码文本；兼容 appshare:// 链接、http://ip:port 以及纯 ip:port */
    fun parse(raw: String): QrPeer? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        // 纯 ip:port
        Regex("^(\\d{1,3}(?:\\.\\d{1,3}){3}):(\\d{1,5})$").matchEntire(text)?.let { m ->
            val port = m.groupValues[2].toIntOrNull() ?: return null
            if (port !in 1..65535) return null
            return QrPeer(m.groupValues[1], port)
        }
        val uri = try {
            URI(text)
        } catch (_: Exception) {
            return null
        }
        val scheme = uri.scheme?.lowercase()
        // appshare://host:port 或 http://host:port
        if ((scheme == "appshare" || scheme == "http" || scheme == "https") &&
            !uri.host.isNullOrBlank() && uri.host != "connect"
        ) {
            val port = if (uri.port > 0) uri.port else 47891
            return QrPeer(uri.host, port)
        }
        if (scheme == "appshare") {
            // appshare://connect?host=...&port=...&id=...&name=...
            val query = uri.rawQuery ?: uri.schemeSpecificPart.substringAfter('?', "")
            val map = HashMap<String, String>()
            query.split('&').forEach { kv ->
                val i = kv.indexOf('=')
                if (i > 0) {
                    val k = kv.substring(0, i)
                    val v = try {
                        URLDecoder.decode(kv.substring(i + 1), "UTF-8")
                    } catch (_: Exception) {
                        kv.substring(i + 1)
                    }
                    map[k] = v
                }
            }
            val host = map["host"]?.takeIf { it.isNotBlank() } ?: return null
            val port = map["port"]?.toIntOrNull() ?: 47891
            if (port !in 1..65535) return null
            return QrPeer(host, port, map["id"], map["name"])
        }
        return null
    }

    /** 生成二维码位图；白底黑码保证暗色主题下也能被识别 */
    fun encode(text: String, size: Int = 720): ImageBitmap? {
        return try {
            val hints = mapOf(
                EncodeHintType.MARGIN to 1,
                EncodeHintType.CHARACTER_SET to "UTF-8",
                EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M
            )
            val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, hints)
            val w = matrix.width
            val h = matrix.height
            val pixels = IntArray(w * h)
            val black = 0xFF000000.toInt()
            val white = 0xFFFFFFFF.toInt()
            for (y in 0 until h) {
                val off = y * w
                for (x in 0 until w) {
                    pixels[off + x] = if (matrix.get(x, y)) black else white
                }
            }
            Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888).asImageBitmap()
        } catch (_: Exception) {
            null
        }
    }

    /** 从相机 Y 平面亮度数据解码二维码（失败返回 null） */
    fun decodeLuminance(data: ByteArray, width: Int, height: Int): String? {
        if (width <= 0 || height <= 0 || data.size < width * height) return null
        return try {
            val source = PlanarYUVLuminanceSource(data, width, height, 0, 0, width, height, false)
            val bitmap = BinaryBitmap(HybridBinarizer(source))
            val hints = mapOf(
                DecodeHintType.TRY_HARDER to true,
                DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE)
            )
            val reader = MultiFormatReader()
            reader.setHints(hints)
            try {
                reader.decodeWithState(bitmap)?.text
            } finally {
                reader.reset()
            }
        } catch (_: Exception) {
            null
        }
    }
}
