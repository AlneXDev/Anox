package dev.anox.remote.ui.theme

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.ui.graphics.Color
import kotlin.math.max
import kotlin.math.min

/**
 * Transparent-background launcher icon presets paired to the active theme pack & accent.
 * Each entry corresponds to a `<activity-alias>` in `AndroidManifest.xml`.
 */
enum class LauncherIconVariant(val aliasClassName: String) {
    Flux("dev.anox.remote.LauncherFlux"),
    Mint("dev.anox.remote.LauncherMint"),
    Teal("dev.anox.remote.LauncherTeal"),
    Blue("dev.anox.remote.LauncherBlue"),
    Indigo("dev.anox.remote.LauncherIndigo"),
    Violet("dev.anox.remote.LauncherViolet"),
    Pink("dev.anox.remote.LauncherPink"),
    Coral("dev.anox.remote.LauncherCoral"),
    Amber("dev.anox.remote.LauncherAmber"),
    Mono("dev.anox.remote.LauncherMono"),
}

fun resolveLauncherIconVariant(
    pack: ThemePack,
    accent: ThemeAccent,
    resolvedAccentColor: Color,
): LauncherIconVariant {
    when (accent) {
        ThemeAccent.Match -> Unit
        ThemeAccent.Mint, ThemeAccent.Sage -> return LauncherIconVariant.Mint
        ThemeAccent.Teal -> return LauncherIconVariant.Teal
        ThemeAccent.Blue -> return LauncherIconVariant.Blue
        ThemeAccent.Indigo -> return LauncherIconVariant.Indigo
        ThemeAccent.Violet -> return LauncherIconVariant.Violet
        ThemeAccent.Pink -> return LauncherIconVariant.Pink
        ThemeAccent.Coral -> return LauncherIconVariant.Coral
        ThemeAccent.Amber -> return LauncherIconVariant.Amber
        ThemeAccent.Mono, ThemeAccent.Silver -> return LauncherIconVariant.Mono
    }

    return when (pack) {
        ThemePack.Flux -> LauncherIconVariant.Flux
        ThemePack.Forest, ThemePack.Everforest -> LauncherIconVariant.Mint
        ThemePack.Ocean, ThemePack.Mint, ThemePack.Solarized -> LauncherIconVariant.Teal
        ThemePack.Cobalt, ThemePack.Nord, ThemePack.OneDark, ThemePack.Github, ThemePack.Slate, ThemePack.Kanagawa -> LauncherIconVariant.Blue
        ThemePack.TokyoNight, ThemePack.NightOwl, ThemePack.Graphite -> LauncherIconVariant.Indigo
        ThemePack.Catppuccin, ThemePack.Dracula, ThemePack.Lavender, ThemePack.Palenight, ThemePack.Anox -> LauncherIconVariant.Violet
        ThemePack.RosePine, ThemePack.Sakura, ThemePack.Synthwave -> LauncherIconVariant.Pink
        ThemePack.Gruvbox, ThemePack.Sunset, ThemePack.Ayu -> LauncherIconVariant.Coral
        ThemePack.Monokai, ThemePack.Amber, ThemePack.Coffee -> LauncherIconVariant.Amber
        ThemePack.Paper, ThemePack.Midnight, ThemePack.HighContrast -> LauncherIconVariant.Mono
        ThemePack.Dynamic -> classifyColorBucket(resolvedAccentColor)
    }
}

private fun classifyColorBucket(c: Color): LauncherIconVariant {
    val mx = max(c.red, max(c.green, c.blue))
    val mn = min(c.red, min(c.green, c.blue))
    val delta = mx - mn
    val sat = if (mx > 1e-4f) delta / mx else 0f
    if (sat < 0.14f) return LauncherIconVariant.Mono

    var hue = when {
        delta < 1e-4f -> 0f
        mx == c.red -> 60f * (((c.green - c.blue) / delta) % 6f)
        mx == c.green -> 60f * (((c.blue - c.red) / delta) + 2f)
        else -> 60f * (((c.red - c.green) / delta) + 4f)
    }
    if (hue < 0f) hue += 360f

    return when {
        hue < 24f || hue >= 342f -> LauncherIconVariant.Coral
        hue < 56f -> LauncherIconVariant.Amber
        hue < 156f -> LauncherIconVariant.Mint
        hue < 194f -> LauncherIconVariant.Teal
        hue < 228f -> LauncherIconVariant.Blue
        hue < 258f -> LauncherIconVariant.Indigo
        hue < 296f -> LauncherIconVariant.Violet
        else -> LauncherIconVariant.Pink
    }
}

fun applyLauncherIcon(context: Context, target: LauncherIconVariant) {
    val pm = context.packageManager
    val pkg = context.packageName
    fun effectiveState(v: LauncherIconVariant): Int {
        val raw = pm.getComponentEnabledSetting(ComponentName(pkg, v.aliasClassName))
        return if (raw == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT) {
            if (v == LauncherIconVariant.Flux) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            } else {
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            }
        } else {
            raw
        }
    }

    val alreadyMatched = LauncherIconVariant.entries.all { v ->
        val expected = if (v == target) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        } else {
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        }
        effectiveState(v) == expected
    }
    if (alreadyMatched) return

    runCatching {
        pm.setComponentEnabledSetting(
            ComponentName(pkg, target.aliasClassName),
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            PackageManager.DONT_KILL_APP,
        )
        LauncherIconVariant.entries.forEach { v ->
            if (v != target && effectiveState(v) != PackageManager.COMPONENT_ENABLED_STATE_DISABLED) {
                pm.setComponentEnabledSetting(
                    ComponentName(pkg, v.aliasClassName),
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP,
                )
            }
        }
    }
}
