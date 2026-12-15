package dev.anox.remote.ui.theme

import android.content.Context
import android.os.Build
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Theme catalog for Anox:
 * curated dark/light specs, palette derivations, accent swatches, and Android 12+ Material You.
 */
enum class ThemePack(val id: String, val label: String) {
    Flux("flux", "Flux"),
    Forest("forest", "Forest"),
    Graphite("graphite", "Graphite"),
    Catppuccin("catppuccin", "Catppuccin"),
    Nord("nord", "Nord"),
    Dracula("dracula", "Dracula"),
    TokyoNight("tokyoNight", "Tokyo Night"),
    Gruvbox("gruvbox", "Gruvbox"),
    RosePine("rosePine", "Rosé Pine"),
    Solarized("solarized", "Solarized"),
    Anox("anox", "Anox"),
    OneDark("oneDark", "One Dark"),
    Monokai("monokai", "Monokai"),
    Everforest("everforest", "Everforest"),
    Kanagawa("kanagawa", "Kanagawa"),
    Ayu("ayu", "Ayu"),
    NightOwl("nightOwl", "Night Owl"),
    Github("github", "GitHub"),
    Palenight("palenight", "Palenight"),
    Synthwave("synthwave", "Synthwave"),
    Cobalt("cobalt", "Cobalt"),
    Midnight("midnight", "Midnight"),
    Paper("paper", "Paper"),
    Ocean("ocean", "Ocean"),
    Sunset("sunset", "Sunset"),
    Sakura("sakura", "Sakura"),
    Lavender("lavender", "Lavender"),
    Mint("mint", "Mint"),
    Coffee("coffee", "Coffee"),
    Slate("slate", "Slate"),
    Amber("amber", "Amber"),
    HighContrast("highContrast", "High contrast"),
    Dynamic("dynamic", "Material You");

    companion object {
        /** Featured packs shown first in compact grids. */
        val featured: List<ThemePack> = listOf(
            Flux,
            Forest,
            Graphite,
            Nord,
            Catppuccin,
            Dracula,
            TokyoNight,
            Gruvbox,
            RosePine,
        )

        fun fromId(id: String?): ThemePack =
            entries.firstOrNull { it.id == id || it.name == id } ?: Flux
    }
}

/**
 * Accent swatches and editorial ink roles.
 */
enum class ThemeAccent(
    val id: String,
    val label: String,
    val darkColor: Color?,
    val lightColor: Color?,
) {
    Match("match", "Match theme", null, null),
    Mint("mint", "Mint", Color(0xFF3DDC8A), Color(0xFF087F43)),
    Teal("teal", "Teal", Color(0xFF3CCFCF), Color(0xFF0D7377)),
    Blue("blue", "Blue", Color(0xFF5AB0FF), Color(0xFF1F6FEB)),
    Violet("violet", "Violet", Color(0xFFC7A6FF), Color(0xFF6D4AFF)),
    Pink("pink", "Pink", Color(0xFFF2A7E6), Color(0xFFAD2E99)),
    Mono("mono", "Mono", Color(0xFFF1F2F4), Color(0xFF262B36)),
    Silver("silver", "Silver", Color(0xFFB9BDC6), Color(0xFF5A606C)),
    Indigo("indigo", "Indigo", Color(0xFF7E9AFF), Color(0xFF3A4FD1)),
    Sage("sage", "Sage", Color(0xFF90AA8D), Color(0xFF5B7457)),
    Coral("coral", "Coral", Color(0xFFEC7E65), Color(0xFFB1432C)),
    Amber("amber", "Amber", Color(0xFFE0A23A), Color(0xFFB27901));

    fun colorFor(dark: Boolean): Color? = if (dark) darkColor else lightColor

    companion object {
        val studioSwatches: List<ThemeAccent> = listOf(
            Match, Mint, Teal, Blue, Violet, Pink, Mono, Silver, Indigo, Sage,
        )

        fun fromId(id: String?): ThemeAccent = when (id) {
            "anox" -> Violet
            "sky" -> Blue
            else -> entries.firstOrNull { it.id == id || it.name == id } ?: Match
        }
    }
}

private data class PackSource(
    val background: Long,
    val text: Long,
    val primary: Long,
    val secondary: Long,
    val seedTertiary: Long,
    val success: Long? = null,
)

private data class DualPackSource(
    val dark: PackSource,
    val light: PackSource,
)

private data class CuratedPaletteSpec(
    val primary: Long,
    val secondary: Long,
    val tertiary: Long,
    val onSurface: Long,
    val background: Long,
    val success: Long,
)

private data class DualCuratedSpec(
    val dark: CuratedPaletteSpec,
    val light: CuratedPaletteSpec,
)

