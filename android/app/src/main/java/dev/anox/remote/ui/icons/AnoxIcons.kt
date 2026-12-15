package dev.anox.remote.ui.icons

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Refined geometric 1.5–1.6 dp stroke icons with optical spacing, rounded caps/joins,
 * and consistent silhouettes across every navigation item and status chip.
 */
@Composable
fun TouchpadSurfaceIcon(tint: Color, modifier: Modifier = Modifier, size: Dp = 17.dp) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = 1.55.dp.toPx()
        val pad = stroke * 0.9f
        drawRoundRect(
            color = tint,
            topLeft = Offset(pad, pad * 1.2f),
            size = Size(w - pad * 2, h - pad * 2.4f),
            cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
            style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        // Subtle tactile touch arc in upper track area
        drawArc(
            color = tint.copy(alpha = 0.85f),
            startAngle = -140f,
            sweepAngle = 100f,
            useCenter = false,
            topLeft = Offset(w * 0.30f, h * 0.28f),
            size = Size(w * 0.40f, h * 0.34f),
            style = Stroke(width = stroke * 0.85f, cap = StrokeCap.Round),
        )
        val divY = h * 0.70f
        drawLine(
            color = tint,
            start = Offset(pad + stroke * 0.5f, divY),
            end = Offset(w - pad - stroke * 0.5f, divY),
            strokeWidth = stroke * 0.8f,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.5f, divY),
            end = Offset(w * 0.5f, h - pad * 1.2f),
            strokeWidth = stroke * 0.8f,
            cap = StrokeCap.Round,
        )
    }
}

@Composable
fun KeysSurfaceIcon(tint: Color, modifier: Modifier = Modifier, size: Dp = 17.dp) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = 1.55.dp.toPx()
        val pad = stroke * 0.9f
        drawRoundRect(
            color = tint,
            topLeft = Offset(pad, h * 0.18f),
            size = Size(w - pad * 2, h * 0.64f),
            cornerRadius = CornerRadius(2.8.dp.toPx(), 2.8.dp.toPx()),
            style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        // Two subtle keycap rows
        val r1y = h * 0.36f
        val r2y = h * 0.50f
        for (i in 0..2) {
            val x = w * (0.28f + i * 0.22f)
            drawLine(tint, Offset(x - w * 0.04f, r1y), Offset(x + w * 0.04f, r1y), stroke * 0.9f, StrokeCap.Round)
        }
        drawLine(tint, Offset(w * 0.26f, r2y), Offset(w * 0.36f, r2y), stroke * 0.9f, StrokeCap.Round)
        drawLine(tint, Offset(w * 0.46f, r2y), Offset(w * 0.56f, r2y), stroke * 0.9f, StrokeCap.Round)
        drawLine(tint, Offset(w * 0.66f, r2y), Offset(w * 0.74f, r2y), stroke * 0.9f, StrokeCap.Round)
        // Spacebar
        drawLine(
            color = tint,
            start = Offset(w * 0.30f, h * 0.66f),
            end = Offset(w * 0.70f, h * 0.66f),
            strokeWidth = stroke * 0.95f,
            cap = StrokeCap.Round,
        )
    }
}

@Composable
fun MediaSurfaceIcon(tint: Color, modifier: Modifier = Modifier, size: Dp = 17.dp) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = 1.65.dp.toPx()
        val xs = floatArrayOf(0.20f, 0.40f, 0.60f, 0.80f)
        val topY = floatArrayOf(0.42f, 0.20f, 0.30f, 0.46f)
        val botY = floatArrayOf(0.76f, 0.82f, 0.76f, 0.70f)
        for (i in xs.indices) {
            val x = w * xs[i]
            drawLine(
                color = tint,
                start = Offset(x, h * topY[i]),
                end = Offset(x, h * botY[i]),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
        }
    }
}

@Composable
fun WebSurfaceIcon(tint: Color, modifier: Modifier = Modifier, size: Dp = 17.dp) {
    Canvas(modifier = modifier.size(size)) {
        val stroke = 1.55.dp.toPx()
        val r = (this.size.minDimension / 2f) - stroke
        val c = center
        drawCircle(
            color = tint,
            radius = r,
            center = c,
            style = Stroke(width = stroke),
        )
        drawLine(
            color = tint,
            start = Offset(c.x - r, c.y),
            end = Offset(c.x + r, c.y),
            strokeWidth = stroke * 0.8f,
            cap = StrokeCap.Round,
        )
        drawOval(
            color = tint,
            topLeft = Offset(c.x - r * 0.44f, c.y - r),
            size = Size(r * 0.88f, r * 2f),
            style = Stroke(width = stroke * 0.8f),
        )
    }
}

@Composable
fun AppsSurfaceIcon(tint: Color, modifier: Modifier = Modifier, size: Dp = 17.dp) {
    Canvas(modifier = modifier.size(size)) {
        val stroke = 1.5.dp.toPx()
        val pad = stroke * 1.1f
        val gap = this.size.width * 0.14f
        val cell = (this.size.width - pad * 2 - gap) / 2f
        val corner = CornerRadius(2.2.dp.toPx(), 2.2.dp.toPx())
        for (row in 0..1) {
            for (col in 0..1) {
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(pad + col * (cell + gap), pad + row * (cell + gap)),
                    size = Size(cell, cell),
                    cornerRadius = corner,
                    style = Stroke(width = stroke, join = StrokeJoin.Round),
                )
            }
        }
    }
}

