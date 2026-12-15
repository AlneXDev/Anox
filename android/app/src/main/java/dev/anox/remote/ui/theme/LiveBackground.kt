package dev.anox.remote.ui.theme

import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Full-screen GPU-accelerated live background layer across all 15 AGSL/Canvas background looks:
 * - Soft field looks run at reduced RenderNode scale and upscale in hardware (`0.22×`–`0.28×`).
 * - Crisp line/dot/instrument looks run at `0.50×` (`0.42×`) so lines stay razor-sharp without frame drops.
 * - Uses `liveGlow` (screen light in dark, crystal dye in light), `liveVivid`, `liveOut` soft-knee cap,
 *   and Jimenez Interleaved Gradient Noise triangular dithering (`liveIgn`).
 */
@Composable
fun LiveBackgroundLayer(
    enabled: Boolean,
    look: LiveBackgroundStyle,
    intensity: LiveIntensity,
    motion: MotionLevel,
    dark: Boolean,
    oledBlack: Boolean,
    modifier: Modifier = Modifier,
) {
    val active = enabled && !AnoxStyle.disablesLiveBackground && !(dark && oledBlack)
    val ground = AnoxColor.Base
    val accent = AnoxColor.Accent
    val partner = AnoxColor.Partner
    val glow = remember(accent, AnoxColor.TextPrimary) { lerp(accent, AnoxColor.TextPrimary, 0.30f) }
    val ink = AnoxColor.TextPrimary

    if (!active) {
        Canvas(modifier = modifier.fillMaxSize()) {
            drawRect(color = ground)
        }
        return
    }

    val density = LocalDensity.current.density
    val speed = when (motion) {
        MotionLevel.Full -> 1.0f
        MotionLevel.Calm -> 0.35f
        MotionLevel.Off -> 0f
    }

    var timeSec by remember(look) { mutableFloatStateOf(STILL_SECONDS) }
    var animTick by remember(look) { mutableLongStateOf(0L) }
    val configSig = (look.ordinal * 31) xor
        intensity.ordinal xor
        (if (dark) 0x55555555 else 0) xor
        ground.hashCode() xor
        (accent.hashCode() * 7) xor
        (partner.hashCode() * 13) xor
        (glow.hashCode() * 19) xor
        (ink.hashCode() * 23)
    val configTracker = remember { ShaderConfigTracker(signature = configSig, generation = 1L) }
    if (configTracker.signature != configSig) {
        configTracker.signature = configSig
        configTracker.generation++
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    var isStarted by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, _ ->
            isStarted = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(speed, look, isStarted) {
        if (speed <= 0f) {
            timeSec = STILL_SECONDS
            animTick++
            return@LaunchedEffect
        }
        if (!isStarted || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return@LaunchedEffect
        // Bound background work independently of the panel refresh rate (~12 Hz full, ~7 Hz calm).
        val intervalNs = if (motion == MotionLevel.Calm) 140_000_000L else 85_000_000L
        var lastNs = 0L
        while (true) {
            withFrameNanos { ns ->
                if (lastNs == 0L) {
                    lastNs = ns
                } else if (ns - lastNs >= intervalNs - 500_000L) {
                    timeSec += (ns - lastNs).coerceAtMost(150_000_000L) / 1_000_000_000f * speed
                    animTick++
                    lastNs = ns
                }
            }
            kotlinx.coroutines.delay((intervalNs / 1_000_000L) - 10L)
        }
    }

    LiveBackgroundShaderSurface(
        look = look,
        intensity = intensity.factor,
        dark = dark,
        ground = ground,
        accent = accent,
        partner = partner,
        glow = glow,
        ink = ink,
        density = density,
        scaleFactor = if (look.fullRes) 0.44f else 0.22f,
        timeProvider = { timeSec },
        modifier = modifier
            .fillMaxSize()
            .recordGlassBackdrop(
                state = LocalAnoxGlassBackdrop.current,
                isChromeBackdrop = false,
                blurSigmaDp = 16f,
                versionProvider = { configTracker.generation * 1_000_000L + (animTick / 8L) },
            ),
    )
}

/**
 * Static/low-cost miniature preview canvas for [LiveBackgroundStyle] inside Look option cards,
 * sharing the same AGSL shaders and `easedGlow` fallback.
 */
@Composable
fun LiveBackgroundThumbnail(
    look: LiveBackgroundStyle,
    tokens: AnoxPaletteTokens,
    dark: Boolean,
    modifier: Modifier = Modifier,
    intensity: Float = 1.15f,
) {
    val glow = remember(tokens.accent, tokens.textPrimary) { lerp(tokens.accent, tokens.textPrimary, 0.30f) }
    val density = LocalDensity.current.density
    LiveBackgroundShaderSurface(
        look = look,
        intensity = intensity,
        dark = dark,
        ground = tokens.base,
        accent = tokens.accent,
        partner = tokens.partner,
        glow = glow,
        ink = tokens.textPrimary,
        density = density,
        scaleFactor = 0.45f,
        timeProvider = { STILL_SECONDS },
        modifier = modifier,
    )
}

@Composable
private fun LiveBackgroundShaderSurface(
    look: LiveBackgroundStyle,
    intensity: Float,
    dark: Boolean,
    ground: Color,
    accent: Color,
    partner: Color,
    glow: Color,
    ink: Color,
    density: Float,
    scaleFactor: Float,
    timeProvider: () -> Float,
    modifier: Modifier = Modifier,
) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val shader = remember(look) {
            RuntimeShader(fullShaderSource(look))
        }
        // Rasterize at targetSize before upscaling. Replaying the shader into a scaled
        // canvas would still evaluate it across the full screen on every redraw.
        val shaderLayer = rememberGraphicsLayer().apply {
            compositingStrategy = CompositingStrategy.Offscreen
        }
        val cache = remember(look) { ShaderRenderCache() }
        val snapDensity = LocalDensity.current
        val layoutDirection = LocalLayoutDirection.current
        val styleHash = (look.ordinal * 31) xor
            intensity.toBits() xor
            (if (dark) 0x55555555 else 0) xor
            ground.hashCode() xor
            (accent.hashCode() * 7) xor
            (partner.hashCode() * 13) xor
            (glow.hashCode() * 19) xor
            (ink.hashCode() * 23) xor
            (density.toBits() * 29) xor
            (scaleFactor.toBits() * 37)

        Spacer(
            modifier = modifier.drawBehind {
                if (size.width <= 1f || size.height <= 1f) return@drawBehind
                val sw = max(1, (size.width * scaleFactor).roundToInt())
                val sh = max(1, (size.height * scaleFactor).roundToInt())
                val targetSize = IntSize(sw, sh)
                val t = timeProvider()
                val styleOrSizeChanged = cache.styleHash != styleHash || cache.size != targetSize || cache.brush == null
                if (styleOrSizeChanged || cache.time != t) {
                    if (styleOrSizeChanged) {
                        shader.setFloatUniform("uRes", sw.toFloat(), sh.toFloat())
                        shader.setFloatUniform("uIntensity", intensity)
                        shader.setFloatUniform("uDensity", density * scaleFactor)
                        shader.setFloatUniform("uDark", if (dark) 1f else 0f)
                        shader.setFloatUniform("uGround", ground.red, ground.green, ground.blue, 1f)
                        shader.setFloatUniform("uAccent", accent.red, accent.green, accent.blue, 1f)
                        shader.setFloatUniform("uPartner", partner.red, partner.green, partner.blue, 1f)
                        shader.setFloatUniform("uGlow", glow.red, glow.green, glow.blue, 1f)
                        shader.setFloatUniform("uInk", ink.red, ink.green, ink.blue, 1f)
                        shader.setFloatUniform("uEncode", 0f)
                        applyLookStaticUniforms(shader, look)
                        cache.brush = ShaderBrush(shader)
                    }
                    shader.setFloatUniform("uTime", t)
                    applyLookFrameUniforms(shader, look, t)
                    val activeBrush = cache.brush!!
                    shaderLayer.record(snapDensity, layoutDirection, targetSize) {
                        drawRect(brush = activeBrush)
                    }
                    cache.styleHash = styleHash
                    cache.size = targetSize
                    cache.time = t
                }
                scale(
                    scaleX = size.width / sw.toFloat(),
                    scaleY = size.height / sh.toFloat(),
                    pivot = Offset.Zero,
                ) {
                    drawLayer(shaderLayer)
                }
            },
        )
    } else {
        val a = (0.14f * intensity).coerceIn(0.06f, 0.24f)
        Spacer(
            modifier = modifier.drawWithCache {
                val r = max(size.width, size.height).coerceAtLeast(1f)
                val top = Brush.radialGradient(
                    *easedGlow(accent, a),
                    center = Offset(size.width * 0.18f, size.height * 0.14f),
                    radius = r * 0.72f,
                )
                val bottom = Brush.radialGradient(
                    *easedGlow(partner, a * 0.82f),
                    center = Offset(size.width * 0.88f, size.height * 0.84f),
                    radius = r * 0.62f,
                )
                onDrawBehind {
                    drawRect(ground)
                    drawRect(top)
                    drawRect(bottom)
                }
            },
        )
    }
}