object ThemeCatalog {

    private const val LIGHT_GROUND_TINT = 0.08
    private const val LIGHT_CONTROL_STEP = 0.06
    private const val LIGHT_CONTROL_TINT = 0.09
    private const val LIGHT_HAIRLINE_ALPHA = 0.16f
    private const val ACCENT_MIN_HUE_DISTANCE = 15.0
    private const val ACCENT_MIN_DELTA_E = 10.0

    /** Graphite dark/light base palettes. */
    private val graphiteDark = AnoxPaletteTokens(
        base = Color(0xFF1F1E1C),
        raised = Color(0xFF252420),
        overlay = Color(0xFF2C2B28),
        hairline = Color(0x1AF3F1EC),
        textPrimary = Color(0xFFF3F1EC),
        textSecondary = Color(0xFFB9BEC6),
        textTertiary = Color(0xFFB9BEC6),
        accent = Color(0xFF7E9AFF),
        accentPressed = Color(0xFF6B86EB),
        onAccent = Color(0xFF1F1E1C),
        partner = Color(0xFF6BA8D9),
        onPartner = Color(0xFF1F1E1C),
        attention = Color(0xFFE0A23A),
        success = Color(0xFF90AA8D),
        danger = Color(0xFFF87171),
        codeKeyword = Color(0xFF7E9AFF),
        codeString = Color(0xFFEC7E65),
        codeType = Color(0xFF6BA8D9),
    )

    private val graphiteLight = AnoxPaletteTokens(
        base = Color(0xFFF3F1EC),
        raised = Color(0xFFF8F7F4),
        overlay = Color(0xFFFFFFFF),
        hairline = Color(0x1A1F1E1C),
        textPrimary = Color(0xFF1F1E1C),
        textSecondary = Color(0xFF4F5359),
        textTertiary = Color(0xFF54524E),
        accent = Color(0xFF3A4FD1),
        accentPressed = Color(0xFF2E3FA8),
        onAccent = Color.White,
        partner = Color(0xFF3071A1),
        onPartner = Color.White,
        attention = Color(0xFF6F4A03),
        success = Color(0xFF5B7457),
        danger = Color(0xFFDC2626),
        codeKeyword = Color(0xFF3A4FD1),
        codeString = Color(0xFFB1432C),
        codeType = Color(0xFF3071A1),
    )

    /** Hand-curated dual-mode theme palettes. */
    private val curatedSpecs: Map<ThemePack, DualCuratedSpec> = mapOf(
        ThemePack.Flux to DualCuratedSpec(
            dark = CuratedPaletteSpec(0xFF5CEEE0, 0xFFA4FA68, 0xFF39D2FF, 0xFFF0F9F8, 0xFF071115, 0xFF4CE892),
            light = CuratedPaletteSpec(0xFF0B9E9A, 0xFF38C759, 0xFF1BA6D8, 0xFF0D1D1F, 0xFFECFBF7, 0xFF16A34A),
        ),
        ThemePack.Catppuccin to DualCuratedSpec(
            dark = CuratedPaletteSpec(0xFFCBA6F7, 0xFFB4BEFE, 0xFFF2B7C0, 0xFFCDD6F4, 0xFF181825, 0xFFA6E3A1),
            light = CuratedPaletteSpec(0xFF8839EF, 0xFF565FA8, 0xFF7F525B, 0xFF4C4F69, 0xFFEFF1F5, 0xFF40A02B),
        ),
        ThemePack.Gruvbox to DualCuratedSpec(
            dark = CuratedPaletteSpec(0xFFFE8019, 0xFFFABD2F, 0xFFCBC992, 0xFFEBDBB2, 0xFF1D2021, 0xFFB8BB26),
            light = CuratedPaletteSpec(0xFFAF3A03, 0xFFB57614, 0xFF695E2F, 0xFF3C3836, 0xFFFBF1C7, 0xFF79740E),
        ),
        ThemePack.Solarized to DualCuratedSpec(
            dark = CuratedPaletteSpec(0xFF268BD2, 0xFF2AA198, 0xFFD3BFE6, 0xFF93A1A1, 0xFF00212A, 0xFF859900),
            light = CuratedPaletteSpec(0xFF1E6FA8, 0xFF2AA198, 0xFF6F5678, 0xFF586E75, 0xFFFDF6E3, 0xFF859900),
        ),
    )

