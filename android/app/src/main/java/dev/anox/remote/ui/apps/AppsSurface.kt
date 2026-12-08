package dev.anox.remote.ui.apps

import android.graphics.BitmapFactory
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
import dev.anox.remote.ui.theme.AnoxRadius
import dev.anox.remote.ui.theme.AnoxSize
import dev.anox.remote.ui.theme.AnoxSpace
import dev.anox.remote.ui.theme.LocalAnoxContentPadding
import dev.anox.remote.ui.theme.SurfaceRoleKind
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
    val scope = rememberCoroutineScope()

    fun refreshAppsSoon() {
        scope.launch {
            delay(250)
            client.requestApps()
        }
    }

    LaunchedEffect(connected) {
        if (!connected) return@LaunchedEffect
        client.requestApps()
        client.requestAudioSessions()
    }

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
    val runningApps = remember(filtered) { filtered.filter { it.running } }
    val installedApps = remember(filtered) { filtered.filter { !it.running } }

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
                    SectionLabel("PC apps", modifier = Modifier.weight(1f))
                    AnoxPillChip(
                        label = if (runningOnly) "Running" else "All",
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
                    placeholder = "Search running apps or Start Menu",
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
                            fill = AnoxColor.Overlay,
                            radius = AnoxRadius.md,
                            role = SurfaceRoleKind.Content,
                        )
                        .padding(AnoxSpace.lg),
                ) {
                    Text(
                        text = if (connected) "No matching apps found." else "Pair to a PC to browse and control apps.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = AnoxColor.TextSecondary,
                    )
                }
            }
        } else {
            val hairlineInset = AnoxSpace.lg + AnoxSize.IconTile + AnoxSpace.md
            if (runningApps.isNotEmpty()) {
                item(key = "apps-running-header") {
                    SectionLabel(
                        text = "Running",
                        trailing = "${runningApps.size}",
                        modifier = Modifier.padding(bottom = AnoxSpace.xs),
                    )
                }
                itemsIndexed(
                    items = runningApps,
                    key = { index, app -> "run:$index:${app.pid ?: 0}:${app.path}" },
                ) { index, app ->
                    AnoxGroupedLazySlice(
                        isFirst = index == 0,
                        isLast = index == runningApps.lastIndex,
                        insetStart = hairlineInset,
                    ) {
                        AppGroupRow(
                            app = app,
                            appAudio = app.pid?.let { pid -> audio.firstOrNull { it.pid == pid } },
                            iconStyle = iconStyle,
                            expanded = expandedKey == "${app.pid ?: 0}:${app.path}",
                            onToggleExpand = {
                                val rowKey = "${app.pid ?: 0}:${app.path}"
                                expandedKey = if (expandedKey == rowKey) null else rowKey
                            },
                            client = client,
                            haptics = haptics,
                            onRefreshSoon = ::refreshAppsSoon,
                        )
                    }
                }
            }

            if (installedApps.isNotEmpty() && !runningOnly) {
                item(key = "apps-installed-header") {
                    Column {
                        if (runningApps.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(AnoxSpace.section))
                        }
                        SectionLabel(
                            text = "Installed",
                            trailing = "${installedApps.size}",
                            modifier = Modifier.padding(bottom = AnoxSpace.xs),
                        )
                    }
                }
                itemsIndexed(
                    items = installedApps,
                    key = { index, app -> "inst:$index:${app.path}" },
                ) { index, app ->
                    AnoxGroupedLazySlice(
                        isFirst = index == 0,
                        isLast = index == installedApps.lastIndex,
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
    onRefreshSoon: () -> Unit,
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
                    if (app.running && app.pid != null) {
                        client.focusApp(app.pid)
                    } else {
                        client.launchApp(app.path)
                    }
                    onRefreshSoon()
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
                focused = app.focused,
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = displayName,
                    style = MaterialTheme.typography.bodyLarge,
                    color = AnoxColor.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (app.focused) AnoxColor.Accent else AnoxColor.TextTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(
                        if (app.focused) {
                            AnoxColor.Accent.copy(alpha = 0.18f)
                        } else if (app.running) {
                            AnoxColor.Overlay.copy(alpha = 0.85f)
                        } else {
                            Color.Transparent
                        },
                    )
                    .then(
                        if (app.focused) {
                            Modifier.border(1.dp, AnoxColor.Accent.copy(alpha = 0.6f), CircleShape)
                        } else {
                            Modifier
                        },
                    )
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text(
                    text = if (app.focused) "Active" else if (app.running) "Switch" else "Open",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (app.focused) {
                        AnoxColor.Accent
                    } else if (app.running) {
                        AnoxColor.TextPrimary
                    } else {
                        AnoxColor.TextSecondary
                    },
                )
            }
        }

        if (expanded && app.running && app.pid != null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = AnoxSpace.xs),
                verticalArrangement = Arrangement.spacedBy(AnoxSpace.xs),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(AnoxSpace.xs)) {
                    AppActionChip("Focus", Modifier.weight(1f), haptics) {
                        client.focusApp(app.pid)
                        onRefreshSoon()
                    }
                    AppActionChip("Maximize", Modifier.weight(1f), haptics) {
                        client.maximizeApp(app.pid)
                        onRefreshSoon()
                    }
                    AppActionChip("Close", Modifier.weight(1f), haptics, danger = true) {
                        client.closeApp(app.pid)
                        onToggleExpand()
                        onRefreshSoon()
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

@Composable
private fun AppIconBadge(
    displayName: String,
    exe: String,
    icon: ImageBitmap?,
    running: Boolean,
    focused: Boolean,
) {
    val badgeBg = remember(exe, displayName) { fallbackAppTint(exe.ifBlank { displayName }) }
    Box(modifier = Modifier.size(40.dp)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(11.dp))
                .background(if (icon != null) AnoxColor.Overlay.copy(alpha = 0.65f) else badgeBg.copy(alpha = 0.22f))
                .border(
                    width = 0.75.dp,
                    color = if (icon != null) AnoxColor.Hairline else badgeBg.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(11.dp),
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (icon != null) {
                Image(
                    bitmap = icon,
                    contentDescription = displayName,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .size(30.dp)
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
                    .background(if (focused) AnoxColor.Success else AnoxColor.Accent, CircleShape),
            )
        }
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
    val status = when {
        app.focused -> "Active window"
        app.running -> "Running · hold for actions"
        else -> "Start Menu app"
    }
    return if (cleanTitle != null) "$cleanTitle · $status" else status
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
