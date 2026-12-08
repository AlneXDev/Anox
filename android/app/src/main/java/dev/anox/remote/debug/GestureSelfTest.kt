package dev.anox.remote.debug

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import androidx.compose.ui.geometry.Offset
import kotlinx.coroutines.delay

/**
 * Injects multi-pointer touches straight into the activity's view tree.
 *
 * `adb shell input` can only drive a single pointer and raw `sendevent` needs root, so the
 * two-finger gestures have no way to be exercised from a script otherwise. Dispatching
 * [MotionEvent]s at the decor view still runs them through Compose's real pointer pipeline,
 * which is the part worth testing.
 *
 * Only reachable in debug builds, and only through an explicit launch extra:
 * `am start ... --es selftest tap2`.
 */
object GestureSelfTest {

    const val EXTRA = "selftest"

    suspend fun run(activity: Activity, scenario: String) {
        // Compose lives inside the content frame; dispatching there skips the decor's
        // window-level policy and hits AndroidComposeView directly.
        val root = activity.findViewById<View>(android.R.id.content) ?: return
        val view = (root as? android.view.ViewGroup)?.getChildAt(0) ?: root
        // Let the first frame settle so the touchpad is laid out and the session is paired.
        delay(1200)
        Log.d(TAG, "target=${view.javaClass.simpleName} size=${view.width}x${view.height}")

        when (scenario) {
            "tap2" -> twoFingerTap(view)
            "scroll2" -> twoFingerScroll(view)
            "fling2" -> twoFingerFling(view)
            "swipe3" -> threeFingerSwipe(view)
            "tap3" -> threeFingerTap(view)
            "longpress" -> longPress(view)
            "pinch" -> pinchZoom(view)
            "palm" -> palmEdgeRejection(view)
            "clip_auto" -> clipboardAuto(view, activity)
            "tap1" -> {
                send(view, MotionEvent.ACTION_DOWN, null, listOf(Offset(480f, 1200f)))
                delay(70)
                send(view, MotionEvent.ACTION_UP, null, listOf(Offset(480f, 1200f)))
            }
        }
        Log.d(TAG, "finished $scenario")
    }

    /**
     * Opens the clipboard surface, then writes a marker to the phone clipboard. With
     * PHONE → PC enabled this must arrive on the PC without touching the explicit COPY
     * button — the whole point of the automatic sync switch.
     */
    private suspend fun clipboardAuto(view: View, activity: Activity) {
        send(view, MotionEvent.ACTION_DOWN, null, listOf(Offset(665f, 2097f)))
        delay(60)
        send(view, MotionEvent.ACTION_UP, null, listOf(Offset(665f, 2097f)))
        delay(700)
        val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val marker = "auto-sync-check-${SystemClock.elapsedRealtime()}"
        clipboard.setPrimaryClip(ClipData.newPlainText("Anox self test", marker))
        Log.d(TAG, "clipboard marker=$marker")
    }

    private suspend fun twoFingerTap(view: View) {
        val first = Offset(400f, 1000f)
        val second = Offset(560f, 1060f)
        val downAt = SystemClock.uptimeMillis()
        Log.d(TAG, "twoFingerTap begin")

        send(view, MotionEvent.ACTION_DOWN, downAt, listOf(first))
        delay(22)
        send(view, MotionEvent.ACTION_POINTER_DOWN or indexShift(1), downAt, listOf(first, second))
        delay(90)
        send(view, MotionEvent.ACTION_POINTER_UP or indexShift(1), downAt, listOf(first, second))
        delay(10)
        send(view, MotionEvent.ACTION_UP, downAt, listOf(first))
    }

    private suspend fun twoFingerScroll(view: View) {
        val downAt = SystemClock.uptimeMillis()
        val startX = 400f
        val gap = 140f
        var y = 1600f
        Log.d(TAG, "twoFingerScroll begin")

        val first = Offset(startX, y)
        val second = Offset(startX + gap, y)

        send(view, MotionEvent.ACTION_DOWN, downAt, listOf(first))
        delay(22)
        send(
            view,
            MotionEvent.ACTION_POINTER_DOWN or indexShift(1),
            downAt,
            listOf(first, second),
        )

        // 16 frames of a steady upward drag: the classic two-finger scroll.
        repeat(16) {
            y -= 26f
            delay(16)
            send(
                view,
                MotionEvent.ACTION_MOVE,
                downAt,
                listOf(Offset(startX, y), Offset(startX + gap, y)),
            )
        }

        send(
            view,
            MotionEvent.ACTION_POINTER_UP or indexShift(1),
            downAt,
            listOf(Offset(startX, y), Offset(startX + gap, y)),
        )
        delay(10)
        send(view, MotionEvent.ACTION_UP, downAt, listOf(Offset(startX, y)))
    }