    /** Generated dual-mode palette seed specs. */
    private val generatedSpecs: Map<ThemePack, DualPackSource> = mapOf(
        ThemePack.Dracula to DualPackSource(
            dark = PackSource(0xFF282A36, 0xFFF8F8F2, 0xFFBD93F9, 0xFFFF79C6, 0xFFF2B7C2, 0xFF50FA7B),
            light = PackSource(0xFFF8F8F2, 0xFF282A36, 0xFF7C4DDB, 0xFFC2185B, 0xFF7E525E),
        ),
        ThemePack.Nord to DualPackSource(
            dark = PackSource(0xFF2E3440, 0xFFECEFF4, 0xFF88C0D0, 0xFF81A1C1, 0xFFBFC4EB, 0xFFA3BE8C),
            light = PackSource(0xFFECEFF4, 0xFF2E3440, 0xFF3B6EA8, 0xFF4C7A8A, 0xFF6C5677),
        ),
        ThemePack.TokyoNight to DualPackSource(
            dark = PackSource(0xFF1A1B26, 0xFFC0CAF5, 0xFF7AA2F7, 0xFFBB9AF7, 0xFFDFBBDE, 0xFF9ECE6A),
            light = PackSource(0xFFE1E2E7, 0xFF343B58, 0xFF2E7DE9, 0xFF9854F1, 0xFF705574),
        ),
        ThemePack.OneDark to DualPackSource(
            dark = PackSource(0xFF282C34, 0xFFD7DAE0, 0xFF61AFEF, 0xFFC678DD, 0xFFD2BFE7, 0xFF98C379),
            light = PackSource(0xFFFAFAFA, 0xFF383A42, 0xFF4078F2, 0xFFA626A4, 0xFF735471),
        ),
        ThemePack.Monokai to DualPackSource(
            dark = PackSource(0xFF272822, 0xFFF8F8F2, 0xFFFD971F, 0xFF66D9EF, 0xFFC2CC99, 0xFFA6E22E),
            light = PackSource(0xFFFAF8F2, 0xFF272822, 0xFFC2570C, 0xFF0E7490, 0xFF646032),
        ),
        ThemePack.RosePine to DualPackSource(
            dark = PackSource(0xFF191724, 0xFFE0DEF4, 0xFFC4A7E7, 0xFFEBBCBA, 0xFFF2B7C1, 0xFF9CCFD8),
            light = PackSource(0xFFFAF4ED, 0xFF575279, 0xFF907AA9, 0xFFD7827E, 0xFF805159),
        ),
        ThemePack.Everforest to DualPackSource(
            dark = PackSource(0xFF2D353B, 0xFFD3C6AA, 0xFFA7C080, 0xFF7FBBB3, 0xFFA0D0CA, 0xFFA7C080),
            light = PackSource(0xFFFDF6E3, 0xFF5C6A72, 0xFF5F8A1E, 0xFF3A94C5, 0xFF386662),
        ),
        ThemePack.Kanagawa to DualPackSource(
            dark = PackSource(0xFF1F1F28, 0xFFDCD7BA, 0xFF7E9CD8, 0xFF957FB8, 0xFFDEBCDF, 0xFF98BB6C),
            light = PackSource(0xFFF2ECBC, 0xFF545464, 0xFF4D699B, 0xFF624C83, 0xFF705574),
        ),
        ThemePack.Ayu to DualPackSource(
            dark = PackSource(0xFF0B0E14, 0xFFBFBDB6, 0xFFE6B450, 0xFF39BAE6, 0xFFB2CFA7, 0xFFAAD94C),
            light = PackSource(0xFFFCFCFC, 0xFF5C6166, 0xFFC77700, 0xFF2B7BB9, 0xFF57633A),
        ),
        ThemePack.NightOwl to DualPackSource(
            dark = PackSource(0xFF011627, 0xFFD6DEEB, 0xFF82AAFF, 0xFFC792EA, 0xFFDFBBDE, 0xFFADDB67),
            light = PackSource(0xFFFBFBFB, 0xFF403F53, 0xFF1F6FB5, 0xFF994CC3, 0xFF6B5778),
        ),
        ThemePack.Github to DualPackSource(
            dark = PackSource(0xFF0D1117, 0xFFE6EDF3, 0xFF4493F8, 0xFFA371F7, 0xFFDBBCE1, 0xFF3FB950),
            light = PackSource(0xFFFFFFFF, 0xFF1F2328, 0xFF0969DA, 0xFF8250DF, 0xFF715574),
        ),
        ThemePack.Palenight to DualPackSource(
            dark = PackSource(0xFF292D3E, 0xFFD0D6F0, 0xFFC792EA, 0xFF89DDFF, 0xFFF4B7BA),
            light = PackSource(0xFFF4F3FA, 0xFF3B3F58, 0xFF7C4DFF, 0xFF0086B3, 0xFF7D5261),
        ),
        ThemePack.Synthwave to DualPackSource(
            dark = PackSource(0xFF241B2F, 0xFFF4EEFF, 0xFFFF7EDB, 0xFF36F9F6, 0xFFF7BB97, 0xFF72F1B8),
            light = PackSource(0xFFFBF5FF, 0xFF2A1B3D, 0xFFC2189B, 0xFF007A87, 0xFF805434),
        ),
        ThemePack.Cobalt to DualPackSource(
            dark = PackSource(0xFF193549, 0xFFE1EFFF, 0xFFFFC600, 0xFF80FCFF, 0xFFA8D0AC, 0xFF3AD900),
            light = PackSource(0xFFF2F8FF, 0xFF14324A, 0xFF0B63C5, 0xFF007B8A, 0xFF6B5778),
        ),
        ThemePack.Midnight to DualPackSource(
            dark = PackSource(0xFF000000, 0xFFEDEDED, 0xFF8AB4F8, 0xFFB0BEC5, 0xFFDFBBDF),
            light = PackSource(0xFFFFFFFF, 0xFF111111, 0xFF1A56DB, 0xFF455A64, 0xFF715472),
        ),
        ThemePack.Paper to DualPackSource(
            dark = PackSource(0xFF121212, 0xFFE8E6E3, 0xFFD6C7A1, 0xFFA8B5A0, 0xFFB0CFB4),
            light = PackSource(0xFFFBF9F4, 0xFF1C1917, 0xFF44403C, 0xFF57534E, 0xFF4D6547),
        ),
        ThemePack.Forest to DualPackSource(
            dark = PackSource(0xFF0D1513, 0xFFE5EFEB, 0xFF78D7A8, 0xFF9EC9DA, 0xFF9ACFB5),
            light = PackSource(0xFFF4F8F6, 0xFF142B22, 0xFF146B47, 0xFF345E73, 0xFF3A656B),
        ),
        ThemePack.Ocean to DualPackSource(
            dark = PackSource(0xFF0A1929, 0xFFD7E6F5, 0xFF4FC3F7, 0xFF80CBC4, 0xFFC5C3EC),
            light = PackSource(0xFFF1F8FD, 0xFF0F2A43, 0xFF0277BD, 0xFF00796B, 0xFF65587B),
        ),
        ThemePack.Sunset to DualPackSource(
            dark = PackSource(0xFF1F1410, 0xFFF6E3D7, 0xFFFF8A5B, 0xFFFFC078, 0xFFD4C78E),
            light = PackSource(0xFFFFF7F1, 0xFF3A1F14, 0xFFC2410C, 0xFFB45309, 0xFF6A5E2F),
        ),
        ThemePack.Sakura to DualPackSource(
            dark = PackSource(0xFF22161C, 0xFFF8E1EA, 0xFFF48FB1, 0xFFCE93D8, 0xFFEFBD94),
            light = PackSource(0xFFFFF5F8, 0xFF3D1F2B, 0xFFC2185B, 0xFF8E24AA, 0xFF7A5733),
        ),
        ThemePack.Lavender to DualPackSource(
            dark = PackSource(0xFF1A1726, 0xFFE6E1F7, 0xFFB39DDB, 0xFF9FA8DA, 0xFFF1B7C5),
            light = PackSource(0xFFF8F6FE, 0xFF2A2340, 0xFF6A4BC4, 0xFF4F5BB5, 0xFF7D5261),
        ),
        ThemePack.Mint to DualPackSource(
            dark = PackSource(0xFF10201D, 0xFFDBF1EC, 0xFF5EEAD4, 0xFF7DD3FC, 0xFFACCAE5),
            light = PackSource(0xFFF1FBF9, 0xFF12332D, 0xFF0F766E, 0xFF0369A1, 0xFF47617A),
        ),
        ThemePack.Coffee to DualPackSource(
            dark = PackSource(0xFF1C1612, 0xFFEBDDCF, 0xFFD4A373, 0xFFC9ADA7, 0xFFC0CC9A),
            light = PackSource(0xFFFAF5EF, 0xFF33261C, 0xFF8B5E34, 0xFF7A5C58, 0xFF5A6238),
        ),
        ThemePack.Slate to DualPackSource(
            dark = PackSource(0xFF0F172A, 0xFFE2E8F0, 0xFF38BDF8, 0xFFA5B4FC, 0xFFCAC1E9),
            light = PackSource(0xFFF8FAFC, 0xFF0F172A, 0xFF2563EB, 0xFF4F46E5, 0xFF745470),
        ),
        ThemePack.Amber to DualPackSource(
            dark = PackSource(0xFF1A1608, 0xFFF3EBD3, 0xFFFFCA28, 0xFFFFAB40, 0xFFAECFAC),
            light = PackSource(0xFFFFFBF0, 0xFF33290A, 0xFF9A6700, 0xFFB45309, 0xFF506440),
        ),
        ThemePack.HighContrast to DualPackSource(
            dark = PackSource(0xFF000000, 0xFFFFFFFF, 0xFFFFEB3B, 0xFF80D8FF, 0xFFA7D0B7, 0xFF69F0AE),
            light = PackSource(0xFFFFFFFF, 0xFF000000, 0xFF0037A6, 0xFF6A00A8, 0xFF75546F),
        ),
    )

