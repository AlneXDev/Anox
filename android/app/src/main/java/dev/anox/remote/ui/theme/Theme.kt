package dev.anox.remote.ui.theme

import android.app.Activity
import android.provider.Settings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

private fun toDarkScheme(t: AnoxPaletteTokens) = darkColorScheme(
    primary = t.accent,
    onPrimary = t.onAccent,
    primaryContainer = t.accentPressed,
    onPrimaryContainer = t.textPrimary,
    background = t.base,
    onBackground = t.textPrimary,
    surface = t.raised,
    onSurface = t.textPrimary,
    surfaceContainer = t.overlay,
    surfaceContainerHigh = t.overlay,
    onSurfaceVariant = t.textSecondary,
    outline = t.hairline,
    outlineVariant = t.hairline,
    error = t.danger,
)

private fun toLightScheme(t: AnoxPaletteTokens) = lightColorScheme(
    primary = t.accent,
    onPrimary = t.onAccent,
    primaryContainer = t.accentPressed,
    onPrimaryContainer = t.onAccent,
    background = t.base,
    onBackground = t.textPrimary,
    surface = t.raised,
    onSurface = t.textPrimary,
    surfaceContainer = t.overlay,
    surfaceContainerHigh = t.overlay,
    onSurfaceVariant = t.textSecondary,
    outline = t.hairline,
    outlineVariant = t.hairline,
    error = t.danger,
)

private fun buildTypography(textSize: AppTextSize, style: SurfaceStyle): Typography {
    val scale = textSize.factor
    val chromeScale = minOf(scale, 1.3f)
    val labelFamily = if (style == SurfaceStyle.Brutal || style == SurfaceStyle.Paper) {
        FontFamily.Monospace
    } else {
        FontFamily.SansSerif
    }
    // Style weight distinction: Glass adds gentle legibility weight,
    // Brutal goes punchy Bold/ExtraBold, Solid/Soft keep restrained Medium/Regular weights.
    val rowTitleWeight = when (style) {
        SurfaceStyle.Brutal -> FontWeight.SemiBold
        SurfaceStyle.Glass, SurfaceStyle.Signal -> FontWeight.Medium
        else -> FontWeight.Medium
    }
    val bodyWeight = when (style) {
        SurfaceStyle.Brutal -> FontWeight.Medium
        else -> FontWeight.Normal
    }
    val firmWeight = when (style) {
        SurfaceStyle.Brutal -> FontWeight.Bold
        SurfaceStyle.Glass, SurfaceStyle.Signal -> FontWeight.SemiBold
        else -> FontWeight.Medium
    }
    val titleWeight = if (style == SurfaceStyle.Brutal) FontWeight.ExtraBold else FontWeight.SemiBold

    return Typography(
        displaySmall = TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontWeight = titleWeight,
            fontSize = (28f * scale).sp,
            lineHeight = (34f * scale).sp,
            letterSpacing = (-0.5).sp,
        ),
        titleLarge = TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontWeight = titleWeight,
            fontSize = (22f * scale).sp,
            lineHeight = (28f * scale).sp,
            letterSpacing = (-0.3).sp,
        ),
        titleMedium = TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontWeight = titleWeight,
            fontSize = (17f * scale).sp,
            lineHeight = (22f * scale).sp,
            letterSpacing = (-0.1).sp,
        ),
        /** Primary list/row title (`TypeRole.RowTitle`: clear visual lead over descriptions & labels). */
        bodyLarge = TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontWeight = rowTitleWeight,
            fontSize = (16f * scale).sp,
            lineHeight = (22f * scale).sp,
        ),
        /** Supporting copy / input text / secondary metadata. */
        bodyMedium = TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontWeight = bodyWeight,
            fontSize = (14.5f * scale).sp,
            lineHeight = (20f * scale).sp,
        ),
        /** Primary button & action labels. */
        labelLarge = TextStyle(
            fontFamily = labelFamily,
            fontWeight = firmWeight,
            fontSize = (14.5f * chromeScale).sp,
            lineHeight = (18f * chromeScale).sp,
        ),
        /** Section labels & compact action chips (`TypeRole.Label`). */
        labelMedium = TextStyle(
            fontFamily = labelFamily,
            fontWeight = firmWeight,
            fontSize = (12.5f * chromeScale).sp,
            lineHeight = (16f * chromeScale).sp,
            letterSpacing = if (labelFamily == FontFamily.Monospace) 0.7.sp else 0.15.sp,
        ),
        /** Secondary chips, dock items, tabular counters (minimum 11.5 sp for legibility). */
        labelSmall = TextStyle(
            fontFamily = labelFamily,
            fontWeight = firmWeight,
            fontSize = (11.5f * chromeScale).sp,
            lineHeight = (14f * chromeScale).sp,
            letterSpacing = if (labelFamily == FontFamily.Monospace) 0.5.sp else 0.1.sp,
        ),
    )
}

