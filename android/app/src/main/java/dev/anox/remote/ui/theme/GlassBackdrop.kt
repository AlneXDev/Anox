package dev.anox.remote.ui.theme

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect as AndroidRenderEffect
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Shared real-time backdrop frost layers:
 * - [bgFrostedLayer]: blurred half-res snapshot of the live shader ground, sampled by in-flow cards.
 * - [chromeFrostedLayer]: blurred half-res snapshot of live ground + scrolling page content,
 *   sampled by floating top pills, toasts, and bottom dock capsule so content genuinely blurs as it scrolls behind.
 */
@Stable
class AnoxBackdropState {
    internal var bgFrostedLayer: GraphicsLayer? = null
    internal var bgOrigin: Offset = Offset.Zero
    internal var chromeFrostedLayer: GraphicsLayer? = null
    internal var chromeOrigin: Offset = Offset.Zero
}

/** Non-snapshot position holder so scrolling/sliding frosted cards don't trigger snapshot invalidations. */
internal class FrostAnchor(
    var x: Float = Float.NaN,
    var y: Float = Float.NaN,
) {
    val isValid: Boolean get() = !x.isNaN()
}

private class BackdropRecordCache(
    var size: IntSize = IntSize.Zero,
    var version: Long = Long.MIN_VALUE,
    var effect: RenderEffect? = null,
)

val LocalAnoxGlassBackdrop: ProvidableCompositionLocal<AnoxBackdropState?> =
    staticCompositionLocalOf { null }

/** True inside an outlined/framed card or dock so child pills suppress stacked shadows/rims. */
val LocalAnoxNested: ProvidableCompositionLocal<Boolean> =
    staticCompositionLocalOf { false }

/**
 * Provides top & bottom clear insets for edge-to-edge scrolling surfaces that pass beneath
 * the floating header capsule and floating bottom dock (`KitScreen` / `KitFloatingBar` pattern).
 */
val LocalAnoxContentPadding: ProvidableCompositionLocal<PaddingValues> =
    compositionLocalOf { PaddingValues(0.dp) }

@Composable
fun ProvideAnoxNested(nested: Boolean = true, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalAnoxNested provides nested, content = content)
}

internal const val FROST_SCALE = 0.25f

@RequiresApi(Build.VERSION_CODES.S)
internal fun createFrostRenderEffect(sigmaPx: Float, saturation: Float = 1.65f): RenderEffect {
    val blur = AndroidRenderEffect.createBlurEffect(
        sigmaPx.coerceAtLeast(0.5f),
        sigmaPx.coerceAtLeast(0.5f),
        Shader.TileMode.CLAMP,
    )
    val matrix = ColorMatrix().apply { setSaturation(saturation) }
    val colorFilter = AndroidRenderEffect.createColorFilterEffect(ColorMatrixColorFilter(matrix))
    return AndroidRenderEffect.createChainEffect(blur, colorFilter).asComposeRenderEffect()
}

/**
 * Records this composable's rendered visual into a shared `0.5×` saturated+blurred `GraphicsLayer`
 * whenever `AnoxStyle.isGlass` is active on Android 12+ (API 31+), while drawing the crisp
 * content normally to the screen. Zero per-card blur cost.
 */
@Composable
fun Modifier.recordGlassBackdrop(
    state: AnoxBackdropState?,
    isChromeBackdrop: Boolean,
    blurSigmaDp: Float = 14f,
    version: Long = -1L,
): Modifier {
    if (state == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.S || !AnoxStyle.isGlass) {
        return this
    }
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val srcLayer = rememberGraphicsLayer()
    val frostedLayer = rememberGraphicsLayer()
    val cache = remember { BackdropRecordCache() }
    val preset = AnoxStyle.glassLook
    val effectiveSigma = when (preset) {
        GlassLookStyle.Clear -> blurSigmaDp * 0.65f
        GlassLookStyle.Glossy -> blurSigmaDp
        GlassLookStyle.Frosted -> blurSigmaDp * 1.45f
    }
    val saturation = when (preset) {
        GlassLookStyle.Clear -> 1.75f
        GlassLookStyle.Glossy -> 1.65f
        GlassLookStyle.Frosted -> 1.45f
    }
    val renderEffect = remember(effectiveSigma, density.density, saturation) {
        val sigmaPx = with(density) { (effectiveSigma * FROST_SCALE).dp.toPx() }
        createFrostRenderEffect(sigmaPx, saturation)
    }
    frostedLayer.renderEffect = renderEffect

    return this
        .onGloballyPositioned { coords: LayoutCoordinates ->
            if (coords.isAttached) {
                val pos = coords.positionInRoot()
                if (isChromeBackdrop) state.chromeOrigin = pos else state.bgOrigin = pos
            }
        }
        .drawWithContent {
            if (size.width <= 1f || size.height <= 1f) {
                drawContent()
                return@drawWithContent
            }
            val fullSize = IntSize(
                max(1, size.width.roundToInt()),
                max(1, size.height.roundToInt()),
            )
            val publishedLayer = if (isChromeBackdrop) state.chromeFrostedLayer else state.bgFrostedLayer
            if (version >= 0L &&
                cache.version == version &&
                cache.size == fullSize &&
                cache.effect === renderEffect &&
                publishedLayer === frostedLayer
            ) {
                drawLayer(srcLayer)
                return@drawWithContent
            }

            val snapDensity = Density(density.density, density.fontScale)
            srcLayer.record(snapDensity, layoutDirection, fullSize) {
                this@drawWithContent.drawContent()
            }
            drawLayer(srcLayer)

            val sw = max(1, (size.width * FROST_SCALE).roundToInt())
            val sh = max(1, (size.height * FROST_SCALE).roundToInt())
            frostedLayer.record(snapDensity, layoutDirection, IntSize(sw, sh)) {
                scale(FROST_SCALE, FROST_SCALE, pivot = Offset.Zero) {
                    drawLayer(srcLayer)
                }
            }
            if (isChromeBackdrop) {
                state.chromeFrostedLayer = frostedLayer
            } else {
                state.bgFrostedLayer = frostedLayer
            }
            cache.size = fullSize
            cache.version = version
            cache.effect = renderEffect
        }
}