private fun easedGlow(color: Color, alpha: Float): Array<Pair<Float, Color>> {
    val stops = 9
    val endExp = exp(-4.5f)
    return Array(stops) { i ->
        val x = i / (stops - 1f)
        val fall = (exp(-x * x * 4.5f) - endExp) / (1f - endExp)
        x to color.copy(alpha = alpha * fall)
    }
}

private class ShaderConfigTracker(
    var signature: Int = 0,
    var generation: Long = 1L,
)

private class ShaderRenderCache(
    var styleHash: Int = 0,
    var size: IntSize = IntSize.Zero,
    var time: Float = Float.NaN,
    var brush: ShaderBrush? = null,
)

private class LiveWave(
    private val mid: Float,
    private val swing: Float,
    private val speed: Float,
    private val phase: Float = 0f,
) {
    fun at(t: Float): Float = mid + swing * sin(speed * t + phase)
}

private class LiveOrbit(private val x: LiveWave, private val y: LiveWave, val r: Float = 0f) {
    fun x(t: Float): Float = x.at(t)
    fun y(t: Float): Float = y.at(t)
}

private const val STILL_SECONDS = 40f
private const val QUARTER_TURN = 1.5707964f

private val meshOrbits = arrayOf(
    LiveOrbit(LiveWave(0.20f, 0.15f, 0.7f), LiveWave(0.10f, 0.06f, 0.5f, QUARTER_TURN)),
    LiveOrbit(LiveWave(0.85f, 0.10f, 0.6f, QUARTER_TURN), LiveWave(0.32f, 0.08f, 0.4f)),
    LiveOrbit(LiveWave(0.30f, 0.20f, 0.3f), LiveWave(0.62f, 0.06f, 0.8f, QUARTER_TURN)),
    LiveOrbit(LiveWave(0.70f, 0.15f, 0.5f, 1f), LiveWave(0.95f, 0.05f, 0.9f, QUARTER_TURN)),
)
private val meshUniformNames = arrayOf("uP0", "uP1", "uP2", "uP3")

private val blobOrbits = arrayOf(
    LiveOrbit(LiveWave(0.30f, 0.20f, 0.8f), LiveWave(0.22f, 0.14f, 0.6f, QUARTER_TURN), 0.085f),
    LiveOrbit(LiveWave(0.70f, 0.20f, 0.7f, QUARTER_TURN), LiveWave(0.48f, 0.16f, 0.5f), 0.10f),
    LiveOrbit(LiveWave(0.50f, 0.25f, 0.4f, 2f), LiveWave(0.78f, 0.10f, 0.9f, QUARTER_TURN), 0.08f),
    LiveOrbit(LiveWave(0.55f, 0.22f, 0.33f, 1f + QUARTER_TURN), LiveWave(0.50f, 0.30f, 0.27f), 0.065f),
)
private val blobUniformNames = arrayOf("uB0", "uB1", "uB2", "uB3")

@android.annotation.SuppressLint("NewApi")
private fun applyLookStaticUniforms(shader: RuntimeShader, look: LiveBackgroundStyle) {
    when (look) {
        LiveBackgroundStyle.MatrixRain -> shader.setFloatUniform("uCell", 13f)
        LiveBackgroundStyle.Oscilloscope -> shader.setFloatUniform("uDiv", 48f)
        LiveBackgroundStyle.Radar -> shader.setFloatUniform("uRing", 64f)
        else -> Unit
    }
}

