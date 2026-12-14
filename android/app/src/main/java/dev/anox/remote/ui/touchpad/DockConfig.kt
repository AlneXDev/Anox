package dev.anox.remote.ui.touchpad

import android.content.SharedPreferences

enum class Surface(val label: String, val id: String) {
    Pad("PAD", "pad"),
    Keys("KEYS", "keys"),
    Gamepad("GAME", "gamepad"),
    Screen("VIEW", "screen"),
    Media("MEDIA", "media"),
    Web("WEB", "web"),
    Apps("APPS", "apps"),
    Clip("CLIP", "clip"),
    Deck("DECK", "deck"),
    System("PC", "system");

    companion object {
        fun fromId(id: String): Surface? = entries.firstOrNull { it.id == id }
    }
}

/**
 * Customizable dock order, hidden surfaces, left-handed mirror option, and foreground-aware
 * auto-ordering so the right surface moves toward the thumb when switching PC apps.
 */
data class DockConfig(
    val order: List<Surface> = Surface.entries.toList(),
    val hidden: Set<Surface> = emptySet(),
    val autoOrder: Boolean = true,
    val leftHanded: Boolean = false,
) {
    fun visibleSurfaces(foregroundExe: String?): List<Surface> {
        val base = order.filter { it !in hidden }.ifEmpty { listOf(Surface.Pad) }
        val ordered = if (autoOrder) applyForegroundOrder(base, foregroundExe) else base
        return if (leftHanded) ordered.reversed() else ordered
    }

    fun move(surface: Surface, delta: Int): DockConfig {
        val list = order.toMutableList()
        val idx = list.indexOf(surface)
        if (idx < 0) return this
        val target = (idx + delta).coerceIn(0, list.lastIndex)
        if (target == idx) return this
        list.removeAt(idx)
        list.add(target, surface)
        return copy(order = list)
    }

    fun toggleHidden(surface: Surface): DockConfig {
        if (surface == Surface.Pad) return this
        val next = if (surface in hidden) hidden - surface else hidden + surface
        return copy(hidden = next)
    }

    fun save(prefs: SharedPreferences) {
        prefs.edit().apply {
            putString(PREF_ORDER, order.joinToString(",") { it.id })
            putString(PREF_HIDDEN, hidden.joinToString(",") { it.id })
            putBoolean(PREF_AUTO_ORDER, autoOrder)
            putBoolean(PREF_LEFT_HANDED, leftHanded)
        }.apply()
    }

    companion object {
        private const val PREF_ORDER = "dock.order"
        private const val PREF_HIDDEN = "dock.hidden"
        private const val PREF_AUTO_ORDER = "dock.auto_order"
        private const val PREF_LEFT_HANDED = "dock.left_handed"

        fun load(prefs: SharedPreferences): DockConfig {
            val savedOrder = prefs.getString(PREF_ORDER, null)
                ?.split(",")
                ?.mapNotNull(Surface::fromId)
                .orEmpty()
            val fullOrder = (savedOrder + Surface.entries).distinct()
            val savedHidden = prefs.getString(PREF_HIDDEN, null)
                ?.split(",")
                ?.mapNotNull(Surface::fromId)
                ?.filterNot { it == Surface.Pad }
                ?.toSet()
                .orEmpty()
            return DockConfig(
                order = fullOrder,
                hidden = savedHidden,
                autoOrder = prefs.getBoolean(PREF_AUTO_ORDER, true),
                leftHanded = prefs.getBoolean(PREF_LEFT_HANDED, false),
            )
        }

        private fun applyForegroundOrder(base: List<Surface>, exe: String?): List<Surface> {
            val target = when (exe?.lowercase()) {
                "chrome.exe", "msedge.exe", "firefox.exe", "brave.exe", "opera.exe", "vivaldi.exe" ->
                    Surface.Web
                "spotify.exe", "vlc.exe", "mpv.exe", "musicbee.exe", "foobar2000.exe" ->
                    Surface.Media
                "obs64.exe", "obs32.exe", "discord.exe", "code.exe", "blender.exe", "powerpnt.exe" ->
                    Surface.Deck
                else -> return base
            }
            if (target !in base || base.firstOrNull() == target) return base
            val mutable = base.toMutableList()
            mutable.remove(target)
            val insertAt = if (mutable.firstOrNull() == Surface.Pad) 1 else 0
            mutable.add(insertAt, target)
            return mutable
        }
    }
}
