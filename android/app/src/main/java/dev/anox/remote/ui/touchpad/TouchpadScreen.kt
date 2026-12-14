package dev.anox.remote.ui.touchpad

import android.content.ClipboardManager
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.SystemClock
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.anox.remote.SessionService
import dev.anox.remote.net.AnoxClient
import dev.anox.remote.net.AnoxClient.ZoomPhase
import dev.anox.remote.net.HostDiscovery
import dev.anox.remote.net.SavedHost
import dev.anox.remote.net.TrustedDevices
import dev.anox.remote.ui.FeedbackConfig
import dev.anox.remote.ui.FeedbackSurface
import dev.anox.remote.ui.Tactile
import dev.anox.remote.ui.apps.AppsSurface
import dev.anox.remote.ui.clipboard.ClipboardSurface
import dev.anox.remote.ui.controls.AnoxButton
import dev.anox.remote.ui.controls.AnoxPillChip
import dev.anox.remote.ui.controls.AnoxToastHost
import dev.anox.remote.ui.controls.AnoxToastState
import dev.anox.remote.ui.controls.LocalAnoxToast
import dev.anox.remote.ui.deck.DeckSurface
import dev.anox.remote.ui.gamepad.GamepadSurface
import dev.anox.remote.ui.icons.AppsSurfaceIcon
import dev.anox.remote.ui.icons.BluetoothIcon
import dev.anox.remote.ui.icons.ClipSurfaceIcon
import dev.anox.remote.ui.icons.DeckSurfaceIcon
import dev.anox.remote.ui.icons.DockMenuIcon
import dev.anox.remote.ui.icons.GamepadSurfaceIcon
import dev.anox.remote.ui.icons.KeysSurfaceIcon
import dev.anox.remote.ui.icons.LanIcon
import dev.anox.remote.ui.icons.MediaSurfaceIcon
import dev.anox.remote.ui.icons.PcSurfaceIcon
import dev.anox.remote.ui.icons.QrIcon
import dev.anox.remote.ui.icons.RotateScreenIcon
import dev.anox.remote.ui.icons.ScreenSurfaceIcon
import dev.anox.remote.ui.icons.SlidersIcon
import dev.anox.remote.ui.icons.TailscaleIcon
import dev.anox.remote.ui.icons.TouchpadSurfaceIcon
import dev.anox.remote.ui.icons.WebSurfaceIcon
import dev.anox.remote.ui.icons.WifiIcon
import dev.anox.remote.ui.keyboard.KeyboardSurface
import dev.anox.remote.ui.media.MediaSurface
import dev.anox.remote.ui.onboarding.WelcomeSetupScreen
import dev.anox.remote.ui.pair.PairSheet
import dev.anox.remote.ui.screen.ScreenSurface
import dev.anox.remote.ui.system.AppSettings
import dev.anox.remote.ui.system.SystemSurface
import dev.anox.remote.ui.theme.AnoxBackdropState
import dev.anox.remote.ui.theme.AnoxColor
import dev.anox.remote.ui.theme.AnoxMotion
import dev.anox.remote.ui.theme.AnoxRadius
import dev.anox.remote.ui.theme.AnoxSize
import dev.anox.remote.ui.theme.AnoxSpace
import dev.anox.remote.ui.theme.AnoxStyle
import dev.anox.remote.ui.theme.LiveBackgroundLayer
import dev.anox.remote.ui.theme.LocalAnoxContentPadding
import dev.anox.remote.ui.theme.LocalAnoxGlassBackdrop
import dev.anox.remote.ui.theme.ProvideAnoxNested
import dev.anox.remote.ui.theme.SurfaceRoleKind
import dev.anox.remote.ui.theme.TabularNumbers
import dev.anox.remote.ui.theme.ThemeMode
import dev.anox.remote.ui.theme.anoxSurface
import dev.anox.remote.ui.theme.recordGlassBackdrop
import dev.anox.remote.ui.web.WebSurface
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt
import kotlin.math.truncate
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * The app shell: one status line, one working surface, one switch, one readout.
 *
 * The touchpad used to be the whole app. Text, clipboard and the macro deck belong to the
 * same device and the same session, so they live one tap away rather than behind a menu.
 * The switch sits in the bottom third where a thumb already is.
 */