    private val resolvedCache = HashMap<Long, AnoxPaletteTokens>(64)

    fun resolve(
        pack: ThemePack,
        accent: ThemeAccent,
        dark: Boolean,
        oledBlack: Boolean,
        style: SurfaceStyle = SurfaceStyle.Solid,
        context: Context? = null,
    ): AnoxPaletteTokens {
        val effectiveDark = dark || oledBlack
        val key = if (pack == ThemePack.Dynamic) {
            -1L
        } else {
            ((pack.ordinal.toLong() shl 16) or
                (accent.ordinal.toLong() shl 8) or
                (style.ordinal.toLong() shl 2) or
                (if (effectiveDark) 2L else 0L) or
                (if (oledBlack) 1L else 0L))
        }
        if (key >= 0L) {
            resolvedCache[key]?.let { return it }
        }

        val base = when {
            pack == ThemePack.Anox -> if (effectiveDark) DarkTokens else LightTokens
            pack == ThemePack.Graphite -> if (effectiveDark) graphiteDark else graphiteLight
            pack == ThemePack.Dynamic -> deriveDynamic(effectiveDark, context)
                ?: (if (effectiveDark) graphiteDark else graphiteLight)
            pack in curatedSpecs -> {
                val pair = curatedSpecs.getValue(pack)
                val spec = if (effectiveDark) pair.dark else pair.light
                deriveRoles(
                    accent = Color(spec.primary.toInt()),
                    ground = Color(spec.background.toInt()),
                    dark = effectiveDark,
                    text = Color(spec.onSurface.toInt()),
                    success = Color(spec.success.toInt()),
                    partners = listOf(Color(spec.secondary.toInt()), Color(spec.tertiary.toInt())),
                    themed = true,
                )
            }
            else -> {
                val pair = generatedSpecs.getValue(pack)
                packRecipeRoles(if (effectiveDark) pair.dark else pair.light, effectiveDark)
            }
        }

        val withAccent = accent.colorFor(effectiveDark)?.let { overrideColor ->
            val a = guardAccent(overrideColor, listOf(base.base, base.raised), effectiveDark)
            val p = guardAccent(overrideColor, listOf(base.base, base.raised), effectiveDark)
            base.copy(
                accent = a,
                accentPressed = lerp(a, if (effectiveDark) Color.Black else Color.White, 0.16f),
                onAccent = onColorFor(a),
                partner = p,
                onPartner = onColorFor(p),
            )
        } ?: base

        val saverAdjusted = if (effectiveDark && oledBlack) {
            withAccent.copy(
                base = Color.Black,
                raised = lerp(withAccent.raised, Color.Black, 0.30f),
                overlay = lerp(withAccent.overlay, Color.Black, 0.30f),
            )
        } else {
            withAccent
        }

        val styled = adjustForStyle(saverAdjusted, style, effectiveDark, oledBlack)
        val result = if (pack == ThemePack.Flux && accent == ThemeAccent.Match) {
            styled.copy(isFluidGradient = true)
        } else {
            styled
        }
        if (key >= 0L) resolvedCache[key] = result
        return result
    }

