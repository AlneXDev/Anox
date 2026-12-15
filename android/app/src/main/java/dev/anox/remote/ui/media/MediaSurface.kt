package dev.anox.remote.ui.media

import android.content.Context
import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.anox.remote.net.AnoxClient
import dev.anox.remote.ui.Tactile
import dev.anox.remote.ui.controls.AnoxGroupDivider
import dev.anox.remote.ui.controls.AnoxPillChip
import dev.anox.remote.ui.controls.AnoxRowGroup
import dev.anox.remote.ui.controls.SectionLabel
import dev.anox.remote.ui.icons.MediaSurfaceIcon
import dev.anox.remote.ui.icons.NextIcon
import dev.anox.remote.ui.icons.PauseIcon
import dev.anox.remote.ui.icons.PlayIcon
import dev.anox.remote.ui.icons.PrevIcon
import dev.anox.remote.ui.icons.StopIcon
import dev.anox.remote.ui.keys.Keys
import dev.anox.remote.ui.theme.AnoxColor
import dev.anox.remote.ui.theme.AnoxMotion
import dev.anox.remote.ui.theme.AnoxRadius
import dev.anox.remote.ui.theme.AnoxSize
import dev.anox.remote.ui.theme.AnoxSpace
import dev.anox.remote.ui.theme.AnoxStyle
import dev.anox.remote.ui.theme.LocalAnoxContentPadding
import dev.anox.remote.ui.theme.ProvideAnoxNested
import dev.anox.remote.ui.theme.SurfaceRoleKind
import dev.anox.remote.ui.theme.TabularNumbers
import dev.anox.remote.ui.theme.anoxSurface
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Live media session controls (Windows SMTC) and CoreAudio per-app volume mixer.
 *
 * Uses thin 3 dp tracks, single accent fills, tabular numerals, and 5% haptic volume detents
 * per `docs/design.md`.
 */
