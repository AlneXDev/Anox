package dev.anox.remote.ui.theme

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

enum class ThemeMode(val label: String) {
    Dark("DARK"),
    Light("LIGHT"),
    System("SYSTEM");

    companion object {
        fun fromName(name: String?): ThemeMode =
            entries.firstOrNull { it.name == name } ?: Dark
    }
}

/** Six visual schools for surface styling. */
enum class SurfaceStyle(val id: String, val label: String) {
    Solid("solid", "SOLID"),
    Glass("glass", "GLASS"),
    Soft("soft", "SOFT"),
    Brutal("brutal", "BRUTAL"),
    Paper("paper", "PAPER"),
    Signal("signal", "SIGNAL");

    companion object {
        fun fromId(id: String?): SurfaceStyle =
            entries.firstOrNull { it.id == id || it.name == id } ?: Solid
    }
}

/** Glass material preset. */
enum class GlassLookStyle(val id: String, val label: String) {
    Glossy("glossy", "GLOSSY"),
    Clear("clear", "CLEAR"),
    Frosted("frosted", "FROSTED");

    companion object {
        fun fromId(id: String?): GlassLookStyle =
            entries.firstOrNull { it.id == id || it.name == id } ?: Glossy
    }
}

/** Fine-tune corner override (`Corners.kt`); `Auto` follows the active [SurfaceStyle]. */
enum class CornerStyle(val id: String, val label: String) {
    Auto("auto", "AUTO"),
    Round("round", "ROUND"),
    Soft("soft", "SOFT"),
    Sharp("sharp", "SHARP");

    companion object {
        fun fromId(id: String?): CornerStyle =
            entries.firstOrNull { it.id == id || it.name == id } ?: Auto
    }
}

/** Fine-tune spacing density (`Density.kt`). */
enum class UiDensity(val id: String, val label: String) {
    Comfortable("comfortable", "COMFORTABLE"),
    Compact("compact", "COMPACT");

    companion object {
        fun fromId(id: String?): UiDensity =
            entries.firstOrNull { it.id == id || it.name == id } ?: Comfortable
    }
}

/** In-app text size scale (`TextScalePolicy.kt`). */
enum class AppTextSize(val id: String, val label: String, val factor: Float) {
    Smallest("smallest", "XS", 0.85f),
    Small("small", "S", 0.92f),
    Normal("normal", "M", 1.0f),
    Large("large", "L", 1.15f);

    companion object {
        fun fromId(id: String?): AppTextSize =
            entries.firstOrNull { it.id == id || it.name == id } ?: Normal
    }
}

/** App motion level (`MotionPolicy.kt`). */
enum class MotionLevel(val id: String, val label: String) {
    Full("full", "FULL"),
    Calm("calm", "CALM"),
    Off("off", "OFF");

    companion object {
        fun fromId(id: String?): MotionLevel =
            entries.firstOrNull { it.id == id || it.name == id } ?: Full
    }
}

/**
 * All 15 live AGSL/Canvas background looks.
 */
enum class LiveBackgroundStyle(val id: String, val label: String, val fullRes: Boolean = false) {
    Aurora("aurora", "Aurora"),
    GlowSpill("glowSpill", "Glow spill"),
    Mesh("mesh", "Mesh"),
    Silk("silk", "Silk"),
    Topo("topo", "Topo", fullRes = true),
    LightRays("lightRays", "Light rays", fullRes = true),
    DotRipple("dotRipple", "Dot ripple", fullRes = true),
    FlowThreads("flowThreads", "Flow threads", fullRes = true),
    Constellation("constellation", "Constellation", fullRes = true),
    LiquidBlobs("liquidBlobs", "Liquid blobs"),
    MatrixRain("matrixRain", "Matrix rain", fullRes = true),
    Oscilloscope("oscilloscope", "Oscilloscope", fullRes = true),
    Radar("radar", "Radar", fullRes = true),
    Caustics("caustics", "Caustics"),
    Bokeh("bokeh", "Bokeh");

    companion object {
        val featured: List<LiveBackgroundStyle> = listOf(
            Aurora,
            GlowSpill,
            Mesh,
            Silk,
            Topo,
            LightRays,
            DotRipple,
        )

        fun fromId(id: String?): LiveBackgroundStyle =
            entries.firstOrNull { it.id == id || it.name == id } ?: Aurora
    }
}

/** Intensity multiplier for the live background (`LiveIntensity`). */
enum class LiveIntensity(val id: String, val label: String, val factor: Float) {
    Subtle("subtle", "SUBTLE", 0.70f),
    Normal("normal", "NORMAL", 1.0f),
    Bold("bold", "BOLD", 1.60f);