@Composable
fun TouchpadScreen(
    client: AnoxClient,
    appSettings: AppSettings,
    onAppSettingsChange: (AppSettings) -> Unit,
    onOrientationOverride: (Int?) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val state by client.state.collectAsState()

    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("anox", Context.MODE_PRIVATE) }
    var lastHost by remember { mutableStateOf(prefs.getString("host", "") ?: "") }
    var dockConfig by remember { mutableStateOf(DockConfig.load(prefs)) }
    var feedbackConfig by remember { mutableStateOf(FeedbackConfig.load(prefs)) }

    var showPair by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var surface by remember { mutableStateOf(Surface.Pad) }

    val paired = state as? AnoxClient.State.Paired
    val connecting = state is AnoxClient.State.Connecting
    val reconnecting = state as? AnoxClient.State.Reconnecting

    val deviceId = remember { TrustedDevices.deviceId(context) }
    val discovery = remember { HostDiscovery(context) }
    var savedHosts by remember { mutableStateOf(TrustedDevices.loadAll(context)) }

    LaunchedEffect(Unit) {
        client.receiveClipboard = prefs.getBoolean("clipboard.receive", false)
        if (
            appSettings.autoConnectOnLaunch &&
            client.state.value is AnoxClient.State.Idle
        ) {
            val recent = savedHosts.firstOrNull { !it.trustToken.isNullOrBlank() }
            if (recent != null) {
                client.pair(
                    host = recent.host,
                    code = "",
                    port = recent.port,
                    deviceId = deviceId,
                    trustToken = recent.trustToken,
                    expectedPin = recent.pin.takeIf { it.isNotBlank() },
                    remember = true,
                    displayName = recent.hostName,
                )
            }
        }
    }

    DisposableEffect(showPair, discovery) {
        if (showPair) discovery.start() else discovery.stop()
        onDispose { discovery.stop() }
    }

    val view = LocalView.current
    val tactile = remember(view) { Tactile(view) }
    val toastState = remember { AnoxToastState() }
    val systemClipboard = remember {
        context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    }
    var sendClipboardAuto by remember { mutableStateOf(prefs.getBoolean("clipboard.send", false)) }

    DisposableEffect(prefs) {
        val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { shared, key ->
            when (key) {
                "clipboard.send" -> sendClipboardAuto = shared.getBoolean("clipboard.send", false)
                "clipboard.receive" -> client.receiveClipboard = shared.getBoolean("clipboard.receive", false)
            }
        }
        prefs.registerOnSharedPreferenceChangeListener(prefListener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(prefListener) }
    }

    DisposableEffect(sendClipboardAuto, paired != null, client, context, systemClipboard, tactile) {
        if (!sendClipboardAuto || paired == null) return@DisposableEffect onDispose { }
        val readClip = {
            val clip = systemClipboard.primaryClip
            if (clip != null && clip.itemCount > 0) {
                clip.getItemAt(0).coerceToText(context)?.toString()?.takeIf { it.isNotEmpty() }
            } else {
                null
            }
        }
        client.lastPhoneClip = readClip()
        val clipListener = ClipboardManager.OnPrimaryClipChangedListener {
            val current = readClip() ?: return@OnPrimaryClipChangedListener
            if (current == client.lastPhoneClip) return@OnPrimaryClipChangedListener
            if (SystemClock.elapsedRealtime() < client.suppressPhoneClipUntil) return@OnPrimaryClipChangedListener
            client.lastPhoneClip = current
            client.pushClipboard(current)
            tactile.key()
        }
        systemClipboard.addPrimaryClipChangedListener(clipListener)
        onDispose { systemClipboard.removePrimaryClipChangedListener(clipListener) }
    }
    var lowBattery by remember { mutableStateOf(false) }
    LaunchedEffect(feedbackConfig.lowBatteryGuard) {
        lowBattery = if (feedbackConfig.lowBatteryGuard) {
            FeedbackConfig.isLowBattery(context)
        } else {
            false
        }
    }

    LaunchedEffect(surface, feedbackConfig, lowBattery) {
        val fbSurface = when (surface) {
            Surface.Pad -> FeedbackSurface.Pad
            Surface.Keys -> FeedbackSurface.Keys
            Surface.Gamepad -> FeedbackSurface.Gamepad
            Surface.Screen -> FeedbackSurface.Screen
            Surface.Media -> FeedbackSurface.Media
            Surface.Web -> FeedbackSurface.Web
            Surface.Apps -> FeedbackSurface.Apps
            Surface.Clip -> FeedbackSurface.Clip
            Surface.Deck -> FeedbackSurface.Deck
            Surface.System -> FeedbackSurface.System
        }
        val fb = feedbackConfig.forSurface(fbSurface)
        tactile.hapticsEnabled = fb.haptic && !lowBattery
        tactile.visualEchoEnabled = fb.visual
        tactile.soundEnabled = feedbackConfig.clickSound
    }

    val gyro = remember(context, client) {
        GyroEngine(context) { dx, dy -> client.move(dx, dy) }
    }
    LaunchedEffect(appSettings.gyroSensitivity) {
        gyro.sensitivity = appSettings.gyroSensitivity
    }
    DisposableEffect(appSettings.gyroEnabled, paired != null, gyro) {
        if (appSettings.gyroEnabled && paired != null) gyro.start() else gyro.stop()
        onDispose { gyro.stop() }
    }

    val keyboard = LocalSoftwareKeyboardController.current

    // The IME belongs to typing; leaving the surface must not leave it covering the pad.
    LaunchedEffect(surface) {
        if (surface != Surface.Keys) keyboard?.hide()
    }

    // A paired session is kept alive by a foreground service so the lock screen, doze, and
    // Wi-Fi power saving cannot silently drop the input plane.
    LaunchedEffect(paired != null || connecting || reconnecting != null) {
        if (paired != null || connecting || reconnecting != null) {
            SessionService.start(context)
        } else {
            SessionService.stop(context)
        }
    }

    LaunchedEffect(state) {
        when (val current = state) {
            is AnoxClient.State.Paired -> {
                showPair = false
                error = null
                lastHost = current.host
                prefs.edit().putString("host", lastHost).apply()
                client.setEdgeWrap(appSettings.edgeWrap)
                if (client.receiveClipboard) {
                    client.requestClipboard()
                }
                if (current.trustToken != null) {
                    savedHosts = TrustedDevices.saveOrUpdate(
                        context,
                        SavedHost(
                            host = current.host,
                            port = current.port,
                            hostName = current.hostName,
                            pin = current.pin,
                            trustToken = current.trustToken,
                            macAddress = current.macAddress,
                            lastConnectedMs = System.currentTimeMillis(),
                            lastLatencyMs = client.latencyMs.value,
                        ),
                    )
                }
            }
            is AnoxClient.State.Failed -> error = current.message
            else -> Unit
        }
    }

    val primarySaved = remember(savedHosts) {
        savedHosts.firstOrNull { !it.trustToken.isNullOrBlank() }
    }
    val transport = remember(paired?.host, context) {
        detectTransport(context, paired?.host)
    }
    val systemDark = isSystemInDarkTheme()
    val effectiveDark = when (appSettings.themeMode) {
        ThemeMode.Dark -> true
        ThemeMode.Light -> false
        ThemeMode.System -> systemDark
    }

    val backdropState = remember { AnoxBackdropState() }
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    var preferLandscape by remember { mutableStateOf<Boolean?>(null) }
    var immersiveChromeHidden by remember { mutableStateOf(false) }
    var miniDockOpen by remember { mutableStateOf(false) }

    LaunchedEffect(surface) {
        immersiveChromeHidden = false
        miniDockOpen = false
    }

    LaunchedEffect(appSettings.lockPortrait) {
        preferLandscape = null
    }

    LaunchedEffect(preferLandscape) {
        onOrientationOverride(
            when (preferLandscape) {
                true -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                false -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                null -> null
            },
        )
    }

    val compactLandscape = isLandscape && (surface == Surface.Gamepad || surface == Surface.Screen)
    val chromeHidden = (surface == Surface.Gamepad || surface == Surface.Screen) && (immersiveChromeHidden || compactLandscape)

    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val density = LocalDensity.current
    val imeInsets = WindowInsets.ime
    val navInsets = WindowInsets.navigationBars
    val imeVisible by remember(density) {
        derivedStateOf {
            imeInsets.getBottom(density) > navInsets.getBottom(density) + with(density) { 24.dp.roundToPx() }
        }
    }
    val layoutDir = androidx.compose.ui.platform.LocalLayoutDirection.current
    val cutoutPad = WindowInsets.displayCutout.asPaddingValues()
    val cutoutStart = if (isLandscape) cutoutPad.calculateLeftPadding(layoutDir) else 0.dp
    val cutoutEnd = if (isLandscape) cutoutPad.calculateRightPadding(layoutDir) else 0.dp
    val chromeContentPadding = if (chromeHidden) {
        PaddingValues(
            start = cutoutStart,
            end = cutoutEnd,
            top = statusTop.coerceAtLeast(4.dp),
            bottom = if (imeVisible) 4.dp else navBottom.coerceAtLeast(4.dp),
        )
    } else if (isLandscape) {
        PaddingValues(
            start = cutoutStart,
            end = cutoutEnd,
            top = statusTop + 44.dp,
            bottom = if (imeVisible) 4.dp else navBottom + 58.dp,
        )
    } else {
        PaddingValues(
            top = statusTop + 54.dp,
            bottom = if (imeVisible) 4.dp else navBottom + 78.dp,
        )
    }

    CompositionLocalProvider(
        LocalAnoxToast provides toastState,
        LocalAnoxGlassBackdrop provides backdropState,
        LocalAnoxContentPadding provides chromeContentPadding,
    ) {
    Box(modifier = modifier.fillMaxSize()) {
        if (!appSettings.onboardingDone) {
            LiveBackgroundLayer(
                enabled = appSettings.liveBackground,
                look = appSettings.liveStyle,
                intensity = appSettings.liveIntensity,
                motion = AnoxStyle.motionLevel,
                dark = effectiveDark,
                oledBlack = appSettings.oledBlack,
            )
            WelcomeSetupScreen(
                appSettings = appSettings,
                haptics = tactile,
                onAppSettingsChange = onAppSettingsChange,
                onFinish = { openPairing ->
                    onAppSettingsChange(appSettings.copy(onboardingDone = true))
                    if (openPairing) {
                        error = null
                        savedHosts = TrustedDevices.loadAll(context)
                        showPair = true
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .recordGlassBackdrop(
                        state = if (surface == Surface.Screen || surface == Surface.Gamepad) null else backdropState,
                        isChromeBackdrop = true,
                        blurSigmaDp = 20f,
                    ),
            ) {
                LiveBackgroundLayer(
                    enabled = appSettings.liveBackground,
                    look = appSettings.liveStyle,
                    intensity = appSettings.liveIntensity,
                    motion = AnoxStyle.motionLevel,
                    dark = effectiveDark,
                    oledBlack = appSettings.oledBlack,
                )

                AnimatedContent(
                    targetState = surface,
                    modifier = Modifier
                        .fillMaxSize()
                        .clipToBounds(),
                    transitionSpec = {
                        val ms = AnoxMotion.PageMs
                        if (ms <= 0) {
                            fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                        } else {
                            val forward = targetState.ordinal >= initialState.ordinal
                            val enterShift = if (forward) { it: Int -> it / 14 } else { it: Int -> -it / 14 }
                            val exitShift = if (forward) { it: Int -> -it / 14 } else { it: Int -> it / 14 }
                            (slideInHorizontally(tween(ms, easing = AnoxMotion.Pulse)) { enterShift(it) } + fadeIn(tween(ms, easing = AnoxMotion.Pulse)))
                                .togetherWith(slideOutHorizontally(tween(ms, easing = AnoxMotion.Pulse)) { exitShift(it) } + fadeOut(tween((ms * 0.7f).toInt())))
                        }
                    },
                    label = "surface-transition",
                ) { target ->
                    when (target) {
                        Surface.Pad -> PadSurface(
                            client = client,
                            connected = paired != null,
                            leftHanded = dockConfig.leftHanded,
                            tactile = tactile,
                            quickSavedHost = primarySaved,
                            onQuickConnect = { savedHost ->
                                error = null
                                client.pair(
                                    host = savedHost.host,
                                    code = "",
                                    port = savedHost.port,
                                    deviceId = deviceId,
                                    trustToken = savedHost.trustToken,
                                    expectedPin = savedHost.pin.takeIf { it.isNotBlank() },
                                    remember = true,
                                    displayName = savedHost.hostName,
                                )
                            },
                            onOpenPair = {
                                error = null
                                savedHosts = TrustedDevices.loadAll(context)
                                showPair = true
                            },
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(chromeContentPadding),
                        )

                        Surface.Keys -> KeyboardSurface(
                            client = client,
                            haptics = tactile,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(chromeContentPadding)
                                .imePadding(),
                        )

                        Surface.Gamepad -> GamepadSurface(
                            client = client,
                            connected = paired != null,
                            haptics = tactile,
                            isLandscape = isLandscape,
                            onToggleRotate = { preferLandscape = !isLandscape },
                            onOpenTabs = { miniDockOpen = !miniDockOpen },
                            modifier = Modifier.fillMaxSize(),
                        )

                        Surface.Screen -> ScreenSurface(
                            client = client,
                            monitors = paired?.monitorList.orEmpty(),
                            connected = paired != null,
                            haptics = tactile,
                            isLandscape = isLandscape,
                            immersive = immersiveChromeHidden,
                            onToggleRotate = { preferLandscape = !isLandscape },
                            onToggleImmersive = { immersiveChromeHidden = !immersiveChromeHidden },
                            onOpenTabs = { miniDockOpen = !miniDockOpen },
                            modifier = Modifier.fillMaxSize(),
                        )

                        Surface.Media -> MediaSurface(
                            client = client,
                            haptics = tactile,
                            modifier = Modifier.fillMaxSize(),
                        )

                        Surface.Web -> WebSurface(
                            client = client,
                            haptics = tactile,
                            modifier = Modifier.fillMaxSize(),
                        )

                        Surface.Apps -> AppsSurface(
                            client = client,
                            haptics = tactile,
                            iconStyle = appSettings.appIconStyle,
                            modifier = Modifier.fillMaxSize(),
                        )

                        Surface.Clip -> ClipboardSurface(
                            client = client,
                            haptics = tactile,
                            modifier = Modifier.fillMaxSize(),
                        )

                        Surface.Deck -> DeckSurface(
                            client = client,
                            haptics = tactile,
                            modifier = Modifier.fillMaxSize(),
                        )

                        Surface.System -> SystemSurface(
                            client = client,
                            monitors = paired?.monitorList.orEmpty(),
                            appSettings = appSettings,
                            dockConfig = dockConfig,
                            feedbackConfig = feedbackConfig,
                            gyroAvailable = gyro.available,
                            haptics = tactile,
                            onAppSettingsChange = onAppSettingsChange,
                            onDockConfigChange = { next ->
                                dockConfig = next
                                next.save(prefs)
                            },
                            onFeedbackConfigChange = { next ->
                                feedbackConfig = next
                                next.save(prefs)
                            },
                            onRecalibrateGyro = { gyro.recalibrate() },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }

            if (!chromeHidden) {
                // Edge-dissolve veils: protect system clock/icons cleanly while letting scrolled cards blur behind chrome
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .height(statusTop + 32.dp)
                        .background(
                            Brush.verticalGradient(
                                0f to AnoxColor.Base,
                                0.55f to AnoxColor.Base.copy(alpha = 0.96f),
                                1f to Color.Transparent,
                            ),
                        ),
                )
                if (!imeVisible) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(navBottom + 64.dp)
                            .background(
                                Brush.verticalGradient(
                                    0f to Color.Transparent,
                                    0.48f to AnoxColor.Base.copy(alpha = 0.50f),
                                    1f to AnoxColor.Base.copy(alpha = 0.94f),
                                ),
                            ),
                    )
                }

                StatusRow(
                    connected = paired != null,
                    connecting = connecting || reconnecting != null,
                    transport = transport,
                    echoSeqFlow = tactile.echoSeq,
                    latencyFlow = client.latencyMs,
                    monitors = paired?.monitors ?: 0,
                    isLandscape = isLandscape,
                    haptics = tactile,
                    onClick = {
                        error = null
                        savedHosts = TrustedDevices.loadAll(context)
                        showPair = true
                    },
                    onOpenDisplays = { surface = Surface.System },
                    onToggleRotate = { preferLandscape = !isLandscape },
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .statusBarsPadding()
                        .then(if (isLandscape) Modifier.displayCutoutPadding() else Modifier),
                )

                if (!imeVisible) {
                    SurfaceDock(
                        dockConfig = dockConfig,
                        foregroundFlow = client.foreground,
                        selected = surface,
                        compact = isLandscape,
                        haptics = tactile,
                        onSelect = { surface = it },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .then(if (isLandscape) Modifier.displayCutoutPadding() else Modifier),
                    )
                }
            } else {
                // Quick expandable tab drawer when Gamepad Landscape or Screen Fullscreen hides main chrome
                if (miniDockOpen) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.28f))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) { miniDockOpen = false },
                    )
                    SurfaceDock(
                        dockConfig = dockConfig,
                        foregroundFlow = client.foreground,
                        selected = surface,
                        compact = isLandscape,
                        haptics = tactile,
                        onSelect = {
                            surface = it
                            miniDockOpen = false
                        },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .then(if (isLandscape) Modifier.displayCutoutPadding() else Modifier),
                    )
                } else if (immersiveChromeHidden && surface == Surface.Screen) {
                    // Subtle corner pill to restore controls or switch tabs
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .statusBarsPadding()
                            .padding(end = AnoxSpace.md, top = AnoxSpace.xs)
                            .anoxSurface(
                                fill = AnoxColor.Raised.copy(alpha = 0.85f),
                                borderColor = AnoxColor.Hairline,
                                radius = 999.dp,
                                role = SurfaceRoleKind.Floating,
                            )
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ProvideAnoxNested(true) {
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                    ) {
                                        tactile.key()
                                        immersiveChromeHidden = false
                                    }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    text = "Show Controls",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AnoxColor.TextPrimary,
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                    ) {
                                        tactile.key()
                                        miniDockOpen = true
                                    }
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                            ) {
                                DockMenuIcon(tint = AnoxColor.Accent, size = 14.dp)
                            }
                        }
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = showPair,
            enter = fadeIn(tween(AnoxMotion.StateChangeMs)) + scaleIn(tween(AnoxMotion.StateChangeMs), initialScale = 0.96f),
            exit = fadeOut(tween(AnoxMotion.StateChangeMs)),
        ) {
            val discoveredHosts by discovery.hosts.collectAsState()
            val liveLatencyMs by client.latencyMs.collectAsState()
            PairSheet(
                initialHost = lastHost,
                connectedHostName = paired?.hostName ?: reconnecting?.hostName,
                connectedHostAddress = paired?.host ?: if (reconnecting != null) lastHost.takeIf { it.isNotBlank() } else null,
                connectedLatencyMs = if (paired != null) liveLatencyMs else null,
                discovered = discoveredHosts,
                saved = savedHosts,
                connecting = connecting || reconnecting != null,
                error = error,
                haptics = tactile,
                onDismiss = { showPair = false },
                onDisconnect = {
                    client.disconnect()
                    toastState.show("Disconnected from host")
                    showPair = false
                },
                onPair = { host, port, code, pin, token, rememberDevice, displayName ->
                    lastHost = host
                    error = null
                    val existing = TrustedDevices.findByHostOrPin(context, host.trim(), port, pin)
                    client.pair(
                        host = host,
                        code = code,
                        port = port,
                        deviceId = deviceId,
                        trustToken = token,
                        expectedPin = pin ?: existing?.pin,
                        remember = rememberDevice,
                        displayName = displayName,
                    )
                },
                onForgetSaved = { item ->
                    savedHosts = TrustedDevices.remove(context, item.host, item.port)
                },
            )
        }

        AnoxToastHost(state = toastState)
    }
    }
}

