package dev.anox.remote.ui.system

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.anox.remote.net.AnoxClient
import dev.anox.remote.ui.FeedbackConfig
import dev.anox.remote.ui.FeedbackSurface
import dev.anox.remote.ui.Tactile
import dev.anox.remote.ui.controls.AnoxButton
import dev.anox.remote.ui.controls.AnoxGroupDivider
import dev.anox.remote.ui.controls.AnoxPillChip
import dev.anox.remote.ui.controls.AnoxRowGroup
import dev.anox.remote.ui.controls.AnoxSectionCard
import dev.anox.remote.ui.controls.AnoxSwitch
import dev.anox.remote.ui.controls.LocalAnoxToast
import dev.anox.remote.ui.controls.SectionLabel
import dev.anox.remote.ui.icons.BackArrowIcon
import dev.anox.remote.ui.icons.ChevronRightIcon
import dev.anox.remote.ui.theme.AppearanceGroupTab
import dev.anox.remote.ui.theme.AnoxColor
import dev.anox.remote.ui.theme.AnoxMotion
import dev.anox.remote.ui.theme.AnoxRadius
import dev.anox.remote.ui.theme.AnoxSize
import dev.anox.remote.ui.theme.AnoxSpace
import dev.anox.remote.ui.theme.LocalAnoxContentPadding
import dev.anox.remote.ui.theme.SurfaceRoleKind
import dev.anox.remote.ui.theme.TabularNumbers
import dev.anox.remote.ui.theme.ThemeMode
import dev.anox.remote.ui.theme.anoxSurface
import dev.anox.remote.ui.theme.themeAppearanceItems
import dev.anox.remote.ui.touchpad.DockConfig
import dev.anox.remote.ui.touchpad.Surface
import kotlin.math.roundToInt

private enum class SystemPage {
    Hub,
    Appearance,
    Input,
    Dock,
    General,
}

/**
 * Host & settings hub: keeps the primary System surface focused on Displays, Power, and 4 clean
 * navigation categories (`Appearance`, `Touchpad & gyro`, `Dock & feedback`, `General`),
 * avoiding long scrolling walls and unnecessary divider lines.
 */
