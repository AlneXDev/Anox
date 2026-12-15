package dev.anox.remote.ui.apps

import android.graphics.BitmapFactory
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.anox.remote.net.AnoxClient
import dev.anox.remote.net.AnoxCrypto
import dev.anox.remote.ui.Tactile
import dev.anox.remote.ui.controls.AnoxGroupedLazySlice
import dev.anox.remote.ui.controls.AnoxInputField
import dev.anox.remote.ui.controls.AnoxPillChip
import dev.anox.remote.ui.controls.SectionLabel
import dev.anox.remote.ui.media.AnoxVolumeTrack
import dev.anox.remote.ui.system.AppIconStyle
import dev.anox.remote.ui.theme.AnoxColor
import dev.anox.remote.ui.theme.AnoxMotion
import dev.anox.remote.ui.theme.AnoxRadius
import dev.anox.remote.ui.theme.AnoxSize
import dev.anox.remote.ui.theme.AnoxSpace
import dev.anox.remote.ui.theme.LocalAnoxContentPadding
import dev.anox.remote.ui.theme.SurfaceRoleKind
import dev.anox.remote.ui.theme.TabularNumbers
import dev.anox.remote.ui.theme.anoxSurface
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Local Windows app switcher and launcher showing real extracted Windows app icons,
 * clean friendly application names, active window titles, and quick focus/close/volume controls.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AppsSurface(
    client: AnoxClient,
    haptics: Tactile,
    iconStyle: AppIconStyle = AppIconStyle.RealIcons,
    modifier: Modifier = Modifier,
) {
    val apps by client.apps.collectAsState()
    val audio by client.audioSessions.collectAsState()
    val state by client.state.collectAsState()
    val connected = state is AnoxClient.State.Paired

    var runningOnly by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var expandedKey by remember { mutableStateOf<String?>(null) }
    var activeExpanded by remember { mutableStateOf(true) }
    var backgroundExpanded by remember { mutableStateOf(true) }
    var installedExpanded by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun refreshAppsSoon(doubleCheck: Boolean = false) {
        scope.launch {
            delay(240)
            client.requestApps()
            if (doubleCheck) {
                delay(420)
                client.requestApps()
            }
        }
    }

    LaunchedEffect(connected) {
        if (!connected) return@LaunchedEffect
        client.requestApps()
        client.requestAudioSessions()
    }

    val searching = query.isNotBlank()
    val filtered = remember(apps, runningOnly, query) {
        val q = query.trim().lowercase()
        apps.filter { app ->
            (!runningOnly || app.running) && (
                q.isEmpty() ||
                    friendlyAppName(app).lowercase().contains(q) ||
                    app.name.lowercase().contains(q) ||
                    (app.title?.lowercase()?.contains(q) == true) ||
                    app.exe.lowercase().contains(q)
                )
        }
    }

    val chromePadding = LocalAnoxContentPadding.current
    val activeApps = remember(filtered) { filtered.filter { it.running && !it.background } }
    val backgroundApps = remember(filtered) { filtered.filter { it.running && it.background } }
    val installedApps = remember(filtered) { filtered.filter { !it.running } }
    val activeKeyed = remember(activeApps) { uniqueKeyedApps(activeApps, "act") }
    val backgroundKeyed = remember(backgroundApps) { uniqueKeyedApps(backgroundApps, "bg") }
    val installedKeyed = remember(installedApps) { uniqueKeyedApps(installedApps, "inst") }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = AnoxSpace.lg,
            end = AnoxSpace.lg,
            top = chromePadding.calculateTopPadding() + AnoxSpace.sm,
            bottom = chromePadding.calculateBottomPadding() + AnoxSpace.md,
        ),
        verticalArrangement = Arrangement.spacedBy(0.dp),
    ) {
        item(key = "apps-header") {
            Column(
                modifier = Modifier.padding(bottom = AnoxSpace.md),
                verticalArrangement = Arrangement.spacedBy(AnoxSpace.sm),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AnoxSpace.sm),
                ) {
                    SectionLabel("Apps", modifier = Modifier.weight(1f))
                    AnoxPillChip(
                        label = if (runningOnly) "Live" else "All",
                        active = runningOnly,
                        accentWhenInactive = true,
                        haptics = haptics,
                        onClick = { runningOnly = !runningOnly },
                    )
                    AnoxPillChip(
                        label = "Refresh",
                        active = false,
                        haptics = haptics,
                        onClick = {
                            client.requestApps()
                            client.requestAudioSessions()
                        },
                    )
                }

                AnoxInputField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = "Search apps & services",
                    haptics = haptics,
                    showSearchIcon = true,
                )
            }
        }

        if (filtered.isEmpty()) {
            item(key = "apps-empty") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .anoxSurface(
                            fill = AnoxColor.Raised,
                            borderColor = AnoxColor.Hairline,
                            radius = 20.dp,
                            role = SurfaceRoleKind.Content,
                        )
                        .padding(AnoxSpace.lg),
                ) {
                    Text(
                        text = if (connected) "No matching apps" else "Not connected",
                        style = MaterialTheme.typography.bodyMedium,
                        color = AnoxColor.TextSecondary,
                    )
                }
            }
        } else {
            val hairlineInset = AnoxSpace.lg + AnoxSize.IconTile + AnoxSpace.md
            val showActive = activeExpanded || searching
            val showBackground = backgroundExpanded || searching
            val showInstalled = installedExpanded || searching

            if (activeApps.isNotEmpty()) {
                item(key = "apps-active-header") {
                    AppSectionAccordionHeader(
                        title = "Active",
                        count = activeApps.size,
                        expanded = showActive,
                        dotColor = AnoxColor.Success,
                        haptics = haptics,
                        modifier = Modifier.padding(bottom = AnoxSpace.xs),
                        onClick = { activeExpanded = !activeExpanded },
                    )
                }
                if (showActive) {
                    itemsIndexed(
                        items = activeKeyed,
                        key = { _, item -> item.first },
                    ) { index, (rowKey, app) ->
                        AnoxGroupedLazySlice(
                            isFirst = index == 0,
                            isLast = index == activeKeyed.lastIndex,
                            insetStart = hairlineInset,
                        ) {
                            AppGroupRow(
                                app = app,
                                appAudio = app.pid?.let { pid -> audio.firstOrNull { it.pid == pid } },
                                iconStyle = iconStyle,
                                expanded = expandedKey == rowKey,
                                onToggleExpand = {
                                    expandedKey = if (expandedKey == rowKey) null else rowKey
                                },
                                client = client,
                                haptics = haptics,
                                onRefreshSoon = ::refreshAppsSoon,
                            )
                        }
                    }
                }
            }

            if (backgroundApps.isNotEmpty()) {
                item(key = "apps-background-header") {
                    Column {
                        if (activeApps.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(AnoxSpace.md))
                        }
                        AppSectionAccordionHeader(
                            title = "Background",
                            count = backgroundApps.size,
                            expanded = showBackground,
                            dotColor = AnoxColor.Accent,
                            haptics = haptics,
                            modifier = Modifier.padding(bottom = AnoxSpace.xs),
                            onClick = { backgroundExpanded = !backgroundExpanded },
                        )
                    }
                }
                if (showBackground) {
                    itemsIndexed(
                        items = backgroundKeyed,
                        key = { _, item -> item.first },
                    ) { index, (rowKey, app) ->
                        AnoxGroupedLazySlice(
                            isFirst = index == 0,
                            isLast = index == backgroundKeyed.lastIndex,
                            insetStart = hairlineInset,
                        ) {
                            AppGroupRow(
                                app = app,
                                appAudio = app.pid?.let { pid -> audio.firstOrNull { it.pid == pid } },
                                iconStyle = iconStyle,
                                expanded = expandedKey == rowKey,
                                onToggleExpand = {
                                    expandedKey = if (expandedKey == rowKey) null else rowKey
                                },
                                client = client,
                                haptics = haptics,
                                onRefreshSoon = ::refreshAppsSoon,
                            )
                        }
                    }
                }
            }

            if (installedApps.isNotEmpty() && !runningOnly) {
                item(key = "apps-installed-header") {
                    Column {
                        if (activeApps.isNotEmpty() || backgroundApps.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(AnoxSpace.md))
                        }
                        AppSectionAccordionHeader(
                            title = "Installed",
                            count = installedApps.size,
                            expanded = showInstalled,
                            dotColor = AnoxColor.TextTertiary,
                            haptics = haptics,
                            modifier = Modifier.padding(bottom = AnoxSpace.xs),
                            onClick = { installedExpanded = !installedExpanded },
                        )
                    }
                }
                if (showInstalled) {
                    itemsIndexed(
                        items = installedKeyed,
                        key = { _, item -> item.first },
                    ) { index, (_, app) ->
                        AnoxGroupedLazySlice(
                            isFirst = index == 0,
                            isLast = index == installedKeyed.lastIndex,
                            insetStart = hairlineInset,
                        ) {
                            AppGroupRow(
                                app = app,
                                appAudio = null,
                                iconStyle = iconStyle,
                                expanded = false,
                                onToggleExpand = {},
                                client = client,
                                haptics = haptics,
                                onRefreshSoon = ::refreshAppsSoon,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AppSectionAccordionHeader(
    title: String,
    count: Int,
    expanded: Boolean,
    dotColor: Color,
    haptics: Tactile,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val chevronRot by animateFloatAsState(
        targetValue = if (expanded) 0f else -90f,
        animationSpec = tween(AnoxMotion.StateChangeMs.coerceAtLeast(120)),
        label = "apps-sec-chevron",
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(AnoxColor.Raised.copy(alpha = 0.52f))
            .border(0.6.dp, AnoxColor.Hairline, RoundedCornerShape(12.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {
                haptics.key()
                onClick()
            }
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .background(dotColor, CircleShape),
        )
        Text(
            text = title.uppercase(),
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 10.5.sp,
                letterSpacing = 1.4.sp,
                fontWeight = FontWeight.SemiBold,
            ),
            color = AnoxColor.TextSecondary,
            modifier = Modifier.weight(1f),
        )
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .background(AnoxColor.Overlay)
                .padding(horizontal = 8.dp, vertical = 2.dp),
        ) {
            Text(
                text = "$count",
                style = MaterialTheme.typography.labelSmall.merge(TabularNumbers).copy(
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = AnoxColor.TextPrimary,
            )
        }
        val arrowColor = AnoxColor.TextTertiary
        Canvas(
            modifier = Modifier
                .size(12.dp)
                .rotate(chevronRot),
        ) {
            val w = size.width
            val h = size.height
            val p = Path().apply {
                moveTo(w * 0.20f, h * 0.35f)
                lineTo(w * 0.50f, h * 0.68f)
                lineTo(w * 0.80f, h * 0.35f)
            }
            drawPath(
                p,
                color = arrowColor,
                style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AppGroupRow(
    app: AnoxClient.DesktopApp,
    appAudio: AnoxClient.AudioSession?,
    iconStyle: AppIconStyle,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    client: AnoxClient,
    haptics: Tactile,
    onRefreshSoon: (Boolean) -> Unit,
) {
    val displayName = remember(app.exe, app.name) { friendlyAppName(app) }
    val subtitle = remember(app, displayName) { buildAppSubtitle(app, displayName) }
    val iconBitmap by produceState<ImageBitmap?>(
        initialValue = null,
        key1 = app.path,
        key2 = app.iconB64,
        key3 = iconStyle,
    ) {
        value = if (iconStyle == AppIconStyle.RealIcons && !app.iconB64.isNullOrBlank()) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                decodeAppIcon(app.iconB64)
            }
        } else {
            null
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (app.focused) {
                    Modifier.background(AnoxColor.Accent.copy(alpha = 0.08f))
                } else {
                    Modifier
                },
            )
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {
                    haptics.click()
                    if (app.running && !app.background && app.pid != null) {
                        client.focusApp(app.pid)
                        onRefreshSoon(false)
                    } else if (app.running && app.pid != null) {
                        onToggleExpand()
                    } else {
                        client.launchApp(app.path)
                        onRefreshSoon(true)
                    }
                },
                onLongClick = {
                    if (app.running && app.pid != null) {
                        haptics.gesture()
                        onToggleExpand()
                    }
                },
            )
            .padding(horizontal = AnoxSpace.lg, vertical = AnoxSpace.sm),
        verticalArrangement = Arrangement.spacedBy(AnoxSpace.xs),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AnoxSpace.md),
        ) {
            AppIconBadge(
                displayName = displayName,
                exe = app.exe,
                icon = iconBitmap,
                running = app.running,
                background = app.background,
                focused = app.focused,
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = displayName,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = if (app.focused) AnoxColor.Accent else AnoxColor.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle.isNotEmpty()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (app.focused) AnoxColor.Success else AnoxColor.TextTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (app.running && app.pid != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (!app.background) {
                        RowQuickPill(
                            label = if (expanded) "Less" else "More",
                            haptics = haptics,
                            onClick = onToggleExpand,
                        )
                    }
                    RowEndPill(
                        haptics = haptics,
                        onClick = {
                            client.endApp(app.pid)
                            if (expanded) onToggleExpand()
                            onRefreshSoon(true)
                        },
                    )
                }
            } else {
                RowQuickPill(
                    label = "Open",
                    haptics = haptics,
                    onClick = {
                        client.launchApp(app.path)
                        onRefreshSoon(true)
                    },
                )
            }
        }

        AnimatedVisibility(
            visible = expanded && app.running && app.pid != null,
            enter = fadeIn(tween(150)) + expandVertically(tween(180)),
            exit = fadeOut(tween(120)) + shrinkVertically(tween(150)),
        ) {
            if (app.pid != null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = AnoxSpace.xs),
                    verticalArrangement = Arrangement.spacedBy(AnoxSpace.xs),
                ) {
                    if (!app.background) {
                        Row(horizontalArrangement = Arrangement.spacedBy(AnoxSpace.xs)) {
                            AppActionChip("Focus", Modifier.weight(1f), haptics) {
                                client.focusApp(app.pid)
                                onRefreshSoon(false)
                            }
                            AppActionChip("Maximize", Modifier.weight(1f), haptics) {
                                client.maximizeApp(app.pid)
                                onRefreshSoon(false)
                            }
                            AppActionChip("Close", Modifier.weight(1f), haptics) {
                                client.closeApp(app.pid)
                                onToggleExpand()
                                onRefreshSoon(true)
                            }
                            AppActionChip("End", Modifier.weight(1f), haptics, danger = true) {
                                client.endApp(app.pid)
                                onToggleExpand()
                                onRefreshSoon(true)
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(AnoxSpace.sm),
                        ) {
                            Text(
                                text = "PID ${app.pid} · ${app.exe}",
                                style = MaterialTheme.typography.labelSmall.merge(TabularNumbers),
                                color = AnoxColor.TextTertiary,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            AppActionChip("End Process", Modifier.width(108.dp), haptics, danger = true) {
                                client.endApp(app.pid)
                                onToggleExpand()
                                onRefreshSoon(true)
                            }
                        }
                    }
                    if (appAudio != null) {
                        var vol by remember(appAudio.pid) {
                            mutableStateOf(appAudio.volume)
                        }
                        LaunchedEffect(appAudio.volume) {
                            vol = appAudio.volume
                        }
                        AnoxVolumeTrack(
                            value = vol,
                            haptics = haptics,
                            onChange = { next ->
                                vol = next
                                client.setAudioVolume(appAudio.pid, next)
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RowQuickPill(
    label: String,
    haptics: Tactile,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .height(28.dp)
            .clip(CircleShape)
            .background(AnoxColor.Overlay.copy(alpha = 0.85f))
            .border(0.6.dp, AnoxColor.Hairline, CircleShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {
                haptics.key()
                onClick()
            }
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Medium,
            ),
            color = AnoxColor.TextSecondary,
            maxLines = 1,
        )
    }
}

@Composable
private fun RowEndPill(
    haptics: Tactile,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .height(28.dp)
            .clip(CircleShape)
            .background(AnoxColor.Danger.copy(alpha = 0.13f))
            .border(0.75.dp, AnoxColor.Danger.copy(alpha = 0.45f), CircleShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {
                haptics.click()
                onClick()
            }
            .padding(horizontal = 11.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "End",
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 10.5.sp,
                fontWeight = FontWeight.SemiBold,
            ),
            color = AnoxColor.Danger,
            maxLines = 1,
        )
    }
}

@Composable
private fun AppIconBadge(
    displayName: String,
    exe: String,
    icon: ImageBitmap?,
    running: Boolean,
    background: Boolean,
    focused: Boolean,
) {
    val badgeBg = remember(exe, displayName) { fallbackAppTint(exe.ifBlank { displayName }) }
    Box(modifier = Modifier.size(40.dp)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(12.dp))
                .background(if (icon != null) AnoxColor.Overlay.copy(alpha = 0.65f) else badgeBg.copy(alpha = 0.22f))
                .border(
                    width = if (focused) 1.dp else 0.75.dp,
                    color = when {
                        focused -> AnoxColor.Success.copy(alpha = 0.7f)
                        icon != null -> AnoxColor.Hairline
                        else -> badgeBg.copy(alpha = 0.55f)
                    },
                    shape = RoundedCornerShape(12.dp),
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (icon != null) {
                Image(
                    bitmap = icon,
                    contentDescription = displayName,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(7.dp)),
                )
            } else {
                val letters = displayName
                    .split(' ', '-', '.')
                    .filter { it.isNotBlank() }
                    .take(2)
                    .joinToString("") { it.first().uppercase() }
                    .ifEmpty { "A" }
                Text(
                    text = letters,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = badgeBg,
                )
            }
        }
        if (running) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(10.dp)
                    .background(AnoxColor.Base, CircleShape)
                    .padding(2.dp)
                    .background(
                        color = when {
                            focused -> AnoxColor.Success
                            background -> AnoxColor.TextSecondary
                            else -> AnoxColor.Accent
                        },
                        shape = CircleShape,
                    ),
            )
        }
    }
}

private fun uniqueKeyedApps(
    apps: List<AnoxClient.DesktopApp>,
    prefix: String,
): List<Pair<String, AnoxClient.DesktopApp>> {
    val seen = HashMap<String, Int>(apps.size)
    return apps.map { app ->
        val base = "$prefix:${app.pid ?: 0}:${app.path}"
        val count = seen[base] ?: 0
        seen[base] = count + 1
        val key = if (count == 0) base else "$base#$count"
        key to app
    }
}

private fun decodeAppIcon(b64: String?): ImageBitmap? {
    if (b64.isNullOrBlank()) return null
    return runCatching {
        val bytes = AnoxCrypto.base64Decode(b64)
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
    }.getOrNull()
}

private fun friendlyAppName(app: AnoxClient.DesktopApp): String {
    val exeLower = app.exe.lowercase()
    val known = when (exeLower) {
        "code.exe" -> "Visual Studio Code"
        "chrome.exe" -> "Google Chrome"
        "msedge.exe" -> "Microsoft Edge"
        "firefox.exe" -> "Firefox"
        "brave.exe" -> "Brave"
        "discord.exe" -> "Discord"
        "spotify.exe" -> "Spotify"
        "explorer.exe" -> "File Explorer"
        "windowsterminal.exe", "wt.exe" -> "Windows Terminal"
        "powershell.exe", "pwsh.exe" -> "PowerShell"
        "cmd.exe" -> "Command Prompt"
        "notepad.exe" -> "Notepad"
        "notepad++.exe" -> "Notepad++"
        "obs64.exe", "obs32.exe" -> "OBS Studio"
        "vlc.exe" -> "VLC Media Player"
        "steam.exe", "steamwebhelper.exe" -> "Steam"
        "winword.exe" -> "Microsoft Word"
        "excel.exe" -> "Microsoft Excel"
        "powerpnt.exe" -> "Microsoft PowerPoint"
        "telegram.exe" -> "Telegram"
        "whatsapp.exe" -> "WhatsApp"
        "blender.exe" -> "Blender"
        "taskmgr.exe" -> "Task Manager"
        else -> null
    }
    if (known != null) return known
    if (app.name.isNotBlank() && !app.name.endsWith(".exe", ignoreCase = true)) {
        return app.name
    }
    val stem = app.exe.removeSuffix(".exe").removeSuffix(".EXE").trim()
    return stem.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }.ifEmpty { app.name }
}

private fun buildAppSubtitle(app: AnoxClient.DesktopApp, displayName: String): String {
    val cleanTitle = app.title?.takeIf { it.isNotBlank() && !it.equals(displayName, ignoreCase = true) }
    return when {
        app.focused -> cleanTitle ?: "Active"
        app.running && app.background -> if (app.pid != null) "${app.exe} · PID ${app.pid}" else app.exe
        app.running -> cleanTitle ?: app.exe
        else -> ""
    }
}

private fun fallbackAppTint(seed: String): Color {
    val palette = listOf(
        Color(0xFF5CE0A8),
        Color(0xFF5FA8FF),
        Color(0xFFB48BFF),
        Color(0xFFFF8C69),
        Color(0xFFF6C453),
        Color(0xFFFF7AA2),
        Color(0xFF4DD4AC),
    )
    val idx = (seed.hashCode() and 0x7FFFFFFF) % palette.size
    return palette[idx]
}

@Composable
private fun AppActionChip(
    label: String,
    modifier: Modifier,
    haptics: Tactile,
    danger: Boolean = false,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .height(38.dp)
            .anoxSurface(
                fill = if (danger) AnoxColor.Danger.copy(alpha = 0.14f) else AnoxColor.Overlay,
                borderColor = if (danger) AnoxColor.Danger.copy(alpha = 0.7f) else AnoxColor.Hairline,
                radius = AnoxRadius.sm,
                role = SurfaceRoleKind.Control,
                allowShadow = false,
                nested = true,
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
            style = MaterialTheme.typography.labelSmall,
            color = if (danger) AnoxColor.Danger else AnoxColor.TextPrimary,
        )
    }
}