    /** Derives a full token palette from a seed recipe. */
    private fun packRecipeRoles(t: PackSource, dark: Boolean): AnoxPaletteTokens {
        val bg = Color(t.background.toInt())
        val text = Color(t.text.toInt())
        val far = if (dark) Color.White else Color.Black
        fun step(d: Float, l: Float) = if (dark) d else l
        val surface = if (dark) lerp(bg, text, 0.04f) else lerp(bg, Color.White, 0.6f)
        val low = lerp(bg, text, step(0.06f, 0.04f))
        val mid = lerp(bg, text, step(0.09f, 0.07f))
        val high = lerp(bg, text, step(0.13f, 0.10f))
        val grounds = listOf(bg, surface, low, mid, high)
        val fg = readableStep(text, grounds, 7.0, far)
        val primary = readableStep(Color(t.primary.toInt()), listOf(bg, surface), 3.0, far)
        val secondary = readableStep(Color(t.secondary.toInt()), listOf(bg, surface), 3.0, far)
        val defaultOk = if (dark) Color(0xFF86D8A5) else Color(0xFF1E7A44)
        val success = readableStep(t.success?.let { Color(it.toInt()) } ?: defaultOk, listOf(bg, surface), 3.0, far)
        return deriveRoles(
            accent = primary,
            ground = bg,
            dark = dark,
            text = fg,
            success = success,
            partners = listOf(secondary, Color(t.seedTertiary.toInt())),
            themed = true,
        )
    }