/**
 * The device. One finger moves (or scrolls when wheel lock is active), two fingers scroll or
 * pinch-zoom, stationary taps click, stationary long-press right-clicks with a haptic detent,
 * and three/four-finger chords follow the configurable gesture map. Side-edge contacts are
 * rejected when palm/edge rejection is enabled, and no gesture that travels can click.
 *
 * Deliberate choice: motion is sent as the net delta between frames rather than replaying
 * historical samples. For relative movement the sum of the segments equals the endpoint
 * delta, so replaying history would only cost packets.
 */
@Composable
private fun PadSurface(
    client: AnoxClient,
    connected: Boolean,
    leftHanded: Boolean,
    tactile: Tactile,
    quickSavedHost: SavedHost?,
    onQuickConnect: (SavedHost) -> Unit,
    onOpenPair: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("anox", Context.MODE_PRIVATE) }
    var config by remember { mutableStateOf(TouchpadConfig.load(prefs)) }
    var wheelLock by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }

    val contactState = remember { mutableStateOf<Offset?>(null) }
    val pressedState = remember { mutableStateOf(false) }
    val finger1State = remember { mutableStateOf<Offset?>(null) }
    val finger2State = remember { mutableStateOf<Offset?>(null) }
    val dragLockedState = remember { mutableStateOf(false) }
    val pinchActiveState = remember { mutableStateOf(false) }
    val tapRippleState = remember { mutableStateOf<TapRipple?>(null) }
    val ribbonBuffer = remember { VelocityRibbonBuffer() }
    val densityPx = LocalDensity.current.density
    val gestureScope = rememberCoroutineScope()
    val scrollEngine = remember(client, tactile, gestureScope) {
        ScrollEngine(gestureScope, client::scroll, tactile::scrollTick)
    }

    val currentConnected by rememberUpdatedState(connected)
    val currentConfig by rememberUpdatedState(config)
    val currentWheelLock by rememberUpdatedState(wheelLock)

    LaunchedEffect(config.naturalScroll, config.scrollSpeed) {
        scrollEngine.natural = config.naturalScroll
        scrollEngine.speedMultiplier = config.scrollSpeed
    }

    // Inertia has nowhere to go once the session ends or the pad leaves the screen.
    LaunchedEffect(connected) {
        if (!connected) scrollEngine.reset()
    }
    DisposableEffect(scrollEngine) {
        onDispose { scrollEngine.reset() }
    }

    Box(modifier = modifier) {
        Column(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .systemGestureExclusion { coords ->
                            val w = coords.size.width.toFloat()
                            val h = coords.size.height.toFloat()
                            Rect(0f, h * 0.18f, w, h * 0.82f)
                        }
                        .pointerInput(client, scrollEngine, tactile) {
                        val tapSlop = TAP_SLOP.toPx()
                        val multiTapSlop = MULTI_TAP_SLOP.toPx()
                        val swipeSlop = SWIPE_SLOP.toPx()
                        val edgeRejectPx = EDGE_REJECT_MARGIN.toPx()
                        val cornerRejectWidthPx = CORNER_REJECT_WIDTH.toPx()
                        val cornerRejectHeightPx = CORNER_REJECT_HEIGHT.toPx()
                        val scrollLockSlop = SCROLL_LOCK_SLOP.toPx()
                        val pinchThresholdPx = PINCH_THRESHOLD.toPx()
                        val pinchDivisorPx = PINCH_DIVISOR.toPx()

                        awaitPointerEventScope {
                            // Live pointers by id, so a lift of one finger out of two does
                            // not look like a brand-new gesture.
                            val down = LinkedHashMap<PointerId, Offset>()
                            val rejected = HashSet<PointerId>()
                            var anchor: Offset? = null
                            var travelled = 0f
                            var centroidAnchor: Offset? = null
                            var centroidTravel = 0f
                            var lastCentroid: Offset? = null
                            var lastSingle: Offset? = null
                            var maxPointers = 0
                            var sawMultiple = false
                            var scrollVelocity = 0f
                            var lastMoveAt = 0L
                            var swipeNoticed = false
                            var longPressJob: Job? = null
                            var longPressFired = false
                            var twoFingerMode = TwoFingerMode.Undecided
                            var pinchStartSpan = 0f
                            var lastSpan = 0f
                            var zoomDetentResidual = 0f
                            var lastZoomTickAt = 0L
                            var wheelLockVel = 0f
                            var wheelLockLastMoveAt = 0L
                            var lastPointerMoveMs = 0L
                            var remX = 0f
                            var remY = 0f
                            var lastTapUpAt = 0L
                            var lastTapPos = Offset.Zero
                            var draggingButtonDown = false

                            fun cancelLongPress() {
                                longPressJob?.cancel()
                                longPressJob = null
                            }

                            fun releaseDragIfHeld() {
                                if (draggingButtonDown) {
                                    draggingButtonDown = false
                                    dragLockedState.value = false
                                    if (currentConnected) {
                                        client.buttonUp(AnoxClient.MouseButton.Left)
                                    }
                                }
                            }

                            fun endPinchIfActive() {
                                if (twoFingerMode == TwoFingerMode.Pinching) {
                                    val wireMode = currentConfig.pinchMode.wireMode
                                    if (currentConnected && wireMode != null) {
                                        client.zoom(ZoomPhase.End, 0f, wireMode)
                                    }
                                    twoFingerMode = TwoFingerMode.Undecided
                                }
                                pinchActiveState.value = false
                            }

                            try {
                                while (true) {
                                    val event = awaitPointerEvent(PointerEventPass.Main)
                                    val cfg = currentConfig
                                    val isConnected = currentConnected
                                    val isWheelLock = currentWheelLock
                                    val fgExe = client.foreground.value?.exe

                                    for (change in event.changes) {
                                        if (change.pressed) {
                                            if (!change.previousPressed) {
                                                if (change.isConsumed || (
                                                    cfg.palmRejection &&
                                                    isEdgeOrPalm(
                                                        change.position,
                                                        size,
                                                        edgeRejectPx,
                                                        cornerRejectWidthPx,
                                                        cornerRejectHeightPx,
                                                        change.type,
                                                    )
                                                )) {
                                                    rejected.add(change.id)
                                                } else {
                                                    // A new valid finger means the user wants control
                                                    // back now, not after the current flick coasts.
                                                    scrollEngine.stop()
                                                    down[change.id] = change.position
                                                }
                                            } else if (!rejected.contains(change.id)) {
                                                down[change.id] = change.position
                                            }
                                        } else {
                                            rejected.remove(change.id)
                                            down.remove(change.id)
                                        }
                                    }

                                    if (down.isEmpty()) {
                                        cancelLongPress()
                                        val wasDragButton = draggingButtonDown
                                        releaseDragIfHeld()
                                        val endedPinch = twoFingerMode == TwoFingerMode.Pinching
                                        if (endedPinch) {
                                            endPinchIfActive()
                                        } else {
                                            // A click is only for a contact that went down and came
                                            // up without travelling or firing a long-press.
                                            val singleTap = !sawMultiple && !longPressFired &&
                                                anchor != null && travelled <= tapSlop
                                            val twoFingerTap = sawMultiple && maxPointers == 2 &&
                                                centroidTravel <= multiTapSlop
                                            val threeFinger = sawMultiple && maxPointers >= 3

                                            val start = centroidAnchor
                                            val end = lastCentroid
                                            val dx = if (start != null && end != null) end.x - start.x else 0f
                                            val dy = if (start != null && end != null) end.y - start.y else 0f

                                            if (singleTap && !wasDragButton) {
                                                tapRippleState.value = TapRipple(anchor, SystemClock.uptimeMillis(), secondary = false)
                                            } else if (twoFingerTap && end != null) {
                                                tapRippleState.value = TapRipple(end, SystemClock.uptimeMillis(), secondary = true)
                                            }

                                            if (isConnected) {
                                                when {
                                                    threeFinger -> {
                                                        lastTapUpAt = 0L
                                                        if (centroidTravel > swipeSlop) {
                                                            val slot = if (abs(dy) >= abs(dx)) {
                                                                if (dy < 0f) {
                                                                    GestureSlot.ThreeSwipeUp
                                                                } else {
                                                                    GestureSlot.ThreeSwipeDown
                                                                }
                                                            } else {
                                                                if (dx < 0f) {
                                                                    GestureSlot.ThreeSwipeLeft
                                                                } else {
                                                                    GestureSlot.ThreeSwipeRight
                                                                }
                                                            }
                                                            cfg.actionFor(slot).execute(client)
                                                        } else if (centroidTravel <= multiTapSlop) {
                                                            val slot = if (maxPointers >= 4) {
                                                                GestureSlot.FourFingerTap
                                                            } else {
                                                                GestureSlot.ThreeFingerTap
                                                            }
                                                            val action = cfg.actionFor(slot)
                                                            if (action != GestureAction.None) {
                                                                action.execute(client)
                                                                tactile.gesture()
                                                            }
                                                        }
                                                    }

                                                    singleTap && !wasDragButton -> {
                                                        tactile.click()
                                                        client.click()
                                                        if (cfg.doubleTapDrag && !isWheelLock) {
                                                            lastTapUpAt = SystemClock.uptimeMillis()
                                                            lastTapPos = anchor
                                                        } else {
                                                            lastTapUpAt = 0L
                                                        }
                                                    }

                                                    twoFingerTap -> {
                                                        lastTapUpAt = 0L
                                                        val action = cfg.actionFor(GestureSlot.TwoFingerTap)
                                                        if (action != GestureAction.None) {
                                                            tactile.secondaryClick()
                                                            action.execute(client)
                                                        }
                                                    }

                                                    else -> lastTapUpAt = 0L
                                                }

                                                // A deliberate flick keeps coasting; a tap or pinch does not.
                                                val nowFlingMs = SystemClock.uptimeMillis()
                                                if (isWheelLock && !sawMultiple && !singleTap &&
                                                    !longPressFired && maxPointers == 1 &&
                                                    (nowFlingMs - wheelLockLastMoveAt) < 90L
                                                ) {
                                                    scrollEngine.startFling(wheelLockVel)
                                                } else if (!twoFingerTap && !threeFinger &&
                                                    maxPointers == 2 &&
                                                    twoFingerMode == TwoFingerMode.Scrolling &&
                                                    (nowFlingMs - lastMoveAt) < 90L
                                                ) {
                                                    scrollEngine.startFling(scrollVelocity)
                                                }
                                            } else {
                                                lastTapUpAt = 0L
                                            }
                                        }

                                        anchor = null
                                        travelled = 0f
                                        centroidAnchor = null
                                        centroidTravel = 0f
                                        lastCentroid = null
                                        lastSingle = null
                                        maxPointers = 0
                                        sawMultiple = false
                                        scrollVelocity = 0f
                                        lastMoveAt = 0L
                                        swipeNoticed = false
                                        longPressFired = false
                                        twoFingerMode = TwoFingerMode.Undecided
                                        pinchStartSpan = 0f
                                        lastSpan = 0f
                                        zoomDetentResidual = 0f
                                        wheelLockVel = 0f
                                        wheelLockLastMoveAt = 0L
                                        pressedState.value = false
                                        finger1State.value = null
                                        finger2State.value = null
                                        dragLockedState.value = false
                                        pinchActiveState.value = false
                                        continue
                                    }

                                    if (down.size > maxPointers) {
                                        val previousMax = maxPointers
                                        maxPointers = down.size
                                        if (down.size >= 2) {
                                            cancelLongPress()
                                            releaseDragIfHeld()
                                        }
                                        if (previousMax >= 2 && down.size >= 3) {
                                            // A third finger turns a scroll or pinch into a system gesture.
                                            // Measure it from here, or a long scroll reads as a
                                            // swipe the moment the third finger lands.
                                            endPinchIfActive()
                                            twoFingerMode = TwoFingerMode.Undecided
                                            centroidAnchor = null
                                            centroidTravel = 0f
                                            lastCentroid = null
                                            scrollVelocity = 0f
                                            swipeNoticed = false
                                            scrollEngine.stop()
                                        }
                                    }

                                    if (down.size == 1) {
                                        if (twoFingerMode == TwoFingerMode.Pinching) {
                                            endPinchIfActive()
                                        }
                                        val position = down.values.first()
                                        contactState.value = position
                                        finger1State.value = position
                                        finger2State.value = null
                                        pinchActiveState.value = false
                                        pressedState.value = true

                                        if (sawMultiple) {
                                            // The finger left over when one of two lifts is
                                            // part of the old gesture: it neither steers nor
                                            // clicks until every finger is off the glass.
                                            lastSingle = null
                                            lastPointerMoveMs = 0L
                                            remX = 0f
                                            remY = 0f
                                            continue
                                        }

                                        val origin = anchor
                                        if (origin == null) {
                                            anchor = position
                                            travelled = 0f
                                            longPressFired = false
                                            wheelLockVel = 0f
                                            wheelLockLastMoveAt = SystemClock.uptimeMillis()
                                            lastPointerMoveMs = wheelLockLastMoveAt
                                            remX = 0f
                                            remY = 0f
                                            ribbonBuffer.clear()
                                            tactile.contact()

                                            val now = wheelLockLastMoveAt
                                            if (
                                                isConnected &&
                                                cfg.doubleTapDrag &&
                                                !isWheelLock &&
                                                lastTapUpAt > 0L &&
                                                now - lastTapUpAt <= DOUBLE_TAP_DRAG_WINDOW_MS &&
                                                (position - lastTapPos).getDistance() <= multiTapSlop
                                            ) {
                                                draggingButtonDown = true
                                                dragLockedState.value = true
                                                lastTapUpAt = 0L
                                                client.buttonDown(AnoxClient.MouseButton.Left)
                                            } else {
                                                val lpAction = cfg.actionFor(GestureSlot.LongPress)
                                                if (!isWheelLock && lpAction != GestureAction.None) {
                                                    cancelLongPress()
                                                    longPressJob = gestureScope.launch {
                                                        delay(cfg.longPressMs.toLong())
                                                        longPressFired = true
                                                        tactile.secondaryClick()
                                                        if (currentConnected) lpAction.execute(client)
                                                    }
                                                }
                                            }
                                        } else {
                                            travelled = maxOf(
                                                travelled,
                                                (position - origin).getDistance(),
                                            )
                                            if (travelled > tapSlop) {
                                                cancelLongPress()
                                            }
                                        }

                                        val previous = lastSingle
                                        if (previous != null && isConnected) {
                                            if (isWheelLock) {
                                                scrollEngine.drag(previous.y, position.y)
                                                val now = SystemClock.uptimeMillis()
                                                val elapsed = (now - wheelLockLastMoveAt).coerceAtLeast(1L)
                                                val instant = (position.y - previous.y) * 1000f / elapsed
                                                wheelLockVel = if (wheelLockVel == 0f) {
                                                    instant
                                                } else {
                                                    wheelLockVel * 0.65f + instant * 0.35f
                                                }
                                                wheelLockLastMoveAt = now
                                            } else {
                                                val rawDx = position.x - previous.x
                                                val rawDy = position.y - previous.y
                                                val nowMs = SystemClock.uptimeMillis()
                                                val dtMs = if (lastPointerMoveMs > 0L) {
                                                    (nowMs - lastPointerMoveMs).coerceIn(4L, 50L)
                                                } else {
                                                    12L
                                                }
                                                lastPointerMoveMs = nowMs
                                                val gain = cfg.effectivePointerGain(fgExe)
                                                val dpDist = hypot(rawDx, rawDy) / densityPx
                                                val dpPerSec = dpDist * 1000f / dtMs
                                                ribbonBuffer.push(position, nowMs, dpPerSec)
                                                val accel = if (!cfg.pointerAcceleration) {
                                                    1f
                                                } else if (dpPerSec < 95f) {
                                                    // Fine micro-precision under slow movement.
                                                    0.72f + (dpPerSec / 95f) * 0.28f
                                                } else {
                                                    // Smooth progressive ramp across multi-monitor sweeps.
                                                    val t = ((dpPerSec - 95f) / 760f).coerceIn(0f, 1f)
                                                    1f + (t * t * (3f - 2f * t)) * 1.55f
                                                }
                                                val outDx = rawDx * gain * accel + remX
                                                val outDy = rawDy * gain * accel + remY
                                                val quantizedX = truncate(outDx * 100f) / 100f
                                                val quantizedY = truncate(outDy * 100f) / 100f
                                                remX = outDx - quantizedX
                                                remY = outDy - quantizedY
                                                if (abs(quantizedX) >= 0.05f || abs(quantizedY) >= 0.05f) {
                                                    client.move(quantizedX, quantizedY)
                                                }
                                            }
                                        }
                                        lastSingle = position
                                        lastCentroid = null
                                    } else {
                                        // Two fingers scroll or pinch. Three or more belong to the system
                                        // gesture and must never scroll on the way there.
                                        cancelLongPress()
                                        releaseDragIfHeld()
                                        anchor = null
                                        travelled = 0f
                                        if (!sawMultiple) {
                                            sawMultiple = true
                                            lastCentroid = null
                                            lastSingle = null
                                            scrollVelocity = 0f
                                            lastMoveAt = SystemClock.uptimeMillis()
                                            scrollEngine.reset()
                                            twoFingerMode = TwoFingerMode.Undecided
                                            pinchStartSpan = 0f
                                            lastSpan = 0f
                                            zoomDetentResidual = 0f
                                            tactile.contact()
                                        }

                                        var sumX = 0f
                                        var sumY = 0f
                                        for (pos in down.values) {
                                            sumX += pos.x
                                            sumY += pos.y
                                        }
                                        val centroid = Offset(sumX / down.size, sumY / down.size)
                                        contactState.value = centroid
                                        pressedState.value = true
                                        if (down.size >= 2) {
                                            val iter = down.values.iterator()
                                            finger1State.value = if (iter.hasNext()) iter.next() else null
                                            finger2State.value = if (iter.hasNext()) iter.next() else null
                                        } else {
                                            finger1State.value = null
                                            finger2State.value = null
                                        }

                                        if (down.size < maxPointers) {
                                            // A finger has lifted. Its absence moves the centroid,
                                            // which is not motion of the gesture; keep the last
                                            // full-contact sample and wait for the rest to lift.
                                            if (twoFingerMode == TwoFingerMode.Pinching) {
                                                endPinchIfActive()
                                            }
                                            lastSingle = null
                                            continue
                                        }

                                        if (down.size == 2) {
                                            val pts = down.values.toList()
                                            val span = (pts[0] - pts[1]).getDistance()
                                            val previous = lastCentroid
                                            if (previous == null) {
                                                centroidAnchor = centroid
                                                lastMoveAt = SystemClock.uptimeMillis()
                                                pinchStartSpan = span
                                                lastSpan = span
                                            } else {
                                                val base = centroidAnchor
                                                if (base != null) {
                                                    centroidTravel = maxOf(
                                                        centroidTravel,
                                                        (centroid - base).getDistance(),
                                                    )
                                                }

                                                val wireMode = cfg.pinchMode.wireMode
                                                if (twoFingerMode == TwoFingerMode.Undecided) {
                                                    val spanFromStart = abs(span - pinchStartSpan)
                                                    if (
                                                        wireMode != null &&
                                                        spanFromStart > pinchThresholdPx &&
                                                        spanFromStart > centroidTravel * 1.15f
                                                    ) {
                                                        twoFingerMode = TwoFingerMode.Pinching
                                                        pinchActiveState.value = true
                                                        scrollEngine.reset()
                                                        scrollVelocity = 0f
                                                        tactile.gesture()
                                                        if (isConnected) {
                                                            client.zoom(ZoomPhase.Begin, 0f, wireMode)
                                                            val initialDelta =
                                                                (span - pinchStartSpan) / pinchDivisorPx
                                                            if (initialDelta != 0f) {
                                                                client.zoom(
                                                                    ZoomPhase.Update,
                                                                    initialDelta,
                                                                    wireMode,
                                                                )
                                                            }
                                                        }
                                                    } else if (centroidTravel > scrollLockSlop) {
                                                        twoFingerMode = TwoFingerMode.Scrolling
                                                    }
                                                }

                                                when (twoFingerMode) {
                                                    TwoFingerMode.Pinching -> {
                                                        val dSpan = span - lastSpan
                                                        val deltaNotches = dSpan / pinchDivisorPx
                                                        if (isConnected && wireMode != null && deltaNotches != 0f) {
                                                            client.zoom(
                                                                ZoomPhase.Update,
                                                                deltaNotches,
                                                                wireMode,
                                                            )
                                                        }
                                                        zoomDetentResidual += deltaNotches * 2f
                                                        val step = truncate(zoomDetentResidual)
                                                        if (step != 0f) {
                                                            zoomDetentResidual -= step
                                                            val now = SystemClock.elapsedRealtime()
                                                            if (now - lastZoomTickAt >= ZOOM_TICK_MS) {
                                                                lastZoomTickAt = now
                                                                tactile.scrollTick()
                                                            }
                                                        }
                                                    }

                                                    TwoFingerMode.Scrolling -> {
                                                        if (isConnected) {
                                                            scrollEngine.drag(previous.y, centroid.y)
                                                            val now = SystemClock.uptimeMillis()
                                                            val elapsed = (now - lastMoveAt).coerceAtLeast(1L)
                                                            val instant =
                                                                (centroid.y - previous.y) * 1000f / elapsed
                                                            scrollVelocity = if (scrollVelocity == 0f) {
                                                                instant
                                                            } else {
                                                                scrollVelocity * 0.65f + instant * 0.35f
                                                            }
                                                            lastMoveAt = now
                                                        }
                                                    }

                                                    TwoFingerMode.Undecided -> Unit
                                                }
                                                lastSpan = span
                                            }
                                        } else {
                                            val previous = lastCentroid
                                            if (previous == null) {
                                                centroidAnchor = centroid
                                                lastMoveAt = SystemClock.uptimeMillis()
                                            } else {
                                                val base = centroidAnchor
                                                if (base != null) {
                                                    centroidTravel = maxOf(
                                                        centroidTravel,
                                                        (centroid - base).getDistance(),
                                                    )
                                                }
                                                if (!swipeNoticed && centroidTravel > swipeSlop) {
                                                    // Feel the threshold before the action: the swipe
                                                    // fires on lift, the detent confirms it registered.
                                                    swipeNoticed = true
                                                    if (isConnected) tactile.gesture()
                                                }
                                            }
                                        }

                                        lastCentroid = centroid
                                        lastSingle = null
                                    }
                                }
                            } finally {
                                cancelLongPress()
                                releaseDragIfHeld()
                                endPinchIfActive()
                                pressedState.value = false
                                contactState.value = null
                                finger1State.value = null
                                finger2State.value = null
                            }
                        }
                    },
                )

                PadAmbientHorizon(
                    dragLockedState = dragLockedState,
                    wheelLock = wheelLock,
                )

                PadOpticalTrackingCanvas(
                    contactState = contactState,
                    pressedState = pressedState,
                    finger1State = finger1State,
                    finger2State = finger2State,
                    dragLockedState = dragLockedState,
                    pinchActiveState = pinchActiveState,
                    tapRippleState = tapRippleState,
                    wheelLock = wheelLock,
                    ribbonBuffer = ribbonBuffer,
                )

                if (!connected) {
                    Column(
                        modifier = Modifier
                            .widthIn(max = 310.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = AnoxSpace.xl, vertical = AnoxSpace.xs)
                            .anoxSurface(
                                fill = AnoxColor.Raised,
                                borderColor = AnoxColor.Hairline,
                                radius = AnoxRadius.md,
                                role = SurfaceRoleKind.Content,
                            )
                            .padding(AnoxSpace.lg),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(AnoxSpace.md),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(AnoxSpace.sm),
                        ) {
                            WifiIcon(tint = AnoxColor.Accent)
                            BluetoothIcon(tint = AnoxColor.TextSecondary)
                            Text(
                                text = "Ready to pair",
                                style = MaterialTheme.typography.labelMedium,
                                color = AnoxColor.TextPrimary,
                            )
                        }
                        Text(
                            text = if (quickSavedHost != null) {
                                "Reconnect to ${quickSavedHost.hostName} or pair a new Windows host."
                            } else {
                                "Connect over Wi-Fi, scan QR, or use offline Bluetooth."
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = AnoxColor.TextTertiary,
                            textAlign = TextAlign.Center,
                        )
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(AnoxSpace.sm),
                        ) {
                            if (quickSavedHost != null) {
                                AnoxButton(
                                    label = "Connect to ${quickSavedHost.hostName}",
                                    onClick = { onQuickConnect(quickSavedHost) },
                                    haptics = tactile,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                            AnoxButton(
                                label = if (quickSavedHost != null) "All hosts & QR" else "Pair host",
                                onClick = onOpenPair,
                                haptics = tactile,
                                primary = quickSavedHost == null,
                                modifier = Modifier.fillMaxWidth(),
                                leadingIcon = { tint -> QrIcon(tint = tint) },
                            )
                        }
                    }
                } else if (wheelLock) {
                    PadWheelLockLabel(pressedState = pressedState)
                }

                PadFloatingPills(
                    pressedState = pressedState,
                    showButtonBar = config.showButtonBar,
                    showSettings = showSettings,
                    haptics = tactile,
                    onToggleButtonBar = {
                        val next = config.copy(showButtonBar = !config.showButtonBar)
                        config = next
                        next.save(prefs)
                        if (!next.showButtonBar) wheelLock = false
                    },
                    onOpenGestures = { showSettings = true },
                    modifier = Modifier.align(Alignment.TopEnd),
                )

                if (config.oneHandSlider) {
                    OneHandScrollRail(
                        connected = connected,
                        scrollEngine = scrollEngine,
                        tactile = tactile,
                        modifier = Modifier
                            .align(if (leftHanded) Alignment.CenterStart else Alignment.CenterEnd)
                            .padding(horizontal = AnoxSpace.xs),
                    )
                }
            }

            AnimatedVisibility(
                visible = config.showButtonBar,
                enter = expandVertically(tween(AnoxMotion.StateChangeMs)) + fadeIn(tween(AnoxMotion.StateChangeMs)),
                exit = shrinkVertically(tween(AnoxMotion.StateChangeMs)) + fadeOut(tween(AnoxMotion.StateChangeMs)),
            ) {
                MouseButtonBar(
                    client = client,
                    connected = connected,
                    wheelLock = wheelLock,
                    onToggleWheelLock = { wheelLock = !wheelLock },
                    haptics = tactile,
                )
            }
        }

        AnimatedVisibility(
            visible = showSettings,
            enter = fadeIn(tween(AnoxMotion.StateChangeMs)) + scaleIn(tween(AnoxMotion.StateChangeMs), initialScale = 0.96f),
            exit = fadeOut(tween(AnoxMotion.StateChangeMs)),
        ) {
            TouchpadSettingsSheet(
                config = config,
                haptics = tactile,
                onChange = { next ->
                    config = next
                    next.save(prefs)
                },
                onDismiss = { showSettings = false },
            )
        }
    }
}

