package dev.anox.remote.ui

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.os.BatteryManager

enum class FeedbackSurface(val key: String, val label: String) {
    Pad("pad", "PAD"),
    Keys("keys", "KEYS"),
    Gamepad("gamepad", "GAME"),
    Screen("screen", "VIEW"),
    Media("media", "MEDIA"),
    Web("web", "WEB"),
    Apps("apps", "APPS"),
    Clip("clip", "CLIP"),
    Deck("deck", "DECK"),
    System("system", "PC");
}

data class SurfaceFeedback(
    val haptic: Boolean = true,
    val visual: Boolean = false,
)

data class FeedbackConfig(
    val perSurface: Map<FeedbackSurface, SurfaceFeedback> = defaultMap(),
    val clickSound: Boolean = false,
    val lowBatteryGuard: Boolean = true,
) {
    fun forSurface(surface: FeedbackSurface): SurfaceFeedback =
        perSurface[surface] ?: SurfaceFeedback()

    fun withSurface(surface: FeedbackSurface, value: SurfaceFeedback): FeedbackConfig =
        copy(perSurface = perSurface + (surface to value))

    fun save(prefs: SharedPreferences) {
        prefs.edit().apply {
            putBoolean(PREF_CLICK_SOUND, clickSound)
            putBoolean(PREF_LOW_BATT_GUARD, lowBatteryGuard)
            FeedbackSurface.entries.forEach { surface ->
                val item = forSurface(surface)
                putBoolean("fb.${surface.key}.haptic", item.haptic)
                putBoolean("fb.${surface.key}.visual", item.visual)
            }
        }.apply()
    }

    companion object {
        private const val PREF_CLICK_SOUND = "fb.click_sound"
        private const val PREF_LOW_BATT_GUARD = "fb.low_battery_guard"

        fun defaultMap(): Map<FeedbackSurface, SurfaceFeedback> =
            FeedbackSurface.entries.associateWith { SurfaceFeedback() }

        fun load(prefs: SharedPreferences): FeedbackConfig = FeedbackConfig(
            perSurface = FeedbackSurface.entries.associateWith { surface ->
                SurfaceFeedback(
                    haptic = prefs.getBoolean("fb.${surface.key}.haptic", true),
                    visual = prefs.getBoolean("fb.${surface.key}.visual", false),
                )
            },
            clickSound = prefs.getBoolean(PREF_CLICK_SOUND, false),
            lowBatteryGuard = prefs.getBoolean(PREF_LOW_BATT_GUARD, true),
        )

        fun isLowBattery(context: Context): Boolean {
            val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                ?: return false
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
            val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL
            if (charging || level < 0 || scale <= 0) return false
            return (level * 100f / scale) <= 15f
        }
    }
}
