package dev.anox.remote.ui.touchpad

import android.os.SystemClock
import android.util.Log
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.truncate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Turns finger travel into wheel notches, including the part after the fingers lift.
 *
 * A real touchpad keeps scrolling when a flick ends. That inertia is most of what makes
 * scrolling feel physical, so the same measured velocity that drove the drag keeps feeding
 * the host after lift, decaying exponentially until it is below a visible threshold.
 *
 * Kept out of the composable so the unit conversion and the fling curve live in one place:
 * drag, fling, and the host all speak the same "notches" unit.
 */
class ScrollEngine(
    private val scope: CoroutineScope,
    private val send: (Float) -> Unit,
    private val tick: () -> Unit,
    var natural: Boolean = true,
    var speedMultiplier: Float = 1.0f,
) {
    private var residual = 0f
    private var lastTickAt = 0L
    private var fling: Job? = null

    /** Continues the drag from the previous centroid to the current one. */
    fun drag(previousY: Float, currentY: Float) {
        val sign = if (natural) -1f else 1f
        emit(sign * speedMultiplier * (previousY - currentY) / SCROLL_DIVISOR)
    }

    /**
     * Starts inertial scrolling from a vertical centroid velocity in pixels/second.
     * Positive means the fingers were moving down.
     */
    fun startFling(velocityY: Float) {
        stop()
        if (!velocityY.isFinite() || abs(velocityY) < FLING_MIN_PX_S) {
            Log.v(TAG, "no fling v=$velocityY")
            return
        }

        Log.d(TAG, "fling start v=$velocityY")
        fling = scope.launch {
            var velocity = velocityY
            var last = SystemClock.elapsedRealtime()
            val started = last
            var frames = 0
            var notches = 0f

            while (
                isActive &&
                abs(velocity) > FLING_STOP_PX_S &&
                SystemClock.elapsedRealtime() - started < FLING_MAX_MS
            ) {
                delay(FRAME_MS)
                val now = SystemClock.elapsedRealtime()
                val seconds = (now - last).coerceAtLeast(1L) / 1000f
                last = now

                // Match the active scroll direction so fling continues seamlessly after lift.
                val sign = if (natural) -1f else 1f
                val step = (sign * speedMultiplier * -velocity * seconds) / SCROLL_DIVISOR
                notches += step
                emit(step)
                velocity *= exp(-seconds / FLING_TAU_S)
                frames++
            }

            Log.d(TAG, "fling end frames=$frames notches=$notches")
        }
    }

    /** Stops inertia immediately, e.g. the instant a new finger lands. */
    fun stop() {
        fling?.cancel()
        fling = null
    }

    /** A fresh gesture starts with a clean detent accumulator. */
    fun reset() {
        stop()
        residual = 0f
    }

    private fun emit(notches: Float) {
        if (!notches.isFinite() || notches == 0f) return
        send(notches)

        // A tick per whole notch, not per frame. The residual is shared across the drag and
        // its fling, so the first notch after lift cannot tick twice.
        residual += notches
        val whole = truncate(residual)
        if (whole == 0f) return
        residual -= whole

        val now = SystemClock.elapsedRealtime()
        if (now - lastTickAt >= SCROLL_TICK_MS) {
            lastTickAt = now
            tick()
        }
    }

    private companion object {
        const val TAG = "AnoxScroll"

        /** Pixels of two-finger travel per wheel notch. */
        const val SCROLL_DIVISOR = 70f

        /** Minimum gap between detents, so a fast flick is not one continuous buzz. */
        const val SCROLL_TICK_MS = 55L

        const val FRAME_MS = 16L

        /** Below this the flick was a deliberate stop or a tap; do not coast. */
        const val FLING_MIN_PX_S = 650f

        /** Stop when the remaining motion is a pixel or two per frame. */
        const val FLING_STOP_PX_S = 110f

        /** A touchpad fling settles in well under a second; do not drift for two. */
        const val FLING_MAX_MS = 1100L

        /** Exponential decay constant: 0.28 s feels close to Windows' own inertia. */
        const val FLING_TAU_S = 0.28f
    }
}