@Composable
private fun PadWheelLockLabel(
    pressedState: androidx.compose.runtime.State<Boolean>,
) {
    val alphaAnim = remember { Animatable(1f) }
    LaunchedEffect(pressedState) {
        snapshotFlow { pressedState.value }.collect { down ->
            alphaAnim.animateTo(
                targetValue = if (down) 0f else 1f,
                animationSpec = tween(AnoxMotion.StateChangeMs),
            )
        }
    }
    Text(
        text = "Wheel lock · drag to scroll",
        style = MaterialTheme.typography.labelSmall,
        color = AnoxColor.Accent,
        textAlign = TextAlign.Center,
        modifier = Modifier.graphicsLayer { alpha = alphaAnim.value },
    )
}

@Composable
private fun PadFloatingPills(
    pressedState: androidx.compose.runtime.State<Boolean>,
    showButtonBar: Boolean,
    showSettings: Boolean,
    haptics: Tactile,
    onToggleButtonBar: () -> Unit,
    onOpenGestures: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val alphaAnim = remember { Animatable(1f) }
    LaunchedEffect(pressedState) {
        snapshotFlow { pressedState.value }.collect { down ->
            alphaAnim.animateTo(
                targetValue = if (down) 0f else 1f,
                animationSpec = tween(AnoxMotion.StateChangeMs),
            )
        }
    }
    Row(
        modifier = modifier
            .graphicsLayer { alpha = alphaAnim.value }
            .padding(horizontal = AnoxSpace.lg, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompactPadPill(
            label = "Buttons",
            active = showButtonBar,
            haptics = haptics,
            onClick = onToggleButtonBar,
        )
        CompactPadPill(
            label = "Gestures",
            active = showSettings,
            haptics = haptics,
            leadingIcon = { tint -> SlidersIcon(tint = tint, size = 12.dp) },
            onClick = onOpenGestures,
        )
    }
}

@Composable
private fun CompactPadPill(
    label: String,
    active: Boolean,
    haptics: Tactile,
    leadingIcon: (@Composable (Color) -> Unit)? = null,
    onClick: () -> Unit,
) {
    val bg = if (active) AnoxColor.Accent.copy(alpha = 0.22f) else AnoxColor.Overlay
    val edge = if (active) AnoxColor.Accent else AnoxColor.Hairline
    val tint = if (active) AnoxColor.Accent else AnoxColor.TextSecondary
    Row(
        modifier = Modifier
            .height(28.dp)
            .anoxSurface(
                fill = bg,
                borderColor = edge,
                radius = 999.dp,
                selected = active,
                role = SurfaceRoleKind.Content,
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {
                haptics.key()
                onClick()
            }
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (leadingIcon != null) leadingIcon(tint)
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
            color = tint,
            maxLines = 1,
        )
    }
}

private data class TapRipple(
    val pos: Offset,
    val atMs: Long,
    val secondary: Boolean = false,
)

private class VelocityRibbonBuffer {
    private val capacity = 18
    private val xs = FloatArray(capacity)
    private val ys = FloatArray(capacity)
    private val times = LongArray(capacity)
    private val speeds = FloatArray(capacity)
    private var head = 0
    var count = 0
        private set

    fun clear() {
        head = 0
        count = 0
    }

    fun push(pos: Offset, uptimeMs: Long, speedDpPerSec: Float) {
        xs[head] = pos.x
        ys[head] = pos.y
        times[head] = uptimeMs
        speeds[head] = speedDpPerSec
        head = (head + 1) % capacity
        if (count < capacity) count++
    }

    fun hasRecent(nowMs: Long, maxAgeMs: Long): Boolean {
        if (count < 2) return false
        val newest = (head - 1 + capacity) % capacity
        return nowMs - times[newest] <= maxAgeMs
    }

    fun fillTaperedBezierPaths(
        nowMs: Long,
        maxAgeMs: Long,
        tailPath: Path,
        headPath: Path,
    ): Float {
        tailPath.rewind()
        headPath.rewind()
        if (count < 2) return 0f
        val start = (head - count + capacity) % capacity
        // Collect count of valid samples in window first
        var validCount = 0
        var firstValidOffset = 0
        var peakSpeed = 0f
        for (i in 0 until count) {
            val idx = (start + i) % capacity
            if (nowMs - times[idx] <= maxAgeMs) {
                if (validCount == 0) firstValidOffset = i
                val sp = speeds[idx]
                if (sp > peakSpeed) peakSpeed = sp
                validCount++
            }
        }
        if (validCount < 2) return 0f

        val splitAt = (validCount * 0.55f).toInt().coerceIn(1, validCount - 1)
        var prevX = 0f
        var prevY = 0f
        var splitJoined = false
        for (k in 0 until validCount) {
            val idx = (start + firstValidOffset + k) % capacity
            val cx = xs[idx]
            val cy = ys[idx]
            if (k == 0) {
                tailPath.moveTo(cx, cy)
            } else {
                val midX = (prevX + cx) * 0.5f
                val midY = (prevY + cy) * 0.5f
                if (k < splitAt) {
                    if (k == 1) tailPath.lineTo(midX, midY)
                    else tailPath.quadraticTo(prevX, prevY, midX, midY)
                } else if (k == splitAt) {
                    if (k == 1) tailPath.lineTo(midX, midY)
                    else tailPath.quadraticTo(prevX, prevY, midX, midY)
                    headPath.moveTo(midX, midY)
                    splitJoined = true
                } else {
                    if (!splitJoined) {
                        headPath.moveTo(prevX, prevY)
                        splitJoined = true
                    }
                    headPath.quadraticTo(prevX, prevY, midX, midY)
                }
            }
            prevX = cx
            prevY = cy
        }
        if (splitJoined) {
            headPath.lineTo(prevX, prevY)
        } else {
            tailPath.lineTo(prevX, prevY)
        }
        return (peakSpeed / 560f).coerceIn(0.28f, 1f)
    }
}

/**
 * Borderless edge-to-edge horizon cues cached in their own RenderNode (`graphicsLayer`).
 * Keeps the trackpad airy and completely free of boxy rectangle outlines while lighting up subtle
 * feathered top/bottom accent horizons during drag-lock or wheel-lock.
 */
@Composable
private fun PadAmbientHorizon(
    dragLockedState: androidx.compose.runtime.State<Boolean>,
    wheelLock: Boolean,
) {
    val dragActive = dragLockedState.value || wheelLock
    val hairlineInk = AnoxColor.Hairline
    val raisedColor = AnoxColor.Raised
    val accent = AnoxColor.Accent

    Spacer(
        modifier = Modifier
            .fillMaxSize()
            .drawWithCache {
                val w = size.width
                val h = size.height
                val topY = 3.dp.toPx()
                val botY = (h - 3.dp.toPx()).coerceAtLeast(topY + 1f)
                val spanH = (botY - topY).coerceAtLeast(1f)
                val translucentFill = raisedColor.copy(alpha = 0.22f)
                val lineColor = if (dragActive) accent.copy(alpha = 0.85f) else hairlineInk.copy(alpha = 0.26f)
                val edgeBrush = Brush.horizontalGradient(
                    0.0f to Color.Transparent,
                    0.16f to lineColor,
                    0.84f to lineColor,
                    1.0f to Color.Transparent,
                    startX = 0f,
                    endX = w.coerceAtLeast(1f),
                )
                val haloBrush = if (dragActive) {
                    Brush.horizontalGradient(
                        0.0f to Color.Transparent,
                        0.25f to accent.copy(alpha = 0.20f),
                        0.75f to accent.copy(alpha = 0.20f),
                        1.0f to Color.Transparent,
                        startX = 0f,
                        endX = w.coerceAtLeast(1f),
                    )
                } else {
                    null
                }
                val strokePx = if (dragActive) 1.5.dp.toPx() else 0.75.dp.toPx()
                val haloPx = 4.dp.toPx()

                onDrawBehind {
                    if (w <= 1f || h <= 1f) return@onDrawBehind
                    drawRect(
                        color = translucentFill,
                        topLeft = Offset(0f, topY),
                        size = Size(w, spanH),
                    )
                    if (haloBrush != null) {
                        drawLine(haloBrush, Offset(0f, topY), Offset(w, topY), haloPx)
                        drawLine(haloBrush, Offset(0f, botY), Offset(w, botY), haloPx)
                    }
                    drawLine(edgeBrush, Offset(0f, topY), Offset(w, topY), strokePx)
                    drawLine(edgeBrush, Offset(0f, botY), Offset(w, botY), strokePx)
                }
            },
    )
}

/**
 * Enhanced optical finger-tracking overlay in its own isolated `graphicsLayer`:
 * dual-spring proximity aura circles (zero shader overdraw), 1:1 dual-ring heading reticle,
 * tapered 220ms cometary Bezier velocity ribbon, two-finger capsule bridge, and tap impulse.
 */
@Composable
private fun PadOpticalTrackingCanvas(
    contactState: androidx.compose.runtime.State<Offset?>,
    pressedState: androidx.compose.runtime.State<Boolean>,
    finger1State: androidx.compose.runtime.State<Offset?>,
    finger2State: androidx.compose.runtime.State<Offset?>,
    dragLockedState: androidx.compose.runtime.State<Boolean>,
    pinchActiveState: androidx.compose.runtime.State<Boolean>,
    tapRippleState: androidx.compose.runtime.State<TapRipple?>,
    wheelLock: Boolean,
    ribbonBuffer: VelocityRibbonBuffer,
) {
    val tailPath = remember { Path() }
    val headPath = remember { Path() }
    var auraStrength by remember { mutableFloatStateOf(0f) }
    var auraX by remember { mutableFloatStateOf(0f) }
    var auraY by remember { mutableFloatStateOf(0f) }
    var prevTrackX by remember { mutableFloatStateOf(0f) }
    var prevTrackY by remember { mutableFloatStateOf(0f) }
    var speedNorm by remember { mutableFloatStateOf(0f) }
    var animTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(contactState, pressedState, tapRippleState) {
        var lastNs = 0L
        while (true) {
            val down = pressedState.value
            val target = contactState.value
            val nowMs = SystemClock.uptimeMillis()
            val ripple = tapRippleState.value
            val rippleActive = ripple != null && (nowMs - ripple.atMs) < 205L
            val ribbonActive = ribbonBuffer.hasRecent(nowMs, 185L)
            val settledDown = down && target != null &&
                auraStrength >= 0.996f &&
                abs(target.x - auraX) < 0.35f &&
                abs(target.y - auraY) < 0.35f &&
                speedNorm < 0.02f &&
                !ribbonActive &&
                !rippleActive
            val settledIdle = !down && auraStrength <= 0.004f && !ribbonActive && !rippleActive

            if (settledIdle || settledDown) {
                if (!down) {
                    auraStrength = 0f
                    speedNorm = 0f
                }
                lastNs = 0L
                val prevTarget = target
                val prevDown = down
                val prevRipple = ripple
                snapshotFlow {
                    Triple(pressedState.value, contactState.value, tapRippleState.value)
                }.first { (d, pt, rp) ->
                    d != prevDown || (d && pt != prevTarget) || rp != prevRipple
                }
                continue
            }

            withFrameNanos { ns ->
                val dt = if (lastNs == 0L) 0.016f else ((ns - lastNs).coerceIn(1_000_000L, 64_000_000L)) / 1_000_000_000f
                lastNs = ns
                val targetStrength = if (down && target != null) 1f else 0f
                val rate = if (targetStrength > auraStrength) 16f else 7.2f
                val step = (dt * rate).coerceIn(0f, 1f)
                auraStrength += (targetStrength - auraStrength) * step

                if (target != null) {
                    if (auraStrength < 0.06f && down) {
                        auraX = target.x
                        auraY = target.y
                        prevTrackX = target.x
                        prevTrackY = target.y
                        speedNorm = 0f
                    } else {
                        val posStep = (dt * 24f).coerceIn(0f, 1f)
                        auraX += (target.x - auraX) * posStep
                        auraY += (target.y - auraY) * posStep

                        val vx = target.x - prevTrackX
                        val vy = target.y - prevTrackY
                        val dist = hypot(vx, vy)
                        if (dist > 0.6f) {
                            val targetSpeed = ((dist / dt) / 1600f).coerceIn(0f, 1f)
                            speedNorm += (targetSpeed - speedNorm) * (dt * 14f).coerceIn(0f, 1f)
                        } else {
                            speedNorm += (0f - speedNorm) * (dt * 10f).coerceIn(0f, 1f)
                        }
                        prevTrackX = target.x
                        prevTrackY = target.y
                    }
                } else {
                    speedNorm += (0f - speedNorm) * (dt * 10f).coerceIn(0f, 1f)
                }
                animTick++
            }
        }
    }

    val baseInk = AnoxColor.TextPrimary
    val accent = AnoxColor.Accent

    Spacer(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer()
            .drawWithCache {
                val auraRadiusPx = 82.dp.toPx()
                val auraBrush = Brush.radialGradient(
                    0.0f to accent.copy(alpha = 0.28f),
                    0.38f to accent.copy(alpha = 0.11f),
                    0.72f to accent.copy(alpha = 0.025f),
                    1.0f to Color.Transparent,
                    center = Offset.Zero,
                    radius = auraRadiusPx,
                )
                val coreGlowRadiusPx = 22.dp.toPx()
                val coreGlowBrush = Brush.radialGradient(
                    0.0f to Color.White.copy(alpha = 0.34f),
                    0.42f to accent.copy(alpha = 0.28f),
                    1.0f to Color.Transparent,
                    center = Offset.Zero,
                    radius = coreGlowRadiusPx,
                )
                val jewelColor = lerp(accent, Color.White, 0.56f)
                val mistCoreTint = lerp(accent, Color.White, 0.32f)
                val lensBasePx = 11.5.dp.toPx()
                val lensMinPx = 9.0.dp.toPx()
                val rimStrokePx = 0.85.dp.toPx()
                val dotCorePx = 3.8.dp.toPx()

                onDrawBehind {
                    val w = size.width
                    val h = size.height
                    if (w <= 1f || h <= 1f) return@onDrawBehind
                    @Suppress("UNUSED_VARIABLE")
                    val tick = animTick
                    val activeStrength = auraStrength
                    val dragActive = dragLockedState.value || wheelLock
                    val f1 = finger1State.value
                    val f2 = finger2State.value
                    val pt = contactState.value
                    val nowMs = SystemClock.uptimeMillis()

                    // 1. Continuous feather-soft radial photonic bloom (matrix-scaled)
                    if (activeStrength > 0.02f) {
                        val s = activeStrength.coerceIn(0.08f, 1f)
                        if (f1 != null && f2 != null) {
                            drawScaledAura(f1, s * 0.85f, auraBrush, auraRadiusPx)
                            drawScaledAura(f2, s * 0.85f, auraBrush, auraRadiusPx)
                        } else {
                            drawScaledAura(Offset(auraX, auraY), s, auraBrush, auraRadiusPx)
                        }
                    }

                    // 2. Velvety soft mist wake (no harsh stick line)
                    if (f2 == null) {
                        val peakVel = ribbonBuffer.fillTaperedBezierPaths(nowMs, 180L, tailPath, headPath)
                        if (peakVel > 0.34f) {
                            val ribbonFade = (if (pressedState.value) 1f else activeStrength.coerceIn(0.18f, 1f)) *
                                ((peakVel - 0.30f) / 0.70f).coerceIn(0f, 1f)
                            if (!tailPath.isEmpty) {
                                drawPath(
                                    path = tailPath,
                                    color = accent.copy(alpha = 0.09f * ribbonFade),
                                    style = Stroke(width = 6.5.dp.toPx() * peakVel, cap = StrokeCap.Round),
                                )
                            }
                            if (!headPath.isEmpty) {
                                drawPath(
                                    path = headPath,
                                    color = accent.copy(alpha = 0.14f * ribbonFade),
                                    style = Stroke(width = 9.5.dp.toPx() * peakVel, cap = StrokeCap.Round),
                                )
                                drawPath(
                                    path = headPath,
                                    color = mistCoreTint.copy(alpha = 0.36f * ribbonFade),
                                    style = Stroke(width = 3.2.dp.toPx() * peakVel, cap = StrokeCap.Round),
                                )
                            }
                        }
                    }

                    // 3. Two-finger frosted capsule bridge (scroll / pinch)
                    if (f1 != null && f2 != null) {
                        val pinching = pinchActiveState.value
                        drawLine(
                            color = if (pinching) accent.copy(alpha = 0.18f) else baseInk.copy(alpha = 0.09f),
                            start = f1,
                            end = f2,
                            strokeWidth = 24.dp.toPx(),
                            cap = StrokeCap.Round,
                        )
                    }

                    // 4. Liquid-glass photonic fingertip lens(es) (zero target crosshairs)
                    val lensRadius = (lensBasePx - (lensBasePx - lensMinPx) * speedNorm) +
                        (1f - activeStrength) * 3.dp.toPx()
                    val lensAlpha = activeStrength.coerceIn(0f, 1f)

                    if (lensAlpha > 0.02f) {
                        if (f1 != null && f2 != null) {
                            drawGlassContactLens(f1.x, f1.y, lensBasePx, lensAlpha, false, accent, jewelColor, coreGlowBrush, coreGlowRadiusPx, dotCorePx, rimStrokePx)
                            drawGlassContactLens(f2.x, f2.y, lensBasePx, lensAlpha, false, accent, jewelColor, coreGlowBrush, coreGlowRadiusPx, dotCorePx, rimStrokePx)
                        } else {
                            val cx = pt?.x ?: auraX
                            val cy = pt?.y ?: auraY
                            drawGlassContactLens(cx, cy, lensRadius, lensAlpha, dragActive, accent, jewelColor, coreGlowBrush, coreGlowRadiusPx, dotCorePx, rimStrokePx)
                        }
                    }

                    // 5. Soft photonic tap pulse
                    val ripple = tapRippleState.value
                    if (ripple != null) {
                        val age = nowMs - ripple.atMs
                        if (age in 0L..220L) {
                            val t = (age / 220f).coerceIn(0f, 1f)
                            val ease = 1f - (1f - t) * (1f - t)
                            val scaleM = if (ripple.secondary) 1.25f else 1f
                            val ringColor = if (ripple.secondary) baseInk else accent
                            drawCircle(
                                color = ringColor.copy(alpha = 0.45f * (1f - ease)),
                                radius = (8.dp.toPx() + 26.dp.toPx() * ease) * scaleM,
                                center = ripple.pos,
                                style = Stroke(width = (2.0f - 1.2f * ease).dp.toPx()),
                            )
                            drawCircle(
                                color = ringColor.copy(alpha = 0.14f * (1f - ease)),
                                radius = (6.dp.toPx() + 20.dp.toPx() * ease) * scaleM,
                                center = ripple.pos,
                            )
                        }
                    }
                }
            },
    )
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawScaledAura(
    center: Offset,
    scaleFactor: Float,
    brush: Brush,
    radiusPx: Float,
) {
    translate(left = center.x, top = center.y) {
        scale(scaleX = scaleFactor, scaleY = scaleFactor, pivot = Offset.Zero) {
            drawCircle(brush = brush, radius = radiusPx, center = Offset.Zero)
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawGlassContactLens(
    cx: Float,
    cy: Float,
    lensRadius: Float,
    alpha: Float,
    dragLocked: Boolean,
    accent: Color,
    jewelColor: Color,
    coreGlowBrush: Brush,
    coreGlowRadiusPx: Float,
    dotCorePx: Float,
    rimStrokePx: Float,
) {
    val center = Offset(cx, cy)
    val glowScale = alpha.coerceIn(0.1f, 1f) * if (dragLocked) 1.25f else 1f
    translate(left = cx, top = cy) {
        scale(scaleX = glowScale, scaleY = glowScale, pivot = Offset.Zero) {
            drawCircle(brush = coreGlowBrush, radius = coreGlowRadiusPx, center = Offset.Zero)
        }
    }
    // Frosted translucent glass lens
    drawCircle(
        color = accent.copy(alpha = alpha * if (dragLocked) 0.24f else 0.15f),
        radius = lensRadius,
        center = center,
    )
    // Delicate full glass rim + top-left catchlight glint
    drawCircle(
        color = Color.White.copy(alpha = alpha * 0.24f),
        radius = lensRadius,
        center = center,
        style = Stroke(width = rimStrokePx),
    )
    val tl = Offset(cx - lensRadius, cy - lensRadius)
    val sz = Size(lensRadius * 2f, lensRadius * 2f)
    drawArc(
        color = Color.White.copy(alpha = alpha * 0.54f),
        startAngle = -142f,
        sweepAngle = 72f,
        useCenter = false,
        topLeft = tl,
        size = sz,
        style = Stroke(width = rimStrokePx * 1.25f, cap = StrokeCap.Round),
    )
    if (dragLocked) {
        drawCircle(
            color = accent.copy(alpha = 0.65f * alpha),
            radius = lensRadius + 4.5.dp.toPx(),
            center = center,
            style = Stroke(width = 1.2.dp.toPx()),
        )
    }
    // Warm diffused liquid-jewel center
    drawCircle(
        color = jewelColor.copy(alpha = 0.88f * alpha),
        radius = dotCorePx,
        center = center,
    )
}

private enum class TwoFingerMode {
    Undecided,
    Scrolling,
    Pinching,
}

private fun isEdgeOrPalm(
    position: Offset,
    size: IntSize,
    edgeMarginPx: Float,
    cornerWidthPx: Float,
    cornerHeightPx: Float,
    type: PointerType,
): Boolean {
    if (type == PointerType.Unknown) return true
    if (size.width <= 0 || size.height <= 0) return false
    if (position.x < edgeMarginPx || position.x > size.width - edgeMarginPx) return true
    val inBottomBand = position.y > size.height - cornerHeightPx
    val inCornerX = position.x < cornerWidthPx || position.x > size.width - cornerWidthPx
    return inBottomBand && inCornerX
}

@Composable
private fun SurfaceDock(
    dockConfig: DockConfig,
    foregroundFlow: StateFlow<AnoxClient.ForegroundApp?>,
    selected: Surface,
    haptics: Tactile,
    onSelect: (Surface) -> Unit,
    compact: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val foreground by foregroundFlow.collectAsState()
    val surfaces = remember(dockConfig, foreground?.exe) {
        dockConfig.visibleSurfaces(foreground?.exe)
    }
    val scrollable = surfaces.size > 5
    val dockScroll = rememberScrollState()
    Row(
        modifier = modifier
            .widthIn(max = 600.dp)
            .fillMaxWidth()
            .padding(horizontal = AnoxSpace.lg, vertical = if (compact) 4.dp else AnoxSpace.sm)
            .height(if (compact) 48.dp else (AnoxSize.DockHeight + 4.dp))
            .anoxSurface(
                fill = AnoxColor.Raised,
                borderColor = AnoxColor.Hairline,
                radius = if (compact) 24.dp else 28.dp,
                role = SurfaceRoleKind.Floating,
            )
            .padding(horizontal = 6.dp, vertical = if (compact) 3.dp else 5.dp)
            .then(if (scrollable) Modifier.horizontalScroll(dockScroll) else Modifier),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ProvideAnoxNested(true) {
        surfaces.forEach { item ->
            val active = item == selected
            val paperInvert = active && AnoxStyle.isPaper
            val bg by animateColorAsState(
                targetValue = when {
                    paperInvert -> AnoxColor.TextPrimary
                    active -> AnoxColor.Accent.copy(alpha = 0.20f)
                    else -> Color.Transparent
                },
                animationSpec = tween(AnoxMotion.StateChangeMs, easing = AnoxMotion.Pulse),
                label = "dock-bg-${item.id}",
            )
            val tint by animateColorAsState(
                targetValue = when {
                    paperInvert -> AnoxColor.Base
                    active -> AnoxColor.Accent
                    else -> AnoxColor.TextSecondary
                },
                animationSpec = tween(AnoxMotion.StateChangeMs, easing = AnoxMotion.Pulse),
                label = "dock-tint-${item.id}",
            )
            val iconScale by animateFloatAsState(
                targetValue = if (active) 1.06f else 1f,
                animationSpec = tween(AnoxMotion.StateChangeMs, easing = AnoxMotion.Pulse),
                label = "dock-scale-${item.id}",
            )
            val borderRim = if (active && !paperInvert) AnoxColor.Accent.copy(alpha = 0.36f) else Color.Transparent
            Box(
                modifier = Modifier
                    .then(
                        if (scrollable) Modifier.widthIn(min = 58.dp) else Modifier.weight(1f),
                    )
                    .fillMaxHeight()
                    .background(bg, RoundedCornerShape(22.dp))
                    .border(0.75.dp, borderRim, RoundedCornerShape(22.dp))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) {
                        if (!active) {
                            haptics.key()
                            onSelect(item)
                        }
                    }
                    .padding(horizontal = AnoxSpace.sm),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.graphicsLayer {
                        scaleX = iconScale
                        scaleY = iconScale
                    },
                ) {
                    SurfaceDockIcon(surface = item, tint = tint)
                    Text(
                        text = surfaceShortName(item),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                        color = tint,
                        maxLines = 1,
                    )
                }
                if (active && !paperInvert) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 2.dp)
                            .width(14.dp)
                            .height(2.dp)
                            .clip(CircleShape)
                            .background(AnoxColor.Accent),
                    )
                }
            }
        }
        }
    }
}