@android.annotation.SuppressLint("NewApi")
private fun applyLookFrameUniforms(shader: RuntimeShader, look: LiveBackgroundStyle, time: Float) {
    when (look) {
        LiveBackgroundStyle.Mesh -> {
            val t = time * 0.12f
            for (i in meshOrbits.indices) {
                shader.setFloatUniform(meshUniformNames[i], meshOrbits[i].x(t), meshOrbits[i].y(t))
            }
            shader.setFloatUniform("uBreath", sin(t))
        }
        LiveBackgroundStyle.LiquidBlobs -> {
            val t = time * 0.15f
            for (i in blobOrbits.indices) {
                val o = blobOrbits[i]
                shader.setFloatUniform(blobUniformNames[i], o.x(t), o.y(t), o.r)
            }
        }
        else -> Unit
    }
}

private fun fullShaderSource(look: LiveBackgroundStyle): String = when (look) {
    LiveBackgroundStyle.Aurora -> SHADER_PRELUDE + AURORA_BODY
    LiveBackgroundStyle.GlowSpill -> SHADER_PRELUDE + GLOW_SPILL_BODY
    LiveBackgroundStyle.Mesh -> SHADER_PRELUDE + MESH_BODY
    LiveBackgroundStyle.Silk -> SHADER_PRELUDE + SILK_BODY
    LiveBackgroundStyle.Caustics -> SHADER_PRELUDE + CAUSTICS_BODY
    LiveBackgroundStyle.LiquidBlobs -> SHADER_PRELUDE + LIQUID_BLOBS_BODY
    LiveBackgroundStyle.Topo -> SHADER_PRELUDE + SHADER_TINT + TOPO_BODY
    LiveBackgroundStyle.LightRays -> SHADER_PRELUDE + SHADER_TINT + LIGHT_RAYS_BODY
    LiveBackgroundStyle.DotRipple -> SHADER_PRELUDE + SHADER_TINT + DOT_RIPPLE_BODY
    LiveBackgroundStyle.FlowThreads -> SHADER_PRELUDE + SHADER_TINT + FLOW_THREADS_BODY
    LiveBackgroundStyle.Constellation -> SHADER_PRELUDE + SHADER_TINT + CONSTELLATION_BODY
    LiveBackgroundStyle.Bokeh -> SHADER_PRELUDE + SHADER_TINT + BOKEH_BODY
    LiveBackgroundStyle.MatrixRain -> SHADER_PRELUDE + SHADER_LAYER + MATRIX_RAIN_BODY
    LiveBackgroundStyle.Oscilloscope -> SHADER_PRELUDE + SHADER_LAYER + OSCILLOSCOPE_BODY
    LiveBackgroundStyle.Radar -> SHADER_PRELUDE + SHADER_LAYER + RADAR_BODY
}

private const val ENCODE_RANGE = 0.32f
private const val DITHER_STEPS = 1f

private const val SHADER_PRELUDE = """
uniform float2 uRes;
uniform float uTime;
uniform float uIntensity;
uniform float uDensity;
uniform float uDark;
uniform half4 uGround;
uniform half4 uAccent;
uniform half4 uPartner;
uniform half4 uGlow;
uniform half4 uInk;
uniform float uEncode;

float liveHash(float2 p) {
    float3 q = fract(float3(p.xyx) * 0.1031);
    q += dot(q, q.yzx + 33.33);
    return fract((q.x + q.y) * q.z);
}

float2 liveHash2(float2 p) {
    float3 q = fract(float3(p.xyx) * float3(0.1031, 0.1030, 0.0973));
    q += dot(q, q.yzx + 33.33);
    return fract((q.xx + q.yz) * q.zy);
}

float liveNoise(float2 p) {
    float2 i = floor(p);
    float2 f = fract(p);
    float2 u = f * f * (3.0 - 2.0 * f);
    float a = liveHash(i);
    float b = liveHash(i + float2(1.0, 0.0));
    float c = liveHash(i + float2(0.0, 1.0));
    float d = liveHash(i + float2(1.0, 1.0));
    return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
}

float liveFbm(float2 p) {
    float v = 0.0;
    float a = 0.5;
    for (int i = 0; i < 4; i++) {
        v += a * liveNoise(p);
        p = float2(1.6 * p.x + 1.2 * p.y, -1.2 * p.x + 1.6 * p.y) + 7.31;
        a *= 0.5;
    }
    return v;
}

float liveIgn(float2 p) {
    return fract(52.9829189 * fract(dot(p, float2(0.06711056, 0.00583715))));
}

float liveDither(float2 fragCoord) {
    return (liveIgn(fragCoord) + liveHash(fragCoord + 71.3) - 1.0) * ($DITHER_STEPS / 255.0);
}

half4 liveEmit(float3 col, float2 fragCoord) {
    if (uEncode > 0.5) {
        return half4(clamp(0.5 + 0.5 * (col - float3(uGround.rgb)) / $ENCODE_RANGE, 0.0, 1.0), 1.0);
    }
    return half4(clamp(col + liveDither(fragCoord), 0.0, 1.0), 1.0);
}

float3 liveVivid(float3 c) {
    float l = dot(c, float3(0.2126, 0.7152, 0.0722));
    return clamp(l + (c - l) * 1.4, 0.0, 1.0);
}

float3 liveGlow(float3 base, float3 tint, float a) {
    a = clamp(a, 0.0, 1.0);
    tint = liveVivid(tint);
    float3 lit = 1.0 - (1.0 - base) * (1.0 - tint * a);
    float3 hue = tint / max(max(tint.r, tint.g), max(tint.b, 0.02));
    float3 dye = base * mix(float3(1.0), hue, a);
    return mix(dye, lit, uDark);
}

half4 liveOut(float3 col, float2 fragCoord) {
    float3 g = float3(uGround.rgb);
    float3 d = col - g;
    float m = length(d);
    float cap = mix(0.20, 0.30, uDark);
    float knee = cap * 0.6;
    if (m > knee) {
        float room = cap - knee;
        d *= (knee + room * (1.0 - exp(-(m - knee) / room))) / m;
    }
    return liveEmit(g + d, fragCoord);
}
"""

