package dev.anox.remote.ui.touchpad

import android.content.SharedPreferences
import dev.anox.remote.net.AnoxClient
import dev.anox.remote.net.AnoxClient.MouseButton
import dev.anox.remote.net.AnoxClient.ZoomMode
import dev.anox.remote.ui.keys.Keys
import java.util.concurrent.atomic.AtomicInteger
import org.json.JSONObject

/**
 * Every action a configurable touchpad gesture can emit.
 *
 * Kept flat and self-describing so preferences serialize cleanly by enum name and the
 * settings sheet can cycle or pick actions without dynamic code.
 */
enum class GestureAction(val label: String) {
    RightClick("RIGHT CLICK"),
    MiddleClick("MIDDLE CLICK"),
    BackButton("MOUSE BACK"),
    ForwardButton("MOUSE FWD"),
    TaskView("TASK VIEW"),
    ShowDesktop("SHOW DESKTOP"),
    PrevDesktop("PREV DESKTOP"),
    NextDesktop("NEXT DESKTOP"),
    Search("SEARCH"),
    ActionCenter("ACTION CENTER"),
    Maximize("MAXIMIZE"),
    Minimize("MINIMIZE"),
    AltTab("ALT + TAB"),
    AltShiftTab("ALT + SHIFT + TAB"),
    BrowserBack("BACK (ALT+←)"),
    BrowserForward("FWD (ALT+→)"),
    Screenshot("SCREENSHOT"),
    PlayPause("PLAY / PAUSE"),
    PrevTrack("PREV TRACK"),
    NextTrack("NEXT TRACK"),
    Mute("MUTE"),
    VolumeUp("VOL +"),
    VolumeDown("VOL -"),
    None("OFF");

    fun execute(client: AnoxClient) {
        when (this) {
            RightClick -> client.rightClick()
            MiddleClick -> client.clickButton(MouseButton.Middle)
            BackButton -> client.clickButton(MouseButton.Back)
            ForwardButton -> client.clickButton(MouseButton.Forward)
            TaskView -> client.chord(Keys.Win, Keys.Tab)
            ShowDesktop -> client.chord(Keys.Win, Keys.D)
            PrevDesktop -> client.chord(Keys.Win, Keys.Ctrl, Keys.Left)
            NextDesktop -> client.chord(Keys.Win, Keys.Ctrl, Keys.Right)
            Search -> client.chord(Keys.Win, Keys.S)
            ActionCenter -> client.chord(Keys.Win, Keys.A)
            Maximize -> client.chord(Keys.Win, Keys.Up)
            Minimize -> client.chord(Keys.Win, Keys.Down)
            AltTab -> client.chord(Keys.Alt, Keys.Tab)
            AltShiftTab -> client.chord(Keys.Alt, Keys.Shift, Keys.Tab)
            BrowserBack -> client.chord(Keys.Alt, Keys.Left)
            BrowserForward -> client.chord(Keys.Alt, Keys.Right)
            Screenshot -> client.chord(Keys.Win, Keys.Shift, Keys.S)
            PlayPause -> sendMedia(client, "play_pause")
            PrevTrack -> sendMedia(client, "prev")
            NextTrack -> sendMedia(client, "next")
            Mute -> sendMedia(client, "mute")
            VolumeUp -> sendMedia(client, "volume_up")
            VolumeDown -> sendMedia(client, "volume_down")
            None -> Unit
        }
    }

    private fun sendMedia(client: AnoxClient, key: String) {
        client.runActions(
            gestureActionSeq.incrementAndGet(),
            listOf(JSONObject().put("kind", "media").put("key", key)),
        )
    }

    companion object {
        private val gestureActionSeq = AtomicInteger(10_000)

        fun fromName(name: String?, fallback: GestureAction): GestureAction =
            entries.firstOrNull { it.name == name } ?: fallback
    }
}

enum class PinchMode(val label: String, val wireMode: ZoomMode?) {
    Auto("AUTO", ZoomMode.Auto),
    CtrlWheel("CTRL+WHL", ZoomMode.CtrlWheel),
    Touch("TOUCH", ZoomMode.Touch),
    Off("OFF", null);

    companion object {
        fun fromName(name: String?): PinchMode =
            entries.firstOrNull { it.name == name } ?: Auto
    }
}