    /** Derives readable foreground, container, partner, and syntax roles from ground + accent. */
    private fun deriveRoles(
        accent: Color,
        ground: Color,
        dark: Boolean,
        text: Color,
        success: Color,
        partners: List<Color>,
        themed: Boolean,
    ): AnoxPaletteTokens {
        val far = if (dark) Color.White else Color.Black
        val defaults = if (dark) graphiteDark else graphiteLight
        val lightTheme = themed && !dark
        val g = if (lightTheme) lerp(ground, accent, LIGHT_GROUND_TINT.toFloat()) else ground
        val surface1: Color
        val surface2: Color
        val surface3: Color
        if (dark) {
            surface1 = lerp(g, text, 0.035f)
            surface2 = lerp(g, text, 0.065f)
            surface3 = lerp(g, text, 0.11f)
        } else {
            surface1 = lerp(g, Color.White, 0.8f)
            surface2 = surface1
            surface3 = if (lightTheme) {
                lerp(lerp(g, text, LIGHT_CONTROL_STEP.toFloat()), accent, LIGHT_CONTROL_TINT.toFloat())
            } else {
                lerp(g, text, 0.05f)
            }
        }
        val surfaces = listOf(g, surface1, surface2, surface3)
        val text1 = readableBinary(text, surfaces, 7.0, far)
        val text2 = readableBinary(
            lerp(text1, g, if (dark) 0.36f else if (lightTheme) 0.22f else 0.30f),
            surfaces,
            4.5,
            far,
        )
        val text3 = readableBinary(
            lerp(text1, g, if (dark) 0.46f else if (lightTheme) 0.32f else 0.40f),
            surfaces,
            4.5,
            far,
        )
        val a = guardAccent(accent, listOf(g, surface1), dark)
        val att = readableBinary(defaults.attention, listOf(g, surface1), 4.5, far)
        val ok = readableBinary(success, listOf(g, surface1), 4.5, far)
        fun usable(c: Color): Boolean =
            hueDistance(c, att) >= ACCENT_MIN_HUE_DISTANCE &&
                deltaE2000(c, att) >= ACCENT_MIN_DELTA_E &&
                deltaE2000(c, a) >= ACCENT_MIN_DELTA_E
        val candidates = partners + listOf(defaults.codeKeyword, defaults.codeType)
        val partnerHue = candidates.firstOrNull(::usable) ?: defaults.codeKeyword
        val p = guardAccent(partnerHue, listOf(g, surface1), dark)

        return AnoxPaletteTokens(
            base = g,
            raised = surface1,
            overlay = surface2,
            hairline = if (lightTheme) text1.copy(alpha = LIGHT_HAIRLINE_ALPHA) else lerp(g, text1, 0.14f),
            textPrimary = text1,
            textSecondary = text2,
            textTertiary = text3,
            accent = a,
            accentPressed = lerp(a, if (dark) Color.Black else Color.White, 0.16f),
            onAccent = onColorFor(a),
            partner = p,
            onPartner = onColorFor(p),
            attention = att,
            success = ok,
            danger = if (dark) DarkTokens.danger else LightTokens.danger,
            codeKeyword = readableBinary(defaults.codeKeyword, listOf(surface1, surface2), 4.5, far),
            codeString = readableBinary(defaults.codeString, listOf(surface1, surface2), 4.5, far),
            codeType = readableBinary(defaults.codeType, listOf(surface1, surface2), 4.5, far),
        )
    }