private const val SHADER_TINT = """
float hash21(float2 p) {
    p = fract(p * float2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

float2 hash22(float2 p) {
    float n = hash21(p);
    return float2(n, hash21(p + n + 17.17));
}

float vnoise(float2 p) {
    float2 i = floor(p);
    float2 f = fract(p);
    float2 u = f * f * (3.0 - 2.0 * f);
    float a = hash21(i);
    float b = hash21(i + float2(1.0, 0.0));
    float c = hash21(i + float2(0.0, 1.0));
    float d = hash21(i + float2(1.0, 1.0));
    return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
}

float fbm2(float2 p) {
    return 0.65 * vnoise(p) + 0.35 * vnoise(p * 2.03 + 11.7);
}

float luma(half3 c) {
    return dot(float3(c), float3(0.2126, 0.7152, 0.0722));
}

float isDark() {
    return step(luma(uGround.rgb), 0.5);
}

half3 glowTint() {
    return mix(uAccent.rgb, uInk.rgb, half(0.2 * isDark()));
}

float px() {
    return 1.0 / max(uDensity, 0.5);
}

float lightBoost(float k) {
    return mix(k, 1.0, max(isDark(), clamp((uIntensity - 1.0) / 0.6, 0.0, 1.0)));
}

half4 liveOut(float2 fragCoord, half3 tint, float a) {
    float m = clamp(a * uIntensity * 0.125 * lightBoost(1.6), 0.0, 0.2);
    return liveEmit(mix(float3(uGround.rgb), float3(tint), m), fragCoord);
}
"""

private const val SHADER_LAYER = """
const float LV_TAU = 6.2831853;

float lvHash(float2 p) {
    float3 q = fract(float3(p.xyx) * 0.1031);
    q += dot(q, q.yzx + 33.33);
    return fract((q.x + q.y) * q.z);
}

float lvNoise(float2 p) {
    float2 i = floor(p);
    float2 f = fract(p);
    float2 u = f * f * (3.0 - 2.0 * f);
    float a = lvHash(i);
    float b = lvHash(i + float2(1.0, 0.0));
    float c = lvHash(i + float2(0.0, 1.0));
    float d = lvHash(i + float2(1.0, 1.0));
    return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
}

float lvFbm(float2 p) {
    float s = 0.0;
    float a = 0.5;
    for (int i = 0; i < 3; i++) {
        s += a * lvNoise(p);
        p = p * 2.03 + float2(17.1, 9.2);
        a *= 0.5;
    }
    return s / 0.875;
}

float lvK() {
    return max(uDensity / 1.5, 1.0);
}

float lvLine(float d, float w) {
    float k = lvK();
    return 1.0 - smoothstep(w * k - 0.5, w * k + 0.5, abs(d));
}

float2 lvDp(float2 fc) {
    return fc / max(uDensity, 1.0);
}

float lvAmt(float a) {
    float lightK = mix(1.0, 0.8, clamp((uIntensity - 1.0) / 0.6, 0.0, 1.0));
    return a * uIntensity * mix(lightK, 1.0, uDark);
}

half3 lvLayer(float k, float g) {
    half3 c = mix(uGround.rgb, uInk.rgb, half(clamp(k, 0.0, 1.0)));
    return mix(c, uAccent.rgb, half(clamp(g, 0.0, 1.0)));
}

const float LV_MAX_LUMA = 0.15;
const float LV_MAX_CHAN = 58.0 / 255.0;

half3 lvKeepContrast(half3 c) {
    float3 w = float3(0.2126, 0.7152, 0.0722);
    float3 d = float3(c) - float3(uGround.rgb);
    float dl = dot(d, w);
    float a = abs(dl);
    float knee = LV_MAX_LUMA * 0.6;
    float room = LV_MAX_LUMA - knee;
    float b = a <= knee ? a : knee + room * (1.0 - exp(-(a - knee) / room));
    float sLuma = a > 1.0e-5 ? b / a : 1.0;
    float mc = max(max(abs(d.r), abs(d.g)), abs(d.b));
    float cKnee = LV_MAX_CHAN * 0.75;
    float cRoom = LV_MAX_CHAN - cKnee;
    float sChan = mc <= cKnee ? 1.0 : (cKnee + cRoom * (1.0 - exp(-(mc - cKnee) / cRoom))) / mc;
    float s = min(sLuma, sChan);
    return half3(mix(float3(uGround.rgb), float3(c), s));
}

half4 lvOut(half3 c, float2 fc) {
    return liveEmit(float3(lvKeepContrast(c)), fc);
}
"""

private const val AURORA_BODY = """
float curtain(float2 p, float t, float k) {
    float wave = 0.05 * sin(p.x * 2.6 + t * 1.3 + k * 2.1) + 0.11 * (liveFbm(float2(p.x * 1.1 + t * 0.45 + k * 4.0, k + t * 0.2)) - 0.45);
    float y0 = 0.26 + 0.14 * k + wave;
    float d = y0 - p.y;
    float above = exp(-max(d, 0.0) * mix(5.0, 8.0, k));
    float below = exp(-max(-d, 0.0) * 22.0);
    float rays = 0.72 + 0.28 * liveNoise(float2(p.x * 14.0 + k * 9.0 + t * 0.6, t * 0.35));
    return above * below * rays;
}

half4 main(float2 fragCoord) {
    float2 p = fragCoord / uRes.y;
    float t = uTime * 0.05;
    float3 ground = float3(uGround.rgb);
    float3 a = float3(uAccent.rgb);
    float3 b = float3(uPartner.rgb);
    float3 g = float3(uGlow.rgb);
    float haze = liveFbm(p * 1.5 + float2(t * 0.6, -t * 0.4));
    float side = smoothstep(0.25, 0.75, liveNoise(p * 0.8 + float2(t * 0.2, 3.0)));
    float hz = smoothstep(0.25, 0.85, haze) * 0.14 * uIntensity;
    float3 col = liveGlow(ground, a, hz * (1.0 - side));
    col = liveGlow(col, b, hz * side);
    float aspect = uRes.x / uRes.y;
    float2 q = float2(p.x / max(aspect, 0.001) * 1.2, p.y);
    float c0 = curtain(q, t, 0.0);
    float c1 = curtain(q + float2(0.37, 0.0), t * 0.8, 1.0);
    float fade = smoothstep(0.95, 0.15, p.y);
    float3 tint0 = mix(a, g, 0.5 + 0.5 * sin(q.x * 2.0 + t));
    col = liveGlow(col, tint0, c0 * fade * 0.40 * uIntensity);
    col = liveGlow(col, b, c1 * fade * 0.36 * uIntensity);
    return liveOut(col, fragCoord);
}
"""