@Composable
fun MediaSurface(
    client: AnoxClient,
    haptics: Tactile,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("anox", Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()

    val session by client.mediaSession.collectAsState()
    val sessions by client.mediaSessions.collectAsState()
    val audio by client.audioSessions.collectAsState()
    val apps by client.apps.collectAsState()
    val state by client.state.collectAsState()
    val connected = state is AnoxClient.State.Paired

    var selectedSessionId by remember { mutableStateOf<String?>(null) }
    var mixerExpanded by remember { mutableStateOf(prefs.getBoolean(PREF_MIXER_EXPANDED, true)) }

    // If a pinned player closes on the PC, cleanly fall back to Windows' active session.
    LaunchedEffect(sessions) {
        val currentId = selectedSessionId
        if (currentId != null && sessions.isNotEmpty() && sessions.none { it.id == currentId }) {
            selectedSessionId = null
        }
    }

    LaunchedEffect(connected, selectedSessionId) {
        if (!connected) return@LaunchedEffect
        if (apps.isEmpty()) client.requestApps()
        client.requestMediaSession(selectedSessionId)
        client.requestAudioSessions()
        while (true) {
            delay(2500)
            client.requestMediaSession(selectedSessionId)
            client.requestAudioSessions()
        }
    }

    val activeSession = remember(session, sessions, selectedSessionId) {
        val target = selectedSessionId
        if (!target.isNullOrBlank()) {
            sessions.firstOrNull { it.id == target } ?: session
        } else {
            session
        }
    }
    val targetId = selectedSessionId ?: activeSession?.id?.takeIf { it.isNotBlank() }
    val isPlaying = activeSession?.playing == true
    val hasSession = activeSession != null && activeSession.title.isNotBlank()
    val isBrowserPlayer = remember(activeSession?.app) {
        isBrowserApp(activeSession?.app.orEmpty())
    }

    fun switchBrowserTab(forward: Boolean) {
        val appId = activeSession?.app.orEmpty()
        val matchingApp = findBrowserAppForMedia(appId, apps)
        scope.launch {
            if (matchingApp?.pid != null && !matchingApp.focused) {
                client.focusApp(matchingApp.pid)
                delay(90)
            }
            if (forward) {
                client.chord(Keys.Ctrl, Keys.Tab)
            } else {
                client.chord(Keys.Ctrl, Keys.Shift, Keys.Tab)
            }
            delay(220)
            client.requestMediaSession(targetId)
        }
        haptics.key()
    }

    val chromePadding = LocalAnoxContentPadding.current
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(
                start = AnoxSpace.lg,
                end = AnoxSpace.lg,
                top = chromePadding.calculateTopPadding() + AnoxSpace.sm,
                bottom = chromePadding.calculateBottomPadding() + AnoxSpace.md,
            ),
        verticalArrangement = Arrangement.spacedBy(AnoxSpace.md),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SectionLabel(
                text = if (sessions.size > 1) "Players · ${sessions.size}" else "Now playing",
                modifier = Modifier.weight(1f),
            )
            if (hasSession) {
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (isPlaying) AnoxColor.Success.copy(alpha = 0.14f) else AnoxColor.Overlay)
                        .border(
                            AnoxSize.Hairline,
                            if (isPlaying) AnoxColor.Success.copy(alpha = 0.45f) else AnoxColor.Hairline,
                            CircleShape,
                        )
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .background(
                                color = if (isPlaying) AnoxColor.Success else AnoxColor.TextTertiary,
                                shape = CircleShape,
                            ),
                    )
                    Text(
                        text = if (isPlaying) "Live" else "Paused",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isPlaying) AnoxColor.Success else AnoxColor.TextSecondary,
                    )
                }
            }
        }

        // Player switcher strip
        if (sessions.size > 1 || (sessions.isNotEmpty() && selectedSessionId != null)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(AnoxSpace.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                sessions.forEach { item ->
                    val isSelected = item.id == (targetId ?: "")
                    PlayerSelectorPill(
                        appName = friendlyMediaAppName(item.app),
                        trackHint = item.title,
                        playing = item.playing,
                        selected = isSelected,
                        onClick = {
                            haptics.click()
                            selectedSessionId = item.id
                            client.requestMediaSession(item.id)
                        },
                    )
                }
            }
        }

        // Clean Now-Playing Console Card
        ProvideAnoxNested(true) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .anoxSurface(
                        fill = AnoxColor.Raised,
                        borderColor = if (isPlaying) AnoxColor.Accent.copy(alpha = 0.36f) else AnoxColor.Hairline,
                        radius = 22.dp,
                        selected = isPlaying,
                        role = SurfaceRoleKind.Content,
                        nested = false,
                    )
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .clip(RoundedCornerShape(15.dp))
                            .background(
                                Brush.linearGradient(
                                    colors = if (isPlaying) {
                                        listOf(
                                            AnoxColor.Accent.copy(alpha = 0.24f),
                                            AnoxColor.Overlay,
                                        )
                                    } else {
                                        listOf(AnoxColor.Overlay, AnoxColor.Overlay)
                                    },
                                ),
                            )
                            .border(
                                width = 0.85.dp,
                                color = if (isPlaying) AnoxColor.Accent.copy(alpha = 0.52f) else AnoxColor.Hairline,
                                shape = RoundedCornerShape(15.dp),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (isPlaying) {
                            PlayingEqualizerBars(playing = true)
                        } else {
                            MediaSurfaceIcon(
                                tint = if (hasSession) AnoxColor.Accent else AnoxColor.TextTertiary,
                                size = 22.dp,
                            )
                        }
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text(
                            text = activeSession?.title?.takeIf { it.isNotBlank() } ?: "Nothing playing",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = AnoxColor.TextPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val meta = listOfNotNull(
                            activeSession?.artist?.takeIf { it.isNotBlank() },
                            activeSession?.app?.takeIf { it.isNotBlank() }?.let(::friendlyMediaAppName),
                        ).joinToString(" · ")
                        if (meta.isNotEmpty()) {
                            Text(
                                text = meta,
                                style = MaterialTheme.typography.labelSmall,
                                color = AnoxColor.TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    if (isBrowserPlayer && connected) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CompactActionChip("◀", haptics) { switchBrowserTab(forward = false) }
                            CompactActionChip("▶", haptics) { switchBrowserTab(forward = true) }
                        }
                    }
                }

                if (activeSession != null && activeSession.durationMs > 0L) {
                    MediaTimelineBar(
                        session = activeSession,
                        haptics = haptics,
                        onSeek = { targetMs -> client.seekMedia(targetMs, targetId) },
                    )
                }

                // Balanced transport console (icon buttons + hero play pill)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TransportIconButton(
                        active = false,
                        hero = false,
                        haptics = haptics,
                        modifier = Modifier.size(46.dp),
                        onClick = { client.mediaTransport("prev", targetId) },
                        icon = { tint -> PrevIcon(tint = tint, size = 18.dp) },
                    )
                    TransportButton(
                        label = if (isPlaying) "Pause" else "Play",
                        active = isPlaying,
                        hero = true,
                        haptics = haptics,
                        modifier = Modifier.weight(1f),
                        onClick = { client.mediaTransport("play_pause", targetId) },
                        icon = { tint ->
                            if (isPlaying) PauseIcon(tint = tint, size = 18.dp) else PlayIcon(tint = tint, size = 18.dp)
                        },
                    )
                    TransportIconButton(
                        active = false,
                        hero = false,
                        haptics = haptics,
                        modifier = Modifier.size(46.dp),
                        onClick = { client.mediaTransport("next", targetId) },
                        icon = { tint -> NextIcon(tint = tint, size = 18.dp) },
                    )
                    TransportIconButton(
                        active = false,
                        hero = false,
                        haptics = haptics,
                        modifier = Modifier.size(42.dp),
                        onClick = { client.mediaTransport("stop", targetId) },
                        icon = { tint -> StopIcon(tint = tint, size = 15.dp) },
                    )
                }
            }
        }

        // Retractable Audio Mixer header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AnoxSpace.xs),
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) {
                        haptics.key()
                        val next = !mixerExpanded
                        mixerExpanded = next
                        prefs.edit().putBoolean(PREF_MIXER_EXPANDED, next).apply()
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SectionLabel(
                    if (audio.isNotEmpty()) "Audio mixer · ${audio.size}" else "Audio mixer",
                )
                Spacer(modifier = Modifier.weight(1f))
            }
            if (mixerExpanded) {
                AnoxPillChip(
                    label = "Refresh",
                    active = false,
                    accentWhenInactive = true,
                    haptics = haptics,
                    onClick = { client.requestAudioSessions() },
                )
            }
            AnoxPillChip(
                label = if (mixerExpanded) "Hide ▴" else "Show ▾",
                active = mixerExpanded,
                accentWhenInactive = false,
                haptics = haptics,
                onClick = {
                    val next = !mixerExpanded
                    mixerExpanded = next
                    prefs.edit().putBoolean(PREF_MIXER_EXPANDED, next).apply()
                },
            )
        }

        AnimatedVisibility(
            visible = mixerExpanded,
            enter = expandVertically(tween(AnoxMotion.StateChangeMs)) + fadeIn(tween(AnoxMotion.StateChangeMs)),
            exit = shrinkVertically(tween(AnoxMotion.StateChangeMs)) + fadeOut(tween(AnoxMotion.StateChangeMs)),
        ) {
            if (audio.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .anoxSurface(fill = AnoxColor.Overlay, radius = AnoxRadius.md)
                        .padding(AnoxSpace.lg),
                ) {
                    Text(
                        text = if (connected) "No active audio" else "Not connected",
                        style = MaterialTheme.typography.labelMedium,
                        color = AnoxColor.TextTertiary,
                    )
                }
            } else {
                AnoxRowGroup {
                    audio.forEachIndexed { index, item ->
                        if (index > 0) {
                            AnoxGroupDivider(insetStart = AnoxSpace.lg)
                        }
                        key(item.pid) {
                            AudioSessionRow(
                                session = item,
                                haptics = haptics,
                                onVolumeChange = { vol -> client.setAudioVolume(item.pid, vol) },
                                onToggleMute = {
                                    client.setAudioMute(item.pid, !item.muted)
                                    client.requestAudioSessions()
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlayerSelectorPill(
    appName: String,
    trackHint: String,
    playing: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val bg = if (selected) AnoxColor.Accent.copy(alpha = 0.20f) else AnoxColor.Overlay
    val border = if (selected) AnoxColor.Accent else AnoxColor.Hairline
    Row(
        modifier = Modifier
            .widthIn(max = 185.dp)
            .anoxSurface(
                fill = bg,
                borderColor = border,
                radius = 14.dp,
                selected = selected,
                role = SurfaceRoleKind.Control,
                allowShadow = false,
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .background(
                    color = when {
                        playing -> AnoxColor.Success
                        selected -> AnoxColor.Accent
                        else -> AnoxColor.TextTertiary
                    },
                    shape = CircleShape,
                ),
        )
        Text(
            text = appName,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            ),
            color = if (selected) AnoxColor.Accent else AnoxColor.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun CompactActionChip(
    label: String,
    haptics: Tactile,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .height(28.dp)
            .clip(CircleShape)
            .background(AnoxColor.Overlay)
            .border(AnoxSize.Hairline, AnoxColor.Hairline, CircleShape)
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
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
            color = AnoxColor.TextSecondary,
            maxLines = 1,
        )
    }
}

private fun friendlyMediaAppName(raw: String): String {
    val lower = raw.lowercase(Locale.US)
    return when {
        "spotify" in lower -> "Spotify"
        "youtubemusic" in lower || "youtube music" in lower || "_crx_cinhimbn" in lower -> "YT Music"
        "youtube" in lower -> "YouTube"
        "helium" in lower -> "Helium"
        "chrome" in lower -> "Chrome"
        "msedge" in lower || "edge" in lower -> "Edge"
        "firefox" in lower -> "Firefox"
        "brave" in lower -> "Brave"
        "opera" in lower -> "Opera"
        "vivaldi" in lower -> "Vivaldi"
        "vlc" in lower -> "VLC"
        "zunevideo" in lower || "zunemusic" in lower || "media.player" in lower -> "Media Player"
        else -> raw.substringBefore('!')
            .substringBefore('.')
            .trim()
            .replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
            .ifEmpty { "Player" }
    }
}

private fun isBrowserApp(raw: String): Boolean {
    val lower = raw.lowercase(Locale.US)
    return listOf("chrome", "edge", "msedge", "firefox", "brave", "opera", "helium", "vivaldi", "arc")
        .any { it in lower }
}

private fun findBrowserAppForMedia(rawApp: String, apps: List<AnoxClient.DesktopApp>): AnoxClient.DesktopApp? {
    val lower = rawApp.lowercase(Locale.US)
    return apps.firstOrNull { app ->
        app.running && app.pid != null && (
            app.exe.equals(rawApp, ignoreCase = true) ||
                lower.contains(app.exe.removeSuffix(".exe").lowercase(Locale.US))
            )
    }
}

private const val PREF_MIXER_EXPANDED = "media.mixer_expanded"

@Composable
private fun MediaTimelineBar(
    session: AnoxClient.MediaSessionInfo,
    haptics: Tactile,
    onSeek: (Long) -> Unit,
) {
    var scrubbing by remember { mutableStateOf(false) }
    var livePosMs by remember(session.title, session.durationMs) {
        mutableStateOf(session.positionMs.coerceIn(0L, session.durationMs))
    }

    LaunchedEffect(session.positionMs, session.durationMs, session.playing, scrubbing) {
        if (!scrubbing) {
            livePosMs = session.positionMs.coerceIn(0L, session.durationMs)
        }
        while (session.playing && !scrubbing && livePosMs < session.durationMs) {
            delay(1000)
            livePosMs = (livePosMs + 1000L).coerceAtMost(session.durationMs)
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(AnoxSpace.xs),
    ) {
        val fraction = if (session.durationMs > 0L) {
            (livePosMs.toFloat() / session.durationMs.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }
        AnoxVolumeTrack(
            value = fraction,
            haptics = haptics,
            onDragStateChange = { active ->
                val wasScrubbing = scrubbing
                scrubbing = active
                if (wasScrubbing && !active && session.canSeek) {
                    onSeek(livePosMs)
                }
            },
            onChange = { next ->
                val targetMs = (next * session.durationMs).toLong().coerceIn(0L, session.durationMs)
                livePosMs = targetMs
            },
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = formatDuration(livePosMs),
                style = MaterialTheme.typography.labelSmall.merge(TabularNumbers),
                color = AnoxColor.TextSecondary,
            )
            if (session.canSeek) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "−10s",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                        color = AnoxColor.TextTertiary,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) {
                                haptics.key()
                                val target = (livePosMs - 10_000L).coerceAtLeast(0L)
                                livePosMs = target
                                onSeek(target)
                            }
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                    Text(
                        text = "+10s",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                        color = AnoxColor.TextTertiary,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) {
                                haptics.key()
                                val target = (livePosMs + 10_000L).coerceAtMost(session.durationMs)
                                livePosMs = target
                                onSeek(target)
                            }
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
            Text(
                text = formatDuration(session.durationMs),
                style = MaterialTheme.typography.labelSmall.merge(TabularNumbers),
                color = AnoxColor.TextTertiary,
            )
        }
    }
}

private fun formatDuration(ms: Long): String {
    val totalSecs = (ms / 1000L).coerceAtLeast(0L)
    val mins = totalSecs / 60L
    val secs = totalSecs % 60L
    return String.format(Locale.US, "%d:%02d", mins, secs)
}

@Composable
private fun PlayingEqualizerBars(playing: Boolean) {
    val barColor = if (playing) AnoxColor.Success else AnoxColor.TextTertiary
    val animated = playing && !AnoxMotion.reducedMotion
    val phase = if (animated) {
        val transition = rememberInfiniteTransition(label = "media-eq")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(520), RepeatMode.Reverse),
            label = "eq-phase",
        ).value
    } else {
        0.5f
    }
    Canvas(modifier = Modifier.size(width = 12.dp, height = 10.dp)) {
        val stroke = 1.5.dp.toPx()
        val xs = floatArrayOf(0.18f, 0.50f, 0.82f)
        val lows = floatArrayOf(0.55f, 0.30f, 0.65f)
        val highs = floatArrayOf(0.20f, 0.85f, 0.32f)
        for (i in 0..2) {
            val hFrac = if (!playing) 0.72f else lows[i] + (highs[i] - lows[i]) * phase
            val x = size.width * xs[i]
            drawLine(
                color = barColor,
                start = Offset(x, size.height),
                end = Offset(x, size.height * hFrac.coerceIn(0.15f, 0.85f)),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
        }
    }
}

@Composable
private fun TransportButton(
    label: String,
    active: Boolean,
    hero: Boolean,
    haptics: Tactile,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    icon: @Composable (Color) -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.95f else 1f,
        animationSpec = tween(AnoxMotion.PressMs),
        label = "transport-press",
    )
    val paperInvert = (active || hero) && AnoxStyle.isPaper
    val bg = when {
        paperInvert -> AnoxColor.TextPrimary
        active -> AnoxColor.Accent
        hero -> AnoxColor.Accent.copy(alpha = 0.16f)
        pressed -> AnoxColor.Hairline.copy(alpha = 0.45f)
        else -> AnoxColor.Overlay
    }
    val onAccent = AnoxColor.OnAccent.takeIf { it != Color.Transparent && it != AnoxColor.Base } ?: Color.White
    val tint = when {
        paperInvert -> AnoxColor.Base
        active -> onAccent
        hero -> AnoxColor.Accent
        else -> AnoxColor.TextPrimary
    }

    Row(
        modifier = modifier
            .height(48.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .anoxSurface(
                fill = bg,
                borderColor = when {
                    paperInvert -> AnoxColor.TextPrimary
                    active || hero -> AnoxColor.Accent
                    else -> AnoxColor.Hairline
                },
                radius = 999.dp,
                pressed = pressed,
                selected = active || hero,
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
            ) {
                haptics.click()
                onClick()
            }
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon(tint)
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = if (paperInvert) AnoxColor.Base else if (active) onAccent else if (hero) AnoxColor.Accent else AnoxColor.TextSecondary,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun TransportIconButton(
    active: Boolean,
    hero: Boolean,
    haptics: Tactile,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    icon: @Composable (Color) -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.92f else 1f,
        animationSpec = tween(AnoxMotion.PressMs),
        label = "transport-icon-press",
    )
    val bg = when {
        active -> AnoxColor.Accent
        pressed -> AnoxColor.Hairline.copy(alpha = 0.45f)
        else -> AnoxColor.Overlay
    }
    val tint = if (active) {
        AnoxColor.OnAccent.takeIf { it != Color.Transparent && it != AnoxColor.Base } ?: Color.White
    } else {
        AnoxColor.TextPrimary
    }

    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .anoxSurface(
                fill = bg,
                borderColor = if (active) AnoxColor.Accent else AnoxColor.Hairline,
                radius = 999.dp,
                pressed = pressed,
                selected = active || hero,
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
            ) {
                haptics.click()
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        icon(tint)
    }
}

@Composable
private fun AudioSessionRow(
    session: AnoxClient.AudioSession,
    haptics: Tactile,
    onVolumeChange: (Float) -> Unit,
    onToggleMute: () -> Unit,
) {
    var localVolume by remember(session.pid) { mutableStateOf(session.volume) }
    var muted by remember(session.pid) { mutableStateOf(session.muted) }
    var grabbing by remember { mutableStateOf(false) }
    var suppressSyncUntil by remember { mutableStateOf(0L) }

    LaunchedEffect(session.volume, session.muted) {
        if (!grabbing && SystemClock.uptimeMillis() >= suppressSyncUntil) {
            localVolume = session.volume
            muted = session.muted
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (session.isMaster) {
                    Modifier.background(AnoxColor.Accent.copy(alpha = 0.06f))
                } else {
                    Modifier
                },
            )
            .padding(horizontal = AnoxSpace.lg, vertical = AnoxSpace.md),
        verticalArrangement = Arrangement.spacedBy(AnoxSpace.xs),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AnoxSpace.sm),
        ) {
            Text(
                text = if (session.isMaster) "Master volume" else session.name.substringBefore(".exe"),
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontWeight = if (session.isMaster) FontWeight.SemiBold else FontWeight.Medium,
                ),
                color = AnoxColor.TextPrimary,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = if (muted) "Muted" else "${(localVolume * 100f).roundToInt()}%",
                style = MaterialTheme.typography.labelSmall.merge(TabularNumbers),
                color = if (muted) AnoxColor.Danger else if (session.isMaster) AnoxColor.Accent else AnoxColor.TextSecondary,
            )
            Box(
                modifier = Modifier
                    .heightIn(min = 32.dp)
                    .clip(CircleShape)
                    .background(if (muted) AnoxColor.Danger.copy(alpha = 0.16f) else AnoxColor.Overlay)
                    .border(
                        width = AnoxSize.Hairline,
                        color = if (muted) AnoxColor.Danger else AnoxColor.Hairline,
                        shape = CircleShape,
                    )
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) {
                        haptics.key()
                        suppressSyncUntil = SystemClock.uptimeMillis() + 900L
                        muted = !muted
                        onToggleMute()
                    }
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (muted) "Unmute" else "Mute",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (muted) AnoxColor.Danger else AnoxColor.TextTertiary,
                )
            }
        }

        AnoxVolumeTrack(
            value = if (muted) 0f else localVolume,
            haptics = haptics,
            onDragStateChange = { dragging ->
                grabbing = dragging
                if (!dragging) {
                    suppressSyncUntil = SystemClock.uptimeMillis() + 900L
                }
            },
            onChange = { next ->
                localVolume = next
                if (muted && next > 0f) muted = false
                suppressSyncUntil = SystemClock.uptimeMillis() + 900L
                onVolumeChange(next)
            },
        )
    }
}

/**
 * Custom 3 dp track with single accent fill and 1.15× thumb grab scaling, plus 5% notch ticks.
 */
@Composable
fun AnoxVolumeTrack(
    value: Float,
    haptics: Tactile,
    onChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    onDragStateChange: (Boolean) -> Unit = {},
) {
    var widthPx by remember { mutableStateOf(0) }
    var grabbing by remember { mutableStateOf(false) }
    var lastNotch by remember { mutableStateOf((value * 20f).roundToInt()) }
    val currentOnChange by rememberUpdatedState(onChange)
    val currentOnDrag by rememberUpdatedState(onDragStateChange)
    val thumbScale by animateFloatAsState(
        targetValue = if (grabbing) 1.15f else 1f,
        animationSpec = tween(AnoxMotion.PressMs),
        label = "thumb-scale",
    )
    val thumbPx = with(LocalDensity.current) { 14.dp.toPx() }
    val fraction = value.coerceIn(0f, 1f)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(AnoxSize.MinTouchTarget)
            .onSizeChanged { widthPx = it.width }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    grabbing = true
                    currentOnDrag(true)
                    fun emitAt(x: Float) {
                        if (widthPx <= 0) return
                        val next = (x / widthPx.toFloat()).coerceIn(0f, 1f)
                        val notch = (next * 20f).roundToInt()
                        if (notch != lastNotch) {
                            lastNotch = notch
                            haptics.scrollTick()
                        }
                        currentOnChange(next)
                    }
                    try {
                        down.consume()
                        emitAt(down.position.x)
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull() ?: break
                            if (!change.pressed) break
                            change.consume()
                            emitAt(change.position.x)
                        }
                    } finally {
                        grabbing = false
                        currentOnDrag(false)
                    }
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(AnoxColor.Hairline),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction)
                    .height(3.dp)
                    .background(AnoxColor.Accent),
            )
        }
        val offsetX = ((widthPx - thumbPx).coerceAtLeast(0f) * fraction).roundToInt()
        Box(
            modifier = Modifier
                .offset { IntOffset(offsetX, 0) }
                .size(14.dp)
                .graphicsLayer {
                    scaleX = thumbScale
                    scaleY = thumbScale
                }
                .background(AnoxColor.Accent, CircleShape),
        )
    }
}
