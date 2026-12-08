package dev.anox.remote.ui

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.SoundEffectConstants
import android.view.View
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The felt (and optionally visual/audible) half of the interface.
 *
 * Haptics remain the default; per-surface switches and the low-battery guard can mute
 * haptics or add a subtle visual echo without altering surface layout.
 */
class Tactile(private val view: View) {

    @Volatile var hapticsEnabled: Boolean = true
    @Volatile var visualEchoEnabled: Boolean = false
    @Volatile var soundEnabled: Boolean = false

    private val _echoSeq = MutableStateFlow(0L)
    val echoSeq: StateFlow<Long> = _echoSeq.asStateFlow()

    fun contact() {
        val constant = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            HapticFeedbackConstants.TEXT_HANDLE_MOVE
        } else {
            HapticFeedbackConstants.CLOCK_TICK
        }
        perform(constant, echo = false, sound = false)
    }

    fun click() = perform(HapticFeedbackConstants.VIRTUAL_KEY, echo = true, sound = true)

    fun secondaryClick() = perform(HapticFeedbackConstants.CONTEXT_CLICK, echo = true, sound = true)

    fun scrollTick() = perform(HapticFeedbackConstants.CLOCK_TICK, echo = false, sound = false)

    /** A keyboard key. Faint and fast — a fast typist will feel dozens of these a minute. */
    fun key() = perform(HapticFeedbackConstants.CLOCK_TICK, echo = true, sound = true)

    fun gesture() {
        val constant = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.CONFIRM
        } else {
            HapticFeedbackConstants.LONG_PRESS
        }
        perform(constant, echo = true, sound = false)
    }

    private fun perform(constant: Int, echo: Boolean, sound: Boolean) {
        if (hapticsEnabled) {
            view.performHapticFeedback(constant)
        }
        if (sound && soundEnabled) {
            view.playSoundEffect(SoundEffectConstants.CLICK)
        }
        if (echo && visualEchoEnabled) {
            _echoSeq.value = _echoSeq.value + 1L
        }
    }
}