    /**
     * A fast two-finger flick that ends above the fling threshold. The wheel should keep
     * moving after the last finger lifts; that is the part the old build could not do.
     */
    private suspend fun twoFingerFling(view: View) {
        val downAt = SystemClock.uptimeMillis()
        val startX = 400f
        val gap = 140f
        var y = 1700f
        Log.d(TAG, "twoFingerFling begin")

        send(view, MotionEvent.ACTION_DOWN, downAt, listOf(Offset(startX, y)))
        delay(20)
        send(
            view,
            MotionEvent.ACTION_POINTER_DOWN or indexShift(1),
            downAt,
            listOf(Offset(startX, y), Offset(startX + gap, y)),
        )

        repeat(6) {
            y -= 60f
            delay(16)
            send(
                view,
                MotionEvent.ACTION_MOVE,
                downAt,
                listOf(Offset(startX, y), Offset(startX + gap, y)),
            )
        }

        send(
            view,
            MotionEvent.ACTION_POINTER_UP or indexShift(1),
            downAt,
            listOf(Offset(startX, y), Offset(startX + gap, y)),
        )
        delay(8)
        send(view, MotionEvent.ACTION_UP, downAt, listOf(Offset(startX, y)))
        // Give the coasting phase a window to be visible in the logs.
        delay(900)
    }

    /** A three-finger swipe up: should become Win+Tab, with no scroll and no cursor move. */
    private suspend fun threeFingerSwipe(view: View) {
        val downAt = SystemClock.uptimeMillis()
        val startY = 1500f
        val xs = listOf(340f, 540f, 740f)
        fun points(y: Float) = xs.map { Offset(it, y) }

        Log.d(TAG, "threeFingerSwipe begin")
        send(view, MotionEvent.ACTION_DOWN, downAt, listOf(Offset(xs[0], startY)))
        delay(16)
        send(
            view,
            MotionEvent.ACTION_POINTER_DOWN or indexShift(1),
            downAt,
            listOf(Offset(xs[0], startY), Offset(xs[1], startY)),
        )
        delay(16)
        send(
            view,
            MotionEvent.ACTION_POINTER_DOWN or indexShift(2),
            downAt,
            points(startY),
        )

        var y = startY
        repeat(8) {
            y -= 30f
            delay(16)
            send(view, MotionEvent.ACTION_MOVE, downAt, points(y))
        }

        send(
            view,
            MotionEvent.ACTION_POINTER_UP or indexShift(2),
            downAt,
            points(y),
        )
        delay(8)
        send(
            view,
            MotionEvent.ACTION_POINTER_UP or indexShift(1),
            downAt,
            listOf(Offset(xs[0], y), Offset(xs[1], y)),
        )
        delay(8)
        send(view, MotionEvent.ACTION_UP, downAt, listOf(Offset(xs[0], y)))
    }

    /** A three-finger tap: should become Win+S and nothing else. */
    private suspend fun threeFingerTap(view: View) {
        val downAt = SystemClock.uptimeMillis()
        val xs = listOf(340f, 540f, 740f)
        fun points(y: Float) = xs.map { Offset(it, y) }

        Log.d(TAG, "threeFingerTap begin")
        send(view, MotionEvent.ACTION_DOWN, downAt, listOf(Offset(xs[0], 1200f)))
        delay(16)
        send(
            view,
            MotionEvent.ACTION_POINTER_DOWN or indexShift(1),
            downAt,
            listOf(Offset(xs[0], 1200f), Offset(xs[1], 1200f)),
        )
        delay(16)
        send(
            view,
            MotionEvent.ACTION_POINTER_DOWN or indexShift(2),
            downAt,
            points(1200f),
        )
        delay(90)
        send(
            view,
            MotionEvent.ACTION_POINTER_UP or indexShift(2),
            downAt,
            points(1200f),
        )
        delay(8)
        send(
            view,
            MotionEvent.ACTION_POINTER_UP or indexShift(1),
            downAt,
            listOf(Offset(xs[0], 1200f), Offset(xs[1], 1200f)),
        )
        delay(8)
        send(view, MotionEvent.ACTION_UP, downAt, listOf(Offset(xs[0], 1200f)))
    }