@Composable
fun ClipSurfaceIcon(tint: Color, modifier: Modifier = Modifier, size: Dp = 17.dp) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = 1.55.dp.toPx()
        val pad = stroke * 1.15f
        drawRoundRect(
            color = tint,
            topLeft = Offset(pad * 1.4f, h * 0.22f),
            size = Size(w - pad * 2.8f, h * 0.68f),
            cornerRadius = CornerRadius(2.5.dp.toPx(), 2.5.dp.toPx()),
            style = Stroke(width = stroke, join = StrokeJoin.Round),
        )
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.34f, h * 0.10f),
            size = Size(w * 0.32f, h * 0.18f),
            cornerRadius = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx()),
            style = Stroke(width = stroke * 0.9f),
        )
        drawLine(tint, Offset(w * 0.34f, h * 0.50f), Offset(w * 0.66f, h * 0.50f), stroke * 0.8f, StrokeCap.Round)
        drawLine(tint, Offset(w * 0.34f, h * 0.66f), Offset(w * 0.56f, h * 0.66f), stroke * 0.8f, StrokeCap.Round)
    }
}

@Composable
fun DeckSurfaceIcon(tint: Color, modifier: Modifier = Modifier, size: Dp = 17.dp) {
    Canvas(modifier = modifier.size(size)) {
        val stroke = 1.45.dp.toPx()
        val w = this.size.width
        val h = this.size.height
        val padX = stroke * 1.1f
        val padY = h * 0.21f
        val gap = w * 0.12f
        val cellW = (w - padX * 2 - gap * 2) / 3f
        val cellH = (h - padY * 2 - gap) / 2f
        val cr = CornerRadius(1.6.dp.toPx(), 1.6.dp.toPx())
        for (r in 0..1) {
            for (c in 0..2) {
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(padX + c * (cellW + gap), padY + r * (cellH + gap)),
                    size = Size(cellW, cellH),
                    cornerRadius = cr,
                    style = Stroke(width = stroke, join = StrokeJoin.Round),
                )
            }
        }
    }
}

@Composable
fun PcSurfaceIcon(tint: Color, modifier: Modifier = Modifier, size: Dp = 17.dp) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = 1.55.dp.toPx()
        val pad = stroke * 0.9f
        drawRoundRect(
            color = tint,
            topLeft = Offset(pad, h * 0.16f),
            size = Size(w - pad * 2, h * 0.54f),
            cornerRadius = CornerRadius(2.5.dp.toPx(), 2.5.dp.toPx()),
            style = Stroke(width = stroke, join = StrokeJoin.Round),
        )
        drawLine(tint, Offset(w * 0.5f, h * 0.70f), Offset(w * 0.5f, h * 0.86f), stroke, StrokeCap.Round)
        drawLine(tint, Offset(w * 0.30f, h * 0.86f), Offset(w * 0.70f, h * 0.86f), stroke, StrokeCap.Round)
    }
}

@Composable
fun GamepadSurfaceIcon(tint: Color, modifier: Modifier = Modifier, size: Dp = 17.dp) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = 1.55.dp.toPx()
        val pad = stroke * 0.8f
        drawRoundRect(
            color = tint,
            topLeft = Offset(pad, h * 0.24f),
            size = Size(w - pad * 2, h * 0.52f),
            cornerRadius = CornerRadius(4.5.dp.toPx(), 4.5.dp.toPx()),
            style = Stroke(width = stroke, join = StrokeJoin.Round),
        )
        // D-pad cross on left
        drawLine(tint, Offset(w * 0.26f, h * 0.50f), Offset(w * 0.42f, h * 0.50f), stroke * 0.85f, StrokeCap.Round)
        drawLine(tint, Offset(w * 0.34f, h * 0.41f), Offset(w * 0.34f, h * 0.59f), stroke * 0.85f, StrokeCap.Round)
        // Face dots on right
        drawCircle(tint, radius = stroke * 0.65f, center = Offset(w * 0.67f, h * 0.43f))
        drawCircle(tint, radius = stroke * 0.65f, center = Offset(w * 0.67f, h * 0.57f))
    }
}

@Composable
fun ScreenSurfaceIcon(tint: Color, modifier: Modifier = Modifier, size: Dp = 17.dp) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = 1.55.dp.toPx()
        val pad = stroke * 0.9f
        drawRoundRect(
            color = tint,
            topLeft = Offset(pad, h * 0.18f),
            size = Size(w - pad * 2, h * 0.64f),
            cornerRadius = CornerRadius(2.8.dp.toPx(), 2.8.dp.toPx()),
            style = Stroke(width = stroke, join = StrokeJoin.Round),
        )
        // Play/stream triangle inside screen
        val path = Path().apply {
            moveTo(w * 0.42f, h * 0.37f)
            lineTo(w * 0.64f, h * 0.50f)
            lineTo(w * 0.42f, h * 0.63f)
            close()
        }
        drawPath(path, color = tint, style = Stroke(width = stroke * 0.85f, join = StrokeJoin.Round))
    }
}