enum class GestureSlot(
    val label: String,
    val prefKey: String,
    val defaultAction: GestureAction,
    val choices: List<GestureAction>,
) {
    TwoFingerTap(
        label = "2-FINGER TAP",
        prefKey = "pad.gesture.tap2",
        defaultAction = GestureAction.RightClick,
        choices = listOf(
            GestureAction.RightClick,
            GestureAction.MiddleClick,
            GestureAction.BackButton,
            GestureAction.ForwardButton,
            GestureAction.PlayPause,
            GestureAction.None,
        ),
    ),
    LongPress(
        label = "LONG PRESS",
        prefKey = "pad.gesture.longpress",
        defaultAction = GestureAction.RightClick,
        choices = listOf(
            GestureAction.RightClick,
            GestureAction.MiddleClick,
            GestureAction.BackButton,
            GestureAction.None,
        ),
    ),
    ThreeFingerTap(
        label = "3-FINGER TAP",
        prefKey = "pad.gesture.tap3",
        defaultAction = GestureAction.Search,
        choices = listOf(
            GestureAction.Search,
            GestureAction.MiddleClick,
            GestureAction.TaskView,
            GestureAction.PlayPause,
            GestureAction.Screenshot,
            GestureAction.None,
        ),
    ),
    FourFingerTap(
        label = "4-FINGER TAP",
        prefKey = "pad.gesture.tap4",
        defaultAction = GestureAction.ActionCenter,
        choices = listOf(
            GestureAction.ActionCenter,
            GestureAction.ShowDesktop,
            GestureAction.Mute,
            GestureAction.PlayPause,
            GestureAction.Screenshot,
            GestureAction.None,
        ),
    ),
    ThreeSwipeUp(
        label = "3-FINGER UP",
        prefKey = "pad.gesture.swipe3_up",
        defaultAction = GestureAction.TaskView,
        choices = listOf(
            GestureAction.TaskView,
            GestureAction.Maximize,
            GestureAction.VolumeUp,
            GestureAction.PlayPause,
            GestureAction.None,
        ),
    ),
    ThreeSwipeDown(
        label = "3-FINGER DOWN",
        prefKey = "pad.gesture.swipe3_down",
        defaultAction = GestureAction.ShowDesktop,
        choices = listOf(
            GestureAction.ShowDesktop,
            GestureAction.Minimize,
            GestureAction.VolumeDown,
            GestureAction.Mute,
            GestureAction.None,
        ),
    ),
    ThreeSwipeLeft(
        label = "3-FINGER LEFT",
        prefKey = "pad.gesture.swipe3_left",
        defaultAction = GestureAction.PrevDesktop,
        choices = listOf(
            GestureAction.PrevDesktop,
            GestureAction.AltTab,
            GestureAction.BrowserBack,
            GestureAction.PrevTrack,
            GestureAction.None,
        ),
    ),
    ThreeSwipeRight(
        label = "3-FINGER RIGHT",
        prefKey = "pad.gesture.swipe3_right",
        defaultAction = GestureAction.NextDesktop,
        choices = listOf(
            GestureAction.NextDesktop,
            GestureAction.AltShiftTab,
            GestureAction.BrowserForward,
            GestureAction.NextTrack,
            GestureAction.None,
        ),
    );

    fun next(current: GestureAction): GestureAction {
        val index = choices.indexOf(current)
        if (index < 0) return defaultAction
        return choices[(index + 1) % choices.size]
    }
}