    companion object {
        fun fromId(id: String?): LiveIntensity =
            entries.firstOrNull { it.id == id || it.name == id } ?: Normal
    }
}

/** Active visual style behavior derived from [SurfaceStyle], [GlassLookStyle], [CornerStyle], and [UiDensity]. */
object AnoxStyle {
    var surfaceStyle by mutableStateOf(SurfaceStyle.Solid)
    var glassLook by mutableStateOf(GlassLookStyle.Glossy)
    var cornerStyle by mutableStateOf(CornerStyle.Auto)
    var density by mutableStateOf(UiDensity.Comfortable)
    var motionLevel by mutableStateOf(MotionLevel.Full)
    var textSize by mutableStateOf(AppTextSize.Normal)
    var liveBackgroundActive by mutableStateOf(false)

    val effectiveCorner: CornerStyle
        get() = if (cornerStyle != CornerStyle.Auto) {
            cornerStyle
        } else {
            when (surfaceStyle) {
                SurfaceStyle.Solid, SurfaceStyle.Glass, SurfaceStyle.Soft -> CornerStyle.Round
                SurfaceStyle.Brutal -> CornerStyle.Soft
                SurfaceStyle.Paper, SurfaceStyle.Signal -> CornerStyle.Sharp
            }
        }

    val isGlass: Boolean get() = surfaceStyle == SurfaceStyle.Glass
    val isBrutal: Boolean get() = surfaceStyle == SurfaceStyle.Brutal
    val isSoft: Boolean get() = surfaceStyle == SurfaceStyle.Soft
    val isPaper: Boolean get() = surfaceStyle == SurfaceStyle.Paper
    val isSignal: Boolean get() = surfaceStyle == SurfaceStyle.Signal
    val monoLabels: Boolean get() = surfaceStyle == SurfaceStyle.Brutal || surfaceStyle == SurfaceStyle.Paper
    val drawsHardShadow: Boolean get() = surfaceStyle == SurfaceStyle.Brutal || surfaceStyle == SurfaceStyle.Signal
    val disablesLiveBackground: Boolean get() = surfaceStyle == SurfaceStyle.Paper || surfaceStyle == SurfaceStyle.Signal
}

data class AnoxPaletteTokens(
    val base: Color,
    val raised: Color,
    val overlay: Color,
    val hairline: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val accent: Color,
    val accentPressed: Color,
    val onAccent: Color = Color.White,
    val partner: Color = accent,
    val onPartner: Color = Color.White,
    val attention: Color = Color(0xFFE0A23A),
    val success: Color,
    val danger: Color,
    val codeKeyword: Color = accent,
    val codeString: Color = Color(0xFFEC7E65),
    val codeType: Color = partner,
    val isFluidGradient: Boolean = false,
)

val DarkTokens = AnoxPaletteTokens(
    base = Color(0xFF0D0F12),
    raised = Color(0xFF171A1F),
    overlay = Color(0xFF20242B),
    hairline = Color(0xFF343942),
    textPrimary = Color(0xFFF2F4F7),
    textSecondary = Color(0xFFADB5C1),
    textTertiary = Color(0xFF8893A2),
    accent = Color(0xFFAB9AFF),
    accentPressed = Color(0xFF9582F5),
    onAccent = Color(0xFF0A0B0D),
    partner = Color(0xFF5AB0FF),
    onPartner = Color(0xFF0A0B0D),
    attention = Color(0xFFE0A23A),
    success = Color(0xFF34D399),
    danger = Color(0xFFF87171),
    codeKeyword = Color(0xFFAB9AFF),
    codeString = Color(0xFFEC7E65),
    codeType = Color(0xFF5AB0FF),
)

/** Deliberate daylight palette using the same structural contrast ratios and single accent. */
val LightTokens = AnoxPaletteTokens(
    base = Color(0xFFF5F6F8),
    raised = Color(0xFFFFFFFF),
    overlay = Color(0xFFECEEF2),
    hairline = Color(0xFFD9DDE4),
    textPrimary = Color(0xFF111318),
    textSecondary = Color(0xFF4B5563),
    textTertiary = Color(0xFF616B79),
    accent = Color(0xFF5C43CE),
    accentPressed = Color(0xFF4932B2),
    onAccent = Color.White,
    partner = Color(0xFF3A4FD1),
    onPartner = Color.White,
    attention = Color(0xFF6F4A03),
    success = Color(0xFF087953),
    danger = Color(0xFFDC2626),
    codeKeyword = Color(0xFF5C43CE),
    codeString = Color(0xFFB1432C),
    codeType = Color(0xFF3A4FD1),
)