private const val GLOW_SPILL_BODY = """
half4 main(float2 fragCoord) {
    float2 p = fragCoord / uRes.y;
    float aspect = uRes.x / uRes.y;
    float t = uTime;
    float breathe = 0.6 * sin(t * 0.21) + 0.4 * sin(t * 0.13 + 1.7);
    float sway = 0.035 * sin(t * 0.07) + 0.02 * sin(t * 0.043 + 2.3);
    float2 c = float2(aspect * (0.5 + sway), 1.06);
    float2 d = p - c;
    float lean = 1.0 + 0.06 * sin(d.x * 3.1 + t * 0.05);
    float r = length(float2(d.x * 0.82, d.y * lean)) / (0.66 + 0.025 * breathe);
    float body = 1.0 / (1.0 + 3.2 * r * r);
    float tail = exp(-r * r * 1.1);
    float glow = body * tail;
    float core = exp(-r * r * 7.0);
    float3 ground = float3(uGround.rgb);
    float3 a = float3(uAccent.rgb);
    float3 b = float3(uPartner.rgb);
    float3 g = float3(uGlow.rgb);
    float3 hue = mix(b, a, smoothstep(0.15, 0.75, glow));
    float share = mix(0.65, 1.0, uDark) * uIntensity;
    float3 col = liveGlow(ground, hue, glow * 0.30 * share);
    col = liveGlow(col, g, core * 0.10 * share);
    return liveOut(col, fragCoord);
}
"""

private const val MESH_BODY = """
uniform float2 uP0;
uniform float2 uP1;
uniform float2 uP2;
uniform float2 uP3;
uniform float uBreath;

float pool(float2 q, float2 c, float aspect, float s) {
    float2 d = q - float2(c.x * aspect, c.y);
    return exp(-dot(d, d) / (2.0 * s * s));
}

half4 main(float2 fragCoord) {
    float aspect = uRes.x / uRes.y;
    float2 q = fragCoord / uRes.y;
    float t = uTime;
    q += 0.06 * (float2(liveNoise(q * 2.2 + t * 0.017), liveNoise(q * 2.2 + 9.0 - t * 0.013)) - 0.5);
    float3 a = float3(uAccent.rgb);
    float3 b = float3(uPartner.rgb);
    float3 g = mix(mix(a, b, 0.5), float3(uGlow.rgb), 0.35);
    float k = (0.26 + 0.02 * uBreath) * uIntensity;
    float3 col = float3(uGround.rgb);
    col = liveGlow(col, a, pool(q, uP0, aspect, 0.28) * k);
    col = liveGlow(col, b, pool(q, uP1, aspect, 0.30) * k);
    col = liveGlow(col, g, pool(q, uP2, aspect, 0.26) * k * 0.90);
    col = liveGlow(col, b, pool(q, uP3, aspect, 0.28) * k * 0.95);
    return liveOut(col, fragCoord);
}
"""

private const val SILK_BODY = """
half4 main(float2 fragCoord) {
    float2 p = fragCoord / uRes.y;
    float t = uTime * 0.05;
    float3 ground = float3(uGround.rgb);
    float3 a = float3(uAccent.rgb);
    float3 b = float3(uPartner.rgb);
    float3 g = float3(uGlow.rgb);
    float bend = liveFbm(p * 0.8 + float2(t * 0.5, -t * 0.3));
    float v = p.x * 1.1 + p.y * 0.8 + bend * 1.5;
    float phase = v * 3.0 + t * 1.4;
    float slope = cos(phase);
    float lit = 0.5 + 0.5 * slope;
    float body = lit * lit * (0.75 + 0.25 * sin(phase * 0.37 - t * 0.6));
    float sheen = exp(-(1.0 - slope) * mix(16.0, 9.0, bend));
    float hueAt = smoothstep(0.3, 0.7, liveNoise(p * 0.9 + float2(-t * 0.4, t * 0.25)));
    float settle = 1.0 - 0.45 * smoothstep(0.55, 1.0, p.y);
    float k = (0.03 + 0.19 * body) * settle * uIntensity;
    float3 col = liveGlow(ground, a, k * (1.0 - hueAt));
    col = liveGlow(col, b, k * hueAt);
    col = liveGlow(col, g, sheen * 0.13 * settle * uIntensity);
    return liveOut(col, fragCoord);
}
"""

private const val CAUSTICS_BODY = """
float edge(float2 p, float t) {
    float2 i = floor(p);
    float2 f = fract(p);
    float d1 = 8.0;
    float d2 = 8.0;
    for (int y = -1; y <= 1; y++) {
        for (int x = -1; x <= 1; x++) {
            float2 o = float2(float(x), float(y));
            float2 h = liveHash2(i + o);
            float2 c = o + 0.5 + 0.38 * sin(t + 6.2831 * h) - f;
            float d = dot(c, c);
            if (d < d1) { d2 = d1; d1 = d; } else if (d < d2) { d2 = d; }
        }
    }
    return sqrt(d2) - sqrt(d1);
}

half4 main(float2 fragCoord) {
    float2 p = fragCoord / uRes.y * 7.0;
    float t = uTime * 0.22;
    float2 warp = float2(liveNoise(p * 0.35 + t * 0.15), liveNoise(p * 0.35 + 5.2 - t * 0.12)) - 0.5;
    float e1 = edge(p + warp * 1.1, t);
    float e2 = edge(p * 1.37 + 3.1 - warp * 0.8, t * 1.21 + 2.0);
    float l1 = 1.0 - smoothstep(0.0, 0.22, e1);
    float l2 = 1.0 - smoothstep(0.0, 0.18, e2);
    float light = l1 * l1 * l1 * 0.35 + l2 * l2 * l2 * 0.2 + l1 * l2 * 0.55;
    light *= 0.55 + 0.45 * liveNoise(fragCoord / uRes.y * 2.0 - t * 0.1);
    float3 ground = float3(uGround.rgb);
    float3 a = float3(uAccent.rgb);
    float3 g = float3(uGlow.rgb);
    float depth = liveNoise(fragCoord / uRes.y * 1.4 + t * 0.05);
    float3 col = liveGlow(ground, float3(uPartner.rgb), depth * 0.06 * uIntensity);
    col = liveGlow(col, mix(a, g, 0.55), light * 0.16 * uIntensity);
    return liveOut(col, fragCoord);
}
"""

