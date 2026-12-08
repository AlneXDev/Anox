package dev.anox.remote.ui.deck

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.anox.remote.net.AnoxClient
import dev.anox.remote.ui.Tactile
import dev.anox.remote.ui.controls.AnoxButton
import dev.anox.remote.ui.controls.AnoxPillChip
import dev.anox.remote.ui.controls.AnoxSectionCard
import dev.anox.remote.ui.controls.AnoxSwitch
import dev.anox.remote.ui.controls.LocalAnoxToast
import dev.anox.remote.ui.controls.SectionLabel
import dev.anox.remote.ui.icons.AppsSurfaceIcon
import dev.anox.remote.ui.icons.ClipSurfaceIcon
import dev.anox.remote.ui.icons.KeysSurfaceIcon
import dev.anox.remote.ui.icons.MediaSurfaceIcon
import dev.anox.remote.ui.icons.PlayIcon
import dev.anox.remote.ui.keys.Keys
import dev.anox.remote.ui.theme.AnoxColor
import dev.anox.remote.ui.theme.AnoxMotion
import dev.anox.remote.ui.theme.AnoxRadius
import dev.anox.remote.ui.theme.AnoxSize
import dev.anox.remote.ui.theme.AnoxSpace
import dev.anox.remote.ui.theme.AnoxStyle
import dev.anox.remote.ui.theme.LocalAnoxContentPadding
import dev.anox.remote.ui.theme.SurfaceRoleKind
import dev.anox.remote.ui.theme.anoxSurface
import kotlinx.coroutines.delay

/**
 * Macro deck: instant pack switcher strip, contextual PC auto-switching, spacious macro tiles
 * with action glyphs + shortcut badges, and live phone-side JSON editor.
 */
