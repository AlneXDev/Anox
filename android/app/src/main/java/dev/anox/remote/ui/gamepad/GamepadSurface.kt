package dev.anox.remote.ui.gamepad

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.anox.remote.net.AnoxClient
import dev.anox.remote.ui.Tactile
import dev.anox.remote.ui.controls.ToolbarAction
import dev.anox.remote.ui.controls.ToolbarModes
import dev.anox.remote.ui.icons.AnoxLogoMark
import dev.anox.remote.ui.icons.DockMenuIcon
import dev.anox.remote.ui.icons.RotateScreenIcon
import dev.anox.remote.ui.theme.AnoxColor
import dev.anox.remote.ui.theme.AnoxRadius
import dev.anox.remote.ui.theme.AnoxSpace
import dev.anox.remote.ui.theme.LocalAnoxContentPadding
import dev.anox.remote.ui.theme.ProvideAnoxNested
import dev.anox.remote.ui.theme.SurfaceRoleKind
import dev.anox.remote.ui.theme.anoxSurface
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull

private const val BTN_A = 1 shl 0
private const val BTN_B = 1 shl 1
private const val BTN_X = 1 shl 2
private const val BTN_Y = 1 shl 3
private const val BTN_LB = 1 shl 4
private const val BTN_RB = 1 shl 5
private const val BTN_BACK = 1 shl 6
private const val BTN_START = 1 shl 7
private const val BTN_L3 = 1 shl 8
private const val BTN_R3 = 1 shl 9
private const val BTN_DPAD_UP = 1 shl 10
private const val BTN_DPAD_DOWN = 1 shl 11
private const val BTN_DPAD_LEFT = 1 shl 12
private const val BTN_DPAD_RIGHT = 1 shl 13
private const val BTN_GUIDE = 1 shl 14

enum class ControllerMode(val wire: String, val label: String) {
    Auto("auto", "Xbox"),
    WasdMouse("wasd_mouse", "WASD"),
    Arrows("arrows", "Arrows"),
}