private fun surfaceShortName(surface: Surface): String = when (surface) {
    Surface.Pad -> "Pad"
    Surface.Keys -> "Keys"
    Surface.Gamepad -> "Game"
    Surface.Screen -> "Screen"
    Surface.Media -> "Media"
    Surface.Web -> "Web"
    Surface.Apps -> "Apps"
    Surface.Clip -> "Clip"
    Surface.Deck -> "Deck"
    Surface.System -> "System"
}

@Composable
private fun SurfaceDockIcon(surface: Surface, tint: Color) {
    when (surface) {
        Surface.Pad -> TouchpadSurfaceIcon(tint = tint, size = 15.dp)
        Surface.Keys -> KeysSurfaceIcon(tint = tint, size = 15.dp)
        Surface.Gamepad -> GamepadSurfaceIcon(tint = tint, size = 15.dp)
        Surface.Screen -> ScreenSurfaceIcon(tint = tint, size = 15.dp)
        Surface.Media -> MediaSurfaceIcon(tint = tint, size = 15.dp)
        Surface.Web -> WebSurfaceIcon(tint = tint, size = 15.dp)
        Surface.Apps -> AppsSurfaceIcon(tint = tint, size = 15.dp)
        Surface.Clip -> ClipSurfaceIcon(tint = tint, size = 15.dp)
        Surface.Deck -> DeckSurfaceIcon(tint = tint, size = 15.dp)
        Surface.System -> PcSurfaceIcon(tint = tint, size = 15.dp)
    }
}

