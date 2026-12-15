package dev.anox.remote.ui.controls

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.shadow.Shadow as ComposeShadow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.anox.remote.ui.theme.FROST_SCALE
import dev.anox.remote.ui.theme.FrostAnchor
import dev.anox.remote.ui.theme.AnoxColor
import dev.anox.remote.ui.theme.LocalAnoxGlassBackdrop
import dev.anox.remote.ui.theme.AnoxMotion
import dev.anox.remote.ui.theme.AnoxRadius
import dev.anox.remote.ui.theme.AnoxSpace
import dev.anox.remote.ui.theme.AnoxStyle
import dev.anox.remote.ui.theme.MotionLevel
import dev.anox.remote.ui.theme.SurfaceRoleKind
import dev.anox.remote.ui.theme.SurfaceStyle
import dev.anox.remote.ui.theme.anoxSurface
import kotlinx.coroutines.delay

/**
 * Confirmation toast pill (`AnoxToastHost`):
 * - Drops in from under the status bar on a spatial spring from `96%` scale, holds [HOLD_MS],
 *   and lifts out smoothly (Calm: fade only; Off: instant).
 * - Never blocks touches underneath.
 * - Carries full Glass **Shine** (diagonal lit fill + top sheen + corner specular arc +
 *   `25%`-peaked inner top glint line) AND deep exterior-clipped **Floating shadow**.
 */
data class AnoxToast(
    val message: String,
    val isWarning: Boolean = false,
    internal val id: Long = 0L,
)

@Stable
class AnoxToastState {
    internal var current: AnoxToast? by mutableStateOf(null)
        private set
    internal var shown: Boolean by mutableStateOf(false)
        private set
    private var nextId = 0L

    fun show(message: String, isWarning: Boolean = false) {
        current = AnoxToast(message = message, isWarning = isWarning, id = ++nextId)
        shown = true
    }

    internal fun hide(id: Long) {
        if (current?.id == id) shown = false
    }

    companion object {
        const val HOLD_MS = 1800L
    }
}

val LocalAnoxToast = staticCompositionLocalOf<AnoxToastState?> { null }

@Composable
fun AnoxToastHost(
    state: AnoxToastState,
    modifier: Modifier = Modifier,
) {
    val toast = state.current
    LaunchedEffect(toast?.id) {
        val id = toast?.id ?: return@LaunchedEffect
        delay(AnoxToastState.HOLD_MS)
        state.hide(id)
    }

    val motion = AnoxStyle.motionLevel
    val travels = motion == MotionLevel.Full && !AnoxMotion.reducedMotion
    val enterMs = AnoxMotion.StateChangeMs.coerceAtLeast(1)
    val exitMs = (AnoxMotion.StateChangeMs * 0.7f).toInt().coerceAtLeast(1)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(top = 48.dp),
        contentAlignment = Alignment.TopCenter,
    ) {
        AnimatedVisibility(
            visible = state.shown && toast != null,
            enter = when {
                motion == MotionLevel.Off || AnoxMotion.reducedMotion -> fadeIn(tween(0))
                travels -> slideInVertically(
                    spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow),
                ) { -it } + fadeIn(tween(enterMs)) + scaleIn(
                    spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow),
                    initialScale = 0.96f,
                )
                else -> fadeIn(tween(enterMs))
            },
            exit = when {
                motion == MotionLevel.Off || AnoxMotion.reducedMotion -> fadeOut(tween(0))
                travels -> slideOutVertically(tween(exitMs)) { -it } + fadeOut(tween(exitMs))
                else -> fadeOut(tween(exitMs))
            },
            label = "anox-toast",
        ) {
            if (toast != null) {
                AnoxToastPill(toast = toast)
            }
        }
    }
}

