package dev.anox.remote.ui.theme

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.ui.graphics.Color

/**
 * Always-white Light Alabaster launcher icon presets configurable in Settings -> Appearance.
 * Each entry corresponds to a `<activity-alias>` in `AndroidManifest.xml` and applies cleanly on `onStop()`.
 */
enum class LauncherIconVariant(
    val id: String,
    val label: String,
    val aliasClassName: String,
    val startColor: Color,
    val endColor: Color,
) {
    Flux("flux", "Flux", "dev.anox.remote.LauncherFlux", Color(0xFF00D4FF), Color(0xFFA6FF3A)),
    Mint("mint", "Mint", "dev.anox.remote.LauncherMint", Color(0xFF0E9F6E), Color(0xFF6EE7B7)),
    Teal("teal", "Teal", "dev.anox.remote.LauncherTeal", Color(0xFF0D9488), Color(0xFF3CCFCF)),
    Blue("blue", "Blue", "dev.anox.remote.LauncherBlue", Color(0xFF2563EB), Color(0xFF5AB0FF)),
    Indigo("indigo", "Indigo", "dev.anox.remote.LauncherIndigo", Color(0xFF4F46E5), Color(0xFF7E9AFF)),
    Violet("violet", "Violet", "dev.anox.remote.LauncherViolet", Color(0xFF7C3AED), Color(0xFFC7A6FF)),
    Pink("pink", "Pink", "dev.anox.remote.LauncherPink", Color(0xFFDB2777), Color(0xFFF2A7E6)),
    Coral("coral", "Coral", "dev.anox.remote.LauncherCoral", Color(0xFFEA580C), Color(0xFFFB923C)),
    Amber("amber", "Amber", "dev.anox.remote.LauncherAmber", Color(0xFFD97706), Color(0xFFE0A23A)),
    Mono("mono", "Mono", "dev.anox.remote.LauncherMono", Color(0xFF181C24), Color(0xFF606A7E)),
    ;

    companion object {
        fun fromId(id: String?): LauncherIconVariant =
            entries.firstOrNull { it.id == id || it.name == id } ?: Flux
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

    try {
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
    } catch (_: SecurityException) {
    } catch (_: IllegalArgumentException) {
    }
}