@Composable
private fun OneHandScrollRail(
    connected: Boolean,
    scrollEngine: ScrollEngine,
    tactile: Tactile,
    modifier: Modifier = Modifier,
) {
    val currentConnected by rememberUpdatedState(connected)
    var active by remember { mutableStateOf(false) }
    Box(
        modifier = modifier
            .width(24.dp)
            .fillMaxHeight(0.55f)
            .clip(CircleShape)
            .background(AnoxColor.Overlay.copy(alpha = if (active) 0.72f else 0.42f))
            .border(
                width = AnoxSize.Hairline,
                color = if (active) AnoxColor.Accent else AnoxColor.Hairline,
                shape = CircleShape,
            )
            .pointerInput(scrollEngine, tactile) {
                awaitPointerEventScope {
                    var lastY: Float? = null
                    var lastAt = 0L
                    var velocity = 0f
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        val downChange = event.changes.firstOrNull { it.pressed }
                        if (downChange == null) {
                            if (active && currentConnected) {
                                scrollEngine.startFling(velocity)
                            }
                            active = false
                            lastY = null
                            velocity = 0f
                        } else {
                            downChange.consume()
                            val y = downChange.position.y
                            if (!active) {
                                active = true
                                scrollEngine.stop()
                                tactile.contact()
                                lastY = y
                                lastAt = SystemClock.uptimeMillis()
                                velocity = 0f
                            } else {
                                val prevY = lastY
                                if (prevY != null && currentConnected) {
                                    scrollEngine.drag(prevY, y)
                                    val now = SystemClock.uptimeMillis()
                                    val elapsed = (now - lastAt).coerceAtLeast(1L)
                                    val instant = (y - prevY) * 1000f / elapsed
                                    velocity = if (velocity == 0f) {
                                        instant
                                    } else {
                                        velocity * 0.65f + instant * 0.35f
                                    }
                                    lastAt = now
                                }
                                lastY = y
                            }
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .width(2.dp)
                .height(28.dp)
                .clip(CircleShape)
                .background(if (active) AnoxColor.Accent else AnoxColor.TextTertiary),
        )
    }
}

@Composable
private fun StatusDotIndicator(
    connected: Boolean,
    connecting: Boolean,
    echoSeqFlow: StateFlow<Long>,
) {
    val echoSeq by echoSeqFlow.collectAsState()
    var echoFlash by remember { mutableStateOf(false) }
    LaunchedEffect(echoSeq) {
        if (echoSeq > 0L) {
            echoFlash = true
            delay(AnoxMotion.StateChangeMs.toLong())
            echoFlash = false
        }
    }
    val pulse = if (connecting && !AnoxMotion.reducedMotion) {
        val transition = rememberInfiniteTransition(label = "status-pulse")
        transition.animateFloat(
            initialValue = 0.35f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(550), RepeatMode.Reverse),
            label = "dot-alpha",
        ).value
    } else {
        1f
    }

    Box(
        modifier = Modifier
            .size(AnoxSize.StatusDot)
            .graphicsLayer { alpha = pulse }
            .background(
                color = when {
                    echoFlash -> AnoxColor.Accent
                    connected -> AnoxColor.Success
                    connecting -> AnoxColor.Accent
                    else -> AnoxColor.TextTertiary
                },
                shape = CircleShape,
            ),
    )
}

internal enum class ConnectionTransport(val label: String) {
    Offline("Offline"),
    Bluetooth("Bluetooth"),
    Tailscale("Tailscale"),
    WiFi("Wi-Fi"),
    Lan("LAN"),
}

internal fun detectTransport(context: Context, host: String?): ConnectionTransport {
    if (host.isNullOrBlank()) return ConnectionTransport.Offline
    val trimmed = host.trim()
    if (trimmed.startsWith("bt://", ignoreCase = true)) return ConnectionTransport.Bluetooth

    val cleanHost = trimmed.substringBefore(':').lowercase(Locale.US)
    if (cleanHost.endsWith(".ts.net") || cleanHost.startsWith("fd7a:115c:a1e0:")) {
        return ConnectionTransport.Tailscale
    }
    val parts = cleanHost.split('.')
    val isTailscaleIp = parts.size == 4 &&
        parts[0].toIntOrNull() == 100 &&
        (parts[1].toIntOrNull() in 64..127)
    if (isTailscaleIp) return ConnectionTransport.Tailscale

    val isPrivateLanIp = cleanHost == "localhost" || cleanHost.endsWith(".local") || (
        parts.size == 4 && run {
            val a = parts[0].toIntOrNull() ?: return@run false
            val b = parts[1].toIntOrNull() ?: return@run false
            a == 10 || (a == 192 && b == 168) || (a == 172 && b in 16..31)
        }
    )

    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    val caps = cm?.activeNetwork?.let { cm.getNetworkCapabilities(it) }
    if (caps != null) {
        if (!isPrivateLanIp && caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
            return ConnectionTransport.Tailscale
        }
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) return ConnectionTransport.Lan
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return ConnectionTransport.WiFi
    }
    return if (isPrivateLanIp) ConnectionTransport.Lan else ConnectionTransport.WiFi
}