@Composable
private fun AnoxToastPill(toast: AnoxToast) {
    val corner = if (AnoxStyle.isPaper || AnoxStyle.isBrutal) AnoxRadius.sm else 999.dp
    val shape = RoundedCornerShape(corner)
    val dotTint = if (toast.isWarning) AnoxColor.Danger else AnoxColor.Accent
    val darkTheme = AnoxColor.Base.red * 0.21f + AnoxColor.Base.green * 0.72f + AnoxColor.Base.blue * 0.07f < 0.5f

    // Respect Brutal/Paper/Signal dressing via anoxSurface, while guaranteeing every floating toast pill
    // receives Glass Shine and an exterior-clipped drop shadow.
    val usesStyleSurface = AnoxStyle.surfaceStyle == SurfaceStyle.Brutal ||
        AnoxStyle.surfaceStyle == SurfaceStyle.Paper ||
        AnoxStyle.surfaceStyle == SurfaceStyle.Signal

    Row(
        modifier = Modifier
            .widthIn(min = 120.dp, max = 360.dp)
            .then(
                if (usesStyleSurface) {
                    Modifier.anoxSurface(
                        fill = AnoxColor.Overlay,
                        borderColor = AnoxColor.Hairline,
                        radius = corner,
                        role = SurfaceRoleKind.Floating,
                    )
                } else {
                    Modifier.toastGlassShineAndShadow(
                        baseFill = AnoxColor.Overlay,
                        accentTint = dotTint,
                        darkTheme = darkTheme,
                        cornerRadiusDp = if (corner == 999.dp) 999f else corner.value,
                    )
                },
            )
            .clip(shape)
            .padding(horizontal = AnoxSpace.lg, vertical = AnoxSpace.sm)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AnoxSpace.sm),
    ) {
        Box(
            modifier = Modifier
                .size(16.dp)
                .background(dotTint.copy(alpha = 0.18f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .background(dotTint, CircleShape),
            )
        }
        Text(
            text = toast.message,
            style = MaterialTheme.typography.labelMedium,
            color = AnoxColor.TextPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Dedicated floating pill renderer with frosted specular shine and drop shadow:
 * 1. Exterior-only multi-stop deep floating shadow (`dy = 12dp` spread, clipped with `ClipOp.Difference`).
 * 2. Translucent frosted capsule gradient (`fillStart` -> `fill`).
 * 3. Top sheen wash + subtle vertical white glow.
 * 4. Two-lit-arc crisp perimeter rim + radial top-start corner specular arc.
 * 5. Crisp `25%`-peaked horizontal top **Shine** glint line tucked inside the top edge.
 */
@Composable
private fun Modifier.toastGlassShineAndShadow(
    baseFill: Color,
    accentTint: Color,
    darkTheme: Boolean,
    cornerRadiusDp: Float,
): Modifier {
    val shape = RoundedCornerShape(cornerRadiusDp.dp)
    val backdrop = LocalAnoxGlassBackdrop.current
    val canFrost = AnoxStyle.isGlass && backdrop != null
    val posAnchor = remember(canFrost) { FrostAnchor() }

    return this
        .then(
            if (canFrost) {
                Modifier.onGloballyPositioned { coords ->
                    if (coords.isAttached) {
                        val p = coords.positionInRoot()
                        posAnchor.x = p.x
                        posAnchor.y = p.y
                    }
                }
            } else {
                Modifier
            },
        )
        .dropShadow(
            shape = shape,
            shadow = ComposeShadow(
                radius = 28.dp,
                color = Color.Black.copy(alpha = if (darkTheme) 0.46f else 0.18f),
                spread = (-6).dp,
                offset = DpOffset(0.dp, 12.dp),
            ),
        )
        .drawWithCache {
            val rPx = if (cornerRadiusDp >= 999f) {
                size.height * 0.5f
            } else {
                cornerRadiusDp.dp.toPx().coerceAtMost(minOf(size.width, size.height) * 0.5f)
            }
            val cr = CornerRadius(rPx, rPx)
            val outline = Path().apply {
                addRoundRect(RoundRect(0f, 0f, size.width, size.height, cr))
            }

            val smoke = if (darkTheme) {
                lerp(lerp(AnoxColor.Base, baseFill, 0.45f), Color.White, 0.08f)
            } else {
                lerp(AnoxColor.Raised, Color.White, 0.35f)
            }
            val fillAlpha = if (canFrost) {
                if (darkTheme) 0.58f else 0.72f
            } else {
                if (darkTheme) 0.84f else 0.92f
            }
            val fill = lerp(smoke, accentTint, if (darkTheme) 0.08f else 0.05f).copy(alpha = fillAlpha)
            val fillStart = lerp(fill, Color.White, if (darkTheme) 0.12f else 0.25f).copy(
                alpha = (fill.alpha + 0.08f).coerceAtMost(0.96f),
            )
            val fillBrush = Brush.linearGradient(
                0f to fillStart,
                0.70f to fill,
                start = Offset.Zero,
                end = Offset(size.width, size.height),
            )

            val sheenH = (size.height * 0.42f).coerceAtLeast(rPx)
            val sheenBrush = Brush.verticalGradient(
                0f to Color.White.copy(alpha = if (darkTheme) 0.14f else 0.34f),
                1f to Color.Transparent,
                startY = 0f,
                endY = sheenH,
            )

            val strokePx = 1.dp.toPx()
            val strokeStyle = Stroke(width = strokePx)
            val rimBrush = if (darkTheme) {
                Brush.linearGradient(
                    0f to Color.White.copy(alpha = 0.42f),
                    0.48f to Color.White.copy(alpha = 0.12f),
                    1f to Color.White.copy(alpha = 0.32f),
                )
            } else {
                Brush.linearGradient(
                    0f to Color.White.copy(alpha = 0.88f),
                    0.55f to Color.White.copy(alpha = 0.28f),
                    1f to Color.Black.copy(alpha = 0.12f),
                )
            }

            val specReach = minOf(120.dp.toPx(), size.width * 0.48f).coerceAtLeast(1f)
            val specColor = Color.White.copy(alpha = if (darkTheme) 0.82f else 0.96f)
            val specArcBrush = Brush.radialGradient(
                0f to specColor,
                0.45f to specColor.copy(alpha = specColor.alpha * 0.55f),
                1f to Color.Transparent,
                center = Offset.Zero,
                radius = specReach,
            )

            val glintY = 1.7.dp.toPx()
            val glintMargin = maxOf(rPx * 0.72f, strokePx * 4f)
            val gx0 = glintMargin
            val gx1 = size.width - glintMargin
            val glintBrush = if ((gx1 - gx0) > strokePx * 6f) {
                val gc = Color.White.copy(alpha = if (darkTheme) 0.62f else 0.78f)
                Brush.horizontalGradient(
                    0f to Color.Transparent,
                    0.25f to gc,
                    1f to Color.Transparent,
                    startX = gx0,
                    endX = gx1,
                )
            } else {
                null
            }

            onDrawBehind {
                if (canFrost && backdrop != null && posAnchor.isValid) {
                    val frostLayer = backdrop.chromeFrostedLayer ?: backdrop.bgFrostedLayer
                    val origin = if (backdrop.chromeFrostedLayer != null) backdrop.chromeOrigin else backdrop.bgOrigin
                    if (frostLayer != null) {
                        val relX = posAnchor.x - origin.x
                        val relY = posAnchor.y - origin.y
                        val invScale = 1f / FROST_SCALE
                        clipPath(outline) {
                            scale(invScale, invScale, pivot = Offset.Zero) {
                                translate(-relX * FROST_SCALE, -relY * FROST_SCALE) {
                                    drawLayer(frostLayer)
                                }
                            }
                        }
                    }
                }

                drawRoundRect(brush = fillBrush, cornerRadius = cr)
                drawRoundRect(
                    brush = sheenBrush,
                    size = Size(size.width, sheenH),
                    cornerRadius = cr,
                )
                drawRoundRect(brush = rimBrush, cornerRadius = cr, style = strokeStyle)
                drawRoundRect(brush = specArcBrush, cornerRadius = cr, style = strokeStyle)

                if (glintBrush != null) {
                    drawLine(
                        brush = glintBrush,
                        start = Offset(gx0, glintY),
                        end = Offset(gx1, glintY),
                        strokeWidth = strokePx,
                        cap = StrokeCap.Round,
                    )
                }
            }
        }
}