    private fun adjustForStyle(
        tokens: AnoxPaletteTokens,
        style: SurfaceStyle,
        dark: Boolean,
        oledBlack: Boolean,
    ): AnoxPaletteTokens = when (style) {
        SurfaceStyle.Solid -> tokens
        SurfaceStyle.Glass -> tokens.copy(
            hairline = tokens.textPrimary.copy(alpha = if (dark) 0.18f else 0.14f),
        )
        SurfaceStyle.Soft -> {
            val ink = tokens.textPrimary.copy(alpha = 1f)
            val ground = if (dark && oledBlack) Color.Black else lerp(tokens.base, ink, if (dark) 0.045f else 0.03f)
            val raised = if (dark && oledBlack) tokens.raised else ground
            val overlay = lerp(ground, ink, if (dark) 0.04f else 0.03f)
            tokens.copy(
                base = ground,
                raised = raised,
                overlay = overlay,
                hairline = tokens.textTertiary.copy(alpha = 0.28f),
            )
        }
        SurfaceStyle.Brutal -> {
            val paper = if (dark) Color(0xFF1F1E1C) else Color(0xFFF3F1EC)
            val ground = if (dark && oledBlack) Color.Black else lerp(tokens.base, paper, 0.35f)
            val inkEdge = tokens.textPrimary.copy(alpha = if (dark) 0.85f else 0.92f)
            tokens.copy(
                base = ground,
                raised = lerp(tokens.raised, paper, 0.35f),
                overlay = lerp(ground, tokens.textPrimary, 0.06f),
                hairline = inkEdge,
            )
        }
        SurfaceStyle.Paper -> {
            val ink = tokens.textPrimary.copy(alpha = 1f)
            val ground = when {
                dark && oledBlack -> Color.Black
                dark -> lerp(tokens.base, ink, 0.02f)
                else -> lerp(lerp(tokens.raised, ink, 0.04f), Color(0xFFE0A23A), 0.04f)
            }
            tokens.copy(
                base = ground,
                raised = ground,
                overlay = lerp(ground, ink, if (dark) 0.08f else 0.05f),
                hairline = ink.copy(alpha = 0.20f),
            )
        }
        SurfaceStyle.Signal -> {
            val sigGround = if (dark) Color(0xFF12110E) else Color(0xFFEFE9DA)
            val sigSlip = if (dark) Color(0xFF221F19) else Color(0xFFFBF9F2)
            val sigRule = if (dark) Color(0xFF3F3A30) else Color(0xFFCDC3A9)
            val base = if (dark && oledBlack) Color.Black else sigGround
            tokens.copy(
                base = base,
                raised = sigSlip,
                overlay = lerp(base, tokens.textPrimary, if (dark) 0.09f else 0.07f),
                hairline = sigRule,
                attention = if (dark) Color(0xFFFF8A7F) else Color(0xFFA8231C),
            )
        }
    }

