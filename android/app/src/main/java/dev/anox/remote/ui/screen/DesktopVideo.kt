package dev.anox.remote.ui.screen

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import android.view.Surface
import androidx.compose.foundation.AndroidEmbeddedExternalSurface
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.anox.remote.net.AnoxClient
import dev.anox.remote.ui.theme.AnoxColor
import dev.anox.remote.ui.theme.AnoxRadius
import dev.anox.remote.ui.theme.TabularNumbers
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal fun screenBounds(view: IntSize, frame: IntSize, mode: ScreenScaleMode): Rect {
    val w = view.width.coerceAtLeast(1).toFloat()
    val h = view.height.coerceAtLeast(1).toFloat()
    if (frame.width <= 0 || frame.height <= 0 || mode == ScreenScaleMode.Full) {
        return Rect(0f, 0f, w, h)
    }
    val sx = w / frame.width
    val sy = h / frame.height
    val scale = if (mode == ScreenScaleMode.Fill) maxOf(sx, sy) else minOf(sx, sy)
    val x = (w - frame.width * scale) / 2f
    val y = (h - frame.height * scale) / 2f
    return Rect(x, y, w - x, h - y)
}

internal class StreamMeter {
    private val posted = AtomicInteger()
    var rate by mutableIntStateOf(-1)
        private set

    fun onPosted() { posted.incrementAndGet() }

    suspend fun measure(onSample: (Int) -> Unit) {
        var start = SystemClock.elapsedRealtime()
        while (true) {
            delay(1000)
            val now = SystemClock.elapsedRealtime()
            rate = (posted.getAndSet(0) * 1000f / (now - start).coerceAtLeast(1L)).roundToInt()
            start = now
            onSample(rate)
        }
    }
}

@Composable
internal fun StreamRate(meter: StreamMeter) {
    val rate = meter.rate
    val label = when {
        rate < 0 -> "Live"
        rate == 0 -> "Idle"
        else -> "$rate fps"
    }
    val tint = when {
        rate <= 0 -> AnoxColor.TextSecondary
        rate < 12 -> AnoxColor.Attention
        else -> AnoxColor.Success
    }
    val pillBg = when {
        rate <= 0 -> AnoxColor.Raised
        rate < 12 -> AnoxColor.Attention.copy(alpha = 0.14f)
        else -> AnoxColor.Success.copy(alpha = 0.14f)
    }
    Box(
        modifier = Modifier
            .height(34.dp)
            .widthIn(min = 58.dp)
            .clip(RoundedCornerShape(AnoxRadius.sm))
            .background(pillBg)
            .border(0.75.dp, AnoxColor.Hairline.copy(alpha = 0.6f), RoundedCornerShape(AnoxRadius.sm))
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.labelSmall.merge(TabularNumbers),
            color = tint,
            maxLines = 1,
        )
    }
}

@Composable
internal fun DesktopVideo(
    client: AnoxClient,
    monitor: Int,
    frameSize: IntSize,
    meter: StreamMeter,
    onResize: (IntSize) -> Unit,
    modifier: Modifier,
) {
    // The native buffer matches the JPEG. The compositor handles scaling, pan and zoom.
    key(client, monitor, frameSize, meter) {
        AndroidEmbeddedExternalSurface(
            modifier = modifier.semantics { contentDescription = "PC screen" },
            surfaceSize = frameSize,
        ) {
            onSurface { surface, _, _ ->
                withContext(Dispatchers.Default) {
                    val options = BitmapFactory.Options().apply {
                        inMutable = true
                        inPreferredConfig = Bitmap.Config.ARGB_8888
                        inScaled = false
                    }
                    // StateFlow keeps just the latest JPEG while this worker is busy.
                    client.screenFrame.collect { frame ->
                        if (frame == null || frame.monitorIndex != monitor) return@collect
                        val size = IntSize(frame.width, frame.height)
                        if (size.width <= 0 || size.height <= 0) return@collect
                        if (size != frameSize) {
                            withContext(Dispatchers.Main.immediate) { onResize(size) }
                            return@collect
                        }
                        val decoded = try {
                            BitmapFactory.decodeByteArray(frame.jpegBytes, frame.offset, frame.length, options)
                        } catch (_: IllegalArgumentException) {
                            options.inBitmap = null
                            BitmapFactory.decodeByteArray(frame.jpegBytes, frame.offset, frame.length, options)
                        } ?: return@collect
                        currentCoroutineContext().ensureActive()
                        decoded.density = Bitmap.DENSITY_NONE
                        if (surface.postFrame(decoded)) meter.onPosted()
                        options.inBitmap = decoded
                    }
                }
            }
        }
    }
}

// A software canvas copies the pixels synchronously. Only the decoder owns the bitmap.
private fun Surface.postFrame(bitmap: Bitmap): Boolean {
    if (!isValid) return false
    return try {
        val canvas = lockCanvas(null)
        try {
            canvas.drawBitmap(bitmap, 0f, 0f, null)
        } finally {
            unlockCanvasAndPost(canvas)
        }
        true
    } catch (_: IllegalStateException) {
        false // The surface was destroyed during a rotation or navigation.
    } catch (_: IllegalArgumentException) {
        false
    } catch (_: Surface.OutOfResourcesException) {
        false
    }
}