/** Tabular numerals, so readouts stop jittering as digits change. */
val TabularNumbers = TextStyle(fontFeatureSettings = "tnum")

@Composable
fun AnoxTheme(
    themeMode: ThemeMode = ThemeMode.Dark,
    themePack: ThemePack = ThemePack.Anox,
    themeAccent: ThemeAccent = ThemeAccent.Match,
    oledBlack: Boolean = false,
    surfaceStyle: SurfaceStyle = SurfaceStyle.Solid,
    glassLook: GlassLookStyle = GlassLookStyle.Glossy,
    cornerStyle: CornerStyle = CornerStyle.Auto,
    density: UiDensity = UiDensity.Comfortable,
    textSize: AppTextSize = AppTextSize.Normal,
    motionLevel: MotionLevel = MotionLevel.Full,
    liveBackground: Boolean = false,
    reducedMotionOverride: Boolean = false,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val useDark = when (themeMode) {
        ThemeMode.Dark -> true
        ThemeMode.Light -> false
        ThemeMode.System -> systemDark
    }
    val context = LocalContext.current
    val view = LocalView.current
    val systemReduced = remember(context) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) == 0f
        }.getOrDefault(false)
    }
    val effectiveMotion = when {
        systemReduced || reducedMotionOverride || motionLevel == MotionLevel.Off -> MotionLevel.Off
        else -> motionLevel
    }
    val tokens = remember(themePack, themeAccent, useDark, oledBlack, surfaceStyle) {
        ThemeCatalog.resolve(
            pack = themePack,
            accent = themeAccent,
            dark = useDark,
            oledBlack = oledBlack,
            style = surfaceStyle,
            context = context,
        )
    }
    val typography = remember(textSize, surfaceStyle) {
        buildTypography(textSize, surfaceStyle)
    }
    val liveActive = liveBackground &&
        surfaceStyle != SurfaceStyle.Paper &&
        surfaceStyle != SurfaceStyle.Signal &&
        !(useDark && oledBlack)

    if (AnoxColor.active != tokens) AnoxColor.active = tokens
    val isOff = effectiveMotion == MotionLevel.Off
    if (AnoxMotion.reducedMotion != isOff) AnoxMotion.reducedMotion = isOff
    if (AnoxStyle.surfaceStyle != surfaceStyle) AnoxStyle.surfaceStyle = surfaceStyle
    if (AnoxStyle.glassLook != glassLook) AnoxStyle.glassLook = glassLook
    if (AnoxStyle.cornerStyle != cornerStyle) AnoxStyle.cornerStyle = cornerStyle
    if (AnoxStyle.density != density) AnoxStyle.density = density
    if (AnoxStyle.motionLevel != effectiveMotion) AnoxStyle.motionLevel = effectiveMotion
    if (AnoxStyle.textSize != textSize) AnoxStyle.textSize = textSize
    if (AnoxStyle.liveBackgroundActive != liveActive) AnoxStyle.liveBackgroundActive = liveActive

    LaunchedEffect(useDark, view) {
        val window = (view.context as? Activity)?.window
        if (window != null) {
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !useDark
            controller.isAppearanceLightNavigationBars = !useDark
        }
    }

    MaterialTheme(
        colorScheme = if (useDark) toDarkScheme(tokens) else toLightScheme(tokens),
        typography = typography,
        content = content,
    )
}