    /** Holds one finger stationary past the default 420 ms threshold: should emit right click. */
    private suspend fun longPress(view: View) {
        val point = Offset(500f, 1100f)
        val downAt = SystemClock.uptimeMillis()
        Log.d(TAG, "longPress begin")
        send(view, MotionEvent.ACTION_DOWN, downAt, listOf(point))
        delay(520)
        send(view, MotionEvent.ACTION_UP, downAt, listOf(point))
    }

    /** Two fingers spreading horizontally: should trigger semantic zoom begin/update/end. */
    private suspend fun pinchZoom(view: View) {
        val downAt = SystemClock.uptimeMillis()
        val cy = 1100f
        var half = 70f
        Log.d(TAG, "pinchZoom begin")
        send(view, MotionEvent.ACTION_DOWN, downAt, listOf(Offset(540f - half, cy)))
        delay(16)
        send(
            view,
            MotionEvent.ACTION_POINTER_DOWN or indexShift(1),
            downAt,
            listOf(Offset(540f - half, cy), Offset(540f + half, cy)),
        )
        repeat(10) {
            half += 22f
            delay(16)
            send(
                view,
                MotionEvent.ACTION_MOVE,
                downAt,
                listOf(Offset(540f - half, cy), Offset(540f + half, cy)),
            )
        }
        send(
            view,
            MotionEvent.ACTION_POINTER_UP or indexShift(1),
            downAt,
            listOf(Offset(540f - half, cy), Offset(540f + half, cy)),
        )
        delay(8)
        send(view, MotionEvent.ACTION_UP, downAt, listOf(Offset(540f - half, cy)))
    }

    /** Edge-resting thumb + interior tap: edge contact is rejected, interior tap still clicks. */
    private suspend fun palmEdgeRejection(view: View) {
        val downAt = SystemClock.uptimeMillis()
        val edge = Offset(10f, 1200f)
        val interior = Offset(540f, 1100f)
        Log.d(TAG, "palmEdgeRejection begin")
        send(view, MotionEvent.ACTION_DOWN, downAt, listOf(edge))
        delay(30)
        send(
            view,
            MotionEvent.ACTION_POINTER_DOWN or indexShift(1),
            downAt,
            listOf(edge, interior),
        )
        delay(70)
        send(
            view,
            MotionEvent.ACTION_POINTER_UP or indexShift(1),
            downAt,
            listOf(edge, interior),
        )
        delay(20)
        send(view, MotionEvent.ACTION_UP, downAt, listOf(edge))
    }

    private fun indexShift(index: Int) = index shl MotionEvent.ACTION_POINTER_INDEX_SHIFT

    private const val TAG = "AnoxSelfTest"

    private fun send(view: View, action: Int, downAt: Long?, points: List<Offset>) {
        val properties = Array(points.size) { index ->
            MotionEvent.PointerProperties().apply {
                id = index
                toolType = MotionEvent.TOOL_TYPE_FINGER
            }
        }
        val coordinates = Array(points.size) { index ->
            MotionEvent.PointerCoords().apply {
                x = points[index].x
                y = points[index].y
                pressure = 1f
                size = 1f
            }
        }

        val event = MotionEvent.obtain(
            downAt ?: SystemClock.uptimeMillis(),
            SystemClock.uptimeMillis(),
            action,
            points.size,
            properties,
            coordinates,
            0,
            0,
            1f,
            1f,
            0,
            0,
            InputDevice.SOURCE_TOUCHSCREEN,
            0,
        )
        val handled = view.dispatchTouchEvent(event)
        if (!handled) Log.w(TAG, "view rejected action=$action")
        event.recycle()
    }
}