private const val LIQUID_BLOBS_BODY = """
uniform float3 uB0;
uniform float3 uB1;
uniform float3 uB2;
uniform float3 uB3;

float field(float2 p, float3 b, inout float2 grad) {
    float2 d = p - b.xy;
    float q = dot(d, d) + 0.0004;
    float f = b.z * b.z / q;
    grad += -2.0 * f * d / q;
    return f;
}

half4 main(float2 fragCoord) {
    float aspect = uRes.x / uRes.y;
    float2 p = float2(fragCoord.x / uRes.x * aspect, fragCoord.y / uRes.y);
    float2 grad = float2(0.0);
    float f0 = field(p, float3(uB0.x * aspect, uB0.yz), grad);
    float f1 = field(p, float3(uB1.x * aspect, uB1.yz), grad);
    float f2 = field(p, float3(uB2.x * aspect, uB2.yz), grad);
    float f3 = field(p, float3(uB3.x * aspect, uB3.yz), grad);
    float f = f0 + f1 + f2 + f3;
    float inv = 1.0 / max(f, 0.0001);
    float body = smoothstep(0.45, 1.7, f);
    float halo = smoothstep(0.08, 0.8, f) * (1.0 - body);
    float facing = max(dot(grad / max(length(grad), 0.0001), float2(0.6, 0.8)), 0.0);
    float rim = smoothstep(0.5, 1.0, f) * (1.0 - smoothstep(1.0, 2.4, f)) * facing * facing;
    float k = (halo * 0.07 + body * 0.20) * uIntensity;
    float3 col = float3(uGround.rgb);
    col = liveGlow(col, float3(uAccent.rgb), k * (f0 + 0.5 * f2) * inv);
    col = liveGlow(col, float3(uPartner.rgb), k * (f1 + 0.5 * f2) * inv);
    col = liveGlow(col, float3(uGlow.rgb), (k * f3 * inv) + rim * 0.10 * uIntensity);
    return liveOut(col, fragCoord);
}
"""

private const val TOPO_BODY = """
float height(float2 q, float t) {
    float2 drift = float2(t * 0.011, -t * 0.007);
    return fbm2(q + drift) + 0.35 * vnoise(q * 0.5 - drift * 1.7);
}

half4 main(float2 fragCoord) {
    float2 p = fragCoord / uDensity;
    float t = uTime;
    const float scale = 0.0065;
    const float bands = 14.0;
    float2 q = p * scale;
    float e = scale;
    float h = height(q, t);
    float hx = height(q + float2(e, 0.0), t);
    float hy = height(q + float2(0.0, e), t);
    float slope = length(float2(hx - h, hy - h)) * bands + 1e-4;
    float f = h * bands;
    float dist = abs(fract(f + 0.5) - 0.5) / slope;
    float major = step(abs(fract((floor(f + 0.5)) / 5.0)), 0.01);
    float w = mix(0.5, 0.9, major);
    float line = 1.0 - smoothstep(w, w + px() * 1.2, dist);
    half3 tint = mix(uInk.rgb, glowTint(), half(0.6 + 0.3 * major));
    return liveOut(fragCoord, tint, line * mix(0.42, 0.75, major));
}
"""

private const val LIGHT_RAYS_BODY = """
half4 main(float2 fragCoord) {
    float2 p = fragCoord / uDensity;
    float2 size = uRes / uDensity;
    float t = uTime;
    float2 src = float2(size.x * (0.18 + 0.04 * sin(t * 0.03)), -size.y * 0.12);
    float2 v = p - src;
    float ang = atan(v.x, v.y);
    float dist = length(v);
    float sway = t * 0.04;
    float rays = 0.5 + 0.5 * sin(ang * 23.0 + sway * 3.0);
    rays *= 0.55 + 0.45 * sin(ang * 37.0 - sway * 2.0 + 1.3);
    rays = rays * 0.7 + 0.3 * vnoise(float2(ang * 18.0, t * 0.05));
    rays = smoothstep(0.15, 0.95, rays);
    float fall = exp(-dist / (size.y * 0.55));
    float cone = smoothstep(1.45, 0.2, abs(ang - 0.35));
    float glow = exp(-dist / (size.y * 0.22)) * 0.35;
    return liveOut(fragCoord, glowTint(), (rays * 0.85 * cone + glow) * fall);
}
"""

private const val DOT_RIPPLE_BODY = """
float ring(float2 p, float2 c, float t) {
    float d = length(p - c);
    float w = 0.5 + 0.5 * sin(d * 0.0242 - t * 0.97);
    return w * w * w * exp(-d * 0.0014);
}

half4 main(float2 fragCoord) {
    float2 p = fragCoord / uDensity;
    float2 size = uRes / uDensity;
    float t = uTime;
    float2 c1 = size * float2(0.30 + 0.12 * sin(t * 0.05), 0.28 + 0.08 * cos(t * 0.04));
    float2 c2 = size * float2(0.74 + 0.10 * cos(t * 0.035), 0.72 + 0.10 * sin(t * 0.045));
    const float cell = 22.0;
    float2 g = (floor(p / cell) + 0.5) * cell;
    float wave = max(ring(g, c1, t), ring(g, c2, t + 2.1));
    float r = 1.0 + 1.8 * wave;
    float d = length(p - g);
    float disc = 1.0 - smoothstep(r - px(), r + px(), d);
    half3 tint = mix(uInk.rgb, glowTint(), half(0.4 + 0.6 * wave));
    return liveOut(fragCoord, tint, disc * (0.45 + 1.0 * wave));
}
"""