@Composable
private fun StatusRow(
    connected: Boolean,
    connecting: Boolean,
    transport: ConnectionTransport,
    echoSeqFlow: StateFlow<Long>,
    latencyFlow: StateFlow<Float?>,
    monitors: Int,
    haptics: Tactile,
    onClick: () -> Unit,
    onOpenDisplays: () -> Unit,
    isLandscape: Boolean = false,
    onToggleRotate: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    // Symmetrical KitHeaderCapsule matching bottom SurfaceDock's side margins, glass material, and width cap
    Row(
        modifier = modifier
            .widthIn(max = 600.dp)
            .fillMaxWidth()
            .padding(horizontal = AnoxSpace.lg, vertical = if (isLandscape) 4.dp else 6.dp)
            .height(if (isLandscape) 38.dp else 44.dp)
            .anoxSurface(
                fill = AnoxColor.Raised,
                borderColor = if (!connected) AnoxColor.Accent.copy(alpha = 0.6f) else AnoxColor.Hairline,
                radius = 999.dp,
                selected = !connected,
                role = SurfaceRoleKind.Floating,
            )
            .clip(CircleShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {
                haptics.key()
                onClick()
            }
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ProvideAnoxNested(true) {
            HeaderConnectionPill(
                connected = connected,
                connecting = connecting,
                transport = transport,
                echoSeqFlow = echoSeqFlow,
                latencyFlow = latencyFlow,
                modifier = Modifier.weight(1f),
            )
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(if (isLandscape) AnoxColor.Accent.copy(alpha = 0.14f) else Color.Transparent)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) {
                        haptics.key()
                        onToggleRotate()
                    }
                    .padding(horizontal = 9.dp),
                contentAlignment = Alignment.Center,
            ) {
                RotateScreenIcon(
                    tint = if (isLandscape) AnoxColor.Accent else AnoxColor.TextTertiary,
                    size = 14.dp,
                )
            }
            Spacer(Modifier.width(4.dp))
            if (connected && monitors > 1) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .background(AnoxColor.Overlay.copy(alpha = 0.72f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) {
                            haptics.key()
                            onOpenDisplays()
                        }
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "$monitors disp",
                        style = MaterialTheme.typography.labelMedium.merge(TabularNumbers),
                        color = AnoxColor.TextSecondary,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else {
                val badgeBg = if (connected) AnoxColor.Success.copy(alpha = 0.14f) else AnoxColor.Accent.copy(alpha = 0.14f)
                val badgeCol = if (connected) AnoxColor.Success else AnoxColor.Accent
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .background(badgeBg)
                        .padding(horizontal = 11.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (connected) "Ready" else "Pair",
                        style = MaterialTheme.typography.labelSmall,
                        color = badgeCol,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

@Composable
private fun HeaderConnectionPill(
    connected: Boolean,
    connecting: Boolean,
    transport: ConnectionTransport,
    echoSeqFlow: StateFlow<Long>,
    latencyFlow: StateFlow<Float?>,
    modifier: Modifier = Modifier,
) {
    val latencyMs = latencyFlow.collectAsState().value
    val label = when {
        !connected -> if (connecting) "Pairing" else "Pair host"
        else -> latencyMs?.let {
            String.format(Locale.US, "%s · %.0f ms", transport.label, it)
        } ?: transport.label
    }
    Row(
        modifier = modifier
            .fillMaxHeight()
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        StatusDotIndicator(
            connected = connected,
            connecting = connecting,
            echoSeqFlow = echoSeqFlow,
        )
        if (connected) {
            when (transport) {
                ConnectionTransport.Bluetooth -> BluetoothIcon(tint = AnoxColor.Accent, size = 13.dp)
                ConnectionTransport.Tailscale -> TailscaleIcon(tint = AnoxColor.Accent, size = 13.dp)
                ConnectionTransport.WiFi -> WifiIcon(tint = AnoxColor.Success, size = 13.dp)
                ConnectionTransport.Lan -> LanIcon(tint = AnoxColor.Success, size = 13.dp)
                ConnectionTransport.Offline -> Unit
            }
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.merge(TabularNumbers),
            color = if (!connected) AnoxColor.Accent else AnoxColor.TextPrimary,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private const val DOUBLE_TAP_DRAG_WINDOW_MS = 240L

/**
 * How far a finger may travel and still count as a tap. Below this it is a click; above it
 * the gesture was steering and must never click. Comfortably larger than finger jitter,
 * comfortably smaller than an intentional drag.
 */
private val TAP_SLOP = 8.dp

/**
 * The same idea for two fingers, where landing within a frame of each other always drags
 * the centroid a little. Still far below the travel of an intentional scroll.
 */
private val MULTI_TAP_SLOP = 18.dp

/**
 * Travel that turns a three- or four-finger contact from a tap into a direction. Wide
 * enough that three fingers landing unevenly do not register as a swipe.
 */
private val SWIPE_SLOP = 56.dp

/** Side bezel strip where resting palms and holding thumbs are ignored until lift. */
private val EDGE_REJECT_MARGIN = 14.dp

/** Bottom-corner palm rest zone ignored on initial contact. */
private val CORNER_REJECT_WIDTH = 32.dp
private val CORNER_REJECT_HEIGHT = 64.dp

/** Centroid travel that commits a two-finger contact to scrolling before a pinch forms. */
private val SCROLL_LOCK_SLOP = 10.dp

/** Inter-finger span change that commits a two-finger contact to pinch zoom. */
private val PINCH_THRESHOLD = 22.dp

/** Span delta in dp equivalent to one wheel notch of zoom. */
private val PINCH_DIVISOR = 56.dp

private const val ZOOM_TICK_MS = 55L