/**
 * The single source of truth for the look of the app.
 */
object AnoxColor {
    internal var active by mutableStateOf(DarkTokens)

    val Base: Color get() = active.base
    val Raised: Color get() = active.raised
    val Overlay: Color get() = active.overlay
    val Hairline: Color get() = active.hairline

    val TextPrimary: Color get() = active.textPrimary
    val TextSecondary: Color get() = active.textSecondary
    val TextTertiary: Color get() = active.textTertiary

    val Accent: Color get() = active.accent
    val AccentPressed: Color get() = active.accentPressed
    val OnAccent: Color get() = active.onAccent
    val Partner: Color get() = active.partner
    val OnPartner: Color get() = active.onPartner
    val Attention: Color get() = active.attention
    val Success: Color get() = active.success
    val Danger: Color get() = active.danger
    val CodeKeyword: Color get() = active.codeKeyword
    val CodeString: Color get() = active.codeString
    val CodeType: Color get() = active.codeType
    val IsFluidGradient: Boolean get() = active.isFluidGradient
}

/** 4 dp grid (scales cleanly under Compact fine-tune). */
object AnoxSpace {
    private val scale: Float
        get() = if (AnoxStyle.density == UiDensity.Compact) 0.75f else 1f

    val xs: Dp get() = (4f * scale).dp
    val sm: Dp get() = (8f * scale).dp
    val md: Dp get() = (12f * scale).dp
    val lg: Dp get() = (16f * scale).dp
    /** Calm section separation (`Space.S5 = 20 dp`) between row groups (`KitSectionLabel`). */
    val section: Dp get() = (20f * scale).dp
    val xl: Dp get() = (24f * scale).dp
    val xxl: Dp get() = (32f * scale).dp
}

object AnoxRadius {
    val sm: Dp
        get() = when (AnoxStyle.effectiveCorner) {
            CornerStyle.Sharp -> if (AnoxStyle.isPaper) 0.dp else if (AnoxStyle.isSignal) 4.dp else 2.dp
            CornerStyle.Soft -> 8.dp
            else -> if (AnoxStyle.isGlass) 14.dp else 12.dp
        }
    val md: Dp
        get() = when (AnoxStyle.effectiveCorner) {
            CornerStyle.Sharp -> if (AnoxStyle.isPaper) 0.dp else if (AnoxStyle.isSignal) 4.dp else 2.dp
            CornerStyle.Soft -> 10.dp
            else -> if (AnoxStyle.isGlass) 18.dp else 16.dp
        }
    val lg: Dp
        get() = when (AnoxStyle.effectiveCorner) {
            CornerStyle.Sharp -> if (AnoxStyle.isPaper) 0.dp else 4.dp
            CornerStyle.Soft -> 14.dp
            else -> 24.dp
        }
}

/**
 * Motion constants (`Pulse` curve, `Quick`/`Standard`).
 * Every animation in the app respects [MotionLevel] (`Full`, `Calm`, `Off`).
 */
object AnoxMotion {
    const val SurfaceStiffness = 400f
    const val SurfaceDamping = 0.85f
    const val ContactFadeMs = 800

    /** Smooth deceleration curve (`Pulse`). */
    val Pulse = androidx.compose.animation.core.CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

    var reducedMotion by mutableStateOf(false)

    private val factor: Float
        get() = when {
            reducedMotion -> 0f
            AnoxStyle.motionLevel == MotionLevel.Off -> 0f
            AnoxStyle.motionLevel == MotionLevel.Calm -> 0.55f
            else -> 1f
        }

    val PressMs: Int get() = (110f * factor).toInt()
    val StateChangeMs: Int get() = (160f * factor).toInt()
    val StyleFadeMs: Int get() = (200f * factor).toInt()
    val PageMs: Int get() = (240f * factor).toInt()
    val PulsePeriodMs: Int get() = if (factor == 0f) 0 else 1800
}

/** Touch target and control geometry constants. */
object AnoxSize {
    val MinTouchTarget: Dp = 48.dp
    val StatusDot: Dp = 6.dp
    val Hairline: Dp = 1.dp
    val ContactRing: Dp = 22.dp

    val DockHeight: Dp = 56.dp
    val RowHeightOne: Dp = 56.dp
    val RowHeightTwo: Dp = 64.dp
    val IconTile: Dp = 40.dp

    val KeyHeight: Dp = 48.dp
    val FieldHeight: Dp = 52.dp
    val ButtonHeight: Dp = 48.dp

    val ToggleWidth: Dp = 52.dp
    val ToggleHeight: Dp = 32.dp
    val ToggleKnob: Dp = 24.dp
}