private const val FLOW_THREADS_BODY = """
half4 main(float2 fragCoord) {
    float2 p = fragCoord / uDensity;
    float2 size = uRes / uDensity;
    float t = uTime;
    float x = p.x;
    float core = 0.0;
    float halo = 0.0;
    for (int i = 0; i < 12; i++) {
        float k = float(i);
        float b = step(5.5, k);
        float n = k - 6.0 * b;
        float base = size.y * mix(0.3, 0.68, b);
        float f1 = mix(0.0042, 0.0036, b);
        float f2 = mix(0.0105, 0.0088, b);
        float ph = t * mix(0.07, 0.05, b) + b * 2.7;
        float fan = (n - 2.5) * (7.0 + 6.0 * sin(x * 0.0031 + t * 0.045 + b * 1.9));
        float y = base + fan + 70.0 * sin(x * f1 + ph) + 22.0 * sin(x * f2 - ph * 1.3 + n * 0.2);
        float dy = 70.0 * f1 * cos(x * f1 + ph) + 22.0 * f2 * cos(x * f2 - ph * 1.3 + n * 0.2);
        float d = abs(p.y - y) / sqrt(1.0 + dy * dy);
        core = max(core, 1.0 - smoothstep(0.3, 0.3 + px() * 1.3, d));
        halo += exp(-d * d * 0.006) * 0.07;
    }
    float along = 0.5 + 0.5 * sin(x * 0.004 + t * 0.03);
    half3 tint = mix(uInk.rgb, glowTint(), half(0.55 + 0.45 * along));
    return liveOut(fragCoord, tint, max(core * 0.75, min(halo, 0.45)));
}
"""

private const val CONSTELLATION_BODY = """
const float CELL = 90.0;

float2 star(float2 cell, float t) {
    float2 h = hash22(cell);
    float2 wander = float2(sin(t * (0.05 + 0.04 * h.x) + h.y * 6.28), cos(t * (0.04 + 0.05 * h.y) + h.x * 6.28));
    return (cell + 0.2 + 0.6 * h + 0.12 * wander) * CELL;
}

float segment(float2 p, float2 a, float2 b) {
    float2 pa = p - a;
    float2 ba = b - a;
    float k = clamp(dot(pa, ba) / dot(ba, ba), 0.0, 1.0);
    return length(pa - ba * k);
}

float link(float2 p, float2 ca, float2 cb, float t) {
    float pair = hash21(ca + cb + abs(ca - cb) * 7.7);
    if (pair < 0.35) {
        return 0.0;
    }
    float on = smoothstep(0.35, 0.85, 0.5 + 0.5 * sin(t * 0.07 + pair * 31.0));
    if (on <= 0.0) {
        return 0.0;
    }
    float2 a = star(ca, t);
    float2 b = star(cb, t);
    float near = (1.0 - smoothstep(60.0, 110.0, length(a - b))) * on;
    if (near <= 0.0) {
        return 0.0;
    }
    return near * (1.0 - smoothstep(0.25, 0.25 + px() * 1.3, segment(p, a, b)));
}

half4 main(float2 fragCoord) {
    float2 p = fragCoord / uDensity;
    float t = uTime;
    float2 home = floor(p / CELL);
    float stars = 0.0;
    for (int j = -1; j <= 1; j++) {
        for (int i = -1; i <= 1; i++) {
            float2 c = home + float2(float(i), float(j));
            float2 s = star(c, t);
            float h = hash21(c + 5.3);
            float tw = 0.6 + 0.4 * sin(t * (0.35 + 0.3 * h) + h * 40.0);
            float r = 0.8 + 1.1 * h * h;
            float d = length(p - s);
            float core = 1.0 - smoothstep(r, r + px() * 1.5, d);
            stars = max(stars, tw * (core + 0.35 * exp(-d * d / (r * r * 9.0))));
        }
    }
    float lines = 0.0;
    for (int j = -1; j <= 1; j++) {
        for (int i = -1; i <= 1; i++) {
            if (i != 0 || j != 0) {
                lines = max(lines, link(p, home, home + float2(float(i), float(j)), t));
            }
        }
    }
    float2 l = home + float2(-1.0, 0.0);
    float2 u = home + float2(0.0, -1.0);
    float2 r = home + float2(1.0, 0.0);
    float2 d = home + float2(0.0, 1.0);
    lines = max(lines, link(p, l, u, t));
    lines = max(lines, link(p, u, r, t));
    lines = max(lines, link(p, r, d, t));
    lines = max(lines, link(p, d, l, t));
    half3 tint = mix(uInk.rgb, glowTint(), half(0.7));
    return liveOut(fragCoord, tint, max(stars * 1.5, lines * 0.7));
}
"""

private const val BOKEH_BODY = """
float layer(float2 p, float cell, float maxR, float blur, float speed, float seed, float t) {
    float2 q = p + float2(sin(t * 0.03 + seed) * 12.0, t * speed);
    float2 c = floor(q / cell);
    float2 h = hash22(c + seed);
    if (h.x >= 0.5) {
        return 0.0;
    }
    float r = maxR * (0.45 + 0.55 * h.y);
    float soft = max(r * blur, px() * 1.5);
    float reach = r + soft;
    float2 centre = c * cell + reach + (cell - 2.0 * reach) * hash22(c * 1.7 + seed + 3.1);
    float d = length(q - centre);
    float disc = 1.0 - smoothstep(r - soft, r + soft, d);
    float e = (d - r * 0.9) / (r * 0.12 + 0.5);
    float rim = exp(-e * e) * 0.35;
    float fade = 0.5 + 0.5 * sin(t * 0.2 + h.y * 30.0);
    return (disc * (0.4 + 0.25 * h.x) + rim * disc) * (0.35 + 0.65 * fade);
}

half4 main(float2 fragCoord) {
    float2 p = fragCoord / uDensity;
    float t = uTime;
    float far = layer(p, 70.0, 7.0, 0.5, 3.0, 1.3, t);
    float mid = layer(p, 130.0, 24.0, 0.18, 2.0, 7.9, t);
    float near = layer(p, 240.0, 52.0, 0.3, 1.2, 19.4, t);
    float a = far * 0.6 + mid * 0.7 + near * 0.75;
    float hue = smoothstep(0.35, 0.65, vnoise(p * 0.004 + t * 0.01));
    half3 tint = mix(glowTint(), uPartner.rgb, half(hue));
    return liveOut(fragCoord, tint, min(a, 1.0));
}
"""

