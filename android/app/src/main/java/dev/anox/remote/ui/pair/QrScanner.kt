package dev.anox.remote.ui.pair

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.view.ViewGroup
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import dev.anox.remote.net.AnoxClient
import dev.anox.remote.ui.Tactile
import dev.anox.remote.ui.controls.AnoxButton
import dev.anox.remote.ui.theme.AnoxColor
import dev.anox.remote.ui.theme.AnoxMotion
import dev.anox.remote.ui.theme.AnoxRadius
import dev.anox.remote.ui.theme.AnoxSize
import dev.anox.remote.ui.theme.AnoxSpace
import java.util.concurrent.Executors

data class QrPairPayload(
    val host: String,
    val port: Int,
    val code: String,
    val pin: String?,
    val name: String?,
)

object AnoxPairUri {
    fun parse(raw: String): QrPairPayload? {
        val uri = runCatching { Uri.parse(raw.trim()) }.getOrNull() ?: return null
        if (uri.scheme != "anox" || uri.host != "pair") return null
        val host = uri.getQueryParameter("host")?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val code = uri.getQueryParameter("code")?.trim()?.uppercase()?.takeIf { it.length >= 6 }
            ?: return null
        val port = uri.getQueryParameter("port")?.toIntOrNull()?.takeIf { it in 1..65535 }
            ?: AnoxClient.DEFAULT_PORT
        val pin = uri.getQueryParameter("pin")?.trim()?.lowercase()?.takeIf { it.length == 64 }
        val name = uri.getQueryParameter("name")?.trim()?.takeIf { it.isNotEmpty() }
        return QrPairPayload(host = host, port = port, code = code, pin = pin, name = name)
    }
}

/**
 * Corner-bracket QR viewfinder with zero scanner chrome. Brackets converge with a spring
 * when a pairing URI locks in.
 */
@Composable
fun QrScannerView(
    haptics: Tactile,
    onScanned: (QrPairPayload) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var locked by remember { mutableStateOf(false) }

    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasPermission = granted
    }

    LaunchedEffect(Unit) {
        if (!hasPermission) launcher.launch(Manifest.permission.CAMERA)
    }

    val bracketInset by animateFloatAsState(
        targetValue = if (locked) 0.24f else 0.16f,
        animationSpec = spring(
            dampingRatio = AnoxMotion.SurfaceDamping,
            stiffness = AnoxMotion.SurfaceStiffness,
        ),
        label = "qr-brackets",
    )

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(AnoxSpace.md),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(260.dp)
                .clip(RoundedCornerShape(AnoxRadius.md))
                .background(AnoxColor.Base)
                .border(
                    width = AnoxSize.Hairline,
                    color = AnoxColor.Hairline,
                    shape = RoundedCornerShape(AnoxRadius.md),
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (hasPermission) {
                CameraPreviewWithAnalysis(
                    lifecycleOwner = lifecycleOwner,
                    onCode = { raw ->
                        if (locked) return@CameraPreviewWithAnalysis
                        val parsed = AnoxPairUri.parse(raw) ?: return@CameraPreviewWithAnalysis
                        locked = true
                        haptics.gesture()
                        onScanned(parsed)
                    },
                )
            } else {
                Text(
                    text = "Camera permission required to scan the host QR.",
                    style = MaterialTheme.typography.labelMedium,
                    color = AnoxColor.TextSecondary,
                    modifier = Modifier.padding(AnoxSpace.lg),
                )
            }

            // Corner-bracket frame — no scanner chrome or pulsing lasers.
            Canvas(modifier = Modifier.fillMaxSize()) {
                val stroke = 2.dp.toPx()
                val left = size.width * bracketInset
                val right = size.width * (1f - bracketInset)
                val top = size.height * bracketInset
                val bottom = size.height * (1f - bracketInset)
                val arm = 22.dp.toPx()
                val color = if (locked) AnoxColor.Success else AnoxColor.Accent

                val corners = listOf(
                    Offset(left, top) to Offset(1f, 1f),
                    Offset(right, top) to Offset(-1f, 1f),
                    Offset(left, bottom) to Offset(1f, -1f),
                    Offset(right, bottom) to Offset(-1f, -1f),
                )
                corners.forEach { (pt, dir) ->
                    drawLine(
                        color = color,
                        start = pt,
                        end = Offset(pt.x + arm * dir.x, pt.y),
                        strokeWidth = stroke,
                        cap = StrokeCap.Round,
                    )
                    drawLine(
                        color = color,
                        start = pt,
                        end = Offset(pt.x, pt.y + arm * dir.y),
                        strokeWidth = stroke,
                        cap = StrokeCap.Round,
                    )
                }
            }
        }

        AnoxButton(
            label = "BACK",
            onClick = onCancel,
            haptics = haptics,
            primary = false,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun CameraPreviewWithAnalysis(
    lifecycleOwner: androidx.lifecycle.LifecycleOwner,
    onCode: (String) -> Unit,
) {
    val context = LocalContext.current
    val executor = remember { Executors.newSingleThreadExecutor() }
    val reader = remember {
        MultiFormatReader().apply {
            setHints(
                mapOf(
                    DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
                    DecodeHintType.ALSO_INVERTED to true,
                ),
            )
        }
    }

    val previewView = remember {
        PreviewView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    DisposableEffect(lifecycleOwner) {
        val future = ProcessCameraProvider.getInstance(context)
        var disposed = false
        val listener = Runnable {
            if (disposed) return@Runnable
            val provider = runCatching { future.get() }.getOrNull() ?: return@Runnable
            if (disposed) return@Runnable
            val preview = Preview.Builder().build().also {
                it.surfaceProvider = previewView.surfaceProvider
            }
            val analysis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
                .also { imageAnalysis ->
                    imageAnalysis.setAnalyzer(executor) { image ->
                        if (!disposed) {
                            decodeQr(reader, image)?.let { raw ->
                                previewView.post {
                                    if (!disposed) onCode(raw)
                                }
                            }
                        } else {
                            image.close()
                        }
                    }
                }
            runCatching {
                provider.unbindAll()
                provider.bindToLifecycle(
                    lifecycleOwner,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    analysis,
                )
            }
        }
        future.addListener(listener, ContextCompat.getMainExecutor(context))

        onDispose {
            disposed = true
            if (future.isDone) {
                runCatching { future.get().unbindAll() }
            }
            executor.shutdown()
        }
    }

    AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
}

private fun decodeQr(reader: MultiFormatReader, image: ImageProxy): String? {
    try {
        val plane = image.planes.firstOrNull() ?: return null
        val buffer = plane.buffer
        val data = ByteArray(buffer.remaining())
        buffer.get(data)
        val source = PlanarYUVLuminanceSource(
            data,
            plane.rowStride,
            image.height,
            0,
            0,
            image.width,
            image.height,
            false,
        )
        val bitmap = BinaryBitmap(HybridBinarizer(source))
        return runCatching { reader.decodeWithState(bitmap).text }.getOrNull()
    } finally {
        reader.reset()
        image.close()
    }
}
