package dev.anox.remote.ui.screen

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.anox.remote.net.AnoxClient
import dev.anox.remote.ui.Tactile
import dev.anox.remote.ui.icons.DockMenuIcon
import dev.anox.remote.ui.icons.EyeIcon
import dev.anox.remote.ui.icons.FullscreenIcon
import dev.anox.remote.ui.icons.KeysSurfaceIcon
import dev.anox.remote.ui.icons.RotateScreenIcon
import dev.anox.remote.ui.keyboard.TextSync
import dev.anox.remote.ui.keys.Keys
import dev.anox.remote.ui.theme.AnoxColor
import dev.anox.remote.ui.theme.AnoxRadius
import dev.anox.remote.ui.theme.AnoxSpace
import dev.anox.remote.ui.theme.LocalAnoxContentPadding
import dev.anox.remote.ui.theme.ProvideAnoxNested
import dev.anox.remote.ui.theme.SurfaceRoleKind
import dev.anox.remote.ui.theme.TabularNumbers
import dev.anox.remote.ui.theme.anoxSurface
import dev.anox.remote.ui.touchpad.ScrollEngine
import kotlin.math.abs
import kotlin.math.hypot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class ScreenInputMode(val label: String) {
    Touch("Touch"),
    Trackpad("Pad"),
    View("View"),
}

enum class ScreenScaleMode(val label: String) {
    Fit("Fit"),
    Fill("Fill"),
    Full("Full"),
    ;

    fun next(): ScreenScaleMode = when (this) {
        Fit -> Fill
        Fill -> Full
        Full -> Fit
    }
}

enum class StreamQuality(
    val label: String,
    val maxWidth: Int,
    val quality: Int,
    val fps: Int,
) {
    Fast("Fast", 1024, 74, 60),
    Smooth("Smooth", 1280, 78, 50),
    Hd("HD", 1920, 86, 40),
    ;

    fun next(): StreamQuality = when (this) {
        Fast -> Smooth
        Smooth -> Hd
        Hd -> Fast
    }
}