    private fun deriveDynamic(dark: Boolean, context: Context?): AnoxPaletteTokens? {
        if (context == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
        val bg = Color(
            context.getColor(
                if (dark) android.R.color.system_neutral1_900 else android.R.color.system_neutral1_50,
            ),
        )
        val fg = Color(
            context.getColor(
                if (dark) android.R.color.system_neutral1_50 else android.R.color.system_neutral1_900,
            ),
        )
        val primary = Color(
            context.getColor(
                if (dark) android.R.color.system_accent1_200 else android.R.color.system_accent1_600,
            ),
        )
        val secondary = Color(
            context.getColor(
                if (dark) android.R.color.system_accent2_200 else android.R.color.system_accent2_600,
            ),
        )
        val tertiary = Color(
            context.getColor(
                if (dark) android.R.color.system_accent3_200 else android.R.color.system_accent3_600,
            ),
        )
        val ok = if (dark) Color(0xFF86D8A5) else Color(0xFF1E7A44)
        return deriveRoles(
            accent = primary,
            ground = bg,
            dark = dark,
            text = fg,
            success = ok,
            partners = listOf(secondary, tertiary),
            themed = true,
        )
    }

    private fun readableStep(color: Color, grounds: List<Color>, minRatio: Double, toward: Color): Color {
        var result = color
        var t = 0f
        while (t <= 1f) {
            result = lerp(color, toward, t)
            if (grounds.all { contrast(result, it) >= minRatio }) break
            t += 0.04f
        }
        return result
    }

    private fun readableBinary(color: Color, grounds: List<Color>, minRatio: Double, toward: Color): Color {
        if (grounds.all { contrast(color, it) >= minRatio }) return color
        var lo = 0f
        var hi = 1f
        repeat(16) {
            val mid = (lo + hi) * 0.5f
            if (grounds.all { contrast(lerp(color, toward, mid), it) >= minRatio }) hi = mid else lo = mid
        }
        return lerp(color, toward, hi)
    }

    private fun guardAccent(accent: Color, surfaces: List<Color>, dark: Boolean): Color {
        val far = if (dark) Color.White else Color.Black
        return readableBinary(accent, surfaces, 3.0, far)
    }

    private fun onColorFor(bg: Color): Color {
        val cWhite = contrast(Color.White, bg)
        val cBlack = contrast(Color.Black, bg)
        return if (cWhite >= cBlack) Color.White else Color(0xFF121212)
    }

    private fun contrast(a: Color, b: Color): Double {
        val la = a.luminance().toDouble()
        val lb = b.luminance().toDouble()
        val hi = max(la, lb)
        val lo = min(la, lb)
        return (hi + 0.05) / (lo + 0.05)
    }

    private fun hueOf(c: Color): Double {
        val mx = max(c.red, max(c.green, c.blue)).toDouble()
        val mn = min(c.red, min(c.green, c.blue)).toDouble()
        val d = mx - mn
        if (d < 1e-6) return 0.0
        val h = when {
            mx == c.red.toDouble() -> ((c.green - c.blue) / d) % 6.0
            mx == c.green.toDouble() -> (c.blue - c.red) / d + 2.0
            else -> (c.red - c.green) / d + 4.0
        }
        return ((h * 60.0) + 360.0) % 360.0
    }

    private fun hueDistance(a: Color, b: Color): Double {
        val d = abs(hueOf(a) - hueOf(b))
        return min(d, 360.0 - d)
    }

    private fun deltaE2000(c1: Color, c2: Color): Double {
        fun lin(v: Float): Double {
            val d = v.toDouble()
            return if (d <= 0.04045) d / 12.92 else ((d + 0.055) / 1.055).pow(2.4)
        }
        fun lab(c: Color): DoubleArray {
            val r = lin(c.red)
            val g = lin(c.green)
            val b = lin(c.blue)
            val x = (r * 0.4124564 + g * 0.3575761 + b * 0.1804375) / 0.95047
            val y = (r * 0.2126729 + g * 0.7151522 + b * 0.0721750)
            val z = (r * 0.0193339 + g * 0.1191920 + b * 0.9503041) / 1.08883
            fun f(t: Double) = if (t > 0.008856) t.pow(1.0 / 3.0) else (7.787 * t + 16.0 / 116.0)
            val fx = f(x); val fy = f(y); val fz = f(z)
            return doubleArrayOf(116.0 * fy - 16.0, 500.0 * (fx - fy), 200.0 * (fy - fz))
        }
        val lab1 = lab(c1); val lab2 = lab(c2)
        val c1v = sqrt(lab1[1] * lab1[1] + lab1[2] * lab1[2])
        val c2v = sqrt(lab2[1] * lab2[1] + lab2[2] * lab2[2])
        val cBar = (c1v + c2v) / 2.0
        val cBar7 = cBar.pow(7.0)
        val g = 0.5 * (1.0 - sqrt(cBar7 / (cBar7 + 25.0.pow(7.0))))
        val a1p = (1.0 + g) * lab1[1]; val a2p = (1.0 + g) * lab2[1]
        val c1p = sqrt(a1p * a1p + lab1[2] * lab1[2]); val c2p = sqrt(a2p * a2p + lab2[2] * lab2[2])
        val h1p = (atan2(lab1[2], a1p) * 180.0 / PI + 360.0) % 360.0
        val h2p = (atan2(lab2[2], a2p) * 180.0 / PI + 360.0) % 360.0
        val dLp = lab2[0] - lab1[0]
        val dCp = c2p - c1p
        var dh = h2p - h1p
        if (c1p * c2p == 0.0) dh = 0.0 else if (dh > 180.0) dh -= 360.0 else if (dh < -180.0) dh += 360.0
        val dHp = 2.0 * sqrt(c1p * c2p) * sin(dh * PI / 360.0)
        val lBarp = (lab1[0] + lab2[0]) / 2.0
        val cBarp = (c1p + c2p) / 2.0
        val hBarp = when {
            c1p * c2p == 0.0 -> h1p + h2p
            abs(h1p - h2p) <= 180.0 -> (h1p + h2p) / 2.0
            h1p + h2p < 360.0 -> (h1p + h2p + 360.0) / 2.0
            else -> (h1p + h2p - 360.0) / 2.0
        }
        val t = 1.0 - 0.17 * cos((hBarp - 30.0) * PI / 180.0) +
            0.24 * cos((2.0 * hBarp) * PI / 180.0) +
            0.32 * cos((3.0 * hBarp + 6.0) * PI / 180.0) -
            0.20 * cos((4.0 * hBarp - 63.0) * PI / 180.0)
        val dTheta = 30.0 * exp(-((hBarp - 275.0) / 25.0).pow(2.0))
        val cBarp7 = cBarp.pow(7.0)
        val rc = 2.0 * sqrt(cBarp7 / (cBarp7 + 25.0.pow(7.0)))
        val sl = 1.0 + 0.015 * (lBarp - 50.0).pow(2.0) / sqrt(20.0 + (lBarp - 50.0).pow(2.0))
        val sc = 1.0 + 0.045 * cBarp
        val sh = 1.0 + 0.015 * cBarp * t
        val rt = -sin(2.0 * dTheta * PI / 180.0) * rc
        return sqrt(
            (dLp / sl).pow(2.0) + (dCp / sc).pow(2.0) + (dHp / sh).pow(2.0) +
                rt * (dCp / sc) * (dHp / sh),
        )
    }
}
