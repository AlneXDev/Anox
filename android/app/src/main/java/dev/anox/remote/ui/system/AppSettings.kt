package dev.anox.remote.ui.system

import android.content.SharedPreferences
import dev.anox.remote.ui.theme.AppTextSize
import dev.anox.remote.ui.theme.CornerStyle
import dev.anox.remote.ui.theme.GlassLookStyle
import dev.anox.remote.ui.theme.LauncherIconVariant
import dev.anox.remote.ui.theme.LiveBackgroundStyle
import dev.anox.remote.ui.theme.LiveIntensity
import dev.anox.remote.ui.theme.MotionLevel
import dev.anox.remote.ui.theme.SurfaceStyle
import dev.anox.remote.ui.theme.ThemeAccent
import dev.anox.remote.ui.theme.ThemeMode
import dev.anox.remote.ui.theme.ThemePack
import dev.anox.remote.ui.theme.UiDensity

data class AppSettings(
    val keepScreenOn: Boolean = false,
    val lockPortrait: Boolean = false,
    val autoReconnect: Boolean = true,
    val autoConnectOnLaunch: Boolean = true,
    val wifiOnlyPower: Boolean = true,
    val hardwareVolumeButtons: Boolean = true,
    val edgeWrap: Boolean = false,
    val gyroEnabled: Boolean = false,
    val gyroSensitivity: Float = 1.0f,
    val themeMode: ThemeMode = ThemeMode.Dark,
    val themePack: ThemePack = ThemePack.Flux,
    val themeAccent: ThemeAccent = ThemeAccent.Match,
    val oledBlack: Boolean = false,
    val surfaceStyle: SurfaceStyle = SurfaceStyle.Glass,
    val glassLook: GlassLookStyle = GlassLookStyle.Frosted,
    val cornerStyle: CornerStyle = CornerStyle.Auto,
    val density: UiDensity = UiDensity.Comfortable,
    val liveBackground: Boolean = true,
    val liveStyle: LiveBackgroundStyle = LiveBackgroundStyle.Mesh,
    val liveIntensity: LiveIntensity = LiveIntensity.Normal,
    val textSize: AppTextSize = AppTextSize.Normal,
    val motionLevel: MotionLevel = MotionLevel.Full,
    val reducedMotion: Boolean = false,
    val onboardingDone: Boolean = false,
    val appIconStyle: AppIconStyle = AppIconStyle.RealIcons,
    val launcherIcon: LauncherIconVariant = LauncherIconVariant.Flux,
) {
    fun save(prefs: SharedPreferences) {
        prefs.edit().apply {
            putBoolean(PREF_KEEP_SCREEN, keepScreenOn)
            putBoolean(PREF_LOCK_PORTRAIT, lockPortrait)
            putBoolean(PREF_AUTO_RECONNECT, autoReconnect)
            putBoolean(PREF_AUTO_CONNECT_LAUNCH, autoConnectOnLaunch)
            putBoolean(PREF_WIFI_POWER, wifiOnlyPower)
            putBoolean(PREF_HW_VOL, hardwareVolumeButtons)
            putBoolean(PREF_EDGE_WRAP, edgeWrap)
            putFloat(PREF_GYRO_SENS, gyroSensitivity)
            putString(PREF_THEME, themeMode.name)
            putString(PREF_THEME_PACK, themePack.id)
            putString(PREF_THEME_ACCENT, themeAccent.id)
            putBoolean(PREF_OLED_BLACK, oledBlack)
            putString(PREF_SURFACE_STYLE, surfaceStyle.id)
            putString(PREF_GLASS_LOOK, glassLook.id)
            putString(PREF_CORNER_STYLE, cornerStyle.id)
            putString(PREF_DENSITY, density.id)
            putBoolean(PREF_LIVE_BG, liveBackground)
            putString(PREF_LIVE_STYLE, liveStyle.id)
            putString(PREF_LIVE_INTENSITY, liveIntensity.id)
            putString(PREF_TEXT_SIZE, textSize.id)
            putString(PREF_MOTION_LEVEL, motionLevel.id)
            putBoolean(PREF_REDUCED_MOTION, reducedMotion || motionLevel == MotionLevel.Off)
            putBoolean(PREF_ONBOARDING_DONE, onboardingDone)
            putString(PREF_APP_ICON_STYLE, appIconStyle.id)
            putString(PREF_LAUNCHER_ICON, launcherIcon.id)
        }.apply()
    }

    companion object {
        private const val PREF_KEEP_SCREEN = "app.keep_screen_on"
        private const val PREF_LOCK_PORTRAIT = "app.lock_portrait"
        private const val PREF_ORIENTATION_MIGRATED = "app.orientation_v2"
        private const val PREF_AUTO_RECONNECT = "app.auto_reconnect"
        private const val PREF_AUTO_CONNECT_LAUNCH = "app.auto_connect_launch"
        private const val PREF_WIFI_POWER = "app.wifi_only_power"
        private const val PREF_HW_VOL = "app.hw_volume_buttons"
        private const val PREF_EDGE_WRAP = "app.edge_wrap"
        private const val PREF_GYRO_SENS = "app.gyro_sens"
        private const val PREF_THEME = "app.theme"
        private const val PREF_THEME_PACK = "app.theme_pack"
        private const val PREF_THEME_ACCENT = "app.theme_accent"
        private const val PREF_OLED_BLACK = "app.oled_black"
        private const val PREF_SURFACE_STYLE = "app.surface_style"
        private const val PREF_GLASS_LOOK = "app.glass_look"
        private const val PREF_CORNER_STYLE = "app.corner_style"
        private const val PREF_DENSITY = "app.density"
        private const val PREF_LIVE_BG = "app.live_background"
        private const val PREF_LIVE_STYLE = "app.live_style"
        private const val PREF_LIVE_INTENSITY = "app.live_intensity"
        private const val PREF_TEXT_SIZE = "app.text_size"
        private const val PREF_MOTION_LEVEL = "app.motion_level"
        private const val PREF_REDUCED_MOTION = "app.reduced_motion"
        private const val PREF_ONBOARDING_DONE = "app.onboarding_done"
        private const val PREF_APP_ICON_STYLE = "app.icon_style"
        private const val PREF_LAUNCHER_ICON = "app.launcher_icon"

        fun load(prefs: SharedPreferences): AppSettings {
            val reducedLegacy = prefs.getBoolean(PREF_REDUCED_MOTION, false)
            val savedMotion = prefs.getString(PREF_MOTION_LEVEL, null)
            val motion = if (savedMotion != null) {
                MotionLevel.fromId(savedMotion)
            } else if (reducedLegacy) {
                MotionLevel.Off
            } else {
                MotionLevel.Full
            }
            if (!prefs.getBoolean(PREF_ORIENTATION_MIGRATED, false)) {
                val editor = prefs.edit().putBoolean(PREF_ORIENTATION_MIGRATED, true)
                if (!prefs.contains(PREF_LOCK_PORTRAIT)) {
                    editor.putBoolean(PREF_LOCK_PORTRAIT, false)
                }
                editor.apply()
            }
            return AppSettings(
                keepScreenOn = prefs.getBoolean(PREF_KEEP_SCREEN, false),
                lockPortrait = prefs.getBoolean(PREF_LOCK_PORTRAIT, false),
                autoReconnect = prefs.getBoolean(PREF_AUTO_RECONNECT, true),
                autoConnectOnLaunch = prefs.getBoolean(PREF_AUTO_CONNECT_LAUNCH, true),
                wifiOnlyPower = prefs.getBoolean(PREF_WIFI_POWER, true),
                hardwareVolumeButtons = prefs.getBoolean(PREF_HW_VOL, true),
                edgeWrap = prefs.getBoolean(PREF_EDGE_WRAP, false),
                gyroEnabled = false,
                gyroSensitivity = prefs.getFloat(PREF_GYRO_SENS, 1.0f).coerceIn(0.4f, 2.4f),
                themeMode = ThemeMode.fromName(prefs.getString(PREF_THEME, null)),
                themePack = ThemePack.fromId(prefs.getString(PREF_THEME_PACK, ThemePack.Flux.id)),
                themeAccent = ThemeAccent.fromId(prefs.getString(PREF_THEME_ACCENT, ThemeAccent.Match.id)),
                oledBlack = prefs.getBoolean(PREF_OLED_BLACK, false),
                surfaceStyle = SurfaceStyle.fromId(prefs.getString(PREF_SURFACE_STYLE, SurfaceStyle.Glass.id)),
                glassLook = GlassLookStyle.fromId(prefs.getString(PREF_GLASS_LOOK, GlassLookStyle.Frosted.id)),
                cornerStyle = CornerStyle.fromId(prefs.getString(PREF_CORNER_STYLE, null)),
                density = UiDensity.fromId(prefs.getString(PREF_DENSITY, null)),
                liveBackground = prefs.getBoolean(PREF_LIVE_BG, true),
                liveStyle = LiveBackgroundStyle.fromId(prefs.getString(PREF_LIVE_STYLE, LiveBackgroundStyle.Mesh.id)),
                liveIntensity = LiveIntensity.fromId(prefs.getString(PREF_LIVE_INTENSITY, LiveIntensity.Normal.id)),
                textSize = AppTextSize.fromId(prefs.getString(PREF_TEXT_SIZE, null)),
                motionLevel = motion,
                reducedMotion = reducedLegacy,
                onboardingDone = prefs.getBoolean(PREF_ONBOARDING_DONE, false),
                appIconStyle = AppIconStyle.fromId(prefs.getString(PREF_APP_ICON_STYLE, null)),
                launcherIcon = LauncherIconVariant.fromId(prefs.getString(PREF_LAUNCHER_ICON, null)),
            )
        }
    }
}

enum class AppIconStyle(val id: String, val label: String) {
    RealIcons("real", "App icons"),
    Monograms("monograms", "Monograms"),
    ;

    companion object {
        fun fromId(id: String?): AppIconStyle =
            entries.firstOrNull { it.id == id } ?: RealIcons
    }
}