@Composable
fun DeckSurface(
    client: AnoxClient,
    haptics: Tactile,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("anox", Context.MODE_PRIVATE) }
    var layout by remember {
        mutableStateOf(
            prefs.getString("deck.layout", null)?.let(DeckLayout::fromJson)?.let { saved ->
                saved.copy(pages = saved.pages.filterNot { it.name == "MEDIA" })
            } ?: Presets.obs,
        )
    }
    var pageIndex by remember { mutableIntStateOf(0) }
    var editing by remember { mutableStateOf(false) }
    var requestId by remember { mutableIntStateOf(1) }
    var notice by remember { mutableStateOf<String?>(null) }
    var autoSwitch by remember { mutableStateOf(prefs.getBoolean(PREF_AUTO, true)) }

    val ack by client.actionAcks.collectAsState()
    val foreground by client.foreground.collectAsState()
    val toast = LocalAnoxToast.current
    var lastAckSeq by remember { mutableStateOf(ack?.id) }
    LaunchedEffect(ack) {
        val result = ack ?: return@LaunchedEffect
        if (result.id == lastAckSeq) return@LaunchedEffect
        lastAckSeq = result.id
        val msg = if (result.ok) "Macro sent" else result.message ?: "Action failed"
        toast?.show(msg, isWarning = !result.ok)
        notice = if (result.ok) "Sent" else result.message ?: "Failed"
        delay(1100)
        notice = null
    }

    fun persist(next: DeckLayout) {
        layout = next
        prefs.edit().putString("deck.layout", next.toJson().toString()).apply()
    }

    LaunchedEffect(autoSwitch) {
        prefs.edit().putBoolean(PREF_AUTO, autoSwitch).apply()
    }

    LaunchedEffect(foreground, autoSwitch) {
        val current = foreground ?: return@LaunchedEffect
        if (!autoSwitch) return@LaunchedEffect
        val name = AppBindings.layoutFor(current.exe, current.title) ?: return@LaunchedEffect
        if (layout.name.equals(name, ignoreCase = true)) return@LaunchedEffect
        val preset = AppBindings.preset(name) ?: return@LaunchedEffect
        persist(preset)
        pageIndex = 0
        editing = false
        haptics.gesture()
        notice = "Auto: $name"
        delay(1100)
        notice = null
    }

    fun loadPreset(next: DeckLayout) {
        persist(next)
        pageIndex = 0
        editing = false
        haptics.gesture()
    }

    fun trigger(cell: DeckCell) {
        if (cell.actions.isEmpty()) return
        haptics.click()
        client.runActions(requestId++, cell.actions.map { it.toJson() })
    }

    val safePageIndex = pageIndex.coerceIn(0, (layout.pages.lastIndex).coerceAtLeast(0))
    val page = layout.pages.getOrNull(safePageIndex)
    val presetChoices = remember {
        listOf(
            "OBS" to Presets.obs,
            "Discord" to Presets.discord,
            "Spotify" to Presets.spotify,
            "VS Code" to Presets.vscode,
            "VLC" to Presets.vlc,
            "Blender" to Presets.blender,
            "Slides" to Presets.slides,
        )
    }

    val chromePadding = LocalAnoxContentPadding.current
    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(
                start = AnoxSpace.lg,
                end = AnoxSpace.lg,
                top = chromePadding.calculateTopPadding() + AnoxSpace.sm,
                bottom = chromePadding.calculateBottomPadding() + AnoxSpace.md,
            ),
        verticalArrangement = Arrangement.spacedBy(AnoxSpace.sm),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AnoxSpace.xs),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                SectionLabel("Macro deck")
                if (foreground != null) {
                    val app = foreground!!
                    Text(
                        text = app.exe + if (app.title.isEmpty()) "" else " · ${app.title.take(36)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = AnoxColor.TextTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            AnoxPillChip(
                label = if (autoSwitch) "Auto" else "Manual",
                active = autoSwitch,
                haptics = haptics,
                onClick = { autoSwitch = !autoSwitch },
            )
            AnoxPillChip(
                label = notice ?: if (editing) "Done" else "Edit",
                active = editing || notice != null,
                accentWhenInactive = true,
                haptics = haptics,
                onClick = {
                    if (notice == null) editing = !editing
                },
            )
        }

        // Quick deck preset strip right at top so packs switch in one tap
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(AnoxSpace.xs),
        ) {
            presetChoices.forEach { (label, preset) ->
                val active = layout.name.equals(preset.name, ignoreCase = true)
                AnoxPillChip(
                    label = label,
                    active = active,
                    haptics = haptics,
                    onClick = { loadPreset(preset) },
                )
            }
        }

        if (layout.pages.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        color = AnoxColor.Overlay.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(AnoxRadius.sm),
                    )
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                layout.pages.forEachIndexed { index, item ->
                    val active = index == safePageIndex
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(34.dp)
                            .background(
                                color = if (active) AnoxColor.Accent.copy(alpha = 0.22f) else Color.Transparent,
                                shape = RoundedCornerShape(AnoxRadius.sm),
                            )
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) {
                                if (!active) {
                                    haptics.key()
                                    pageIndex = index
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = item.name.lowercase().replaceFirstChar { it.uppercase() },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (active) AnoxColor.Accent else AnoxColor.TextSecondary,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        if (editing) {
            DeckEditor(
                layout = layout,
                pageIndex = safePageIndex,
                autoSwitch = autoSwitch,
                onAutoChange = { autoSwitch = it },
                haptics = haptics,
                onChange = ::persist,
                onPreset = ::loadPreset,
                onClose = { editing = false },
            )
        } else if (page != null) {
            if (page.cells.isEmpty()) {
                AnoxSectionCard {
                    Text(
                        text = "Empty page. Tap Edit above to add macro tiles.",
                        style = MaterialTheme.typography.labelMedium,
                        color = AnoxColor.TextSecondary,
                    )
                }
            } else {
                page.cells.chunked(2).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(AnoxSpace.sm)) {
                        row.forEach { cell ->
                            DeckCellCard(
                                cell = cell,
                                modifier = Modifier.weight(1f),
                                onClick = { trigger(cell) },
                            )
                        }
                        if (row.size == 1) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DeckCellCard(
    cell: DeckCell,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.96f else 1f,
        animationSpec = tween(AnoxMotion.PressMs),
        label = "deck-cell",
    )
    val paperInvert = cell.accent && AnoxStyle.isPaper
    val bgColor = when {
        paperInvert -> AnoxColor.TextPrimary
        cell.accent -> AnoxColor.Accent
        else -> AnoxColor.Overlay
    }
    val onAccent = AnoxColor.OnAccent.takeIf { it != Color.Transparent && it != AnoxColor.Base } ?: Color.White
    val foreground = when {
        paperInvert -> AnoxColor.Base
        cell.accent -> onAccent
        else -> AnoxColor.TextPrimary
    }
    val subColor = when {
        paperInvert -> AnoxColor.Base.copy(alpha = 0.78f)
        cell.accent -> onAccent.copy(alpha = 0.85f)
        else -> AnoxColor.TextTertiary
    }
    val borderColor = when {
        paperInvert -> AnoxColor.TextPrimary
        pressed || cell.accent -> AnoxColor.Accent
        else -> AnoxColor.Hairline
    }
    val firstAction = cell.actions.firstOrNull()
    val summaryBadge = cell.subtitle.ifEmpty { firstAction?.summary.orEmpty() }
    val friendlyTitle = remember(cell.title) {
        val raw = cell.title.trim()
        if (raw.all { !it.isLetter() || it.isUpperCase() } && raw.length > 3) {
            raw.lowercase().replaceFirstChar { it.uppercase() }
        } else {
            raw
        }
    }

    Column(
        modifier = modifier
            .heightIn(min = 84.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .anoxSurface(
                fill = bgColor,
                borderColor = borderColor,
                radius = AnoxRadius.md,
                pressed = pressed,
                selected = cell.accent,
                role = SurfaceRoleKind.Content,
            )
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(AnoxSpace.md),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            val iconTint = if (cell.accent) foreground else AnoxColor.Accent
            when (firstAction?.kind) {
                ActionKind.Media -> MediaSurfaceIcon(tint = iconTint, size = 15.dp)
                ActionKind.Text -> ClipSurfaceIcon(tint = iconTint, size = 15.dp)
                ActionKind.Launch -> AppsSurfaceIcon(tint = iconTint, size = 15.dp)
                ActionKind.Shell -> PlayIcon(tint = iconTint, size = 15.dp)
                else -> KeysSurfaceIcon(tint = iconTint, size = 15.dp)
            }
            if (summaryBadge.isNotBlank()) {
                Text(
                    text = summaryBadge,
                    style = MaterialTheme.typography.labelSmall,
                    color = subColor,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Text(
            text = friendlyTitle,
            style = MaterialTheme.typography.labelMedium,
            color = foreground,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun InlineField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
) {
    var focused by remember { mutableStateOf(false) }
    val borderColor by animateColorAsState(
        targetValue = if (focused) AnoxColor.Accent else AnoxColor.Hairline,
        animationSpec = tween(AnoxMotion.StateChangeMs),
        label = "inline-focus",
    )
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier
            .fillMaxWidth()
            .anoxSurface(
                fill = AnoxColor.Overlay,
                borderColor = borderColor,
                radius = AnoxRadius.sm,
                selected = focused,
                role = SurfaceRoleKind.Field,
                allowShadow = false,
            )
            .onFocusChanged { focused = it.isFocused }
            .padding(AnoxSpace.md),
        singleLine = singleLine,
        textStyle = MaterialTheme.typography.bodyMedium.copy(color = AnoxColor.TextPrimary),
        cursorBrush = SolidColor(AnoxColor.Accent),
        decorationBox = { inner ->
            Box {
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = MaterialTheme.typography.bodyMedium,
                        color = AnoxColor.TextTertiary,
                    )
                }
                inner()
            }
        },
    )
}

@Composable
private fun TinyButton(
    label: String,
    haptics: Tactile,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .height(AnoxSize.MinTouchTarget)
            .widthIn(min = AnoxSize.MinTouchTarget)
            .clip(RoundedCornerShape(AnoxRadius.sm))
            .background(if (enabled) AnoxColor.Overlay else Color.Transparent)
            .border(
                width = AnoxSize.Hairline,
                color = AnoxColor.Hairline,
                shape = RoundedCornerShape(AnoxRadius.sm),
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
            style = MaterialTheme.typography.labelSmall,
            color = if (enabled) AnoxColor.TextSecondary else AnoxColor.TextTertiary,
        )
    }
}

@Composable
private fun DeckEditor(
    layout: DeckLayout,
    pageIndex: Int,
    autoSwitch: Boolean,
    onAutoChange: (Boolean) -> Unit,
    haptics: Tactile,
    onChange: (DeckLayout) -> Unit,
    onPreset: (DeckLayout) -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val clipboard = remember { context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager }
    var selected by remember(pageIndex) { mutableIntStateOf(-1) }
    var notice by remember { mutableStateOf<String?>(null) }
    val page = layout.pages.getOrNull(pageIndex) ?: return

    fun replacePage(cells: List<DeckCell>) {
        onChange(
            layout.copy(
                pages = layout.pages.mapIndexed { index, item ->
                    if (index == pageIndex) item.copy(cells = cells) else item
                },
            ),
        )
    }

    fun move(index: Int, delta: Int) {
        val target = index + delta
        if (target !in page.cells.indices) return
        val cells = page.cells.toMutableList()
        val cell = cells.removeAt(index)
        cells.add(target, cell)
        replacePage(cells)
        haptics.gesture()
    }

    AnoxSectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionLabel(if (selected < 0) "Edit page" else "Edit button")
            Spacer(modifier = Modifier.weight(1f))
            AnoxPillChip(
                label = "Done",
                active = true,
                haptics = haptics,
                onClick = { if (selected >= 0) selected = -1 else onClose() },
            )
        }

        if (selected >= 0) {
            val cell = page.cells.getOrNull(selected)
            if (cell == null) {
                selected = -1
            } else {
                InlineField(cell.title, { title ->
                    replacePage(page.cells.mapIndexed { i, c -> if (i == selected) c.copy(title = title) else c })
                }, "Button title")
                InlineField(cell.subtitle, { subtitle ->
                    replacePage(page.cells.mapIndexed { i, c -> if (i == selected) c.copy(subtitle = subtitle) else c })
                }, "Subtitle (optional)")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SectionLabel("Highlight accent")
                    Spacer(modifier = Modifier.weight(1f))
                    AnoxSwitch(
                        checked = cell.accent,
                        onCheckedChange = { accent ->
                            replacePage(page.cells.mapIndexed { i, c -> if (i == selected) c.copy(accent = accent) else c })
                        },
                        haptics = haptics,
                    )
                }

                Spacer(modifier = Modifier.height(AnoxSpace.xs))
                SectionLabel("Steps")
                cell.actions.forEachIndexed { index, step ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AnoxSpace.xs),
                    ) {
                        Text(
                            text = "${index + 1}. ${step.kind.name}",
                            style = MaterialTheme.typography.labelSmall,
                            color = AnoxColor.TextSecondary,
                            modifier = Modifier.weight(1f),
                        )
                        TinyButton("Kind", haptics) {
                            val next = ActionKind.entries[(step.kind.ordinal + 1) % ActionKind.entries.size]
                            val changed = when (next) {
                                ActionKind.Key -> step.copy(kind = next, keys = listOf(Keys.Esc))
                                ActionKind.Text -> step.copy(kind = next, text = "hello")
                                ActionKind.Launch -> step.copy(kind = next, path = "C:\\Program Files\\app.exe")
                                ActionKind.Shell -> step.copy(kind = next, command = "echo hello")
                                ActionKind.Delay -> step.copy(kind = next, ms = 250)
                                ActionKind.Media -> step.copy(kind = next, mediaKey = "play_pause")
                            }
                            replaceStep(selected, index, changed, page, ::replacePage)
                        }
                        TinyButton("−", haptics) {
                            replacePage(
                                page.cells.mapIndexed { i, c ->
                                    if (i == selected) c.copy(actions = c.actions.filterIndexed { a, _ -> a != index }) else c
                                },
                            )
                        }
                    }
                    StepFields(
                        step = step,
                        haptics = haptics,
                        onChange = { changed -> replaceStep(selected, index, changed, page, ::replacePage) },
                    )
                }
                AnoxButton(
                    label = "Add step",
                    onClick = {
                        replacePage(
                            page.cells.mapIndexed { i, c ->
                                if (i == selected) c.copy(actions = c.actions + DeckAction(ActionKind.Key, keys = listOf(Keys.Esc))) else c
                            },
                        )
                    },
                    haptics = haptics,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        } else {
            page.cells.forEachIndexed { index, cell ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AnoxSpace.xs),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = cell.title,
                            style = MaterialTheme.typography.labelMedium,
                            color = AnoxColor.TextPrimary,
                            maxLines = 1,
                        )
                        Text(
                            text = cell.actions.joinToString(" → ") { it.summary },
                            style = MaterialTheme.typography.labelSmall,
                            color = AnoxColor.TextTertiary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    TinyButton("↑", haptics, enabled = index > 0) { move(index, -1) }
                    TinyButton("↓", haptics, enabled = index < page.cells.lastIndex) { move(index, 1) }
                    TinyButton("Edit", haptics) { selected = index }
                    TinyButton("×", haptics) { replacePage(page.cells.filterIndexed { i, _ -> i != index }) }
                }
            }
            AnoxButton(
                label = "New button",
                haptics = haptics,
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    replacePage(
                        page.cells + DeckCell(
                            title = "Shortcut",
                            actions = listOf(DeckAction(ActionKind.Key, keys = listOf(Keys.Esc))),
                        ),
                    )
                },
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Auto-switch by PC app",
                        style = MaterialTheme.typography.labelMedium,
                        color = AnoxColor.TextPrimary,
                    )
                    Text(
                        text = "Swap to OBS, VLC, Spotify or Discord when focused.",
                        style = MaterialTheme.typography.labelSmall,
                        color = AnoxColor.TextTertiary,
                    )
                }
                AnoxSwitch(checked = autoSwitch, onCheckedChange = onAutoChange, haptics = haptics)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(AnoxSpace.sm)) {
                TinyButton("Export JSON", haptics, modifier = Modifier.weight(1f)) {
                    clipboard.setPrimaryClip(ClipData.newPlainText("Anox layout", layout.toJson().toString()))
                    haptics.gesture()
                    notice = "Copied layout JSON to clipboard"
                }
                TinyButton("Import JSON", haptics, modifier = Modifier.weight(1f)) {
                    val text = clipboard.primaryClip?.let { clip ->
                        if (clip.itemCount > 0) clip.getItemAt(0).coerceToText(context)?.toString() else null
                    }
                    val imported = text?.let(DeckLayout::fromJson)
                    if (imported != null) {
                        onChange(imported)
                        haptics.gesture()
                        notice = "Imported ${imported.name}"
                    } else {
                        haptics.secondaryClick()
                        notice = "No valid layout JSON on clipboard"
                    }
                }
            }
            if (notice != null) {
                Text(
                    text = notice ?: "",
                    style = MaterialTheme.typography.labelSmall,
                    color = AnoxColor.Accent,
                )
            }
        }
    }
}