@Composable
fun PlayIcon(tint: Color, modifier: Modifier = Modifier, size: Dp = 18.dp) {
    Canvas(modifier = modifier.size(size)) {
        val stroke = 1.6.dp.toPx()
        val path = Path().apply {
            moveTo(this@Canvas.size.width * 0.32f, this@Canvas.size.height * 0.22f)
            lineTo(this@Canvas.size.width * 0.78f, this@Canvas.size.height * 0.50f)
            lineTo(this@Canvas.size.width * 0.32f, this@Canvas.size.height * 0.78f)
            close()
        }
        drawPath(
            path = path,
            color = tint,
            style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

@Composable
fun PauseIcon(tint: Color, modifier: Modifier = Modifier, size: Dp = 18.dp) {
    Canvas(modifier = modifier.size(size)) {
        val stroke = 2.dp.toPx()
        val x1 = this.size.width * 0.34f
        val x2 = this.size.width * 0.66f
        val top = this.size.height * 0.24f
        val bot = this.size.height * 0.76f
        drawLine(tint, Offset(x1, top), Offset(x1, bot), strokeWidth = stroke, cap = StrokeCap.Round)
        drawLine(tint, Offset(x2, top), Offset(x2, bot), strokeWidth = stroke, cap = StrokeCap.Round)
    }
}

@Composable
fun PrevIcon(tint: Color, modifier: Modifier = Modifier, size: Dp = 18.dp) {
    Canvas(modifier = modifier.size(size)) {
        val stroke = 1.55.dp.toPx()
        val w = this.size.width
        val h = this.size.height
        drawLine(tint, Offset(w * 0.26f, h * 0.26f), Offset(w * 0.26f, h * 0.74f), strokeWidth = stroke, cap = StrokeCap.Round)
        val path = Path().apply {
            moveTo(w * 0.74f, h * 0.24f)
            lineTo(w * 0.38f, h * 0.50f)
            lineTo(w * 0.74f, h * 0.76f)
            close()
        }
        drawPath(path, tint, style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun NextIcon(tint: Color, modifier: Modifier = Modifier, size: Dp = 18.dp) {
    Canvas(modifier = modifier.size(size)) {
        val stroke = 1.55.dp.toPx()
        val w = this.size.width
        val h = this.size.height
        drawLine(tint, Offset(w * 0.74f, h * 0.26f), Offset(w * 0.74f, h * 0.74f), strokeWidth = stroke, cap = StrokeCap.Round)
        val path = Path().apply {
            moveTo(w * 0.26f, h * 0.24f)
            lineTo(w * 0.62f, h * 0.50f)
            lineTo(w * 0.26f, h * 0.76f)
            close()
        }
        drawPath(path, tint, style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun StopIcon(tint: Color, modifier: Modifier = Modifier, size: Dp = 18.dp) {
    Canvas(modifier = modifier.size(size)) {
        val stroke = 1.6.dp.toPx()
        val pad = this.size.width * 0.26f
        drawRoundRect(
            color = tint,
            topLeft = Offset(pad, pad),
            size = Size(this.size.width - pad * 2, this.size.height - pad * 2),
            cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
            style = Stroke(width = stroke, join = StrokeJoin.Round),
        )
    }
}

@Composable
fun BluetoothIcon(tint: Color, modifier: Modifier = Modifier, size: Dp = 14.dp) {
    Canvas(modifier = modifier.size(size)) {
        val stroke = 1.4.dp.toPx()
        val w = this.size.width
        val h = this.size.height
        val path = Path().apply {
            moveTo(w * 0.26f, h * 0.30f)
            lineTo(w * 0.74f, h * 0.70f)
            lineTo(w * 0.50f, h * 0.88f)
            lineTo(w * 0.50f, h * 0.12f)
            lineTo(w * 0.74f, h * 0.30f)
            lineTo(w * 0.26f, h * 0.70f)
        }
        drawPath(path, tint, style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun WifiIcon(tint: Color, modifier: Modifier = Modifier, size: Dp = 14.dp) {
    Canvas(modifier = modifier.size(size)) {
        val stroke = 1.4.dp.toPx()
        val w = this.size.width
        val h = this.size.height
        drawCircle(tint, radius = stroke * 0.75f, center = Offset(w * 0.5f, h * 0.78f))
        drawArc(
            color = tint,
            startAngle = -135f,
            sweepAngle = 90f,
            useCenter = false,
            topLeft = Offset(w * 0.26f, h * 0.42f),
            size = Size(w * 0.48f, h * 0.48f),
            style = Stroke(width = stroke, cap = StrokeCap.Round),
        )
        drawArc(
            color = tint,
            startAngle = -135f,
            sweepAngle = 90f,
            useCenter = false,
            topLeft = Offset(w * 0.10f, h * 0.20f),
            size = Size(w * 0.80f, h * 0.80f),
            style = Stroke(width = stroke, cap = StrokeCap.Round),
        )
    }
}

/** Signature 3x3 mesh-dot icon for Tailscale overlay connections. */
@Composable
fun TailscaleIcon(tint: Color, modifier: Modifier = Modifier, size: Dp = 14.dp) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val r = (w * 0.085f).coerceAtLeast(1.1.dp.toPx())
        val positions = floatArrayOf(0.22f, 0.50f, 0.78f)
        for (row in 0..2) {
            for (col in 0..2) {
                val active = row == 1 || (row == 2 && col == 1)
                drawCircle(
                    color = if (active) tint else tint.copy(alpha = 0.30f),
                    radius = r,
                    center = Offset(w * positions[col], h * positions[row]),
                )
            }
        }
    }
}

/** Crisp wired Ethernet/LAN port badge icon. */
@Composable
fun LanIcon(tint: Color, modifier: Modifier = Modifier, size: Dp = 14.dp) {
    Canvas(modifier = modifier.size(size)) {
        val stroke = 1.4.dp.toPx()
        val w = this.size.width
        val h = this.size.height
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.14f, h * 0.20f),
            size = Size(w * 0.72f, h * 0.60f),
            cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
            style = Stroke(width = stroke, join = StrokeJoin.Round),
        )
        drawLine(tint, Offset(w * 0.36f, h * 0.68f), Offset(w * 0.36f, h * 0.50f), stroke * 0.8f, StrokeCap.Round)
        drawLine(tint, Offset(w * 0.50f, h * 0.68f), Offset(w * 0.50f, h * 0.50f), stroke * 0.8f, StrokeCap.Round)
        drawLine(tint, Offset(w * 0.64f, h * 0.68f), Offset(w * 0.64f, h * 0.50f), stroke * 0.8f, StrokeCap.Round)
    }
}

@Composable
fun QrIcon(tint: Color, modifier: Modifier = Modifier, size: Dp = 15.dp) {
    Canvas(modifier = modifier.size(size)) {
        val stroke = 1.45.dp.toPx()
        val w = this.size.width
        val h = this.size.height
        val box = w * 0.30f
        val p = w * 0.14f
        val cr = CornerRadius(1.2.dp.toPx(), 1.2.dp.toPx())
        drawRoundRect(tint, Offset(p, p), Size(box, box), cr, Stroke(width = stroke))
        drawRoundRect(tint, Offset(w - p - box, p), Size(box, box), cr, Stroke(width = stroke))
        drawRoundRect(tint, Offset(p, h - p - box), Size(box, box), cr, Stroke(width = stroke))
        drawLine(tint, Offset(w * 0.58f, h * 0.58f), Offset(w * 0.86f, h * 0.58f), stroke, StrokeCap.Round)
        drawLine(tint, Offset(w * 0.58f, h * 0.58f), Offset(w * 0.58f, h * 0.86f), stroke, StrokeCap.Round)
        drawCircle(tint, radius = stroke * 0.85f, center = Offset(w * 0.82f, h * 0.82f))
    }
}

@Composable
fun SearchIcon(tint: Color, modifier: Modifier = Modifier, size: Dp = 16.dp) {
    Canvas(modifier = modifier.size(size)) {
        val stroke = 1.55.dp.toPx()
        val r = this.size.minDimension * 0.28f
        val c = Offset(this.size.width * 0.42f, this.size.height * 0.42f)
        drawCircle(tint, radius = r, center = c, style = Stroke(width = stroke))
        drawLine(
            color = tint,
            start = Offset(c.x + r * 0.72f, c.y + r * 0.72f),
            end = Offset(this.size.width * 0.84f, this.size.height * 0.84f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
    }
}

@Composable
fun ClearIcon(tint: Color, modifier: Modifier = Modifier, size: Dp = 14.dp) {
    Canvas(modifier = modifier.size(size)) {
        val stroke = 1.55.dp.toPx()
        val p = this.size.width * 0.25f
        val e = this.size.width * 0.75f
        drawLine(tint, Offset(p, p), Offset(e, e), strokeWidth = stroke, cap = StrokeCap.Round)
        drawLine(tint, Offset(e, p), Offset(p, e), strokeWidth = stroke, cap = StrokeCap.Round)
    }
}

@Composable
fun SlidersIcon(tint: Color, modifier: Modifier = Modifier, size: Dp = 14.dp) {
    Canvas(modifier = modifier.size(size)) {
        val stroke = 1.4.dp.toPx()
        val w = this.size.width
        val h = this.size.height
        val y1 = h * 0.32f
        val y2 = h * 0.68f
        drawLine(tint, Offset(w * 0.14f, y1), Offset(w * 0.86f, y1), strokeWidth = stroke, cap = StrokeCap.Round)
        drawLine(tint, Offset(w * 0.14f, y2), Offset(w * 0.86f, y2), strokeWidth = stroke, cap = StrokeCap.Round)
        drawCircle(tint, radius = 2.dp.toPx(), center = Offset(w * 0.36f, y1))
        drawCircle(tint, radius = 2.dp.toPx(), center = Offset(w * 0.64f, y2))
    }
}

@Composable
fun BackArrowIcon(tint: Color, modifier: Modifier = Modifier, size: Dp = 14.dp) {
    Canvas(modifier = modifier.size(size)) {
        val stroke = 1.6.dp.toPx()
        val w = this.size.width
        val h = this.size.height
        val path = Path().apply {
            moveTo(w * 0.56f, h * 0.22f)
            lineTo(w * 0.24f, h * 0.50f)
            lineTo(w * 0.56f, h * 0.78f)
        }
        drawPath(path, tint, style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawLine(tint, Offset(w * 0.28f, h * 0.50f), Offset(w * 0.84f, h * 0.50f), stroke, StrokeCap.Round)
    }
}

@Composable
fun ChevronRightIcon(tint: Color, modifier: Modifier = Modifier, size: Dp = 14.dp) {
    Canvas(modifier = modifier.size(size)) {
        val stroke = 1.55.dp.toPx()
        val w = this.size.width
        val h = this.size.height
        val path = Path().apply {
            moveTo(w * 0.36f, h * 0.22f)
            lineTo(w * 0.68f, h * 0.50f)
            lineTo(w * 0.36f, h * 0.78f)
        }
        drawPath(path, tint, style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** Classic four-pane Windows logo for the Super/Win keycap. */
@Composable
fun WindowsLogoIcon(tint: Color, modifier: Modifier = Modifier, size: Dp = 15.dp) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val pad = w * 0.14f
        val gap = w * 0.10f
        val cellW = (w - pad * 2f - gap) / 2f
        val cellH = (h - pad * 2f - gap) / 2f
        val r = CornerRadius(1.dp.toPx(), 1.dp.toPx())
        for (row in 0..1) {
            for (col in 0..1) {
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(pad + col * (cellW + gap), pad + row * (cellH + gap)),
                    size = Size(cellW, cellH),
                    cornerRadius = r,
                )
            }
        }
    }
}

@Composable
fun WebBackIcon(tint: Color, modifier: Modifier = Modifier, size: Dp = 16.dp) {
    Canvas(modifier = modifier.size(size)) {
        val stroke = 1.6.dp.toPx()
        val w = this.size.width
        val h = this.size.height
        val path = Path().apply {
            moveTo(w * 0.48f, h * 0.24f)
            lineTo(w * 0.22f, h * 0.50f)
            lineTo(w * 0.48f, h * 0.76f)
        }
        drawPath(path, tint, style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawLine(tint, Offset(w * 0.24f, h * 0.50f), Offset(w * 0.78f, h * 0.50f), stroke, StrokeCap.Round)
    }
}

@Composable
fun WebForwardIcon(tint: Color, modifier: Modifier = Modifier, size: Dp = 16.dp) {
    Canvas(modifier = modifier.size(size)) {
        val stroke = 1.6.dp.toPx()
        val w = this.size.width
        val h = this.size.height
        val path = Path().apply {
            moveTo(w * 0.52f, h * 0.24f)
            lineTo(w * 0.78f, h * 0.50f)
            lineTo(w * 0.52f, h * 0.76f)
        }
        drawPath(path, tint, style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawLine(tint, Offset(w * 0.22f, h * 0.50f), Offset(w * 0.76f, h * 0.50f), stroke, StrokeCap.Round)
    }
}

@Composable
fun WebReloadIcon(tint: Color, modifier: Modifier = Modifier, size: Dp = 16.dp) {
    Canvas(modifier = modifier.size(size)) {
        val stroke = 1.55.dp.toPx()
        val w = this.size.width
        val h = this.size.height
        val cx = w * 0.5f
        val cy = h * 0.5f
        val r = w * 0.30f
        // Clockwise 290° arc starting at 25° (4 o'clock) and ending cleanly at -45° (1:30 top-right).
        drawArc(
            color = tint,
            startAngle = 25f,
            sweepAngle = 290f,
            useCenter = false,
            topLeft = Offset(cx - r, cy - r),
            size = Size(r * 2f, r * 2f),
            style = Stroke(width = stroke, cap = StrokeCap.Round),
        )
        // Exact arc head at -45° (315°) where clockwise tangent points down-right (+cos 45°, +sin 45°).
        val headX = cx + r * 0.7071f
        val headY = cy - r * 0.7071f
        val path = Path().apply {
            moveTo(headX - w * 0.03f, headY - h * 0.16f)
            lineTo(headX, headY)
            lineTo(headX - w * 0.16f, headY + h * 0.03f)
        }
        drawPath(path, tint, style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun WebHomeIcon(tint: Color, modifier: Modifier = Modifier, size: Dp = 16.dp) {
    Canvas(modifier = modifier.size(size)) {
        val stroke = 1.55.dp.toPx()
        val w = this.size.width
        val h = this.size.height
        val roof = Path().apply {
            moveTo(w * 0.16f, h * 0.48f)
            lineTo(w * 0.50f, h * 0.18f)
            lineTo(w * 0.84f, h * 0.48f)
        }
        drawPath(roof, tint, style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
        val body = Path().apply {
            moveTo(w * 0.26f, h * 0.42f)
            lineTo(w * 0.26f, h * 0.80f)
            lineTo(w * 0.74f, h * 0.80f)
            lineTo(w * 0.74f, h * 0.42f)
        }
        drawPath(body, tint, style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun WebNewTabIcon(tint: Color, modifier: Modifier = Modifier, size: Dp = 16.dp) {
    Canvas(modifier = modifier.size(size)) {
        val stroke = 1.55.dp.toPx()
        val w = this.size.width
        val h = this.size.height
        val pad = w * 0.18f
        drawRoundRect(
            color = tint,
            topLeft = Offset(pad, pad),
            size = Size(w - pad * 2f, h - pad * 2f),
            cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
            style = Stroke(width = stroke, join = StrokeJoin.Round),
        )
        drawLine(tint, Offset(w * 0.50f, h * 0.34f), Offset(w * 0.50f, h * 0.66f), stroke, StrokeCap.Round)
        drawLine(tint, Offset(w * 0.34f, h * 0.50f), Offset(w * 0.66f, h * 0.50f), stroke, StrokeCap.Round)
    }
}

@Composable
fun WebCloseTabIcon(tint: Color, modifier: Modifier = Modifier, size: Dp = 16.dp) {
    Canvas(modifier = modifier.size(size)) {
        val stroke = 1.6.dp.toPx()
        val w = this.size.width
        val h = this.size.height
        drawLine(tint, Offset(w * 0.26f, h * 0.26f), Offset(w * 0.74f, h * 0.74f), stroke, StrokeCap.Round)
        drawLine(tint, Offset(w * 0.74f, h * 0.26f), Offset(w * 0.26f, h * 0.74f), stroke, StrokeCap.Round)
    }
}

@Composable
fun ZoomOutIcon(tint: Color, modifier: Modifier = Modifier, size: Dp = 16.dp) {
    Canvas(modifier = modifier.size(size)) {
        val stroke = 1.55.dp.toPx()
        val r = this.size.minDimension * 0.27f
        val c = Offset(this.size.width * 0.42f, this.size.height * 0.42f)
        drawCircle(tint, radius = r, center = c, style = Stroke(width = stroke))
        drawLine(tint, Offset(c.x - r * 0.48f, c.y), Offset(c.x + r * 0.48f, c.y), stroke, StrokeCap.Round)
        drawLine(tint, Offset(c.x + r * 0.72f, c.y + r * 0.72f), Offset(this.size.width * 0.84f, this.size.height * 0.84f), stroke, StrokeCap.Round)
    }
}

@Composable
fun ZoomInIcon(tint: Color, modifier: Modifier = Modifier, size: Dp = 16.dp) {
    Canvas(modifier = modifier.size(size)) {
        val stroke = 1.55.dp.toPx()
        val r = this.size.minDimension * 0.27f
        val c = Offset(this.size.width * 0.42f, this.size.height * 0.42f)
        drawCircle(tint, radius = r, center = c, style = Stroke(width = stroke))
        drawLine(tint, Offset(c.x - r * 0.48f, c.y), Offset(c.x + r * 0.48f, c.y), stroke, StrokeCap.Round)
        drawLine(tint, Offset(c.x, c.y - r * 0.48f), Offset(c.x, c.y + r * 0.48f), stroke, StrokeCap.Round)
        drawLine(tint, Offset(c.x + r * 0.72f, c.y + r * 0.72f), Offset(this.size.width * 0.84f, this.size.height * 0.84f), stroke, StrokeCap.Round)
    }
}

@Composable
fun FullscreenIcon(tint: Color, modifier: Modifier = Modifier, size: Dp = 16.dp) {
    Canvas(modifier = modifier.size(size)) {
        val stroke = 1.55.dp.toPx()
        val p = this.size.width * 0.18f
        val e = this.size.width * 0.82f
        val arm = this.size.width * 0.20f
        // Top-left
        drawLine(tint, Offset(p, p), Offset(p + arm, p), stroke, StrokeCap.Round)
        drawLine(tint, Offset(p, p), Offset(p, p + arm), stroke, StrokeCap.Round)
        // Top-right
        drawLine(tint, Offset(e - arm, p), Offset(e, p), stroke, StrokeCap.Round)
        drawLine(tint, Offset(e, p), Offset(e, p + arm), stroke, StrokeCap.Round)
        // Bottom-left
        drawLine(tint, Offset(p, e - arm), Offset(p, e), stroke, StrokeCap.Round)
        drawLine(tint, Offset(p, e), Offset(p + arm, e), stroke, StrokeCap.Round)
        // Bottom-right
        drawLine(tint, Offset(e - arm, e), Offset(e, e), stroke, StrokeCap.Round)
        drawLine(tint, Offset(e, e - arm), Offset(e, e), stroke, StrokeCap.Round)
    }
}

@Composable
fun FileIcon(tint: Color, modifier: Modifier = Modifier, size: Dp = 16.dp) {
    Canvas(modifier = modifier.size(size)) {
        val stroke = 1.5.dp.toPx()
        val w = this.size.width
        val h = this.size.height
        val path = Path().apply {
            moveTo(w * 0.24f, h * 0.14f)
            lineTo(w * 0.60f, h * 0.14f)
            lineTo(w * 0.78f, h * 0.34f)
            lineTo(w * 0.78f, h * 0.86f)
            lineTo(w * 0.24f, h * 0.86f)
            close()
        }
        drawPath(path, tint, style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawLine(tint, Offset(w * 0.58f, h * 0.15f), Offset(w * 0.58f, h * 0.35f), stroke * 0.9f, StrokeCap.Round)
        drawLine(tint, Offset(w * 0.58f, h * 0.35f), Offset(w * 0.77f, h * 0.35f), stroke * 0.9f, StrokeCap.Round)
    }
}

@Composable
fun UploadFileIcon(tint: Color, modifier: Modifier = Modifier, size: Dp = 16.dp) {
    Canvas(modifier = modifier.size(size)) {
        val stroke = 1.55.dp.toPx()
        val w = this.size.width
        val h = this.size.height
        drawLine(tint, Offset(w * 0.50f, h * 0.66f), Offset(w * 0.50f, h * 0.20f), stroke, StrokeCap.Round)
        val tip = Path().apply {
            moveTo(w * 0.32f, h * 0.36f)
            lineTo(w * 0.50f, h * 0.18f)
            lineTo(w * 0.68f, h * 0.36f)
        }
        drawPath(tip, tint, style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
        val tray = Path().apply {
            moveTo(w * 0.20f, h * 0.66f)
            lineTo(w * 0.20f, h * 0.82f)
            lineTo(w * 0.80f, h * 0.82f)
            lineTo(w * 0.80f, h * 0.66f)
        }
        drawPath(tray, tint, style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun DownloadFileIcon(tint: Color, modifier: Modifier = Modifier, size: Dp = 16.dp) {
    Canvas(modifier = modifier.size(size)) {
        val stroke = 1.55.dp.toPx()
        val w = this.size.width
        val h = this.size.height
        drawLine(tint, Offset(w * 0.50f, h * 0.18f), Offset(w * 0.50f, h * 0.64f), stroke, StrokeCap.Round)
        val tip = Path().apply {
            moveTo(w * 0.32f, h * 0.48f)
            lineTo(w * 0.50f, h * 0.66f)
            lineTo(w * 0.68f, h * 0.48f)
        }
        drawPath(tip, tint, style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
        val tray = Path().apply {
            moveTo(w * 0.20f, h * 0.66f)
            lineTo(w * 0.20f, h * 0.82f)
            lineTo(w * 0.80f, h * 0.82f)
            lineTo(w * 0.80f, h * 0.66f)
        }
        drawPath(tray, tint, style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun ImageIcon(tint: Color, modifier: Modifier = Modifier, size: Dp = 16.dp) {
    Canvas(modifier = modifier.size(size)) {
        val stroke = 1.5.dp.toPx()
        val w = this.size.width
        val h = this.size.height
        val pad = w * 0.16f
        drawRoundRect(
            color = tint,
            topLeft = Offset(pad, pad * 1.15f),
            size = Size(w - pad * 2f, h - pad * 2.3f),
            cornerRadius = CornerRadius(2.5.dp.toPx(), 2.5.dp.toPx()),
            style = Stroke(width = stroke, join = StrokeJoin.Round),
        )
        drawCircle(tint, radius = w * 0.06f, center = Offset(w * 0.36f, h * 0.38f))
        val hill = Path().apply {
            moveTo(w * 0.24f, h * 0.74f)
            lineTo(w * 0.44f, h * 0.52f)
            lineTo(w * 0.58f, h * 0.66f)
            lineTo(w * 0.68f, h * 0.56f)
            lineTo(w * 0.78f, h * 0.74f)
        }
        drawPath(hill, tint, style = Stroke(width = stroke * 0.9f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun SettingsGearIcon(tint: Color, modifier: Modifier = Modifier, size: Dp = 15.dp) {
    Canvas(modifier = modifier.size(size)) {
        val stroke = 1.45.dp.toPx()
        val c = center
        val rInner = this.size.minDimension * 0.17f
        val rOuter = this.size.minDimension * 0.34f
        drawCircle(tint, radius = rInner, center = c, style = Stroke(width = stroke))
        drawCircle(tint, radius = rOuter, center = c, style = Stroke(width = stroke))
    }
}

/**
 * Minimal sculptural Anox brand mark (zero text, zero emoji): two-piece folded delta
 * with a crisp pure-white lit primary ribbon and brushed-silver shaded wing.
 */
@Composable
fun AnoxLogoMark(
    accent: Color = Color(0xFF00D4FF),
    partner: Color = Color(0xFFA6FF3A),
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    liquid: Boolean = true,
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height

        fun x(u: Float) = w * u
        fun y(v: Float) = h * v

        val whiteRibbon = Path().apply {
            moveTo(x(0.245f), y(0.725f))
            lineTo(x(0.460f), y(0.255f))
            quadraticTo(x(0.500f), y(0.185f), x(0.540f), y(0.255f))
            lineTo(x(0.632f), y(0.455f))
            quadraticTo(x(0.646f), y(0.485f), x(0.614f), y(0.500f))
            lineTo(x(0.515f), y(0.415f))
            quadraticTo(x(0.495f), y(0.398f), x(0.478f), y(0.432f))
            lineTo(x(0.365f), y(0.725f))
            quadraticTo(x(0.355f), y(0.760f), x(0.305f), y(0.760f))
            quadraticTo(x(0.235f), y(0.760f), x(0.245f), y(0.725f))
            close()
        }

        val shadedWing = Path().apply {
            moveTo(x(0.578f), y(0.572f))
            lineTo(x(0.654f), y(0.532f))
            quadraticTo(x(0.678f), y(0.520f), x(0.692f), y(0.555f))
            lineTo(x(0.755f), y(0.725f))
            quadraticTo(x(0.765f), y(0.760f), x(0.695f), y(0.760f))
            lineTo(x(0.642f), y(0.760f))
            quadraticTo(x(0.625f), y(0.760f), x(0.614f), y(0.725f))
            lineTo(x(0.568f), y(0.605f))
            quadraticTo(x(0.556f), y(0.584f), x(0.578f), y(0.572f))
            close()
        }

        if (liquid) {
            val colors = if (dev.anox.remote.ui.theme.AnoxColor.IsFluidGradient) {
                listOf(
                    Color(0xFF146CFF),
                    Color(0xFF00D4FF),
                    Color(0xFF2EEEA8),
                    Color(0xFFA6FF3A),
                )
            } else {
                val a = dev.anox.remote.ui.theme.AnoxColor.Accent
                val p = dev.anox.remote.ui.theme.AnoxColor.Partner
                listOf(
                    androidx.compose.ui.graphics.lerp(a, dev.anox.remote.ui.theme.AnoxColor.Base, 0.14f),
                    a,
                    androidx.compose.ui.graphics.lerp(a, p, 0.55f),
                    androidx.compose.ui.graphics.lerp(p, Color.White, 0.22f),
                )
            }
            val liquidBrush = androidx.compose.ui.graphics.Brush.linearGradient(
                colors = colors,
                start = Offset(x(0.24f), y(0.22f)),
                end = Offset(x(0.76f), y(0.76f)),
            )
            drawPath(whiteRibbon, brush = liquidBrush)
            drawPath(shadedWing, brush = liquidBrush)
        } else {
            drawPath(
                whiteRibbon,
                brush = androidx.compose.ui.graphics.Brush.linearGradient(
                    colors = listOf(accent, androidx.compose.ui.graphics.lerp(accent, partner, 0.25f)),
                    start = Offset(x(0.50f), y(0.20f)),
                    end = Offset(x(0.30f), y(0.78f)),
                ),
            )
            drawPath(
                shadedWing,
                brush = androidx.compose.ui.graphics.Brush.linearGradient(
                    colors = listOf(partner.copy(alpha = 0.88f), partner.copy(alpha = 0.62f)),
                    start = Offset(x(0.52f), y(0.55f)),
                    end = Offset(x(0.76f), y(0.78f)),
                ),
            )
        }
    }
}

@Composable
fun EyeIcon(
    open: Boolean,
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 16.dp,
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = 1.55.dp.toPx()
        val contour = Path().apply {
            moveTo(w * 0.12f, h * 0.50f)
            quadraticTo(w * 0.50f, h * 0.14f, w * 0.88f, h * 0.50f)
            quadraticTo(w * 0.50f, h * 0.86f, w * 0.12f, h * 0.50f)
            close()
        }
        drawPath(
            path = contour,
            color = tint,
            style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        if (open) {
            drawCircle(
                color = tint,
                radius = w * 0.14f,
                center = center,
            )
        } else {
            drawCircle(
                color = tint.copy(alpha = 0.45f),
                radius = w * 0.11f,
                center = center,
                style = Stroke(width = stroke * 0.85f),
            )
            drawLine(
                color = tint,
                start = Offset(w * 0.20f, h * 0.82f),
                end = Offset(w * 0.80f, h * 0.18f),
                strokeWidth = stroke * 1.05f,
                cap = StrokeCap.Round,
            )
        }
    }
}

@Composable
fun RotateScreenIcon(
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 15.dp,
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = 1.5.dp.toPx()
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.16f, h * 0.26f),
            size = Size(w * 0.68f, h * 0.48f),
            cornerRadius = CornerRadius(2.4.dp.toPx(), 2.4.dp.toPx()),
            style = Stroke(width = stroke, join = StrokeJoin.Round),
        )
        // Subtle rotation arc on top-right
        drawArc(
            color = tint,
            startAngle = -110f,
            sweepAngle = 78f,
            useCenter = false,
            topLeft = Offset(w * 0.50f, h * 0.08f),
            size = Size(w * 0.40f, h * 0.40f),
            style = Stroke(width = stroke * 0.85f, cap = StrokeCap.Round),
        )
    }
}

@Composable
fun DockMenuIcon(
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 15.dp,
) {
    Canvas(modifier = modifier.size(size)) {
        val stroke = 1.6.dp.toPx()
        val r = 1.2.dp.toPx()
        val cy = this.size.height * 0.5f
        val xs = floatArrayOf(0.24f, 0.50f, 0.76f)
        for (u in xs) {
            drawCircle(
                color = tint,
                radius = r.coerceAtLeast(stroke * 0.55f),
                center = Offset(this.size.width * u, cy),
            )
        }
    }
}