private const val MATRIX_RAIN_BODY = """
uniform float uCell;

half4 main(float2 fc) {
    float d = max(uDensity, 1.0);
    float2 p = lvDp(fc);
    float cw = uCell;
    float ch = uCell * 1.3;
    float col = floor(p.x / cw);
    float row = floor(p.y / ch);
    float2 inCell = float2(fract(p.x / cw), fract(p.y / ch));
    float active = step(0.48, lvHash(float2(col, 3.7)));
    float speed = mix(1.2, 2.6, lvHash(float2(col, 11.3)));
    float rows = uRes.y / d / ch;
    float cycle = rows + mix(16.0, 40.0, lvHash(float2(col, 5.1)));
    float head = mod(uTime * speed + lvHash(float2(col, 8.1)) * cycle, cycle) - 4.0;
    float behind = head - row;
    float trail = mix(12.0, 26.0, lvHash(float2(col, 8.8)));
    float lit = active * step(0.0, behind) * exp(-behind / trail * 2.6);
    float isHead = active * step(0.0, behind) * (1.0 - step(1.0, behind));
    float2 g = (inCell - float2(0.2, 0.12)) / float2(0.6, 0.76);
    float inside = step(0.0, g.x) * step(g.x, 1.0) * step(0.0, g.y) * step(g.y, 1.0);
    float2 gb = g * float2(3.0, 5.0);
    float2 b = floor(gb);
    float epoch = floor(uTime * 0.45 + lvHash(float2(col, row)) * 7.0);
    float bit = step(0.42, lvHash(b + float2(col * 7.0 + epoch * 13.0, row * 5.0)));
    float2 blockPx = float2(0.6 * cw / 3.0, 0.76 * ch / 5.0) * d;
    float2 bf = fract(gb);
    float2 edge = min(bf, 1.0 - bf) * blockPx;
    float cover = smoothstep(0.25, 1.0, min(edge.x, edge.y));
    float glyph = inside * bit * cover;
    float gA = lvAmt(0.26) * lit * glyph;
    float kA = lvAmt(0.1) * isHead * glyph;
    return lvOut(lvLayer(kA, gA), fc);
}
"""

private const val OSCILLOSCOPE_BODY = """
uniform float uDiv;

float osWave(float x, float t) {
    return 0.55 * sin(x * 0.021 + t * 0.5) + 0.3 * sin(x * 0.047 - t * 0.7 + 1.3) + 0.15 * sin(x * 0.093 + t * 0.9);
}

float osSlope(float x, float t) {
    return 0.55 * 0.021 * cos(x * 0.021 + t * 0.5) + 0.3 * 0.047 * cos(x * 0.047 - t * 0.7 + 1.3)
        + 0.15 * 0.093 * cos(x * 0.093 + t * 0.9);
}

half4 main(float2 fc) {
    float d = max(uDensity, 1.0);
    float2 sz = uRes / d;
    float2 q = lvDp(fc) - sz * 0.5;
    float2 m = (fract(q / uDiv + 0.5) - 0.5) * uDiv * d;
    float grid = max(lvLine(m.x, 0.5), lvLine(m.y, 0.5));
    float fine = uDiv * 0.2;
    float2 t = (fract(q / fine + 0.5) - 0.5) * fine * d;
    float ticks = max(lvLine(t.x, 0.5) * (1.0 - step(3.0, abs(q.y))), lvLine(t.y, 0.5) * (1.0 - step(3.0, abs(q.x))));
    float axes = max(lvLine(q.x * d, 0.6), lvLine(q.y * d, 0.6));
    float graticule = max(grid * 0.45, max(axes * 0.8, ticks * 0.8));
    float amp = min(sz.y * 0.08, 64.0);
    float y = amp * osWave(q.x, uTime);
    float dy = amp * osSlope(q.x, uTime);
    float dist = abs(q.y - y) / sqrt(1.0 + dy * dy) * d;
    float core = lvLine(dist, 0.75 * d);
    float sig = 7.0 * d;
    float glow = exp(-dist * dist / (2.0 * sig * sig));
    float y2 = amp * osWave(q.x, uTime - 0.8);
    float dist2 = abs(q.y - y2) * d;
    float ghost = exp(-dist2 * dist2 / (2.0 * sig * sig * 0.5));
    float k = lvAmt(0.045) * graticule;
    float g = lvAmt(0.02) + lvAmt(0.2) * core + lvAmt(0.07) * glow + lvAmt(0.03) * ghost;
    return lvOut(lvLayer(k, g), fc);
}
"""

private const val RADAR_BODY = """
uniform float uRing;

half4 main(float2 fc) {
    float d = max(uDensity, 1.0);
    float2 sz = uRes / d;
    float2 q = lvDp(fc) - float2(sz.x * 0.5, sz.y * 0.42);
    float r = length(q);
    float ringD = (fract(r / uRing + 0.5) - 0.5) * uRing * d;
    float rings = lvLine(ringD, 0.55) * smoothstep(8.0, 30.0, r);
    float cross = max(lvLine(q.x * d, 0.5), lvLine(q.y * d, 0.5));
    float fade = 1.0 - smoothstep(0.35, 1.0, r / max(sz.y * 0.6, 1.0)) * 0.6;
    float scope = max(rings, cross * 0.6) * fade;
    float sweep = uTime * 0.33;
    float ang = atan(q.y, q.x);
    float behind = fract((sweep - ang) / LV_TAU);
    float beam = max(exp(-behind * 5.0), smoothstep(0.985, 1.0, behind)) * smoothstep(6.0, 40.0, r);
    float edgePx = min(behind, 1.0 - behind) * LV_TAU * r * d;
    float edge = lvLine(edgePx, 0.6) * smoothstep(6.0, 40.0, r) * fade;
    float cs = 36.0;
    float2 cc = floor(q / cs);
    float2 jit = (float2(lvHash(cc + 1.3), lvHash(cc + 2.9)) - 0.5) * cs * 0.6;
    float2 cp = (cc + 0.5) * cs + jit;
    float cBehindRaw = (sweep - atan(cp.y, cp.x)) / LV_TAU;
    float turn = floor(cBehindRaw);
    float cBehind = cBehindRaw - turn;
    float present = step(0.84, lvHash(cc + turn * 13.1)) * smoothstep(30.0, 50.0, length(cp));
    float cd = length(q - cp);
    float dotC = 1.0 - smoothstep(1.7 * d - 0.5, 1.7 * d + 0.5, cd * d);
    float halo = exp(-cd * cd / 20.0);
    float blip = present * exp(-cBehind * 3.5) * max(dotC, halo * 0.45);
    float k = lvAmt(0.05) * scope;
    float g = lvAmt(0.015) + lvAmt(0.045) * beam + lvAmt(0.07) * edge + lvAmt(0.22) * blip;
    return lvOut(lvLayer(k, g), fc);
}
"""