data class TouchpadConfig(
    val palmRejection: Boolean = true,
    val showButtonBar: Boolean = false,
    val naturalScroll: Boolean = true,
    val pointerSpeed: Float = DEFAULT_POINTER_SPEED,
    val scrollSpeed: Float = DEFAULT_SCROLL_SPEED,
    val pointerAcceleration: Boolean = true,
    val perAppProfile: Boolean = true,
    val doubleTapDrag: Boolean = false,
    val oneHandSlider: Boolean = false,
    val longPressMs: Int = DEFAULT_LONG_PRESS_MS,
    val pinchMode: PinchMode = PinchMode.Auto,
    val gestures: Map<GestureSlot, GestureAction> = defaultGestures(),
) {
    fun actionFor(slot: GestureSlot): GestureAction = gestures[slot] ?: slot.defaultAction

    fun withGesture(slot: GestureSlot, action: GestureAction): TouchpadConfig =
        copy(gestures = gestures + (slot to action))

    fun effectivePointerGain(foregroundExe: String?): Float {
        if (!perAppProfile) return pointerSpeed
        val mult = when (foregroundExe?.lowercase()) {
            "photoshop.exe", "blender.exe", "figma.exe", "illustrator.exe", "gimp-2.10.exe",
            "mspaint.exe", "krita.exe", "acad.exe" -> 0.72f
            else -> 1.0f
        }
        return pointerSpeed * mult
    }

    fun save(prefs: SharedPreferences) {
        prefs.edit().apply {
            putBoolean(PREF_PALM, palmRejection)
            putBoolean(PREF_BAR, showButtonBar)
            putBoolean(PREF_NATURAL_SCROLL, naturalScroll)
            putFloat(PREF_POINTER_SPEED, pointerSpeed.coerceIn(MIN_SPEED, MAX_SPEED))
            putFloat(PREF_SCROLL_SPEED, scrollSpeed.coerceIn(MIN_SPEED, MAX_SPEED))
            putBoolean(PREF_ACCEL, pointerAcceleration)
            putBoolean(PREF_PER_APP, perAppProfile)
            putBoolean(PREF_DOUBLE_TAP_DRAG, doubleTapDrag)
            putBoolean(PREF_ONE_HAND_SLIDER, oneHandSlider)
            putInt(PREF_LONG_PRESS_MS, longPressMs.coerceIn(MIN_LONG_PRESS_MS, MAX_LONG_PRESS_MS))
            putString(PREF_PINCH_MODE, pinchMode.name)
            GestureSlot.entries.forEach { slot ->
                putString(slot.prefKey, actionFor(slot).name)
            }
        }.apply()
    }

    companion object {
        const val MIN_LONG_PRESS_MS = 250
        const val MAX_LONG_PRESS_MS = 800
        const val LONG_PRESS_STEP_MS = 50
        const val DEFAULT_LONG_PRESS_MS = 420

        const val MIN_SPEED = 0.5f
        const val MAX_SPEED = 2.5f
        const val DEFAULT_POINTER_SPEED = 1.2f
        const val DEFAULT_SCROLL_SPEED = 1.0f

        private const val PREF_PALM = "pad.palm_rejection"
        private const val PREF_BAR = "pad.button_bar"
        private const val PREF_NATURAL_SCROLL = "pad.natural_scroll"
        private const val PREF_POINTER_SPEED = "pad.pointer_speed"
        private const val PREF_SCROLL_SPEED = "pad.scroll_speed"
        private const val PREF_ACCEL = "pad.pointer_accel"
        private const val PREF_PER_APP = "pad.per_app_profile"
        private const val PREF_DOUBLE_TAP_DRAG = "pad.double_tap_drag"
        private const val PREF_ONE_HAND_SLIDER = "pad.one_hand_slider"
        private const val PREF_LONG_PRESS_MS = "pad.long_press_ms"
        private const val PREF_PINCH_MODE = "pad.pinch_mode"

        fun defaultGestures(): Map<GestureSlot, GestureAction> =
            GestureSlot.entries.associateWith { it.defaultAction }

        fun load(prefs: SharedPreferences): TouchpadConfig {
            val map = GestureSlot.entries.associateWith { slot ->
                GestureAction.fromName(prefs.getString(slot.prefKey, null), slot.defaultAction)
            }
            return TouchpadConfig(
                palmRejection = prefs.getBoolean(PREF_PALM, true),
                showButtonBar = prefs.getBoolean(PREF_BAR, false),
                naturalScroll = prefs.getBoolean(PREF_NATURAL_SCROLL, true),
                pointerSpeed = prefs.getFloat(PREF_POINTER_SPEED, DEFAULT_POINTER_SPEED)
                    .coerceIn(MIN_SPEED, MAX_SPEED),
                scrollSpeed = prefs.getFloat(PREF_SCROLL_SPEED, DEFAULT_SCROLL_SPEED)
                    .coerceIn(MIN_SPEED, MAX_SPEED),
                pointerAcceleration = prefs.getBoolean(PREF_ACCEL, true),
                perAppProfile = prefs.getBoolean(PREF_PER_APP, true),
                doubleTapDrag = prefs.getBoolean(PREF_DOUBLE_TAP_DRAG, false),
                oneHandSlider = prefs.getBoolean(PREF_ONE_HAND_SLIDER, false),
                longPressMs = prefs.getInt(PREF_LONG_PRESS_MS, DEFAULT_LONG_PRESS_MS)
                    .coerceIn(MIN_LONG_PRESS_MS, MAX_LONG_PRESS_MS),
                pinchMode = PinchMode.fromName(prefs.getString(PREF_PINCH_MODE, null)),
                gestures = map,
            )
        }
    }
}
