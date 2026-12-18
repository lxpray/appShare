package com.appshare.ui


import com.appshare.I18n
import android.content.Context
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import com.appshare.util.QrCodec
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** 全屏扫码弹层：CameraX 预览 + ZXing 解码 QR 码；onDecoded 返回 true 表示已处理并结束扫码，false 则继续扫描 */
@Composable
fun QrScannerDialog(onDismiss: () -> Unit, onDecoded: (String) -> Boolean) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val handled = remember { AtomicBoolean(false) }
    val previewView = remember {
        PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }
    }
    DisposableEffect(lifecycleOwner) {
        val analysisExecutor = Executors.newSingleThreadExecutor()
        val mainExecutor = ContextCompat.getMainExecutor(context)
        var provider: ProcessCameraProvider? = null
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            try {
                val p = future.get()
                provider = p
                val preview = Preview.Builder().build().also {
                    it.setSurfaceProvider(previewView.surfaceProvider)
                }
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
                    .build()
                analysis.setAnalyzer(analysisExecutor) { image ->
                    try {
                        if (!handled.get()) {
                            val text = decodeImage(image)
                            if (text != null && handled.compareAndSet(false, true)) {
                                mainExecutor.execute {
                                    val accepted = try {
                                        onDecoded(text)
                                    } catch (_: Exception) {
                                        false
                                    }
                                    if (!accepted) handled.set(false)
                                }
                            }
                        }
                    } catch (_: Exception) {
                    } finally {
                        try {
                            image.close()
                        } catch (_: Exception) {
                        }
                    }
                }
                p.unbindAll()
                p.bindToLifecycle(
                    lifecycleOwner,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    analysis
                )
            } catch (_: Exception) {
            }
        }, mainExecutor)
        onDispose {
            handled.set(true)
            try {
                provider?.unbindAll()
            } catch (_: Exception) {
            }
            analysisExecutor.shutdown()
        }
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
            Column(
                Modifier.fillMaxSize().padding(top = 42.dp, bottom = 36.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.45f))
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = I18n.t("关闭"), tint = Color.White)
                    }
                    Text(
                        I18n.t("扫描对方二维码"),
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                        textAlign = TextAlign.Center
                    )
                    // 占位保持标题居中
                    Box(Modifier.size(40.dp))
                }
                Box(
                    Modifier
                        .size(230.dp)
                        .border(2.dp, Color.White, RoundedCornerShape(24.dp))
                )
                Text(
                    I18n.t("在对方的 appShare「共享」页点「我的二维码」\n将二维码放入框内即可自动添加设备"),
                    color = Color.White.copy(alpha = 0.88f),
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 24.dp)
                )
            }
        }
    }
}

private fun decodeImage(image: androidx.camera.core.ImageProxy): String? {
    val plane = image.planes.firstOrNull() ?: return null
    val buffer = plane.buffer
    val w = image.width
    val h = image.height
    if (w <= 0 || h <= 0) return null
    buffer.rewind()
    val rowStride = plane.rowStride
    val data = if (rowStride == w) {
        val bytes = ByteArray(minOf(buffer.remaining(), w * h))
        buffer.get(bytes, 0, bytes.size)
        bytes
    } else {
        val bytes = ByteArray(w * h)
        val limit = buffer.limit()
        var copied = 0
        for (row in 0 until h) {
            val start = row * rowStride
            if (start >= limit) break
            val len = minOf(w, limit - start)
            buffer.position(start)
            buffer.get(bytes, row * w, len)
            copied = (row + 1) * w
        }
        if (copied < w * h) bytes.copyOf(copied)
        else bytes
    }
    if (data.size < w * h) return null
    return QrCodec.decodeLuminance(data, w, h)
}