@Composable
fun SystemSurface(
    client: AnoxClient,
    monitors: List<AnoxClient.MonitorInfo>,
    appSettings: AppSettings,
    dockConfig: DockConfig,
    feedbackConfig: FeedbackConfig,
    gyroAvailable: Boolean,
    haptics: Tactile,
    onAppSettingsChange: (AppSettings) -> Unit,
    onDockConfigChange: (DockConfig) -> Unit,
    onFeedbackConfigChange: (FeedbackConfig) -> Unit,
    onRecalibrateGyro: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var page by remember { mutableStateOf(SystemPage.Hub) }
    var pendingPower by remember { mutableStateOf<String?>(null) }
    var powerNotice by remember { mutableStateOf<String?>(null) }
    val toast = LocalAnoxToast.current
    var showAllPacks by remember { mutableStateOf(false) }
    var showAllLooks by remember { mutableStateOf(false) }
    var activeAppearanceTab by remember { mutableStateOf(AppearanceGroupTab.Colours) }
    val clientState by client.state.collectAsState()

    val systemDark = isSystemInDarkTheme()
    val effectiveDark = when (appSettings.themeMode) {
        ThemeMode.Dark -> true
        ThemeMode.Light -> false
        ThemeMode.System -> systemDark
    }

    BackHandler(enabled = page != SystemPage.Hub) {
        haptics.key()
        page = SystemPage.Hub
    }

    fun triggerPower(action: String, destructive: Boolean) {
        if (destructive && appSettings.wifiOnlyPower && !isOnWifi(context)) {
            val msg = "Wi-Fi guard blocked $action"
            powerNotice = msg
            toast?.show(msg, isWarning = true)
            haptics.gesture()
            return
        }
        if (destructive && pendingPower != action) {
            pendingPower = action
            toast?.show("Tap again to confirm $action")
            haptics.key()
            return
        }
        pendingPower = null
        val msg = "Sent $action"
        powerNotice = msg
        toast?.show(msg)
        haptics.click()
        client.powerAction(action)
    }

    val chromePadding = LocalAnoxContentPadding.current
    AnimatedContent(
        targetState = page,
        modifier = modifier
            .fillMaxSize()
            .clipToBounds(),
        transitionSpec = {
            val ms = AnoxMotion.PageMs
            if (ms <= 0) {
                fadeIn(tween(0)) togetherWith fadeOut(tween(0))
            } else if (targetState == SystemPage.Hub) {
                (slideInHorizontally(tween(ms)) { -it / 5 } + fadeIn(tween(ms)))
                    .togetherWith(slideOutHorizontally(tween(ms)) { it / 5 } + fadeOut(tween(ms / 2)))
            } else {
                (slideInHorizontally(tween(ms)) { it / 5 } + fadeIn(tween(ms)))
                    .togetherWith(slideOutHorizontally(tween(ms)) { -it / 5 } + fadeOut(tween(ms / 2)))
            }
        },
        label = "system-subpage",
    ) { activePage ->
        when (activePage) {
            SystemPage.Hub -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = AnoxSpace.lg,
                    end = AnoxSpace.lg,
                    top = chromePadding.calculateTopPadding() + AnoxSpace.sm,
                    bottom = chromePadding.calculateBottomPadding() + AnoxSpace.md,
                ),
                verticalArrangement = Arrangement.spacedBy(AnoxSpace.section),
            ) {
                val activeSession = when (val s = clientState) {
                    is AnoxClient.State.Paired -> s.hostName to s.host
                    is AnoxClient.State.Reconnecting -> s.hostName to "Reconnecting (attempt ${s.attempt})"
                    else -> null
                }
                if (activeSession != null) {
                    item(key = "hub_session") {
                        Column(verticalArrangement = Arrangement.spacedBy(AnoxSpace.sm)) {
                            SectionLabel("Connection")
                            AnoxSectionCard {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(AnoxSpace.sm),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(AnoxSize.StatusDot)
                                            .background(AnoxColor.Success, CircleShape),
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = activeSession.first,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = AnoxColor.TextPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = activeSession.second,
                                            style = MaterialTheme.typography.labelSmall.merge(TabularNumbers),
                                            color = AnoxColor.TextSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(AnoxColor.Danger.copy(alpha = 0.14f))
                                            .clickable(
                                                interactionSource = remember { MutableInteractionSource() },
                                                indication = null,
                                            ) {
                                                haptics.key()
                                                client.disconnect()
                                                toast?.show("Disconnected from host")
                                            }
                                            .padding(horizontal = 12.dp, vertical = 6.dp),
                                    ) {
                                        Text(
                                            text = "DISCONNECT",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = AnoxColor.Danger,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                item(key = "hub_displays") {
                    Column(verticalArrangement = Arrangement.spacedBy(AnoxSpace.sm)) {
                        SectionLabel(
                            text = "Displays",
                            trailing = if (monitors.isEmpty()) "None" else "${monitors.size} active",
                            trailingColor = AnoxColor.TextTertiary,
                        )
                        AnoxSectionCard {
                            MonitorMap(
                                monitors = monitors,
                                haptics = haptics,
                                onJump = { m ->
                                    client.jumpCursor(m.x + m.width / 2, m.y + m.height / 2)
                                },
                            )
                        }
                    }
                }

                item(key = "hub_power") {
                    Column(verticalArrangement = Arrangement.spacedBy(AnoxSpace.sm)) {
                        SectionLabel(
                            text = "PC power",
                            trailing = powerNotice,
                            trailingColor = AnoxColor.TextSecondary,
                        )
                        AnoxSectionCard {
                            Row(horizontalArrangement = Arrangement.spacedBy(AnoxSpace.xs)) {
                                PowerPill("Lock", false, false, Modifier.weight(1f), haptics) {
                                    triggerPower("lock", destructive = false)
                                }
                                PowerPill("Sleep", false, false, Modifier.weight(1f), haptics) {
                                    triggerPower("sleep", destructive = false)
                                }
                                PowerPill(
                                    label = if (pendingPower == "log_off") "Confirm" else "Log off",
                                    armed = pendingPower == "log_off",
                                    danger = true,
                                    modifier = Modifier.weight(1f),
                                    haptics = haptics,
                                ) {
                                    triggerPower("log_off", destructive = true)
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(AnoxSpace.xs)) {
                                PowerPill(
                                    label = if (pendingPower == "restart") "Confirm restart" else "Restart",
                                    armed = pendingPower == "restart",
                                    danger = true,
                                    modifier = Modifier.weight(1f),
                                    haptics = haptics,
                                ) {
                                    triggerPower("restart", destructive = true)
                                }
                                PowerPill(
                                    label = if (pendingPower == "shutdown") "Confirm shutdown" else "Shutdown",
                                    armed = pendingPower == "shutdown",
                                    danger = true,
                                    modifier = Modifier.weight(1f),
                                    haptics = haptics,
                                ) {
                                    triggerPower("shutdown", destructive = true)
                                }
                            }
                        }
                    }
                }

                item(key = "hub_settings") {
                    val activeTabCount = dockConfig.order.size - dockConfig.hidden.size
                    Column(verticalArrangement = Arrangement.spacedBy(AnoxSpace.sm)) {
                        SectionLabel("Settings")
                        AnoxRowGroup {
                            CategoryNavRow(
                                title = "Appearance",
                                value = "${appSettings.themePack.label} · ${appSettings.surfaceStyle.label}",
                                haptics = haptics,
                            ) { page = SystemPage.Appearance }
                            AnoxGroupDivider(insetStart = AnoxSpace.lg)
                            CategoryNavRow(
                                title = "Touchpad & gyro",
                                value = buildString {
                                    append(if (appSettings.edgeWrap) "Edge wrap" else "Standard")
                                    if (gyroAvailable) {
                                        append(if (appSettings.gyroEnabled) " · Gyro on" else " · Gyro off")
                                    }
                                },
                                haptics = haptics,
                            ) { page = SystemPage.Input }
                            AnoxGroupDivider(insetStart = AnoxSpace.lg)
                            CategoryNavRow(
                                title = "Dock & feedback",
                                value = "$activeTabCount tabs · ${if (feedbackConfig.clickSound) "Clicks on" else "Silent"}",
                                haptics = haptics,
                            ) { page = SystemPage.Dock }
                            AnoxGroupDivider(insetStart = AnoxSpace.lg)
                            CategoryNavRow(
                                title = "General & diagnostics",
                                value = "Protocol v${AnoxClient.PROTOCOL_VERSION}",
                                haptics = haptics,
                            ) { page = SystemPage.General }
                        }
                    }
                }
            }

            SystemPage.Appearance -> Column(modifier = Modifier.fillMaxSize()) {
                SubPageTopBar(
                    title = "Appearance",
                    haptics = haptics,
                    onBack = { page = SystemPage.Hub },
                )
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = AnoxSpace.lg,
                        end = AnoxSpace.lg,
                        top = AnoxSpace.sm,
                        bottom = chromePadding.calculateBottomPadding() + AnoxSpace.md,
                    ),
                    verticalArrangement = Arrangement.spacedBy(AnoxSpace.md),
                ) {
                    themeAppearanceItems(
                        context = context,
                        effectiveDark = effectiveDark,
                        activeGroup = activeAppearanceTab,
                        onSelectGroup = { activeAppearanceTab = it },
                        showAllPacks = showAllPacks,
                        onToggleShowAllPacks = { showAllPacks = !showAllPacks },
                        showAllLooks = showAllLooks,
                        onToggleShowAllLooks = { showAllLooks = !showAllLooks },
                        themeMode = appSettings.themeMode,
                        themePack = appSettings.themePack,
                        themeAccent = appSettings.themeAccent,
                        oledBlack = appSettings.oledBlack,
                        surfaceStyle = appSettings.surfaceStyle,
                        glassLook = appSettings.glassLook,
                        cornerStyle = appSettings.cornerStyle,
                        density = appSettings.density,
                        liveBackground = appSettings.liveBackground,
                        liveStyle = appSettings.liveStyle,
                        liveIntensity = appSettings.liveIntensity,
                        textSize = appSettings.textSize,
                        motionLevel = appSettings.motionLevel,
                        haptics = haptics,
                        onThemeModeChange = { mode ->
                            onAppSettingsChange(
                                appSettings.copy(
                                    themeMode = mode,
                                    oledBlack = if (mode == ThemeMode.Light) false else appSettings.oledBlack,
                                ),
                            )
                        },
                        onThemePackChange = { onAppSettingsChange(appSettings.copy(themePack = it)) },
                        onThemeAccentChange = { onAppSettingsChange(appSettings.copy(themeAccent = it)) },
                        onOledBlackChange = { oled ->
                            onAppSettingsChange(
                                appSettings.copy(
                                    oledBlack = oled,
                                    themeMode = if (oled) ThemeMode.Dark else appSettings.themeMode,
                                ),
                            )
                        },
                        onSurfaceStyleChange = { onAppSettingsChange(appSettings.copy(surfaceStyle = it)) },
                        onGlassLookChange = { onAppSettingsChange(appSettings.copy(glassLook = it)) },
                        onCornerStyleChange = { onAppSettingsChange(appSettings.copy(cornerStyle = it)) },
                        onDensityChange = { onAppSettingsChange(appSettings.copy(density = it)) },
                        onLiveBackgroundChange = { onAppSettingsChange(appSettings.copy(liveBackground = it)) },
                        onLiveStyleChange = { onAppSettingsChange(appSettings.copy(liveStyle = it)) },
                        onLiveIntensityChange = { onAppSettingsChange(appSettings.copy(liveIntensity = it)) },
                        onTextSizeChange = { onAppSettingsChange(appSettings.copy(textSize = it)) },
                        onMotionLevelChange = { level ->
                            onAppSettingsChange(
                                appSettings.copy(
                                    motionLevel = level,
                                    reducedMotion = level == dev.anox.remote.ui.theme.MotionLevel.Off,
                                ),
                            )
                        },
                    )
                }
            }

            SystemPage.Input -> Column(modifier = Modifier.fillMaxSize()) {
                SubPageTopBar(
                    title = "Touchpad & gyro",
                    haptics = haptics,
                    onBack = { page = SystemPage.Hub },
                )
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = AnoxSpace.lg,
                        end = AnoxSpace.lg,
                        top = AnoxSpace.sm,
                        bottom = chromePadding.calculateBottomPadding() + AnoxSpace.md,
                    ),
                    verticalArrangement = Arrangement.spacedBy(AnoxSpace.md),
                ) {
                    item(key = "input_cursor") {
                        AnoxSectionCard {
                            SettingSwitchRow(
                                title = "Edge wrap",
                                subtitle = "Wrap cursor across opposite desktop boundaries.",
                                checked = appSettings.edgeWrap,
                                haptics = haptics,
                                onCheckedChange = {
                                    onAppSettingsChange(appSettings.copy(edgeWrap = it))
                                    client.setEdgeWrap(it)
                                },
                            )
                        }
                    }

                    if (gyroAvailable) {
                        item(key = "input_gyro") {
                            Column(verticalArrangement = Arrangement.spacedBy(AnoxSpace.sm)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    SectionLabel("Air mouse")
                                    Spacer(modifier = Modifier.weight(1f))
                                    AnoxPillChip(
                                        label = "Calibrate",
                                        active = false,
                                        haptics = haptics,
                                        onClick = {
                                            haptics.gesture()
                                            onRecalibrateGyro()
                                        },
                                    )
                                }
                                AnoxSectionCard {
                                    SettingSwitchRow(
                                        title = "Gyro steering",
                                        subtitle = "Move cursor by tilting phone with deadzone filtering.",
                                        checked = appSettings.gyroEnabled,
                                        haptics = haptics,
                                        onCheckedChange = {
                                            if (it) haptics.contact()
                                            onAppSettingsChange(appSettings.copy(gyroEnabled = it))
                                        },
                                    )
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(AnoxSpace.sm),
                                    ) {
                                        Text(
                                            text = "Gyro gain",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = AnoxColor.TextPrimary,
                                            modifier = Modifier.weight(1f),
                                        )
                                        StepButton("−", appSettings.gyroSensitivity > 0.5f, haptics) {
                                            onAppSettingsChange(
                                                appSettings.copy(
                                                    gyroSensitivity = (appSettings.gyroSensitivity - 0.2f).coerceIn(0.4f, 2.4f),
                                                ),
                                            )
                                        }
                                        Text(
                                            text = "${(appSettings.gyroSensitivity * 100f).roundToInt()}%",
                                            style = MaterialTheme.typography.labelSmall.merge(TabularNumbers),
                                            color = AnoxColor.TextSecondary,
                                        )
                                        StepButton("+", appSettings.gyroSensitivity < 2.3f, haptics) {
                                            onAppSettingsChange(
                                                appSettings.copy(
                                                    gyroSensitivity = (appSettings.gyroSensitivity + 0.2f).coerceIn(0.4f, 2.4f),
                                                ),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            SystemPage.Dock -> Column(modifier = Modifier.fillMaxSize()) {
                SubPageTopBar(
                    title = "Dock & feedback",
                    haptics = haptics,
                    onBack = { page = SystemPage.Hub },
                )
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = AnoxSpace.lg,
                        end = AnoxSpace.lg,
                        top = AnoxSpace.sm,
                        bottom = chromePadding.calculateBottomPadding() + AnoxSpace.md,
                    ),
                    verticalArrangement = Arrangement.spacedBy(AnoxSpace.md),
                ) {
                    item(key = "dock_options") {
                        AnoxSectionCard {
                            SettingSwitchRow(
                                title = "Auto-order by PC app",
                                subtitle = "Keep Web, Media, or Deck next to Pad for the active app.",
                                checked = dockConfig.autoOrder,
                                haptics = haptics,
                                onCheckedChange = { onDockConfigChange(dockConfig.copy(autoOrder = it)) },
                            )
                            SettingSwitchRow(
                                title = "Left-handed dock",
                                subtitle = "Mirror dock order for left-thumb reach.",
                                checked = dockConfig.leftHanded,
                                haptics = haptics,
                                onCheckedChange = { onDockConfigChange(dockConfig.copy(leftHanded = it)) },
                            )
                            SettingSwitchRow(
                                title = "Click sound",
                                subtitle = "Play subtle system click on taps and keys.",
                                checked = feedbackConfig.clickSound,
                                haptics = haptics,
                                onCheckedChange = {
                                    onFeedbackConfigChange(feedbackConfig.copy(clickSound = it))
                                },
                            )
                            SettingSwitchRow(
                                title = "Low-battery haptic guard",
                                subtitle = "Silence haptics below 15% battery when unplugged.",
                                checked = feedbackConfig.lowBatteryGuard,
                                haptics = haptics,
                                onCheckedChange = {
                                    onFeedbackConfigChange(feedbackConfig.copy(lowBatteryGuard = it))
                                },
                            )
                        }
                    }

                    item(key = "dock_order_card") {
                        Column(verticalArrangement = Arrangement.spacedBy(AnoxSpace.sm)) {
                            SectionLabel("Dock tabs")
                            AnoxRowGroup {
                                dockConfig.order.forEachIndexed { idx, s ->
                                    if (idx > 0) {
                                        AnoxGroupDivider(insetStart = AnoxSpace.lg)
                                    }
                                    val hidden = s in dockConfig.hidden
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = AnoxSize.RowHeightOne)
                                            .padding(horizontal = AnoxSpace.lg, vertical = AnoxSpace.xs),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(AnoxSpace.xs),
                                    ) {
                                        Text(
                                            text = s.label,
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = if (hidden) AnoxColor.TextTertiary else AnoxColor.TextPrimary,
                                            modifier = Modifier.weight(1f),
                                        )
                                        StepButton("↑", idx > 0, haptics) {
                                            onDockConfigChange(dockConfig.move(s, -1))
                                        }
                                        StepButton("↓", idx < dockConfig.order.lastIndex, haptics) {
                                            onDockConfigChange(dockConfig.move(s, 1))
                                        }
                                        if (s != Surface.Pad) {
                                            FilterChip(if (hidden) "Hidden" else "Shown", !hidden, haptics) {
                                                onDockConfigChange(dockConfig.toggleHidden(s))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    item(key = "dock_feedback_card") {
                        Column(verticalArrangement = Arrangement.spacedBy(AnoxSpace.sm)) {
                            SectionLabel("Per-surface feedback")
                            AnoxRowGroup {
                                FeedbackSurface.entries.forEachIndexed { idx, s ->
                                    if (idx > 0) {
                                        AnoxGroupDivider(insetStart = AnoxSpace.lg)
                                    }
                                    val fb = feedbackConfig.forSurface(s)
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = AnoxSize.RowHeightOne)
                                            .padding(horizontal = AnoxSpace.lg, vertical = AnoxSpace.xs),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(AnoxSpace.sm),
                                    ) {
                                        Text(
                                            text = s.label,
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = AnoxColor.TextPrimary,
                                            modifier = Modifier.weight(1f),
                                        )
                                        FilterChip("Haptic", fb.haptic, haptics) {
                                            onFeedbackConfigChange(
                                                feedbackConfig.withSurface(s, fb.copy(haptic = !fb.haptic)),
                                            )
                                        }
                                        FilterChip("Echo", fb.visual, haptics) {
                                            onFeedbackConfigChange(
                                                feedbackConfig.withSurface(s, fb.copy(visual = !fb.visual)),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            SystemPage.General -> Column(modifier = Modifier.fillMaxSize()) {
                SubPageTopBar(
                    title = "General & diagnostics",
                    haptics = haptics,
                    onBack = { page = SystemPage.Hub },
                )
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = AnoxSpace.lg,
                        end = AnoxSpace.lg,
                        top = AnoxSpace.sm,
                        bottom = chromePadding.calculateBottomPadding() + AnoxSpace.md,
                    ),
                    verticalArrangement = Arrangement.spacedBy(AnoxSpace.md),
                ) {
                    item(key = "gen_behavior") {
                        AnoxSectionCard {
                            SettingSwitchRow(
                                title = "Auto-connect on launch",
                                subtitle = "Reconnect automatically to the last trusted PC on open.",
                                checked = appSettings.autoConnectOnLaunch,
                                haptics = haptics,
                                onCheckedChange = { onAppSettingsChange(appSettings.copy(autoConnectOnLaunch = it)) },
                            )
                            SettingSwitchRow(
                                title = "Auto-reconnect",
                                subtitle = "Resume trusted session with exponential backoff.",
                                checked = appSettings.autoReconnect,
                                haptics = haptics,
                                onCheckedChange = { onAppSettingsChange(appSettings.copy(autoReconnect = it)) },
                            )
                            SettingSwitchRow(
                                title = "Wi-Fi only power guard",
                                subtitle = "Require local Wi-Fi before restart, shutdown, or log off.",
                                checked = appSettings.wifiOnlyPower,
                                haptics = haptics,
                                onCheckedChange = { onAppSettingsChange(appSettings.copy(wifiOnlyPower = it)) },
                            )
                            SettingSwitchRow(
                                title = "Hardware volume keys",
                                subtitle = "Phone volume rocker controls PC master volume while paired.",
                                checked = appSettings.hardwareVolumeButtons,
                                haptics = haptics,
                                onCheckedChange = { onAppSettingsChange(appSettings.copy(hardwareVolumeButtons = it)) },
                            )
                            SettingSwitchRow(
                                title = "Keep screen awake",
                                subtitle = "Prevent screen sleep while Anox is open.",
                                checked = appSettings.keepScreenOn,
                                haptics = haptics,
                                onCheckedChange = { onAppSettingsChange(appSettings.copy(keepScreenOn = it)) },
                            )
                            SettingSwitchRow(
                                title = "Lock portrait",
                                subtitle = "Keep portrait ergonomics; turn off for landscape layout.",
                                checked = appSettings.lockPortrait,
                                haptics = haptics,
                                onCheckedChange = { onAppSettingsChange(appSettings.copy(lockPortrait = it)) },
                            )
                            SettingSwitchRow(
                                title = "Real PC app icons",
                                subtitle = "Show Windows app icons in Apps tab; turn off for monogram badges.",
                                checked = appSettings.appIconStyle == AppIconStyle.RealIcons,
                                haptics = haptics,
                                onCheckedChange = { enabled ->
                                    onAppSettingsChange(
                                        appSettings.copy(
                                            appIconStyle = if (enabled) AppIconStyle.RealIcons else AppIconStyle.Monograms,
                                        ),
                                    )
                                },
                            )
                        }
                    }

                    item(key = "gen_diag") {
                        Column(verticalArrangement = Arrangement.spacedBy(AnoxSpace.sm)) {
                            SectionLabel("Diagnostics")
                            AnoxSectionCard {
                                Text(
                                    text = "Ports: 47632/tcp (control, ECDH) · 47633/udp (AES-256-GCM input) · mDNS _anox._udp · BT RFCOMM",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AnoxColor.TextSecondary,
                                )
                                Text(
                                    text = "Elevated windows: Windows UIPI blocks SendInput into Admin windows unless anox-host.exe is started elevated.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AnoxColor.TextSecondary,
                                )
                                Text(
                                    text = "Gestures: 1-finger move/tap/long-press · 2-finger scroll/pinch/tap · 3-finger Task View/Desktop/Search · 4-finger Action Center.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AnoxColor.TextSecondary,
                                )
                                Text(
                                    text = "App v0.1.0 · Protocol v${AnoxClient.PROTOCOL_VERSION} · ${client.packetCounts}",
                                    style = MaterialTheme.typography.labelSmall.merge(TabularNumbers),
                                    color = AnoxColor.TextTertiary,
                                )
                                AnoxButton(
                                    label = "Replay welcome setup",
                                    onClick = { onAppSettingsChange(appSettings.copy(onboardingDone = false)) },
                                    haptics = haptics,
                                    primary = false,
                                    modifier = Modifier.fillMaxWidth(),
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
private fun SubPageTopBar(
    title: String,
    haptics: Tactile,
    onBack: () -> Unit,
) {
    val chromePadding = LocalAnoxContentPadding.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = AnoxSpace.lg,
                end = AnoxSpace.lg,
                top = chromePadding.calculateTopPadding() + AnoxSpace.xs,
                bottom = AnoxSpace.xs,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AnoxSpace.sm),
    ) {
        AnoxPillChip(
            label = "Back",
            active = false,
            haptics = haptics,
            leadingIcon = { tint -> BackArrowIcon(tint = tint) },
            onClick = onBack,
        )
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = AnoxColor.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun CategoryNavRow(
    title: String,
    value: String,
    haptics: Tactile,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = AnoxSize.RowHeightOne)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {
                haptics.key()
                onClick()
            }
            .padding(horizontal = AnoxSpace.lg, vertical = AnoxSpace.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AnoxSpace.sm),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            color = AnoxColor.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            color = AnoxColor.TextTertiary,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 160.dp),
        )
        ChevronRightIcon(tint = AnoxColor.TextTertiary)
    }
}

@Composable
private fun MonitorMap(
    monitors: List<AnoxClient.MonitorInfo>,
    haptics: Tactile,
    onJump: (AnoxClient.MonitorInfo) -> Unit,
) {
    if (monitors.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(76.dp)
                .anoxSurface(
                    fill = AnoxColor.Overlay,
                    borderColor = AnoxColor.Hairline,
                    radius = AnoxRadius.sm,
                    role = SurfaceRoleKind.Field,
                    allowShadow = false,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "Pair with a PC to map displays",
                style = MaterialTheme.typography.labelMedium,
                color = AnoxColor.TextTertiary,
            )
        }
        return
    }

    val minX = monitors.minOf { it.x }
    val minY = monitors.minOf { it.y }
    val maxX = monitors.maxOf { it.x + it.width }
    val maxY = monitors.maxOf { it.y + it.height }
    val totalW = (maxX - minX).coerceAtLeast(1)
    val totalH = (maxY - minY).coerceAtLeast(1)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(124.dp),
    ) {
        val density = LocalDensity.current
        val availW = with(density) { maxWidth.toPx() }
        val availH = with(density) { maxHeight.toPx() }
        val scale = minOf(availW / totalW, availH / totalH)
        val offsetX = (availW - totalW * scale) / 2f
        val offsetY = (availH - totalH * scale) / 2f

        monitors.forEachIndexed { idx, m ->
            val leftPx = (offsetX + (m.x - minX) * scale).roundToInt()
            val topPx = (offsetY + (m.y - minY) * scale).roundToInt()
            val wDp = with(density) { (m.width * scale).toDp() }
            val hDp = with(density) { (m.height * scale).toDp() }

            Box(
                modifier = Modifier
                    .offset { IntOffset(leftPx, topPx) }
                    .size(wDp, hDp)
                    .padding(3.dp)
                    .anoxSurface(
                        fill = if (m.primary) AnoxColor.Overlay else AnoxColor.Base,
                        borderColor = if (m.primary) AnoxColor.Accent else AnoxColor.Hairline,
                        radius = AnoxRadius.sm,
                        selected = m.primary,
                        role = SurfaceRoleKind.Control,
                        allowShadow = false,
                    )
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) {
                        haptics.gesture()
                        onJump(m)
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "${idx + 1}",
                    style = MaterialTheme.typography.labelMedium.merge(TabularNumbers),
                    color = if (m.primary) AnoxColor.Accent else AnoxColor.TextSecondary,
                )
            }
        }
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    haptics: Tactile,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = AnoxSize.RowHeightTwo),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AnoxSpace.md),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = AnoxColor.TextPrimary,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = AnoxColor.TextTertiary,
            )
        }
        AnoxSwitch(checked = checked, onCheckedChange = onCheckedChange, haptics = haptics)
    }
}

@Composable
private fun PowerPill(
    label: String,
    armed: Boolean,
    danger: Boolean,
    modifier: Modifier,
    haptics: Tactile,
    onClick: () -> Unit,
) {
    val bg = when {
        armed -> AnoxColor.Danger.copy(alpha = 0.2f)
        danger -> AnoxColor.Overlay
        else -> AnoxColor.Overlay
    }
    val border = if (armed) AnoxColor.Danger else AnoxColor.Hairline
    val fg = if (armed || danger) AnoxColor.Danger else AnoxColor.TextPrimary

    Box(
        modifier = modifier
            .height(AnoxSize.ButtonHeight)
            .anoxSurface(
                fill = bg,
                borderColor = border,
                radius = AnoxRadius.sm,
                selected = armed,
                role = SurfaceRoleKind.Control,
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            maxLines = 1,
        )
    }
}

@Composable
private fun StepButton(label: String, enabled: Boolean, haptics: Tactile, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .anoxSurface(
                fill = AnoxColor.Overlay,
                borderColor = AnoxColor.Hairline,
                radius = AnoxRadius.sm,
                role = SurfaceRoleKind.Control,
                allowShadow = false,
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = enabled,
            ) {
                haptics.key()
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (enabled) AnoxColor.TextPrimary else AnoxColor.TextTertiary,
        )
    }
}

@Composable
private fun FilterChip(label: String, active: Boolean, haptics: Tactile, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .anoxSurface(
                fill = if (active) AnoxColor.Accent.copy(alpha = 0.16f) else AnoxColor.Overlay,
                borderColor = if (active) AnoxColor.Accent else AnoxColor.Hairline,
                radius = 999.dp,
                selected = active,
                role = SurfaceRoleKind.Control,
                allowShadow = false,
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {
                haptics.key()
                onClick()
            }
            .padding(horizontal = AnoxSpace.sm),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (active) AnoxColor.Accent else AnoxColor.TextTertiary,
        )
    }
}

private fun isOnWifi(context: Context): Boolean {
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        ?: return false
    val network = cm.activeNetwork ?: return false
    val caps = cm.getNetworkCapabilities(network) ?: return false
    return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
        caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
}