@Composable
fun GamepadSurface(
    client: AnoxClient,
    connected: Boolean,
    haptics: Tactile,
    isLandscape: Boolean = false,
    onToggleRotate: () -> Unit = {},
    onOpenTabs: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val chromePadding = LocalAnoxContentPadding.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var mode by remember { mutableStateOf(ControllerMode.Auto) }
    var appResumed by remember { mutableStateOf(true) }
    var gyroAim by remember { mutableStateOf(false) }
    var sprintLatched by remember { mutableStateOf(false) }
    var wasdMouseAimPad by remember { mutableStateOf(true) }

    var buttonsMask by remember { mutableIntStateOf(0) }
    var lx by remember { mutableFloatStateOf(0f) }
    var ly by remember { mutableFloatStateOf(0f) }
    var rx by remember { mutableFloatStateOf(0f) }
    var ry by remember { mutableFloatStateOf(0f) }
    var lt by remember { mutableFloatStateOf(0f) }
    var rt by remember { mutableFloatStateOf(0f) }
    val gyroState = remember { FloatArray(2) }
    val wakeChannel = remember { Channel<Unit>(Channel.CONFLATED) }

    fun setBit(bit: Int, down: Boolean) {
        buttonsMask = if (down) buttonsMask or bit else buttonsMask and bit.inv()
        wakeChannel.trySend(Unit)
    }

    val effectiveMask = if (sprintLatched) buttonsMask or BTN_L3 else buttonsMask

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> appResumed = true
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> {
                    appResumed = false
                    buttonsMask = 0
                    sprintLatched = false
                    lx = 0f
                    ly = 0f
                    rx = 0f
                    ry = 0f
                    lt = 0f
                    rt = 0f
                    gyroState[0] = 0f
                    gyroState[1] = 0f
                    if (connected) client.releaseGamepad()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Gyro aim updates FloatArray without forcing 60 Hz UI recompositions
    DisposableEffect(gyroAim, connected, appResumed, context) {
        if (!gyroAim || !connected || !appResumed) {
            gyroState[0] = 0f
            gyroState[1] = 0f
            return@DisposableEffect onDispose { }
        }
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val sensor = sm?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
        if (sm == null || sensor == null) {
            return@DisposableEffect onDispose { }
        }
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val gx = (-event.values[1] * 0.44f).coerceIn(-0.85f, 0.85f)
                val gy = (event.values[0] * 0.44f).coerceIn(-0.85f, 0.85f)
                gyroState[0] = if (abs(gx) < 0.03f) 0f else gx
                gyroState[1] = if (abs(gy) < 0.03f) 0f else gy
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }
        sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
        onDispose {
            sm.unregisterListener(listener)
            gyroState[0] = 0f
            gyroState[1] = 0f
        }
    }

    LaunchedEffect(mode, sprintLatched) {
        wakeChannel.trySend(Unit)
    }

    // Event-woken + 60 Hz coalesced sender: transmits digital edges immediately without losing short taps
    LaunchedEffect(connected, appResumed) {
        if (!connected || !appResumed) {
            buttonsMask = 0
            sprintLatched = false
            lx = 0f
            ly = 0f
            rx = 0f
            ry = 0f
            lt = 0f
            rt = 0f
            if (connected) client.releaseGamepad()
            return@LaunchedEffect
        }
        var lastSentKey: String? = null
        while (true) {
            val maskNow = if (sprintLatched) buttonsMask or BTN_L3 else buttonsMask
            val effRx = (rx + gyroState[0]).coerceIn(-1f, 1f)
            val effRy = (ry + gyroState[1]).coerceIn(-1f, 1f)
            val qlx = (lx * 100f).toInt()
            val qly = (ly * 100f).toInt()
            val qrx = (effRx * 100f).toInt()
            val qry = (effRy * 100f).toInt()
            val qlt = (lt * 20f).toInt()
            val qrt = (rt * 20f).toInt()
            val key = "${mode.wire}:$maskNow:$qlx:$qly:$qrx:$qry:$qlt:$qrt"
            if (key != lastSentKey) {
                lastSentKey = key
                client.sendGamepadState(
                    mode = mode.wire,
                    buttons = maskNow,
                    lx = lx,
                    ly = ly,
                    rx = effRx,
                    ry = effRy,
                    lt = lt,
                    rt = rt,
                )
            }
            withTimeoutOrNull(16) { wakeChannel.receive() }
        }
    }

    DisposableEffect(client) {
        onDispose {
            client.releaseGamepad()
        }
    }

    val isPcKeyMode = mode == ControllerMode.WasdMouse || mode == ControllerMode.Arrows

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .then(if (isLandscape) Modifier.displayCutoutPadding() else Modifier)
            .padding(
                start = if (isLandscape) AnoxSpace.md else AnoxSpace.lg,
                end = if (isLandscape) AnoxSpace.md else AnoxSpace.lg,
                top = chromePadding.calculateTopPadding() + AnoxSpace.xs,
                bottom = chromePadding.calculateBottomPadding() + AnoxSpace.xs,
            ),
    ) {
        val wide = maxWidth > maxHeight

        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(if (wide) 8.dp else 10.dp),
        ) {
            // Top Mode Switcher + Gyro + Rotate + Tabs capsule
            GamepadHeaderBar(
                mode = mode,
                gyroAim = gyroAim,
                isLandscape = wide,
                haptics = haptics,
                onSelectMode = { next ->
                    mode = next
                    sprintLatched = false
                    buttonsMask = 0
                    lx = 0f
                    ly = 0f
                    rx = 0f
                    ry = 0f
                    lt = 0f
                    rt = 0f
                },
                onToggleGyro = { gyroAim = !gyroAim },
                onToggleRotate = onToggleRotate,
                onOpenTabs = if (wide) onOpenTabs else null,
            )

            if (isPcKeyMode) {
                // Dedicated WASD / Arrows PC Gaming Layout
                WasdKeyboardPadLayout(
                    arrows = mode == ControllerMode.Arrows,
                    wide = wide,
                    buttonsMask = effectiveMask,
                    lt = lt,
                    rt = rt,
                    sprintLatched = sprintLatched,
                    mouseAimPad = wasdMouseAimPad,
                    connected = connected,
                    client = client,
                    haptics = haptics,
                    onSetBit = ::setBit,
                    onMoveVector = { vx, vy ->
                        lx = vx
                        ly = vy
                    },
                    onCamStick = { cx, cy ->
                        rx = cx
                        ry = cy
                    },
                    onLt = { down -> lt = if (down) 1f else 0f },
                    onRt = { down -> rt = if (down) 1f else 0f },
                    onToggleSprint = { sprintLatched = !sprintLatched },
                    onToggleAimMode = { wasdMouseAimPad = !wasdMouseAimPad },
                    modifier = Modifier.weight(1f),
                )
            } else {
                // Console Controller Layout (Xbox 360 / Auto)
                ConsoleControllerLayout(
                    wide = wide,
                    buttonsMask = effectiveMask,
                    lt = lt,
                    rt = rt,
                    haptics = haptics,
                    onSetBit = ::setBit,
                    onLeftStick = { x, y ->
                        lx = x
                        ly = y
                    },
                    onRightStick = { x, y ->
                        rx = x
                        ry = y
                    },
                    onLt = { down -> lt = if (down) 1f else 0f },
                    onRt = { down -> rt = if (down) 1f else 0f },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun GamepadHeaderBar(
    mode: ControllerMode,
    gyroAim: Boolean,
    isLandscape: Boolean,
    haptics: Tactile,
    onSelectMode: (ControllerMode) -> Unit,
    onToggleGyro: () -> Unit,
    onToggleRotate: () -> Unit,
    onOpenTabs: (() -> Unit)?,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ToolbarModes(
            modes = ControllerMode.entries,
            selected = mode,
            label = { it.label },
            modifier = Modifier.weight(1f, fill = false),
        ) {
            haptics.key()
            onSelectMode(it)
        }
        Spacer(Modifier.width(6.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ToolbarAction(
                label = "Gyro",
                active = gyroAim,
                onClick = {
                    haptics.key()
                    onToggleGyro()
                },
            )
            ToolbarAction(
                label = "",
                active = isLandscape,
                description = "Rotate screen",
                leadingIcon = { tint -> RotateScreenIcon(tint = tint, size = 16.dp) },
                onClick = {
                    haptics.key()
                    onToggleRotate()
                },
            )
            if (onOpenTabs != null) {
                ToolbarAction(
                    label = "",
                    active = false,
                    description = "Open navigation",
                    leadingIcon = { tint -> DockMenuIcon(tint = tint, size = 16.dp) },
                    onClick = {
                        haptics.key()
                        onOpenTabs()
                    },
                )
            }
        }
    }
}

@Composable
private fun ConsoleControllerLayout(
    wide: Boolean,
    buttonsMask: Int,
    lt: Float,
    rt: Float,
    haptics: Tactile,
    onSetBit: (Int, Boolean) -> Unit,
    onLeftStick: (Float, Float) -> Unit,
    onRightStick: (Float, Float) -> Unit,
    onLt: (Boolean) -> Unit,
    onRt: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(if (wide) 8.dp else 10.dp),
    ) {
        // Sculpted Shoulder & Trigger Pods
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(if (wide) 12.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ShoulderTriggerPair(
                outerLabel = "LT",
                outerPressed = lt > 0.5f,
                innerLabel = "LB",
                innerPressed = (buttonsMask and BTN_LB) != 0,
                outerFirst = true,
                haptics = haptics,
                modifier = Modifier.weight(1f),
                onOuterChange = onLt,
                onInnerChange = { onSetBit(BTN_LB, it) },
            )
            if (wide) {
                MenuActionCluster(buttonsMask, haptics, onSetBit)
            }
            ShoulderTriggerPair(
                outerLabel = "RT",
                outerPressed = rt > 0.5f,
                innerLabel = "RB",
                innerPressed = (buttonsMask and BTN_RB) != 0,
                outerFirst = false,
                outerAccented = true,
                haptics = haptics,
                modifier = Modifier.weight(1f),
                onOuterChange = onRt,
                onInnerChange = { onSetBit(BTN_RB, it) },
            )
        }

        if (wide) {
            // Horizontal Ergonomic Staggered Dual-Zone Playfield
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                val stickSz = (maxHeight * 0.56f).coerceIn(112.dp, 150.dp)
                val dpadSz = (maxHeight * 0.50f).coerceIn(104.dp, 134.dp)
                val abxySz = (maxHeight * 0.60f).coerceIn(122.dp, 156.dp)
                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // Left Zone: Left Stick upper-left (with corner L3) + D-Pad lower-right
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .padding(horizontal = 6.dp),
                    ) {
                        StickWithClickSatellite(
                            stickLabel = "L",
                            clickLabel = "L3",
                            stickSize = stickSz,
                            clickPressed = (buttonsMask and BTN_L3) != 0,
                            clickOnEnd = true,
                            haptics = haptics,
                            modifier = Modifier.align(Alignment.TopStart),
                            onMove = onLeftStick,
                            onClickChange = { onSetBit(BTN_L3, it) },
                        )
                        Box(modifier = Modifier.align(Alignment.BottomEnd)) {
                            SculptedDPad(buttonsMask, dpadSz, haptics) { u, d, l, r ->
                                onSetBit(BTN_DPAD_UP, u)
                                onSetBit(BTN_DPAD_DOWN, d)
                                onSetBit(BTN_DPAD_LEFT, l)
                                onSetBit(BTN_DPAD_RIGHT, r)
                            }
                        }
                    }

                    // Right Zone: ABXY Diamond upper-right + Right Stick lower-left (with corner R3)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .padding(horizontal = 6.dp),
                    ) {
                        Box(modifier = Modifier.align(Alignment.TopEnd)) {
                            AbxyDiamond(buttonsMask, abxySz, haptics, onSetBit)
                        }
                        StickWithClickSatellite(
                            stickLabel = "R",
                            clickLabel = "R3",
                            stickSize = stickSz,
                            clickPressed = (buttonsMask and BTN_R3) != 0,
                            clickOnEnd = false,
                            haptics = haptics,
                            modifier = Modifier.align(Alignment.BottomStart),
                            onMove = onRightStick,
                            onClickChange = { onSetBit(BTN_R3, it) },
                        )
                    }
                }
            }
        } else {
            // Open Portrait Ergonomic Console Layout
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                MenuActionCluster(buttonsMask, haptics, onSetBit)

                BoxWithConstraints(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                ) {
                    val colW = (maxWidth - 16.dp) / 2f
                    val unitMax = minOf(colW * 0.92f, maxHeight * 0.45f)
                    val lStickSz = unitMax.coerceIn(106.dp, 152.dp)
                    val dpadSz = (unitMax * 0.94f).coerceIn(98.dp, 138.dp)
                    val abxySz = (unitMax * 1.04f).coerceIn(112.dp, 156.dp)
                    val rStickSz = (unitMax * 0.96f).coerceIn(100.dp, 144.dp)

                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.SpaceEvenly,
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier.weight(1f),
                                contentAlignment = Alignment.Center,
                            ) {
                                StickWithClickSatellite(
                                    stickLabel = "L",
                                    clickLabel = "L3",
                                    stickSize = lStickSz,
                                    clickPressed = (buttonsMask and BTN_L3) != 0,
                                    clickOnEnd = true,
                                    haptics = haptics,
                                    onMove = onLeftStick,
                                    onClickChange = { onSetBit(BTN_L3, it) },
                                )
                            }
                            Box(
                                modifier = Modifier.weight(1f),
                                contentAlignment = Alignment.Center,
                            ) {
                                AbxyDiamond(buttonsMask, abxySz, haptics, onSetBit)
                            }
                        }

                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier.weight(1f),
                                contentAlignment = Alignment.Center,
                            ) {
                                SculptedDPad(buttonsMask, dpadSz, haptics) { u, d, l, r ->
                                    onSetBit(BTN_DPAD_UP, u)
                                    onSetBit(BTN_DPAD_DOWN, d)
                                    onSetBit(BTN_DPAD_LEFT, l)
                                    onSetBit(BTN_DPAD_RIGHT, r)
                                }
                            }
                            Box(
                                modifier = Modifier.weight(1f),
                                contentAlignment = Alignment.Center,
                            ) {
                                StickWithClickSatellite(
                                    stickLabel = "R",
                                    clickLabel = "R3",
                                    stickSize = rStickSz,
                                    clickPressed = (buttonsMask and BTN_R3) != 0,
                                    clickOnEnd = false,
                                    haptics = haptics,
                                    onMove = onRightStick,
                                    onClickChange = { onSetBit(BTN_R3, it) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WasdKeyboardPadLayout(
    arrows: Boolean,
    wide: Boolean,
    buttonsMask: Int,
    lt: Float,
    rt: Float,
    sprintLatched: Boolean,
    mouseAimPad: Boolean,
    connected: Boolean,
    client: AnoxClient,
    haptics: Tactile,
    onSetBit: (Int, Boolean) -> Unit,
    onMoveVector: (Float, Float) -> Unit,
    onCamStick: (Float, Float) -> Unit,
    onLt: (Boolean) -> Unit,
    onRt: (Boolean) -> Unit,
    onToggleSprint: () -> Unit,
    onToggleAimMode: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(if (wide) 8.dp else 8.dp),
    ) {
        // Sculpted Mouse & PC Trigger Pods
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ShoulderTriggerPair(
                outerLabel = if (arrows) "Q" else "RMB",
                outerPressed = lt > 0.5f,
                innerLabel = if (arrows) "SHIFT" else "Q",
                innerPressed = (buttonsMask and BTN_LB) != 0,
                outerFirst = true,
                haptics = haptics,
                modifier = Modifier.weight(1f),
                onOuterChange = onLt,
                onInnerChange = { onSetBit(BTN_LB, it) },
            )
            if (wide) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MicroActionPill(if (arrows) "BACK" else "TAB", (buttonsMask and BTN_BACK) != 0, haptics) {
                        onSetBit(BTN_BACK, it)
                    }
                    MicroActionPill("ESC", (buttonsMask and BTN_START) != 0, haptics, accent = true) {
                        onSetBit(BTN_START, it)
                    }
                }
            }
            ShoulderTriggerPair(
                outerLabel = if (arrows) "ENTER" else "LMB",
                outerPressed = rt > 0.5f,
                innerLabel = "E",
                innerPressed = (buttonsMask and BTN_RB) != 0,
                outerFirst = false,
                outerAccented = true,
                haptics = haptics,
                modifier = Modifier.weight(1f),
                onOuterChange = onRt,
                onInnerChange = { onSetBit(BTN_RB, it) },
            )
        }

        if (wide) {
            // Horizontal Ergonomic Two-Hand PC Gaming Deck
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Left Deck: Movement Cluster + Modifiers
                GripDeckPanel(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.SpaceBetween,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ToggleKeyCap(
                                label = "SHIFT",
                                active = sprintLatched,
                                haptics = haptics,
                                modifier = Modifier.weight(1f),
                                onClick = onToggleSprint,
                            )
                            MomentaryKeyCap(
                                label = if (arrows) "Z" else "CTRL",
                                pressed = (buttonsMask and BTN_B) != 0,
                                haptics = haptics,
                                modifier = Modifier.weight(1f),
                                onChange = { onSetBit(BTN_B, it) },
                            )
                        }

                        BoxWithConstraints(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            contentAlignment = Alignment.Center,
                        ) {
                            val padSz = (minOf(maxWidth, maxHeight) * 0.92f).coerceIn(104.dp, 160.dp)
                            WasdClusterPad(
                                arrows = arrows,
                                size = padSz,
                                haptics = haptics,
                                onVector = onMoveVector,
                            )
                        }

                        if (!arrows) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                listOf(
                                    "1" to BTN_DPAD_UP,
                                    "2" to BTN_DPAD_RIGHT,
                                    "3" to BTN_DPAD_DOWN,
                                    "4" to BTN_DPAD_LEFT,
                                ).forEach { (digit, bit) ->
                                    MomentaryKeyCap(
                                        label = digit,
                                        pressed = (buttonsMask and bit) != 0,
                                        haptics = haptics,
                                        modifier = Modifier.weight(1f),
                                        height = 28.dp,
                                        onChange = { onSetBit(bit, it) },
                                    )
                                }
                            }
                        }
                    }
                }

                // Right Deck: Aim Surface + Action Keys + Space
                GripDeckPanel(
                    modifier = Modifier
                        .weight(1.15f)
                        .fillMaxHeight(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            // Aim Surface
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (arrows) {
                                    Column(
                                        modifier = Modifier.fillMaxSize(),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                    ) {
                                        Row(
                                            modifier = Modifier.weight(1f).fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            MomentaryKeyCap(
                                                label = "ESC",
                                                pressed = (buttonsMask and BTN_START) != 0,
                                                haptics = haptics,
                                                modifier = Modifier.weight(1f).fillMaxHeight(),
                                                onChange = { onSetBit(BTN_START, it) },
                                            )
                                            MomentaryKeyCap(
                                                label = "BKSP",
                                                pressed = (buttonsMask and BTN_BACK) != 0,
                                                haptics = haptics,
                                                modifier = Modifier.weight(1f).fillMaxHeight(),
                                                onChange = { onSetBit(BTN_BACK, it) },
                                            )
                                        }
                                        Row(
                                            modifier = Modifier.weight(1f).fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            MomentaryKeyCap(
                                                label = "Q",
                                                pressed = lt > 0.35f,
                                                haptics = haptics,
                                                modifier = Modifier.weight(1f).fillMaxHeight(),
                                                onChange = onLt,
                                            )
                                            MomentaryKeyCap(
                                                label = "ENTER",
                                                pressed = rt > 0.35f,
                                                accented = true,
                                                haptics = haptics,
                                                modifier = Modifier.weight(1f).fillMaxHeight(),
                                                onChange = onRt,
                                            )
                                        }
                                    }
                                } else if (mouseAimPad) {
                                    MouseAimPad(
                                        connected = connected,
                                        client = client,
                                        onToggleStick = onToggleAimMode,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                } else {
                                    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                                        val stickSz = (minOf(maxWidth, maxHeight) - 18.dp).coerceIn(88.dp, 126.dp)
                                        LookStickPad(
                                            onCamStick = onCamStick,
                                            onTogglePad = onToggleAimMode,
                                            haptics = haptics,
                                            stickSize = stickSz,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }
                                }
                            }

                            // Clean Action Keys Column
                            Column(
                                modifier = Modifier
                                    .width(62.dp)
                                    .fillMaxHeight(),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                MomentaryKeyCap(
                                    label = if (arrows) "C" else "F",
                                    pressed = (buttonsMask and BTN_Y) != 0,
                                    haptics = haptics,
                                    modifier = Modifier.weight(1f).fillMaxWidth(),
                                    onChange = { onSetBit(BTN_Y, it) },
                                )
                                MomentaryKeyCap(
                                    label = if (arrows) "X" else "R",
                                    pressed = (buttonsMask and BTN_X) != 0,
                                    haptics = haptics,
                                    modifier = Modifier.weight(1f).fillMaxWidth(),
                                    onChange = { onSetBit(BTN_X, it) },
                                )
                                if (!arrows) {
                                    MomentaryKeyCap(
                                        label = "V",
                                        pressed = (buttonsMask and BTN_R3) != 0,
                                        haptics = haptics,
                                        modifier = Modifier.weight(1f).fillMaxWidth(),
                                        onChange = { onSetBit(BTN_R3, it) },
                                    )
                                }
                            }
                        }

                        MomentaryKeyCap(
                            label = "SPACE",
                            pressed = (buttonsMask and BTN_A) != 0,
                            accented = true,
                            haptics = haptics,
                            modifier = Modifier.fillMaxWidth(),
                            height = 36.dp,
                            onChange = { onSetBit(BTN_A, it) },
                        )
                    }
                }
            }
        } else {
            // Open Portrait Ergonomic WASD + Aim Layout (no enclosing outer box)
            Row(
                modifier = Modifier
                    .weight(1.05f)
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier
                        .weight(1.08f)
                        .fillMaxHeight(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceEvenly,
                ) {
                    BoxWithConstraints(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        val padSz = (minOf(maxWidth, maxHeight) * 0.92f).coerceIn(108.dp, 154.dp)
                        WasdClusterPad(
                            arrows = arrows,
                            size = padSz,
                            haptics = haptics,
                            onVector = onMoveVector,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        ToggleKeyCap(
                            label = "SHIFT",
                            active = sprintLatched,
                            haptics = haptics,
                            modifier = Modifier.weight(1f),
                            height = 36.dp,
                            onClick = onToggleSprint,
                        )
                        MomentaryKeyCap(
                            label = if (arrows) "Z" else "CTRL",
                            pressed = (buttonsMask and BTN_B) != 0,
                            haptics = haptics,
                            modifier = Modifier.weight(1f),
                            height = 36.dp,
                            onChange = { onSetBit(BTN_B, it) },
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .weight(0.92f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        MomentaryKeyCap(
                            label = if (arrows) "C" else "F",
                            pressed = (buttonsMask and BTN_Y) != 0,
                            haptics = haptics,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            onChange = { onSetBit(BTN_Y, it) },
                        )
                        MomentaryKeyCap(
                            label = if (arrows) "X" else "R",
                            pressed = (buttonsMask and BTN_X) != 0,
                            haptics = haptics,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            onChange = { onSetBit(BTN_X, it) },
                        )
                    }
                    if (!arrows) {
                        MomentaryKeyCap(
                            label = "V",
                            pressed = (buttonsMask and BTN_R3) != 0,
                            haptics = haptics,
                            modifier = Modifier.fillMaxWidth(),
                            height = 36.dp,
                            onChange = { onSetBit(BTN_R3, it) },
                        )
                    }
                    MomentaryKeyCap(
                        label = "SPACE",
                        pressed = (buttonsMask and BTN_A) != 0,
                        accented = true,
                        haptics = haptics,
                        modifier = Modifier.fillMaxWidth(),
                        height = 46.dp,
                        onChange = { onSetBit(BTN_A, it) },
                    )
                }
            }

            // Sleek inline hotbar separating movement keys from aim surface
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(AnoxColor.Raised.copy(alpha = 0.7f), CircleShape)
                    .border(0.5.dp, AnoxColor.Hairline, CircleShape)
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MicroActionPill(if (arrows) "BACK" else "TAB", (buttonsMask and BTN_BACK) != 0, haptics) {
                    onSetBit(BTN_BACK, it)
                }
                if (!arrows) {
                    listOf(
                        "1" to BTN_DPAD_UP,
                        "2" to BTN_DPAD_RIGHT,
                        "3" to BTN_DPAD_DOWN,
                        "4" to BTN_DPAD_LEFT,
                    ).forEach { (digit, bit) ->
                        MomentaryKeyCap(
                            label = digit,
                            pressed = (buttonsMask and bit) != 0,
                            haptics = haptics,
                            modifier = Modifier.weight(1f),
                            height = 26.dp,
                            onChange = { onSetBit(bit, it) },
                        )
                    }
                } else {
                    Spacer(Modifier.weight(1f))
                }
                MicroActionPill("ESC", (buttonsMask and BTN_START) != 0, haptics, accent = true) {
                    onSetBit(BTN_START, it)
                }
            }

            // Bottom Aim Surface
            Box(
                modifier = Modifier
                    .weight(0.88f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                if (arrows) {
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MomentaryKeyCap(
                            label = "Q",
                            pressed = lt > 0.35f,
                            haptics = haptics,
                            modifier = Modifier.weight(1f).height(52.dp),
                            onChange = onLt,
                        )
                        MomentaryKeyCap(
                            label = "E",
                            pressed = (buttonsMask and BTN_RB) != 0,
                            haptics = haptics,
                            modifier = Modifier.weight(1f).height(52.dp),
                            onChange = { onSetBit(BTN_RB, it) },
                        )
                        MomentaryKeyCap(
                            label = "ESC",
                            pressed = (buttonsMask and BTN_START) != 0,
                            haptics = haptics,
                            modifier = Modifier.weight(1f).height(52.dp),
                            onChange = { onSetBit(BTN_START, it) },
                        )
                        MomentaryKeyCap(
                            label = "ENTER",
                            pressed = rt > 0.35f,
                            accented = true,
                            haptics = haptics,
                            modifier = Modifier.weight(1.3f).height(52.dp),
                            onChange = onRt,
                        )
                    }
                } else if (mouseAimPad) {
                    MouseAimPad(
                        connected = connected,
                        client = client,
                        onToggleStick = onToggleAimMode,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                        val stickSz = (minOf(maxWidth, maxHeight) - 18.dp).coerceIn(90.dp, 126.dp)
                        LookStickPad(
                            onCamStick = onCamStick,
                            onTogglePad = onToggleAimMode,
                            haptics = haptics,
                            stickSize = stickSz,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WasdClusterPad(
    arrows: Boolean,
    size: Dp,
    haptics: Tactile,
    onVector: (Float, Float) -> Unit,
) {
    val onVecLatest by rememberUpdatedState(onVector)
    var activeDir by remember { mutableStateOf(Pair(0f, 0f)) }

    val wActive = activeDir.second > 0.3f
    val sActive = activeDir.second < -0.3f
    val aActive = activeDir.first < -0.3f
    val dActive = activeDir.first > 0.3f

    val baseCol = AnoxColor.Base
    val overlayCol = AnoxColor.Overlay
    val hairlineCol = AnoxColor.Hairline
    val accentCol = AnoxColor.Accent

    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(
                brush = Brush.radialGradient(
                    colors = listOf(
                        baseCol.copy(alpha = 0.68f),
                        overlayCol.copy(alpha = 0.28f),
                    ),
                ),
                shape = CircleShape,
            )
            .border(1.dp, hairlineCol.copy(alpha = 0.72f), CircleShape)
            .pointerInput(arrows) {
                awaitPointerEventScope {
                    val center = Offset(this.size.width / 2f, this.size.height / 2f)
                    val dead = minOf(this.size.width, this.size.height) * 0.10f
                    var last = Pair(0f, 0f)
                    try {
                        while (true) {
                            val ev = awaitPointerEvent(PointerEventPass.Main)
                            val ptr = ev.changes.firstOrNull { it.pressed }
                            ev.changes.forEach { it.consume() }
                            if (ptr == null) {
                                if (last != Pair(0f, 0f)) {
                                    last = Pair(0f, 0f)
                                    activeDir = last
                                    onVecLatest(0f, 0f)
                                }
                            } else {
                                val delta = ptr.position - center
                                val dist = hypot(delta.x, delta.y)
                                val next = if (dist < dead) {
                                    Pair(0f, 0f)
                                } else {
                                    val deg = Math.toDegrees(atan2(delta.y.toDouble(), delta.x.toDouble()))
                                    val right = deg > -62.0 && deg < 62.0
                                    val down = deg > 28.0 && deg < 152.0
                                    val left = deg > 118.0 || deg < -118.0
                                    val up = deg < -28.0 && deg > -152.0
                                    Pair(
                                        (if (right) 1f else 0f) + (if (left) -1f else 0f),
                                        (if (up) 1f else 0f) + (if (down) -1f else 0f),
                                    )
                                }
                                if (next != last) {
                                    last = next
                                    activeDir = next
                                    if (next != Pair(0f, 0f)) haptics.key()
                                    onVecLatest(next.first, next.second)
                                }
                            }
                        }
                    } finally {
                        activeDir = Pair(0f, 0f)
                        onVecLatest(0f, 0f)
                    }
                }
            }
            .padding(8.dp),
    ) {
        val keySize = size * 0.28f
        KeycapVisual(
            text = if (arrows) "↑" else "W",
            active = wActive,
            modifier = Modifier.size(keySize).align(Alignment.TopCenter),
        )
        KeycapVisual(
            text = if (arrows) "←" else "A",
            active = aActive,
            modifier = Modifier.size(keySize).align(Alignment.CenterStart),
        )
        KeycapVisual(
            text = if (arrows) "→" else "D",
            active = dActive,
            modifier = Modifier.size(keySize).align(Alignment.CenterEnd),
        )
        KeycapVisual(
            text = if (arrows) "↓" else "S",
            active = sActive,
            modifier = Modifier.size(keySize).align(Alignment.BottomCenter),
        )
        // Tactile center jewel indicator
        Box(
            modifier = Modifier
                .size(7.dp)
                .align(Alignment.Center)
                .background(
                    color = if (activeDir != Pair(0f, 0f)) accentCol else hairlineCol.copy(alpha = 0.75f),
                    shape = CircleShape,
                ),
        )
    }
}

@Composable
private fun KeycapVisual(
    text: String,
    active: Boolean,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(11.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(
                color = if (active) AnoxColor.Accent.copy(alpha = 0.24f) else AnoxColor.Raised.copy(alpha = 0.92f),
                shape = shape,
            )
            .border(
                width = if (active) 1.3.dp else 0.8.dp,
                color = if (active) AnoxColor.Accent else AnoxColor.Hairline.copy(alpha = 0.82f),
                shape = shape,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = if (active) AnoxColor.Accent else AnoxColor.TextPrimary,
        )
    }
}

@Composable
private fun MouseAimPad(
    connected: Boolean,
    client: AnoxClient,
    onToggleStick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val curConnected by rememberUpdatedState(connected)
    var touching by remember { mutableStateOf(false) }
    var reticle by remember { mutableStateOf<Offset?>(null) }
    val accent = AnoxColor.Accent
    val hairline = AnoxColor.Hairline

    Box(
        modifier = modifier
            .anoxSurface(
                fill = AnoxColor.Raised.copy(alpha = 0.85f),
                borderColor = if (touching) accent.copy(alpha = 0.75f) else hairline,
                radius = 22.dp,
                selected = touching,
                role = SurfaceRoleKind.Content,
            )
            .clip(RoundedCornerShape(22.dp))
            .pointerInput(client) {
                awaitPointerEventScope {
                    var lastPos: Offset? = null
                    try {
                        while (true) {
                            val ev = awaitPointerEvent(PointerEventPass.Main)
                            val ptr = ev.changes.firstOrNull { it.pressed }
                            ev.changes.forEach { it.consume() }
                            if (ptr == null) {
                                touching = false
                                lastPos = null
                                reticle = null
                            } else {
                                touching = true
                                reticle = ptr.position
                                val prev = lastPos
                                lastPos = ptr.position
                                if (prev != null && curConnected) {
                                    val delta = ptr.position - prev
                                    if (delta != Offset.Zero) {
                                        client.move(delta.x * 1.55f, delta.y * 1.55f)
                                    }
                                }
                            }
                        }
                    } finally {
                        touching = false
                        reticle = null
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            // Optical sensor dot matrix
            val cols = 7
            val rows = 4
            for (c in 0 until cols) {
                for (r in 0 until rows) {
                    drawCircle(
                        color = hairline.copy(alpha = 0.36f),
                        radius = 1.dp.toPx(),
                        center = Offset(
                            x = w * ((c + 0.5f) / cols),
                            y = h * ((r + 0.5f) / rows),
                        ),
                    )
                }
            }
            // Precision hollow center crosshair
            val c = center
            val innerGap = 5.dp.toPx()
            val outerArm = 16.dp.toPx()
            val strokeW = 1.dp.toPx()
            val crossColor = if (touching) accent.copy(alpha = 0.55f) else hairline.copy(alpha = 0.48f)
            drawLine(crossColor, Offset(c.x - outerArm, c.y), Offset(c.x - innerGap, c.y), strokeW, StrokeCap.Round)
            drawLine(crossColor, Offset(c.x + innerGap, c.y), Offset(c.x + outerArm, c.y), strokeW, StrokeCap.Round)
            drawLine(crossColor, Offset(c.x, c.y - outerArm), Offset(c.x, c.y - innerGap), strokeW, StrokeCap.Round)
            drawLine(crossColor, Offset(c.x, c.y + innerGap), Offset(c.x, c.y + outerArm), strokeW, StrokeCap.Round)
            drawCircle(crossColor, radius = 1.8.dp.toPx(), center = c)

            reticle?.let { r ->
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(accent.copy(alpha = 0.32f), Color.Transparent),
                        center = r,
                        radius = 36.dp.toPx(),
                    ),
                    radius = 36.dp.toPx(),
                    center = r,
                )
                drawCircle(
                    color = accent.copy(alpha = 0.45f),
                    radius = 11.dp.toPx(),
                    center = r,
                    style = Stroke(width = 1.dp.toPx()),
                )
                drawCircle(accent, radius = 3.5.dp.toPx(), center = r)
            }
        }
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(8.dp)
                .clip(CircleShape)
                .background(AnoxColor.Overlay.copy(alpha = 0.72f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onToggleStick,
                )
                .padding(horizontal = 9.dp, vertical = 4.dp),
        ) {
            Text(
                text = "Stick",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = AnoxColor.TextSecondary,
            )
        }
    }
}

@Composable
private fun LookStickPad(
    onCamStick: (Float, Float) -> Unit,
    onTogglePad: () -> Unit,
    haptics: Tactile,
    stickSize: Dp,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.anoxSurface(
            fill = AnoxColor.Raised.copy(alpha = 0.85f),
            borderColor = AnoxColor.Hairline,
            radius = 22.dp,
            role = SurfaceRoleKind.Content,
        ),
        contentAlignment = Alignment.Center,
    ) {
        AnalogThumbstick("AIM", stickSize, haptics, onCamStick)
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(8.dp)
                .clip(CircleShape)
                .background(AnoxColor.Overlay.copy(alpha = 0.72f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onTogglePad,
                )
                .padding(horizontal = 9.dp, vertical = 4.dp),
        ) {
            Text(
                text = "Pad",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = AnoxColor.TextSecondary,
            )
        }
    }
}

@Composable
private fun GripDeckPanel(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = modifier.anoxSurface(
            fill = AnoxColor.Raised,
            borderColor = AnoxColor.Hairline,
            radius = 22.dp,
            role = SurfaceRoleKind.Content,
        ),
    ) {
        ProvideAnoxNested(true) {
            content()
        }
    }
}

@Composable
private fun ShoulderTriggerPair(
    outerLabel: String,
    outerPressed: Boolean,
    innerLabel: String,
    innerPressed: Boolean,
    outerFirst: Boolean,
    haptics: Tactile,
    modifier: Modifier = Modifier,
    outerAccented: Boolean = false,
    onOuterChange: (Boolean) -> Unit,
    onInnerChange: (Boolean) -> Unit,
) {
    val outerShape = if (outerFirst) {
        RoundedCornerShape(topStart = 20.dp, bottomStart = 14.dp, topEnd = 8.dp, bottomEnd = 8.dp)
    } else {
        RoundedCornerShape(topStart = 8.dp, bottomStart = 8.dp, topEnd = 20.dp, bottomEnd = 14.dp)
    }
    val innerShape = if (outerFirst) {
        RoundedCornerShape(topStart = 8.dp, bottomStart = 8.dp, topEnd = 16.dp, bottomEnd = 16.dp)
    } else {
        RoundedCornerShape(topStart = 16.dp, bottomStart = 16.dp, topEnd = 8.dp, bottomEnd = 8.dp)
    }
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (outerFirst) {
            ShoulderCell(outerLabel, outerPressed, outerShape, outerAccented, haptics, Modifier.weight(1.1f), onOuterChange)
            ShoulderCell(innerLabel, innerPressed, innerShape, false, haptics, Modifier.weight(0.9f), onInnerChange)
        } else {
            ShoulderCell(innerLabel, innerPressed, innerShape, false, haptics, Modifier.weight(0.9f), onInnerChange)
            ShoulderCell(outerLabel, outerPressed, outerShape, outerAccented, haptics, Modifier.weight(1.1f), onOuterChange)
        }
    }
}

@Composable
private fun ShoulderCell(
    label: String,
    pressed: Boolean,
    shape: RoundedCornerShape,
    accentTint: Boolean,
    haptics: Tactile,
    modifier: Modifier = Modifier,
    onChange: (Boolean) -> Unit,
) {
    val onChangeLatest by rememberUpdatedState(onChange)
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.94f else 1f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 900f),
        label = "trig-$label",
    )
    val activeCol = AnoxColor.Accent
    Box(
        modifier = modifier
            .height(40.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .background(
                color = when {
                    pressed -> activeCol.copy(alpha = 0.28f)
                    accentTint -> activeCol.copy(alpha = 0.14f)
                    else -> AnoxColor.Raised
                },
                shape = shape,
            )
            .border(
                width = if (pressed || accentTint) 1.dp else 0.75.dp,
                color = if (pressed || accentTint) activeCol.copy(alpha = 0.65f) else AnoxColor.Hairline,
                shape = shape,
            )
            .pointerInput(label) {
                awaitPointerEventScope {
                    var active = false
                    try {
                        while (true) {
                            val ev = awaitPointerEvent(PointerEventPass.Main)
                            val down = ev.changes.any { it.pressed }
                            ev.changes.forEach { it.consume() }
                            if (down != active) {
                                active = down
                                if (down) haptics.click()
                                onChangeLatest(down)
                            }
                        }
                    } finally {
                        if (active) onChangeLatest(false)
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = if (pressed || accentTint) activeCol else AnoxColor.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (accentTint || pressed) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 4.dp)
                    .width(20.dp)
                    .height(2.dp)
                    .background(
                        color = if (pressed) activeCol else activeCol.copy(alpha = 0.55f),
                        shape = CircleShape,
                    ),
            )
        }
    }
}

@Composable
private fun MenuActionCluster(
    buttonsMask: Int,
    haptics: Tactile,
    onSetBit: (Int, Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .background(AnoxColor.Raised.copy(alpha = 0.82f), CircleShape)
            .border(0.6.dp, AnoxColor.Hairline, CircleShape)
            .padding(horizontal = 5.dp, vertical = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MicroActionPill("VIEW", (buttonsMask and BTN_BACK) != 0, haptics) {
            onSetBit(BTN_BACK, it)
        }
        NexusHomeButton(
            pressed = (buttonsMask and BTN_GUIDE) != 0,
            haptics = haptics,
            onChange = { onSetBit(BTN_GUIDE, it) },
        )
        MicroActionPill("MENU", (buttonsMask and BTN_START) != 0, haptics) {
            onSetBit(BTN_START, it)
        }
    }
}

@Composable
private fun NexusHomeButton(
    pressed: Boolean,
    haptics: Tactile,
    onChange: (Boolean) -> Unit,
) {
    val onChangeLatest by rememberUpdatedState(onChange)
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.90f else 1f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 900f),
        label = "nexus-home",
    )
    Box(
        modifier = Modifier
            .size(28.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .background(
                color = if (pressed) AnoxColor.Accent.copy(alpha = 0.28f) else AnoxColor.Accent.copy(alpha = 0.14f),
                shape = CircleShape,
            )
            .border(
                width = if (pressed) 1.2.dp else 0.75.dp,
                color = AnoxColor.Accent.copy(alpha = if (pressed) 0.95f else 0.55f),
                shape = CircleShape,
            )
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    var active = false
                    try {
                        while (true) {
                            val ev = awaitPointerEvent(PointerEventPass.Main)
                            val down = ev.changes.any { it.pressed }
                            ev.changes.forEach { it.consume() }
                            if (down != active) {
                                active = down
                                if (down) haptics.click()
                                onChangeLatest(down)
                            }
                        }
                    } finally {
                        if (active) onChangeLatest(false)
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        AnoxLogoMark(
            accent = AnoxColor.Accent,
            partner = AnoxColor.TextPrimary,
            size = 15.dp,
            liquid = false,
        )
    }
}

@Composable
private fun StickWithClickSatellite(
    stickLabel: String,
    clickLabel: String,
    stickSize: Dp,
    clickPressed: Boolean,
    clickOnEnd: Boolean,
    haptics: Tactile,
    modifier: Modifier = Modifier,
    onMove: (Float, Float) -> Unit,
    onClickChange: (Boolean) -> Unit,
) {
    val onChangeLatest by rememberUpdatedState(onClickChange)
    Box(modifier = modifier.size(stickSize)) {
        AnalogThumbstick(stickLabel, stickSize, haptics, onMove)
        Box(
            modifier = Modifier
                .align(if (clickOnEnd) Alignment.BottomEnd else Alignment.BottomStart)
                .size(27.dp)
                .clip(CircleShape)
                .background(
                    color = if (clickPressed) AnoxColor.Accent.copy(alpha = 0.30f) else AnoxColor.Raised.copy(alpha = 0.96f),
                    shape = CircleShape,
                )
                .border(
                    width = if (clickPressed) 1.2.dp else 0.75.dp,
                    color = if (clickPressed) AnoxColor.Accent else AnoxColor.Hairline,
                    shape = CircleShape,
                )
                .pointerInput(clickLabel) {
                    awaitPointerEventScope {
                        var active = false
                        try {
                            while (true) {
                                val ev = awaitPointerEvent(PointerEventPass.Main)
                                val down = ev.changes.any { it.pressed }
                                ev.changes.forEach { it.consume() }
                                if (down != active) {
                                    active = down
                                    if (down) haptics.key()
                                    onChangeLatest(down)
                                }
                            }
                        } finally {
                            if (active) onChangeLatest(false)
                        }
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = clickLabel,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 9.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = if (clickPressed) AnoxColor.Accent else AnoxColor.TextSecondary,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun MomentaryKeyCap(
    label: String,
    pressed: Boolean,
    haptics: Tactile,
    modifier: Modifier = Modifier,
    subLabel: String? = null,
    accented: Boolean = false,
    height: Dp = 36.dp,
    onChange: (Boolean) -> Unit,
) {
    val onChangeLatest by rememberUpdatedState(onChange)
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.94f else 1f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 900f),
        label = "keycap-$label",
    )
    Box(
        modifier = modifier
            .height(height)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .anoxSurface(
                fill = when {
                    pressed -> AnoxColor.Accent.copy(alpha = 0.30f)
                    accented -> AnoxColor.Accent.copy(alpha = 0.14f)
                    else -> AnoxColor.Overlay.copy(alpha = 0.78f)
                },
                borderColor = if (pressed || accented) AnoxColor.Accent.copy(alpha = 0.72f) else AnoxColor.Hairline.copy(alpha = 0.75f),
                radius = 12.dp,
                pressed = pressed,
                selected = pressed,
                role = SurfaceRoleKind.Control,
            )
            .pointerInput(label) {
                awaitPointerEventScope {
                    var active = false
                    try {
                        while (true) {
                            val ev = awaitPointerEvent(PointerEventPass.Main)
                            val down = ev.changes.any { it.pressed }
                            ev.changes.forEach { it.consume() }
                            if (down != active) {
                                active = down
                                if (down) haptics.key()
                                onChangeLatest(down)
                            }
                        }
                    } finally {
                        if (active) onChangeLatest(false)
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        if (subLabel != null) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = if (pressed || accented) AnoxColor.Accent else AnoxColor.TextPrimary,
                )
                Text(
                    text = subLabel,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                    color = AnoxColor.TextTertiary,
                )
            }
        } else {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = if (pressed || accented) AnoxColor.Accent else AnoxColor.TextPrimary,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun ToggleKeyCap(
    label: String,
    active: Boolean,
    haptics: Tactile,
    modifier: Modifier = Modifier,
    height: Dp = 36.dp,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .height(height)
            .anoxSurface(
                fill = if (active) AnoxColor.Accent.copy(alpha = 0.24f) else AnoxColor.Overlay.copy(alpha = 0.78f),
                borderColor = if (active) AnoxColor.Accent else AnoxColor.Hairline.copy(alpha = 0.75f),
                radius = 12.dp,
                selected = active,
                role = SurfaceRoleKind.Control,
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {
                haptics.key()
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = if (active) AnoxColor.Accent else AnoxColor.TextSecondary,
            maxLines = 1,
        )
    }
}

@Composable
private fun MicroActionPill(
    label: String,
    pressed: Boolean,
    haptics: Tactile,
    accent: Boolean = false,
    onChange: (Boolean) -> Unit,
) {
    val onChangeLatest by rememberUpdatedState(onChange)
    Box(
        modifier = Modifier
            .height(26.dp)
            .anoxSurface(
                fill = when {
                    pressed -> AnoxColor.Accent.copy(alpha = 0.30f)
                    accent -> AnoxColor.Accent.copy(alpha = 0.14f)
                    else -> AnoxColor.Raised
                },
                borderColor = if (pressed || accent) AnoxColor.Accent.copy(alpha = 0.68f) else AnoxColor.Hairline,
                radius = 999.dp,
                pressed = pressed,
                role = SurfaceRoleKind.Control,
            )
            .pointerInput(label) {
                awaitPointerEventScope {
                    var active = false
                    try {
                        while (true) {
                            val ev = awaitPointerEvent(PointerEventPass.Main)
                            val down = ev.changes.any { it.pressed }
                            ev.changes.forEach { it.consume() }
                            if (down != active) {
                                active = down
                                if (down) haptics.key()
                                onChangeLatest(down)
                            }
                        }
                    } finally {
                        if (active) onChangeLatest(false)
                    }
                }
            }
            .padding(horizontal = 11.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = if (pressed || accent) AnoxColor.Accent else AnoxColor.TextSecondary,
            maxLines = 1,
        )
    }
}

@Composable
private fun AnalogThumbstick(
    label: String,
    size: Dp,
    haptics: Tactile,
    onMove: (Float, Float) -> Unit,
) {
    val onMoveLatest by rememberUpdatedState(onMove)
    var knobOffset by remember { mutableStateOf(Offset.Zero) }
    var active by remember { mutableStateOf(false) }

    val animX by animateFloatAsState(
        targetValue = knobOffset.x,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = if (active) 2200f else 500f),
        label = "stick-x-$label",
    )
    val animY by animateFloatAsState(
        targetValue = knobOffset.y,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = if (active) 2200f else 500f),
        label = "stick-y-$label",
    )

    val accent = AnoxColor.Accent
    val hairline = AnoxColor.Hairline
    val overlay = AnoxColor.Overlay
    val raised = AnoxColor.Raised
    val base = AnoxColor.Base
    val textCol = AnoxColor.TextSecondary

    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(
                brush = Brush.radialGradient(
                    colors = listOf(
                        base.copy(alpha = 0.72f),
                        overlay.copy(alpha = 0.30f),
                    ),
                ),
                shape = CircleShape,
            )
            .border(
                width = if (active) 1.5.dp else 1.dp,
                color = if (active) accent.copy(alpha = 0.85f) else hairline.copy(alpha = 0.75f),
                shape = CircleShape,
            )
            .pointerInput(label) {
                awaitPointerEventScope {
                    val center = Offset(this.size.width / 2f, this.size.height / 2f)
                    val maxRadius = (minOf(this.size.width, this.size.height) / 2f) * 0.66f
                    try {
                        while (true) {
                            val ev = awaitPointerEvent(PointerEventPass.Main)
                            val ptr = ev.changes.firstOrNull { it.pressed }
                            ev.changes.forEach { it.consume() }
                            if (ptr == null) {
                                if (active) {
                                    active = false
                                    knobOffset = Offset.Zero
                                    onMoveLatest(0f, 0f)
                                }
                            } else {
                                if (!active) {
                                    active = true
                                    haptics.contact()
                                }
                                val delta = ptr.position - center
                                val dist = hypot(delta.x, delta.y)
                                val clamped = if (dist > maxRadius && dist > 0f) {
                                    delta * (maxRadius / dist)
                                } else {
                                    delta
                                }
                                knobOffset = clamped
                                val nx = (clamped.x / maxRadius).coerceIn(-1f, 1f)
                                val ny = (-clamped.y / maxRadius).coerceIn(-1f, 1f)
                                onMoveLatest(nx, ny)
                            }
                        }
                    } finally {
                        active = false
                        knobOffset = Offset.Zero
                        onMoveLatest(0f, 0f)
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val c = center
            val r = this.size.minDimension / 2f
            drawCircle(
                color = hairline.copy(alpha = 0.35f),
                radius = r * 0.28f,
                center = c,
                style = Stroke(width = 1.dp.toPx()),
            )
            // Cardinal gimbal ticks
            for (angle in 0 until 360 step 45) {
                val rad = Math.toRadians(angle.toDouble())
                val inner = r * 0.78f
                val outer = r * 0.88f
                drawLine(
                    color = hairline.copy(alpha = if (angle % 90 == 0) 0.55f else 0.25f),
                    start = Offset(c.x + (kotlin.math.cos(rad) * inner).toFloat(), c.y + (kotlin.math.sin(rad) * inner).toFloat()),
                    end = Offset(c.x + (kotlin.math.cos(rad) * outer).toFloat(), c.y + (kotlin.math.sin(rad) * outer).toFloat()),
                    strokeWidth = 1.2.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }

            val knobCenter = Offset(c.x + animX, c.y + animY)
            val knobR = r * 0.38f
            if (active) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(accent.copy(alpha = 0.38f), Color.Transparent),
                        center = knobCenter,
                        radius = knobR * 1.9f,
                    ),
                    radius = knobR * 1.9f,
                    center = knobCenter,
                )
            }
            drawCircle(
                brush = Brush.radialGradient(
                    colors = if (active) {
                        listOf(accent.copy(alpha = 0.32f), overlay.copy(alpha = 0.92f))
                    } else {
                        listOf(raised, overlay)
                    },
                    center = Offset(knobCenter.x, knobCenter.y - knobR * 0.25f),
                    radius = knobR * 1.15f,
                ),
                radius = knobR,
                center = knobCenter,
            )
            drawCircle(
                color = if (active) accent else hairline.copy(alpha = 0.92f),
                radius = knobR,
                center = knobCenter,
                style = Stroke(width = 1.4.dp.toPx()),
            )
            // Concave thumb dish ring
            drawCircle(
                color = Color.White.copy(alpha = if (active) 0.26f else 0.10f),
                radius = knobR * 0.66f,
                center = knobCenter,
                style = Stroke(width = 0.85.dp.toPx()),
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = if (active) accent else textCol.copy(alpha = 0.78f),
            modifier = Modifier.offset { IntOffset(animX.roundToInt(), animY.roundToInt()) },
        )
    }
}

@Composable
private fun AbxyDiamond(
    mask: Int,
    size: Dp,
    haptics: Tactile,
    onButton: (Int, Boolean) -> Unit,
) {
    val btnSize = size * 0.33f
    val hairline = AnoxColor.Hairline
    val overlay = AnoxColor.Overlay
    Box(modifier = Modifier.size(size)) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val c = center
            val r = this.size.minDimension * 0.44f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(overlay.copy(alpha = 0.30f), Color.Transparent),
                    center = c,
                    radius = r * 1.15f,
                ),
                radius = r * 1.15f,
                center = c,
            )
            drawCircle(
                color = hairline.copy(alpha = 0.42f),
                radius = r,
                center = c,
                style = Stroke(width = 0.85.dp.toPx()),
            )
        }
        FaceButton("Y", Color(0xFFFBBF24), (mask and BTN_Y) != 0, btnSize, haptics, Modifier.align(Alignment.TopCenter)) {
            onButton(BTN_Y, it)
        }
        FaceButton("X", Color(0xFF38BDF8), (mask and BTN_X) != 0, btnSize, haptics, Modifier.align(Alignment.CenterStart)) {
            onButton(BTN_X, it)
        }
        FaceButton("B", Color(0xFFF87171), (mask and BTN_B) != 0, btnSize, haptics, Modifier.align(Alignment.CenterEnd)) {
            onButton(BTN_B, it)
        }
        FaceButton("A", Color(0xFF34D399), (mask and BTN_A) != 0, btnSize, haptics, Modifier.align(Alignment.BottomCenter)) {
            onButton(BTN_A, it)
        }
    }
}

@Composable
private fun FaceButton(
    label: String,
    color: Color,
    pressed: Boolean,
    size: Dp,
    haptics: Tactile,
    modifier: Modifier = Modifier,
    onChange: (Boolean) -> Unit,
) {
    val onChangeLatest by rememberUpdatedState(onChange)
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.89f else 1f,
        animationSpec = spring(dampingRatio = 0.62f, stiffness = 920f),
        label = "face-$label",
    )
    Box(
        modifier = modifier
            .size(size)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .background(
                color = if (pressed) color.copy(alpha = 0.24f) else AnoxColor.Raised.copy(alpha = 0.96f),
                shape = CircleShape,
            )
            .border(
                width = if (pressed) 1.5.dp else 0.9.dp,
                color = if (pressed) color else AnoxColor.Hairline,
                shape = CircleShape,
            )
            .pointerInput(label) {
                awaitPointerEventScope {
                    var active = false
                    try {
                        while (true) {
                            val ev = awaitPointerEvent(PointerEventPass.Main)
                            val down = ev.changes.any { it.pressed }
                            ev.changes.forEach { it.consume() }
                            if (down != active) {
                                active = down
                                if (down) haptics.click()
                                onChangeLatest(down)
                            }
                        }
                    } finally {
                        if (active) onChangeLatest(false)
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = if (pressed) color else color.copy(alpha = 0.86f),
        )
    }
}

@Composable
private fun SculptedDPad(
    mask: Int,
    size: Dp,
    haptics: Tactile,
    onMask: (up: Boolean, down: Boolean, left: Boolean, right: Boolean) -> Unit,
) {
    val onMaskLatest by rememberUpdatedState(onMask)
    val up = (mask and BTN_DPAD_UP) != 0
    val down = (mask and BTN_DPAD_DOWN) != 0
    val left = (mask and BTN_DPAD_LEFT) != 0
    val right = (mask and BTN_DPAD_RIGHT) != 0

    val accent = AnoxColor.Accent
    val hairline = AnoxColor.Hairline
    val overlay = AnoxColor.Overlay
    val raised = AnoxColor.Raised
    val base = AnoxColor.Base
    val anyPressed = up || down || left || right

    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(
                brush = Brush.radialGradient(
                    colors = listOf(
                        base.copy(alpha = 0.72f),
                        overlay.copy(alpha = 0.28f),
                    ),
                ),
                shape = CircleShape,
            )
            .border(
                width = if (anyPressed) 1.3.dp else 1.dp,
                color = if (anyPressed) accent.copy(alpha = 0.65f) else hairline.copy(alpha = 0.75f),
                shape = CircleShape,
            )
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    val center = Offset(this.size.width / 2f, this.size.height / 2f)
                    val deadR = minOf(this.size.width, this.size.height) * 0.11f
                    var lastState = 0
                    try {
                        while (true) {
                            val ev = awaitPointerEvent(PointerEventPass.Main)
                            val ptr = ev.changes.firstOrNull { it.pressed }
                            ev.changes.forEach { it.consume() }
                            if (ptr == null) {
                                if (lastState != 0) {
                                    lastState = 0
                                    onMaskLatest(false, false, false, false)
                                }
                            } else {
                                val delta = ptr.position - center
                                val dist = hypot(delta.x, delta.y)
                                if (dist < deadR) {
                                    if (lastState != 0) {
                                        lastState = 0
                                        onMaskLatest(false, false, false, false)
                                    }
                                } else {
                                    val angle = Math.toDegrees(atan2(delta.y.toDouble(), delta.x.toDouble()))
                                    val r = angle > -65.0 && angle < 65.0
                                    val d = angle > 25.0 && angle < 155.0
                                    val l = angle > 115.0 || angle < -115.0
                                    val u = angle < -25.0 && angle > -155.0
                                    val bits = (if (u) 1 else 0) or
                                        (if (d) 2 else 0) or
                                        (if (l) 4 else 0) or
                                        (if (r) 8 else 0)
                                    if (bits != lastState) {
                                        lastState = bits
                                        haptics.key()
                                        onMaskLatest(u, d, l, r)
                                    }
                                }
                            }
                        }
                    } finally {
                        if (lastState != 0) onMaskLatest(false, false, false, false)
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = this.size.width
            val h = this.size.height
            val cx = w * 0.5f
            val cy = h * 0.5f
            val arm = w * 0.135f
            val ext = w * 0.39f
            val cr = CornerRadius(4.dp.toPx(), 4.dp.toPx())

            // Machined cross keycaps
            drawRoundRect(
                color = raised.copy(alpha = 0.96f),
                topLeft = Offset(cx - arm, cy - ext),
                size = Size(arm * 2f, ext * 2f),
                cornerRadius = cr,
            )
            drawRoundRect(
                color = raised.copy(alpha = 0.96f),
                topLeft = Offset(cx - ext, cy - arm),
                size = Size(ext * 2f, arm * 2f),
                cornerRadius = cr,
            )

            // Directional active highlights
            if (up) {
                drawRoundRect(accent.copy(alpha = 0.34f), Offset(cx - arm, cy - ext), Size(arm * 2f, ext * 0.78f), cr)
            }
            if (down) {
                drawRoundRect(accent.copy(alpha = 0.34f), Offset(cx - arm, cy + ext * 0.22f), Size(arm * 2f, ext * 0.78f), cr)
            }
            if (left) {
                drawRoundRect(accent.copy(alpha = 0.34f), Offset(cx - ext, cy - arm), Size(ext * 0.78f, arm * 2f), cr)
            }
            if (right) {
                drawRoundRect(accent.copy(alpha = 0.34f), Offset(cx + ext * 0.22f, cy - arm), Size(ext * 0.78f, arm * 2f), cr)
            }

            // Crisp directional chevron ticks
            val stroke = 1.6.dp.toPx()
            val arrowOff = ext * 0.68f
            val tip = 4.dp.toPx()
            fun chevron(px: Float, py: Float, dx1: Float, dy1: Float, dx2: Float, dy2: Float, active: Boolean) {
                val p = Path().apply {
                    moveTo(px + dx1, py + dy1)
                    lineTo(px, py)
                    lineTo(px + dx2, py + dy2)
                }
                drawPath(
                    p,
                    color = if (active) accent else hairline.copy(alpha = 0.9f),
                    style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
            }
            chevron(cx, cy - arrowOff - 2f, -tip, tip, tip, tip, up)
            chevron(cx, cy + arrowOff + 2f, -tip, -tip, tip, -tip, down)
            chevron(cx - arrowOff - 2f, cy, tip, -tip, tip, tip, left)
            chevron(cx + arrowOff + 2f, cy, -tip, -tip, -tip, tip, right)

            // Center concave dimple
            drawCircle(
                color = hairline.copy(alpha = 0.35f),
                radius = arm * 0.42f,
                center = center,
                style = Stroke(width = 1.dp.toPx()),
            )
        }
    }
}