@Composable
fun ScreenSurface(
    client: AnoxClient,
    monitors: List<AnoxClient.MonitorInfo>,
    connected: Boolean,
    haptics: Tactile,
    isLandscape: Boolean = false,
    immersive: Boolean = false,
    onToggleRotate: () -> Unit = {},
    onToggleImmersive: () -> Unit = {},
    onOpenTabs: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val chromePadding = LocalAnoxContentPadding.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val keyboardController = LocalSoftwareKeyboardController.current
    val rawFrame by client.screenFrame.collectAsState()

    var selectedMonitor by remember { mutableIntStateOf(0) }
    // Off by default until user clicks Eye -> zero background CPU/GPU/RAM usage
    var eyeVisible by remember { mutableStateOf(false) }
    var appResumed by remember { mutableStateOf(true) }
    var streamQuality by remember { mutableStateOf(StreamQuality.Fast) }
    var inputMode by remember { mutableStateOf(ScreenInputMode.Touch) }
    var scaleMode by remember { mutableStateOf(ScreenScaleMode.Fit) }

    // Inline live keyboard + modifier toolbar on top of Android IME
    var showInlineKeys by remember { mutableStateOf(false) }
    var modCtrl by remember { mutableStateOf(false) }
    var modAlt by remember { mutableStateOf(false) }
    var modShift by remember { mutableStateOf(false) }
    var modWin by remember { mutableStateOf(false) }
    var sentImeText by remember { mutableStateOf("") }
    var imeField by remember { mutableStateOf(TextFieldValue("", TextRange(0))) }
    val imeFocusRequester = remember { FocusRequester() }

    // Ping-pong bitmap pool: 2 reusable mutable ARGB_8888 bitmaps eliminate GC stalls & color banding
    val decodeDispatcher = remember { Dispatchers.Default.limitedParallelism(1) }
    val bitmapSlots = remember { arrayOfNulls<Bitmap>(2) }
    var slotIndex by remember { mutableIntStateOf(0) }

    var bitmap by remember { mutableStateOf<ImageBitmap?>(null) }
    var frameWidth by remember { mutableIntStateOf(0) }
    var frameHeight by remember { mutableIntStateOf(0) }
    var fpsCounter by remember { mutableIntStateOf(0) }
    var measuredFps by remember { mutableIntStateOf(0) }
    var fpsWindowStart by remember { mutableLongStateOf(System.currentTimeMillis()) }

    var zoomScale by remember { mutableFloatStateOf(1f) }
    var zoomOffset by remember { mutableStateOf(Offset.Zero) }
    var tapMarker by remember { mutableStateOf<Offset?>(null) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }

    val scrollEngine = remember(client, haptics, scope) {
        ScrollEngine(scope, client::scroll, haptics::scrollTick, natural = true, speedMultiplier = 1.0f)
    }

    LaunchedEffect(monitors.size) {
        if (monitors.isNotEmpty() && selectedMonitor >= monitors.size) {
            selectedMonitor = 0
        }
    }

    // Automatically open / close Android soft keyboard when toggling Keys
    LaunchedEffect(showInlineKeys) {
        if (showInlineKeys) {
            delay(60)
            runCatching { imeFocusRequester.requestFocus() }
            keyboardController?.show()
        } else {
            keyboardController?.hide()
            sentImeText = ""
            imeField = TextFieldValue("", TextRange(0))
            modCtrl = false
            modAlt = false
            modShift = false
            modWin = false
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> appResumed = true
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> appResumed = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val shouldStream = connected && eyeVisible && appResumed

    LaunchedEffect(shouldStream, selectedMonitor, streamQuality) {
        if (shouldStream) {
            client.startScreenStream(
                monitorIndex = selectedMonitor,
                maxWidth = streamQuality.maxWidth,
                quality = streamQuality.quality,
                fps = streamQuality.fps,
            )
        } else if (connected) {
            client.stopScreenStream()
        }
    }

    LaunchedEffect(eyeVisible, connected) {
        if (!eyeVisible || !connected) {
            bitmap = null
            frameWidth = 0
            frameHeight = 0
            measuredFps = 0
            fpsCounter = 0
            zoomScale = 1f
            zoomOffset = Offset.Zero
            scrollEngine.reset()
            withContext(decodeDispatcher) {
                bitmapSlots[0]?.recycle()
                bitmapSlots[1]?.recycle()
                bitmapSlots[0] = null
                bitmapSlots[1] = null
            }
        }
    }

    DisposableEffect(client, connected) {
        onDispose {
            scrollEngine.reset()
            if (connected) client.stopScreenStream()
            bitmap = null
            bitmapSlots[0] = null
            bitmapSlots[1] = null
        }
    }

    // Decode into alternating preallocated mutable ARGB_8888 slot -> sharp desktop colors + ~0 GC churn
    LaunchedEffect(rawFrame?.seq, shouldStream) {
        if (!shouldStream) return@LaunchedEffect
        val frame = rawFrame ?: return@LaunchedEffect
        val decodedBmp = withContext(decodeDispatcher) {
            val targetIdx = slotIndex
            val candidate = bitmapSlots[targetIdx]
            val canReuse = candidate != null &&
                !candidate.isRecycled &&
                candidate.width == frame.width &&
                candidate.height == frame.height
            val opts = BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.ARGB_8888
                inMutable = true
                inSampleSize = 1
                if (canReuse) inBitmap = candidate
            }
            val res = runCatching {
                BitmapFactory.decodeByteArray(frame.jpegBytes, frame.offset, frame.length, opts)
            }.getOrNull() ?: run {
                val fallbackOpts = BitmapFactory.Options().apply {
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                    inMutable = true
                    inSampleSize = 1
                }
                runCatching {
                    BitmapFactory.decodeByteArray(frame.jpegBytes, frame.offset, frame.length, fallbackOpts)
                }.getOrNull()
            }
            if (res != null) {
                if (candidate != null && candidate !== res && !candidate.isRecycled) {
                    candidate.recycle()
                }
                bitmapSlots[targetIdx] = res
                slotIndex = 1 - targetIdx
            }
            res
        }

        if (decodedBmp != null && shouldStream) {
            bitmap = decodedBmp.asImageBitmap()
            frameWidth = decodedBmp.width
            frameHeight = decodedBmp.height
            val now = System.currentTimeMillis()
            fpsCounter++
            if (now - fpsWindowStart >= 1000L) {
                measuredFps = fpsCounter
                fpsCounter = 0
                fpsWindowStart = now
            }
        }
    }

    LaunchedEffect(tapMarker) {
        if (tapMarker != null) {
            delay(320)
            tapMarker = null
        }
    }

    fun activeMods(): List<AnoxClient.Key> = buildList {
        if (modCtrl) add(Keys.Ctrl)
        if (modAlt) add(Keys.Alt)
        if (modShift) add(Keys.Shift)
        if (modWin) add(Keys.Win)
    }

    fun clearMods() {
        modCtrl = false
        modAlt = false
        modShift = false
        modWin = false
    }

    fun sendChordWithMods(vararg keys: AnoxClient.Key) {
        val mods = activeMods()
        client.chord(*(mods + keys.toList()).toTypedArray())
        if (mods.isNotEmpty()) clearMods()
        haptics.key()
    }

    fun imageBoundsInContainer(): Rect {
        val cw = containerSize.width.toFloat()
        val ch = containerSize.height.toFloat()
        if (cw <= 0f || ch <= 0f || frameWidth <= 0 || frameHeight <= 0) {
            return Rect(0f, 0f, cw.coerceAtLeast(1f), ch.coerceAtLeast(1f))
        }
        return when (scaleMode) {
            ScreenScaleMode.Full -> Rect(0f, 0f, cw, ch)
            ScreenScaleMode.Fill -> {
                val scale = maxOf(cw / frameWidth.toFloat(), ch / frameHeight.toFloat())
                val dw = frameWidth * scale
                val dh = frameHeight * scale
                val left = (cw - dw) * 0.5f
                val top = (ch - dh) * 0.5f
                Rect(left, top, left + dw, top + dh)
            }
            ScreenScaleMode.Fit -> {
                val scale = minOf(cw / frameWidth.toFloat(), ch / frameHeight.toFloat())
                val dw = frameWidth * scale
                val dh = frameHeight * scale
                val left = (cw - dw) * 0.5f
                val top = (ch - dh) * 0.5f
                Rect(left, top, left + dw, top + dh)
            }
        }
    }

    fun clampOffset(offset: Offset, scale: Float): Offset {
        val cw = containerSize.width.toFloat()
        val ch = containerSize.height.toFloat()
        if (cw <= 0f || ch <= 0f) return Offset.Zero
        val base = imageBoundsInContainer()
        val maxX = ((base.width * scale - cw) * 0.5f).coerceAtLeast(0f)
        val maxY = ((base.height * scale - ch) * 0.5f).coerceAtLeast(0f)
        return Offset(
            offset.x.coerceIn(-maxX, maxX),
            offset.y.coerceIn(-maxY, maxY),
        )
    }

    fun unproject(screenPos: Offset): Offset {
        val cw = containerSize.width.toFloat()
        val ch = containerSize.height.toFloat()
        if (cw <= 0f || ch <= 0f || (zoomScale <= 1.001f && zoomOffset == Offset.Zero)) return screenPos
        val c = Offset(cw * 0.5f, ch * 0.5f)
        return c + (screenPos - c - zoomOffset) / zoomScale
    }

    fun normAtScreenPos(screenPos: Offset): Pair<Float, Float> {
        val orig = unproject(screenPos)
        val b = imageBoundsInContainer()
        val nx = ((orig.x - b.left) / b.width.coerceAtLeast(1f)).coerceIn(0f, 1f)
        val ny = ((orig.y - b.top) / b.height.coerceAtLeast(1f)).coerceIn(0f, 1f)
        return nx to ny
    }

    val currentInputMode by rememberUpdatedState(inputMode)
    val currentMonitor by rememberUpdatedState(selectedMonitor)
    val currentConnected by rememberUpdatedState(connected)
    val currentEyeVisible by rememberUpdatedState(eyeVisible)

    val outerHPad = when {
        immersive -> 0.dp
        isLandscape -> AnoxSpace.md
        else -> AnoxSpace.lg
    }
    val outerTopPad = if (immersive) 0.dp else chromePadding.calculateTopPadding() + AnoxSpace.xs
    val outerBotPad = if (immersive) 0.dp else chromePadding.calculateBottomPadding() + AnoxSpace.xs
    val imeBottom = WindowInsets.ime.asPaddingValues().calculateBottomPadding()
    val effectiveBotPad = if (imeBottom > 24.dp) imeBottom + 6.dp else outerBotPad

    Column(
        modifier = modifier
            .fillMaxSize()
            .then(if (isLandscape && !immersive) Modifier.displayCutoutPadding() else Modifier)
            .padding(
                start = outerHPad,
                end = outerHPad,
                top = outerTopPad,
                bottom = effectiveBotPad,
            ),
        verticalArrangement = Arrangement.spacedBy(if (immersive) 0.dp else 8.dp),
    ) {
        // Top Toolbar: zero overlap, Fits cleanly on narrow portrait & wide landscape
        if (!immersive) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f, fill = false),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ScreenChip(
                        label = if (eyeVisible) "Hide" else "Show",
                        active = eyeVisible,
                        leadingIcon = { tint -> EyeIcon(open = eyeVisible, tint = tint, size = 14.dp) },
                        onClick = {
                            haptics.key()
                            eyeVisible = !eyeVisible
                        },
                    )
                    if (monitors.size > 1) {
                        ScreenChip(
                            label = "D${selectedMonitor + 1}/${monitors.size}",
                            active = false,
                            onClick = {
                                haptics.key()
                                selectedMonitor = (selectedMonitor + 1) % monitors.size
                                zoomScale = 1f
                                zoomOffset = Offset.Zero
                            },
                        )
                    }
                    ScreenChip(
                        label = streamQuality.label,
                        active = streamQuality == StreamQuality.Hd,
                        onClick = {
                            haptics.key()
                            streamQuality = streamQuality.next()
                        },
                    )
                    if (shouldStream && measuredFps >= 2) {
                        Box(
                            modifier = Modifier
                                .height(26.dp)
                                .clip(CircleShape)
                                .background(AnoxColor.Success.copy(alpha = 0.14f))
                                .padding(horizontal = 7.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "${measuredFps}fps",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp).merge(TabularNumbers),
                                color = AnoxColor.Success,
                                maxLines = 1,
                            )
                        }
                    }
                }

                Spacer(Modifier.width(6.dp))

                Row(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (eyeVisible && bitmap != null) {
                        ScreenChip(
                            label = scaleMode.label,
                            active = scaleMode != ScreenScaleMode.Fit,
                            onClick = {
                                haptics.key()
                                scaleMode = scaleMode.next()
                                zoomScale = 1f
                                zoomOffset = Offset.Zero
                            },
                        )
                    }
                    ScreenChip(
                        label = "",
                        active = isLandscape,
                        leadingIcon = { tint -> RotateScreenIcon(tint = tint, size = 14.dp) },
                        onClick = {
                            haptics.key()
                            onToggleRotate()
                        },
                    )
                    ScreenChip(
                        label = "",
                        active = false,
                        leadingIcon = { tint -> FullscreenIcon(tint = tint, size = 14.dp) },
                        onClick = {
                            haptics.key()
                            showInlineKeys = false
                            onToggleImmersive()
                        },
                    )
                    if (isLandscape) {
                        ScreenChip(
                            label = "",
                            active = false,
                            leadingIcon = { tint -> DockMenuIcon(tint = tint, size = 14.dp) },
                            onClick = {
                                haptics.key()
                                onOpenTabs()
                            },
                        )
                    }
                }
            }
        }

        // Matte Viewport Frame (edge-to-edge in Clean/immersive mode; clean dark canvas otherwise)
        val viewportRadius = if (immersive) 0.dp else AnoxRadius.md
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(viewportRadius))
                .background(Color(0xFF06080A), RoundedCornerShape(viewportRadius))
                .then(
                    if (immersive) {
                        Modifier
                    } else {
                        Modifier.border(
                            width = 1.dp,
                            color = if (shouldStream) AnoxColor.Accent.copy(alpha = 0.28f) else AnoxColor.Hairline.copy(alpha = 0.65f),
                            shape = RoundedCornerShape(viewportRadius),
                        )
                    },
                )
                .clipToBounds()
                .onSizeChanged { containerSize = it }
                .then(
                    if (inputMode == ScreenInputMode.View && shouldStream) {
                        Modifier.pointerInput(containerSize, scaleMode) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                val nextScale = (zoomScale * zoom).coerceIn(1f, 4f)
                                zoomOffset = clampOffset(zoomOffset + pan, nextScale)
                                zoomScale = nextScale
                            }
                        }
                    } else {
                        Modifier.pointerInput(client, haptics, scrollEngine, scaleMode) {
                            val tapSlop = 10.dp.toPx()
                            val scrollSlop = 10.dp.toPx()
                            val pinchSlop = 22.dp.toPx()
                            val doubleTapSlop = 28.dp.toPx()
                            awaitPointerEventScope {
                                val down = LinkedHashMap<PointerId, Offset>()
                                var anchor: Offset? = null
                                var lastPos: Offset? = null
                                var travelled = 0f
                                var dragging = false
                                var padDragButtonDown = false
                                var maxPointers = 0
                                var longPressed = false
                                var longPressJob: Job? = null
                                var pinchStartSpan = 0f
                                var lastSpan = 0f
                                var twoFingerKind = 0 // 0 = undecided, 1 = scroll, 2 = pinch
                                var scrollVelocity = 0f
                                var lastScrollAt = 0L
                                var lastMoveSentAt = 0L
                                var lastTapUpAt = 0L
                                var lastTapUpPos: Offset? = null

                                fun cancelLongPress() {
                                    longPressJob?.cancel()
                                    longPressJob = null
                                }

                                fun releasePadDragIfHeld() {
                                    if (padDragButtonDown) {
                                        padDragButtonDown = false
                                        if (currentConnected) {
                                            client.buttonUp(AnoxClient.MouseButton.Left)
                                        }
                                    }
                                }

                                while (true) {
                                    val ev = awaitPointerEvent(PointerEventPass.Main)
                                    val nowMs = SystemClock.uptimeMillis()
                                    for (c in ev.changes) {
                                        if (c.pressed) {
                                            if (!down.containsKey(c.id)) {
                                                down[c.id] = c.position
                                                maxPointers = maxOf(maxPointers, down.size)
                                                if (down.size == 1 && maxPointers == 1) {
                                                    scrollEngine.stop()
                                                    anchor = c.position
                                                    lastPos = c.position
                                                    travelled = 0f
                                                    dragging = false
                                                    longPressed = false
                                                    twoFingerKind = 0
                                                    scrollVelocity = 0f

                                                    // Double-tap-and-drag in Pad mode
                                                    val prevTapPos = lastTapUpPos
                                                    if (
                                                        currentInputMode == ScreenInputMode.Trackpad &&
                                                        currentConnected &&
                                                        prevTapPos != null &&
                                                        (nowMs - lastTapUpAt) <= 260L &&
                                                        (c.position - prevTapPos).getDistance() <= doubleTapSlop
                                                    ) {
                                                        lastTapUpAt = 0L
                                                        padDragButtonDown = true
                                                        haptics.click()
                                                        client.buttonDown(AnoxClient.MouseButton.Left)
                                                    } else if (
                                                        currentInputMode == ScreenInputMode.Touch &&
                                                        currentConnected &&
                                                        currentEyeVisible
                                                    ) {
                                                        val startPos = c.position
                                                        cancelLongPress()
                                                        longPressJob = scope.launch {
                                                            delay(420L)
                                                            if (down.size == 1 && !dragging && travelled <= tapSlop && !longPressed) {
                                                                longPressed = true
                                                                val (nx, ny) = normAtScreenPos(startPos)
                                                                tapMarker = startPos
                                                                haptics.secondaryClick()
                                                                client.sendScreenTouch(currentMonitor, nx, ny, "right_tap")
                                                            }
                                                        }
                                                    }
                                                } else if (down.size >= 2) {
                                                    cancelLongPress()
                                                    releasePadDragIfHeld()
                                                    val pts = down.values.toList()
                                                    val centroid = (pts[0] + pts[1]) * 0.5f
                                                    lastPos = centroid
                                                    anchor = centroid
                                                    travelled = 0f
                                                    twoFingerKind = 0
                                                    val span = (pts[0] - pts[1]).getDistance()
                                                    pinchStartSpan = span
                                                    lastSpan = span
                                                    lastScrollAt = nowMs
                                                }
                                            } else {
                                                // CRITICAL: update moving finger coordinates on every event frame!
                                                down[c.id] = c.position
                                            }
                                            c.consume()
                                        } else {
                                            down.remove(c.id)
                                            if (down.size == 1) {
                                                lastPos = down.values.first()
                                            }
                                            c.consume()
                                        }
                                    }

                                    if (!currentConnected) {
                                        if (down.isEmpty()) {
                                            cancelLongPress()
                                            releasePadDragIfHeld()
                                            maxPointers = 0
                                        }
                                        continue
                                    }

                                    if (down.isEmpty()) {
                                        cancelLongPress()
                                        val wasPadDrag = padDragButtonDown
                                        releasePadDragIfHeld()
                                        if (twoFingerKind == 1) {
                                            scrollEngine.startFling(scrollVelocity)
                                        } else if (currentInputMode == ScreenInputMode.Touch && currentEyeVisible) {
                                            val p = lastPos
                                            if (dragging) {
                                                if (p != null) {
                                                    val (nx, ny) = normAtScreenPos(p)
                                                    client.sendScreenTouch(currentMonitor, nx, ny, "up")
                                                }
                                            } else if (maxPointers == 1 && travelled <= tapSlop && !longPressed && p != null) {
                                                val (nx, ny) = normAtScreenPos(p)
                                                tapMarker = p
                                                haptics.click()
                                                client.sendScreenTouch(currentMonitor, nx, ny, "tap")
                                            } else if (maxPointers == 2 && twoFingerKind == 0 && travelled <= tapSlop && p != null) {
                                                val (nx, ny) = normAtScreenPos(p)
                                                tapMarker = p
                                                haptics.secondaryClick()
                                                client.sendScreenTouch(currentMonitor, nx, ny, "right_tap")
                                            }
                                        } else if (currentInputMode == ScreenInputMode.Trackpad && !wasPadDrag) {
                                            if (maxPointers == 1 && travelled <= tapSlop) {
                                                anchor?.let { tapMarker = it }
                                                haptics.click()
                                                client.click()
                                                lastTapUpAt = nowMs
                                                lastTapUpPos = anchor
                                            } else if (maxPointers == 2 && twoFingerKind == 0 && travelled <= tapSlop) {
                                                lastPos?.let { tapMarker = it }
                                                haptics.secondaryClick()
                                                client.rightClick()
                                                lastTapUpAt = 0L
                                            } else {
                                                lastTapUpAt = 0L
                                            }
                                        }
                                        anchor = null
                                        lastPos = null
                                        dragging = false
                                        maxPointers = 0
                                        twoFingerKind = 0
                                        continue
                                    }

                                    if (down.size == 1 && maxPointers == 1) {
                                        val pos = down.values.first()
                                        val prev = lastPos ?: pos
                                        val delta = pos - prev
                                        lastPos = pos
                                        anchor?.let { a ->
                                            travelled = maxOf(travelled, hypot(pos.x - a.x, pos.y - a.y))
                                        }
                                        if (travelled > tapSlop) cancelLongPress()

                                        if (currentInputMode == ScreenInputMode.Touch && currentEyeVisible) {
                                            if (!dragging && travelled > tapSlop && !longPressed) {
                                                dragging = true
                                                val (nx, ny) = normAtScreenPos(pos)
                                                haptics.contact()
                                                client.sendScreenTouch(currentMonitor, nx, ny, "down")
                                                lastMoveSentAt = nowMs
                                            } else if (dragging && (nowMs - lastMoveSentAt >= 12L)) {
                                                val (nx, ny) = normAtScreenPos(pos)
                                                client.sendScreenTouch(currentMonitor, nx, ny, "move")
                                                lastMoveSentAt = nowMs
                                            }
                                        } else if (currentInputMode == ScreenInputMode.Trackpad) {
                                            if (delta != Offset.Zero) {
                                                val dist = hypot(delta.x, delta.y)
                                                val gain = 2.5f + (dist * 0.055f).coerceAtMost(2.5f)
                                                client.move(delta.x * gain, delta.y * gain)
                                            }
                                        }
                                    } else if (down.size == 2) {
                                        val pts = down.values.toList()
                                        val centroid = (pts[0] + pts[1]) * 0.5f
                                        val prev = lastPos ?: centroid
                                        val span = (pts[0] - pts[1]).getDistance()
                                        anchor?.let { a ->
                                            travelled = maxOf(travelled, hypot(centroid.x - a.x, centroid.y - a.y))
                                        }

                                        if (twoFingerKind == 0) {
                                            val spanDelta = abs(span - pinchStartSpan)
                                            if (currentEyeVisible && spanDelta > pinchSlop && spanDelta > travelled * 1.1f) {
                                                twoFingerKind = 2
                                            } else if (travelled > scrollSlop) {
                                                twoFingerKind = 1
                                                lastScrollAt = nowMs
                                            }
                                        }

                                        when (twoFingerKind) {
                                            1 -> {
                                                scrollEngine.drag(prev.y, centroid.y)
                                                val dt = (nowMs - lastScrollAt).coerceAtLeast(1L)
                                                val inst = (centroid.y - prev.y) * 1000f / dt
                                                scrollVelocity = if (scrollVelocity == 0f) inst else scrollVelocity * 0.65f + inst * 0.35f
                                                lastScrollAt = nowMs
                                            }
                                            2 -> {
                                                val factor = if (lastSpan > 1f) span / lastSpan else 1f
                                                val nextScale = (zoomScale * factor).coerceIn(1f, 4f)
                                                val panDelta = centroid - prev
                                                zoomOffset = clampOffset(zoomOffset + panDelta, nextScale)
                                                zoomScale = nextScale
                                            }
                                        }
                                        lastPos = centroid
                                        lastSpan = span
                                    }
                                }
                            }
                        }
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            val img = bitmap
            when {
                !connected -> {
                    ScreenPlaceholderCard(
                        eyeOpen = false,
                        title = "Not connected to PC",
                        subtitle = "Pair with your Windows host first, then tap Show to stream your display.",
                        actionLabel = null,
                        onAction = null,
                    )
                }
                !eyeVisible -> {
                    ScreenPlaceholderCard(
                        eyeOpen = false,
                        title = "Screen view is off",
                        subtitle = if (inputMode == ScreenInputMode.Trackpad) {
                            "Trackpad & Keys work live at 0% stream cost. Tap below to view your monitor."
                        } else {
                            "Zero CPU, GPU, and RAM used while hidden. Tap below when you want to see your PC."
                        },
                        actionLabel = "Show Screen",
                        onAction = {
                            haptics.key()
                            eyeVisible = true
                        },
                    )
                }
                img != null -> {
                    val contentScale = when (scaleMode) {
                        ScreenScaleMode.Fit -> ContentScale.Fit
                        ScreenScaleMode.Fill -> ContentScale.Crop
                        ScreenScaleMode.Full -> ContentScale.FillBounds
                    }
                    Image(
                        bitmap = img,
                        contentDescription = "PC Screen",
                        contentScale = contentScale,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = zoomScale
                                scaleY = zoomScale
                                translationX = zoomOffset.x
                                translationY = zoomOffset.y
                            },
                    )
                }
                else -> {
                    ScreenPlaceholderCard(
                        eyeOpen = true,
                        title = "Starting screen stream…",
                        subtitle = "Waiting for the first frame from Windows.",
                        actionLabel = null,
                        onAction = null,
                    )
                }
            }

            if ((zoomScale > 1.05f || zoomOffset != Offset.Zero) && eyeVisible && connected) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(10.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF0A0C0F).copy(alpha = 0.86f))
                        .border(0.8.dp, AnoxColor.Accent.copy(alpha = 0.65f), CircleShape)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) {
                            haptics.key()
                            zoomScale = 1f
                            zoomOffset = Offset.Zero
                        }
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = String.format(java.util.Locale.US, "%.1fx · Reset", zoomScale),
                        style = MaterialTheme.typography.labelSmall.merge(TabularNumbers),
                        color = AnoxColor.Accent,
                    )
                }
            }

            val marker = tapMarker
            if (marker != null) {
                val accent = AnoxColor.Accent
                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawCircle(
                        color = accent.copy(alpha = 0.24f),
                        radius = 18.dp.toPx(),
                        center = marker,
                    )
                    drawCircle(
                        color = accent,
                        radius = 10.dp.toPx(),
                        center = marker,
                        style = Stroke(width = 1.6.dp.toPx()),
                    )
                }
            }
        }

        // Inline Live Keyboard Strip & Modifiers (sits directly above popped-up system keyboard)
        AnimatedVisibility(
            visible = showInlineKeys && !immersive,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .anoxSurface(
                        fill = AnoxColor.Raised,
                        borderColor = AnoxColor.Hairline,
                        radius = AnoxRadius.md,
                        role = SurfaceRoleKind.Control,
                    )
                    .padding(horizontal = 8.dp, vertical = 7.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ProvideAnoxNested(true) {
                    // Row 1: Evenly spaced core PC modifiers & keys right above keyboard (zero clipping)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ScreenChip("Ctrl", active = modCtrl, modifier = Modifier.weight(1f)) {
                            haptics.key()
                            modCtrl = !modCtrl
                        }
                        ScreenChip("Alt", active = modAlt, modifier = Modifier.weight(1f)) {
                            haptics.key()
                            modAlt = !modAlt
                        }
                        ScreenChip("Shift", active = modShift, modifier = Modifier.weight(1f)) {
                            haptics.key()
                            modShift = !modShift
                        }
                        ScreenChip("Win", active = modWin, modifier = Modifier.weight(1f)) {
                            haptics.key()
                            if (modWin) {
                                modWin = false
                                if (connected) client.chord(Keys.Win)
                            } else {
                                modWin = true
                            }
                        }
                        ScreenChip("Esc", active = false, modifier = Modifier.weight(1f)) {
                            if (connected) sendChordWithMods(Keys.Esc)
                        }
                        ScreenChip("Tab", active = false, modifier = Modifier.weight(1f)) {
                            if (connected) sendChordWithMods(Keys.Tab)
                        }
                    }

                    // Row 2: Quick system shortcuts & navigation arrows
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ScreenChip("Start", active = false) {
                            if (connected) {
                                client.chord(Keys.Win)
                                haptics.key()
                            }
                        }
                        ScreenChip("Del", active = false) {
                            if (connected) sendChordWithMods(Keys.Delete)
                        }
                        ScreenChip("Alt+Tab", active = false) {
                            if (connected) {
                                client.chord(Keys.Alt, Keys.Tab)
                                haptics.key()
                            }
                        }
                        ScreenChip("Ctrl+C", active = false) {
                            if (connected) {
                                client.chord(Keys.Ctrl, Keys.C)
                                haptics.key()
                            }
                        }
                        ScreenChip("Ctrl+V", active = false) {
                            if (connected) {
                                client.chord(Keys.Ctrl, Keys.V)
                                haptics.key()
                            }
                        }
                        ScreenChip("←", active = false) {
                            if (connected) sendChordWithMods(Keys.Left)
                        }
                        ScreenChip("↑", active = false) {
                            if (connected) sendChordWithMods(Keys.Up)
                        }
                        ScreenChip("↓", active = false) {
                            if (connected) sendChordWithMods(Keys.Down)
                        }
                        ScreenChip("→", active = false) {
                            if (connected) sendChordWithMods(Keys.Right)
                        }
                    }

                    // Row 3: Live auto-focused IME compose strip (streams keystrokes + chords live)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(34.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(AnoxColor.Overlay)
                                .border(0.8.dp, AnoxColor.Accent.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                                .padding(horizontal = 10.dp),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            if (imeField.text.isEmpty()) {
                                val modHint = buildList {
                                    if (modCtrl) add("Ctrl")
                                    if (modAlt) add("Alt")
                                    if (modShift) add("Shift")
                                    if (modWin) add("Win")
                                }.joinToString("+")
                                Text(
                                    text = if (modHint.isNotEmpty()) "$modHint + type key…" else "Typing live to PC…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (modHint.isNotEmpty()) AnoxColor.Accent else AnoxColor.TextTertiary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            BasicTextField(
                                value = imeField,
                                onValueChange = { next ->
                                    imeField = next
                                    val edit = TextSync.diff(sentImeText, next.text)
                                    sentImeText = next.text
                                    if (connected && !edit.isEmpty) {
                                        if (edit.backspaces > 0) {
                                            client.backspace(edit.backspaces)
                                        }
                                        if (edit.insert.isNotEmpty()) {
                                            val mods = activeMods()
                                            if (mods.isNotEmpty() && edit.insert.length == 1) {
                                                val mapped = Keys.typed(edit.insert[0])
                                                if (mapped != null) {
                                                    val (phys, needsShift) = mapped
                                                    val full = mods +
                                                        (if (needsShift && !modShift) listOf(Keys.Shift) else emptyList()) +
                                                        phys
                                                    client.chord(*full.toTypedArray())
                                                } else {
                                                    client.insertText(edit.insert)
                                                }
                                                clearMods()
                                                sentImeText = ""
                                                imeField = TextFieldValue("", TextRange(0))
                                            } else {
                                                client.insertText(edit.insert)
                                            }
                                            haptics.key()
                                        }
                                    }
                                    if (next.text.length > 64) {
                                        sentImeText = ""
                                        imeField = TextFieldValue("", TextRange(0))
                                    }
                                },
                                singleLine = true,
                                textStyle = LocalTextStyle.current.copy(
                                    color = AnoxColor.TextPrimary,
                                    fontSize = 13.sp,
                                ),
                                cursorBrush = SolidColor(AnoxColor.Accent),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                                keyboardActions = KeyboardActions(
                                    onSend = {
                                        if (connected) sendChordWithMods(Keys.Enter)
                                        sentImeText = ""
                                        imeField = TextFieldValue("", TextRange(0))
                                    },
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(imeFocusRequester),
                            )
                        }
                        ScreenChip("Bksp", active = false) {
                            if (connected) {
                                client.backspace(1)
                                haptics.key()
                            }
                        }
                        ScreenChip("Enter", active = true) {
                            if (connected) sendChordWithMods(Keys.Enter)
                            sentImeText = ""
                            imeField = TextFieldValue("", TextRange(0))
                        }
                    }
                }
            }
        }

        // Bottom Interaction Bar
        if (!immersive) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .anoxSurface(
                            fill = AnoxColor.Raised,
                            borderColor = AnoxColor.Hairline,
                            radius = 999.dp,
                            role = SurfaceRoleKind.Control,
                        )
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ProvideAnoxNested(true) {
                        ScreenInputMode.entries.forEach { m ->
                            val selected = inputMode == m
                            Box(
                                modifier = Modifier
                                    .height(26.dp)
                                    .clip(CircleShape)
                                    .background(if (selected) AnoxColor.Accent.copy(alpha = 0.22f) else Color.Transparent)
                                    .border(
                                        width = 0.75.dp,
                                        color = if (selected) AnoxColor.Accent.copy(alpha = 0.65f) else Color.Transparent,
                                        shape = CircleShape,
                                    )
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                    ) {
                                        if (!selected) {
                                            haptics.key()
                                            inputMode = m
                                        }
                                    }
                                    .padding(horizontal = 10.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = m.label,
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = if (selected) AnoxColor.Accent else AnoxColor.TextSecondary,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ScreenChip(
                        label = "R-Click",
                        active = false,
                        onClick = {
                            haptics.secondaryClick()
                            if (connected) client.rightClick()
                        },
                    )
                    ScreenChip(
                        label = "Keys",
                        active = showInlineKeys,
                        leadingIcon = { tint -> KeysSurfaceIcon(tint = tint, size = 13.dp) },
                        onClick = {
                            haptics.key()
                            showInlineKeys = !showInlineKeys
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun ScreenPlaceholderCard(
    eyeOpen: Boolean,
    title: String,
    subtitle: String,
    actionLabel: String?,
    onAction: (() -> Unit)?,
) {
    Column(
        modifier = Modifier
            .widthIn(max = 310.dp)
            .padding(AnoxSpace.xl)
            .anoxSurface(
                fill = AnoxColor.Raised.copy(alpha = 0.90f),
                borderColor = AnoxColor.Hairline,
                radius = AnoxRadius.md,
                role = SurfaceRoleKind.Content,
            )
            .padding(AnoxSpace.lg),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(AnoxSpace.sm),
    ) {
        ProvideAnoxNested(true) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(AnoxColor.Accent.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                EyeIcon(open = eyeOpen, tint = AnoxColor.Accent, size = 21.dp)
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = AnoxColor.TextPrimary,
                textAlign = TextAlign.Center,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = AnoxColor.TextSecondary,
                textAlign = TextAlign.Center,
            )
            if (actionLabel != null && onAction != null) {
                Spacer(Modifier.height(4.dp))
                ScreenChip(
                    label = actionLabel,
                    active = true,
                    leadingIcon = { tint -> EyeIcon(open = true, tint = tint, size = 14.dp) },
                    onClick = onAction,
                )
            }
        }
    }
}

@Composable
private fun ScreenChip(
    label: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    leadingIcon: (@Composable (Color) -> Unit)? = null,
    onClick: () -> Unit,
) {
    val tint = if (active) AnoxColor.Accent else AnoxColor.TextSecondary
    Row(
        modifier = modifier
            .height(28.dp)
            .anoxSurface(
                fill = if (active) AnoxColor.Accent.copy(alpha = 0.18f) else AnoxColor.Raised,
                borderColor = if (active) AnoxColor.Accent.copy(alpha = 0.7f) else AnoxColor.Hairline,
                radius = 999.dp,
                selected = active,
                role = SurfaceRoleKind.Control,
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = if (label.isEmpty()) 8.dp else 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (leadingIcon != null) {
            leadingIcon(tint)
            if (label.isNotEmpty()) Spacer(Modifier.width(4.dp))
        }
        if (label.isNotEmpty()) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                color = tint,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}