private fun replaceStep(
    cellIndex: Int,
    stepIndex: Int,
    step: DeckAction,
    page: DeckPage,
    replacePage: (List<DeckCell>) -> Unit,
) {
    replacePage(
        page.cells.mapIndexed { index, cell ->
            if (index == cellIndex) {
                cell.copy(actions = cell.actions.mapIndexed { i, old -> if (i == stepIndex) step else old })
            } else {
                cell
            }
        },
    )
}

@Composable
private fun StepFields(
    step: DeckAction,
    haptics: Tactile,
    onChange: (DeckAction) -> Unit,
) {
    when (step.kind) {
        ActionKind.Key -> {
            Text(
                text = step.keys.joinToString(" + ") { keyName(it) },
                style = MaterialTheme.typography.labelSmall,
                color = AnoxColor.Accent,
            )
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(AnoxSpace.xs),
            ) {
                PickerKeys.forEach { (label, key) ->
                    TinyButton(label, haptics, modifier = Modifier.width(60.dp)) {
                        val keys = if (step.keys.contains(key)) step.keys - key else step.keys + key
                        onChange(step.copy(keys = keys.take(8)))
                    }
                }
            }
        }

        ActionKind.Text -> InlineField(step.text, { onChange(step.copy(text = it)) }, "Text to type")
        ActionKind.Launch -> {
            InlineField(step.path, { onChange(step.copy(path = it)) }, "C:\\Program Files\\app.exe")
            var argsText by remember { mutableStateOf(step.args.joinToString(" ")) }
            LaunchedEffect(step.args) {
                if (argsText.split(' ').filter { it.isNotEmpty() } != step.args) {
                    argsText = step.args.joinToString(" ")
                }
            }
            InlineField(
                argsText,
                { raw ->
                    argsText = raw
                    onChange(step.copy(args = raw.split(' ').filter { arg -> arg.isNotEmpty() }))
                },
                "Arguments, separated by spaces",
            )
        }

        ActionKind.Shell -> {
            InlineField(step.command, { onChange(step.copy(command = it)) }, "Command (needs --allow-shell)")
            Text(
                text = "Shell actions are refused unless the host was started with --allow-shell.",
                style = MaterialTheme.typography.labelSmall,
                color = AnoxColor.TextTertiary,
            )
        }

        ActionKind.Delay -> InlineField(
            step.ms.toString(),
            { value -> onChange(step.copy(ms = value.toIntOrNull()?.coerceIn(0, 30_000) ?: 0)) },
            "Milliseconds",
        )

        ActionKind.Media -> {
            Text(
                text = step.mediaKey.replace('_', ' ').uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = AnoxColor.Accent,
            )
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(AnoxSpace.xs),
            ) {
                MediaKeys.forEach { key ->
                    TinyButton(
                        label = key.replace('_', ' '),
                        haptics = haptics,
                        modifier = Modifier.width(96.dp),
                    ) { onChange(step.copy(mediaKey = key)) }
                }
            }
        }
    }
}

private const val PREF_AUTO = "deck.autoswitch"
