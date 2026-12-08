package dev.anox.remote.ui.keyboard

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.anox.remote.net.AnoxClient
import dev.anox.remote.ui.Tactile
import dev.anox.remote.ui.controls.AnoxButton
import dev.anox.remote.ui.controls.SectionLabel
import dev.anox.remote.ui.icons.WindowsLogoIcon
import dev.anox.remote.ui.keys.Keys
import dev.anox.remote.ui.theme.AnoxColor
import dev.anox.remote.ui.theme.AnoxMotion
import dev.anox.remote.ui.theme.AnoxRadius
import dev.anox.remote.ui.theme.AnoxSpace
import dev.anox.remote.ui.theme.SurfaceRoleKind
import dev.anox.remote.ui.theme.anoxSurface
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Minimal, borderless matte keyboard surface: defaults to a distraction-free typing bar while
 * letting the user expand/collapse the full extra-key deck (`Extra keys` pill, persisted across
 * launches). Zero IME-triggered layout swaps or heavy per-key stroke borders.
 */
@Composable
fun KeyboardSurface(
    client: AnoxClient,
    haptics: Tactile,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("anox", Context.MODE_PRIVATE) }
    val modsState = remember { mutableStateOf(Mods()) }
    var winHeldDown by remember { mutableStateOf(false) }
    var winLatched by remember { mutableStateOf(false) }
    var winUsedInCombo by remember { mutableStateOf(false) }
    var layer by remember { mutableStateOf(KeyLayer.Nav) }
    var bufferMode by remember { mutableStateOf(false) }
    var showExtraKeys by remember { mutableStateOf(prefs.getBoolean(PREF_EXTRA_KEYS, false)) }
    var hasLiveText by remember { mutableStateOf(false) }
    var clearSignal by remember { mutableStateOf(0) }
    var pasteSignal by remember { mutableStateOf(0) }

    fun consumeModsAfterChord() {
        if (winHeldDown) {
            winUsedInCombo = true
            modsState.value = Mods(win = true)
        } else {
            modsState.value = Mods()
            winLatched = false
        }
    }

    fun send(key: AnoxClient.Key) {
        val keys = modsState.value.keys()
        client.chord(*(keys + key).toTypedArray())
        if (modsState.value.active) consumeModsAfterChord()
        haptics.key()
    }

    fun dispatchSpec(spec: KeySpec) {
        if (spec.key != null) {
            send(spec.key)
        } else if (spec.char != null) {
            val mods = modsState.value
            val typed = if (mods.active) Keys.typed(spec.char) else null
            if (typed != null) {
                val (physical, needsShift) = typed
                val prefix = mods.keys() + if (needsShift && !mods.shift) listOf(Keys.Shift) else emptyList()
                client.chord(*(prefix + physical).toTypedArray())
                consumeModsAfterChord()
            } else {
                if (mods.active) consumeModsAfterChord()
                client.insertText(spec.char.toString())
            }
            haptics.key()
        } else {
            spec.action()
            if (modsState.value.active) consumeModsAfterChord()
            haptics.key()
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = AnoxSpace.lg, vertical = AnoxSpace.sm),
        verticalArrangement = Arrangement.spacedBy(AnoxSpace.sm),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            SectionLabel(
                text = if (bufferMode) "Draft buffer" else "Type to PC",
                modifier = Modifier.weight(1f),
            )
            if (!bufferMode && hasLiveText) {
                SlimHeaderPill(
                    label = "Clear",
                    active = false,
                    haptics = haptics,
                    onClick = {
                        clearSignal++
                        haptics.key()
                    },
                )
            }
            SlimHeaderPill(
                label = "Paste",
                active = false,
                haptics = haptics,
                onClick = { pasteSignal++ },
            )
            SlimHeaderPill(
                label = "Draft",
                active = bufferMode,
                haptics = haptics,
                onClick = { bufferMode = !bufferMode },
            )
            SlimHeaderPill(
                label = if (showExtraKeys) "Hide keys" else "Keys",
                active = showExtraKeys,
                haptics = haptics,
                onClick = {
                    val next = !showExtraKeys
                    showExtraKeys = next
                    prefs.edit().putBoolean(PREF_EXTRA_KEYS, next).apply()
                },
            )
        }

        KeyboardComposePanel(
            client = client,
            haptics = haptics,
            bufferMode = bufferMode,
            modsState = modsState,
            clearSignal = clearSignal,
            pasteSignal = pasteSignal,
            onConsumeMods = ::consumeModsAfterChord,
            onHasLiveTextChange = { if (hasLiveText != it) hasLiveText = it },
        )

        if (!showExtraKeys) {
            Text(
                text = "Keystrokes stream live to PC · Enter sends & clears · Tap Keys for shortcuts",
                style = MaterialTheme.typography.labelSmall,
                color = AnoxColor.TextTertiary,
                modifier = Modifier.padding(horizontal = 2.dp),
            )
        }

        AnimatedVisibility(
            visible = showExtraKeys,
            enter = expandVertically(tween(AnoxMotion.StateChangeMs)) + fadeIn(tween(AnoxMotion.StateChangeMs)),
            exit = shrinkVertically(tween(AnoxMotion.StateChangeMs)) + fadeOut(tween(AnoxMotion.StateChangeMs)),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(AnoxSpace.sm)) {
                // Unified segmented modifier bar (1 clean bar instead of 4 separate borders)
                val mods = modsState.value
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(40.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(AnoxColor.Raised.copy(alpha = 0.78f))
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    UnifiedModSegment("Ctrl", mods.ctrl, haptics) { modsState.value = modsState.value.with(Mod.Ctrl) }
                    UnifiedModSegment("Alt", mods.alt, haptics) { modsState.value = modsState.value.with(Mod.Alt) }
                    UnifiedModSegment("Shift", mods.shift, haptics) { modsState.value = modsState.value.with(Mod.Shift) }
                    WinModSegment(
                        active = mods.win,
                        held = winHeldDown,
                        onPressStart = {
                            val alreadyLatched = winLatched
                            winHeldDown = true
                            winUsedInCombo = false
                            if (alreadyLatched) {
                                winLatched = false
                                modsState.value = modsState.value.copy(win = false)
                                winUsedInCombo = true
                            } else {
                                modsState.value = modsState.value.copy(win = true)
                            }
                            haptics.key()
                            alreadyLatched
                        },
                        onLongHoldReached = {
                            if (!winUsedInCombo) {
                                winLatched = true
                                haptics.gesture()
                            }
                        },
                        onRelease = { wasAlreadyLatched ->
                            winHeldDown = false
                            when {
                                wasAlreadyLatched || winUsedInCombo -> {
                                    modsState.value = modsState.value.copy(win = false)
                                    winLatched = false
                                }
                                winLatched -> {
                                    modsState.value = modsState.value.copy(win = true)
                                }
                                else -> {
                                    val keys = modsState.value.copy(win = false).keys()
                                    client.chord(*(keys + Keys.Win).toTypedArray())
                                    modsState.value = Mods()
                                    haptics.click()
                                }
                            }
                        },
                        modifier = Modifier.weight(1f),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AnoxSpace.sm),
                ) {
                    Text(
                        text = when {
                            winHeldDown || winLatched -> "Hold Win + key (X, E, D) · tap for Start"
                            mods.active -> "Combo armed for next key"
                            else -> "Tap Win for Start · Hold for Win+X"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (mods.active) AnoxColor.Accent else AnoxColor.TextTertiary,
                        maxLines = 1,
                        modifier = Modifier.weight(1f),
                    )
                    LayerSegmentedControl(
                        selected = layer,
                        haptics = haptics,
                        onSelect = { layer = it },
                    )
                }

                KeyboardLayerDeck(
                    client = client,
                    haptics = haptics,
                    layer = layer,
                    onPressSpec = ::dispatchSpec,
                )
            }
        }
    }
}

@Composable
private fun SlimHeaderPill(
    label: String,
    active: Boolean,
    haptics: Tactile,
    onClick: () -> Unit,
) {
    val bg = if (active) AnoxColor.Accent.copy(alpha = 0.22f) else AnoxColor.Overlay
    val tint = if (active) AnoxColor.Accent else AnoxColor.TextSecondary
    Box(
        modifier = Modifier
            .height(28.dp)
            .clip(CircleShape)
            .background(bg)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Button,
            ) {
                haptics.key()
                onClick()
            }
            .padding(horizontal = 11.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
            color = tint,
            maxLines = 1,
            softWrap = false,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun LayerSegmentedControl(
    selected: KeyLayer,
    haptics: Tactile,
    onSelect: (KeyLayer) -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(AnoxColor.Raised.copy(alpha = 0.72f))
            .padding(2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        KeyLayer.entries.forEach { item ->
            val active = item == selected
            Box(
                modifier = Modifier
                    .height(26.dp)
                    .clip(CircleShape)
                    .background(if (active) AnoxColor.Accent.copy(alpha = 0.22f) else Color.Transparent)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        role = Role.Tab,
                    ) {
                        if (!active) {
                            haptics.key()
                            onSelect(item)
                        }
                    }
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = item.label,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                    color = if (active) AnoxColor.Accent else AnoxColor.TextSecondary,
                )
            }
        }
    }
}

@Composable
private fun KeyboardComposePanel(
    client: AnoxClient,
    haptics: Tactile,
    bufferMode: Boolean,
    modsState: MutableState<Mods>,
    clearSignal: Int,
    pasteSignal: Int,
    onConsumeMods: () -> Unit,
    onHasLiveTextChange: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val systemClipboard = remember(context) {
        context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    }
    var field by remember { mutableStateOf(TextFieldValue("")) }
    var lastSynced by remember { mutableStateOf("") }
    var draft by remember { mutableStateOf("") }
    var draftHistory by remember { mutableStateOf<List<String>>(emptyList()) }
    var handledClear by remember { mutableStateOf(clearSignal) }
    var handledPaste by remember { mutableStateOf(pasteSignal) }

    fun resetBuffer() {
        field = TextFieldValue("")
        lastSynced = ""
        onHasLiveTextChange(false)
    }

    fun updateDraft(next: String) {
        if (next == draft) return
        draftHistory = (draftHistory + draft).takeLast(40)
        draft = next
    }

    fun undoDraft() {
        val prev = draftHistory.lastOrNull() ?: return
        draftHistory = draftHistory.dropLast(1)
        draft = prev
        haptics.key()
    }

    fun sendDraft(withEnter: Boolean = false) {
        if (draft.isEmpty()) return
        client.insertText(draft)
        if (withEnter) client.chord(Keys.Enter)
        draft = ""
        draftHistory = emptyList()
        haptics.click()
    }

    fun pastePhoneClipboard() {
        val clipText = systemClipboard.primaryClip
            ?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)
            ?.coerceToText(context)
            ?.toString()
            .orEmpty()
        if (clipText.isEmpty()) return
        if (bufferMode) {
            updateDraft(draft + clipText)
        } else {
            client.insertText(clipText)
            val appended = field.text + clipText
            field = TextFieldValue(appended, TextRange(appended.length))
            lastSynced = appended
            onHasLiveTextChange(appended.isNotEmpty())
        }
        haptics.click()
    }

    LaunchedEffect(clearSignal) {
        if (clearSignal != handledClear) {
            handledClear = clearSignal
            resetBuffer()
        }
    }
    LaunchedEffect(pasteSignal) {
        if (pasteSignal != handledPaste) {
            handledPaste = pasteSignal
            pastePhoneClipboard()
        }
    }

    fun apply(next: TextFieldValue) {
        if (next.composition != null) {
            field = next
            onHasLiveTextChange(next.text.isNotEmpty())
            return
        }
        if (next.text == field.text) {
            field = next
            return
        }
        val edit = TextSync.diff(lastSynced, next.text)
        if (edit.isEmpty) {
            field = next
            return
        }
        if (modsState.value.active) {
            val shortcut = edit.insert.lastOrNull()
                ?.let(Keys::typed)
                ?: if (edit.backspaces > 0 && edit.insert.isEmpty()) Keys.Backspace to false else null
            if (shortcut != null) {
                val (key, _) = shortcut
                val chord = modsState.value.keys()
                client.chord(*(chord + key).toTypedArray())
                onConsumeMods()
                field = TextFieldValue(lastSynced, TextRange(lastSynced.length))
                haptics.key()
                return
            }
            onConsumeMods()
        }

        field = next
        lastSynced = next.text
        onHasLiveTextChange(next.text.isNotEmpty())

        if (edit.backspaces > 0) client.backspace(edit.backspaces)
        if (edit.insert.isNotEmpty()) client.insertText(edit.insert)
        haptics.key()

        if (next.text.codePointCount(0, next.text.length) > MAX_BUFFER) {
            resetBuffer()
        }
    }

    if (bufferMode) {
        Column(verticalArrangement = Arrangement.spacedBy(AnoxSpace.xs)) {
            BasicTextField(
                value = draft,
                onValueChange = ::updateDraft,
                modifier = Modifier.fillMaxWidth(),
                singleLine = false,
                maxLines = 5,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = AnoxColor.TextPrimary),
                cursorBrush = SolidColor(AnoxColor.Accent),
                decorationBox = { inner ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 96.dp)
                            .anoxSurface(
                                fill = AnoxColor.Raised.copy(alpha = 0.82f),
                                borderColor = AnoxColor.Hairline,
                                radius = AnoxRadius.md,
                                role = SurfaceRoleKind.Field,
                                allowShadow = false,
                            )
                            .padding(horizontal = AnoxSpace.lg, vertical = AnoxSpace.md),
                        contentAlignment = Alignment.TopStart,
                    ) {
                        if (draft.isEmpty()) {
                            Text(
                                text = "Compose multi-line text, select/copy/paste, then send.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = AnoxColor.TextTertiary,
                            )
                        }
                        inner()
                    }
                },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(AnoxSpace.xs)) {
                AnoxButton(
                    label = "Undo",
                    onClick = ::undoDraft,
                    haptics = haptics,
                    primary = false,
                    enabled = draftHistory.isNotEmpty(),
                    modifier = Modifier.weight(0.9f),
                )
                AnoxButton(
                    label = "Clear",
                    onClick = {
                        updateDraft("")
                        haptics.key()
                    },
                    haptics = haptics,
                    primary = false,
                    enabled = draft.isNotEmpty(),
                    modifier = Modifier.weight(0.9f),
                )
                AnoxButton(
                    label = "Send",
                    onClick = { sendDraft(withEnter = false) },
                    haptics = haptics,
                    primary = false,
                    enabled = draft.isNotEmpty(),
                    modifier = Modifier.weight(1f),
                )
                AnoxButton(
                    label = "Send + ⏎",
                    onClick = { sendDraft(withEnter = true) },
                    haptics = haptics,
                    enabled = draft.isNotEmpty(),
                    modifier = Modifier.weight(1.3f),
                )
            }
        }
    } else {
        BasicTextField(
            value = field,
            onValueChange = ::apply,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium.copy(color = AnoxColor.TextPrimary),
            cursorBrush = SolidColor(AnoxColor.Accent),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(
                onSend = {
                    client.chord(Keys.Enter)
                    resetBuffer()
                    haptics.key()
                },
            ),
            decorationBox = { inner ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .anoxSurface(
                            fill = AnoxColor.Raised.copy(alpha = 0.82f),
                            borderColor = AnoxColor.Hairline,
                            radius = AnoxRadius.md,
                            role = SurfaceRoleKind.Field,
                            allowShadow = false,
                        )
                        .padding(horizontal = AnoxSpace.lg),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (field.text.isEmpty() && field.composition == null) {
                        Text(
                            text = "Tap to type · Enter sends & clears",
                            style = MaterialTheme.typography.bodyMedium,
                            color = AnoxColor.TextTertiary,
                            maxLines = 1,
                        )
                    }
                    inner()
                }
            },
        )
    }
}

@Composable
private fun KeyboardLayerDeck(
    client: AnoxClient,
    haptics: Tactile,
    layer: KeyLayer,
    onPressSpec: (KeySpec) -> Unit,
) {
    val navPrimaryRow = remember(client) {
        listOf(
            WeightedKey(KeySpec("Esc", Keys.Esc), 0.85f),
            WeightedKey(KeySpec("Tab", Keys.Tab), 1.0f),
            WeightedKey(KeySpec("⌫", Keys.Backspace, repeat = true), 1.15f),
            WeightedKey(KeySpec("⏎ Enter", Keys.Enter), 1.55f, accentTint = true),
        )
    }
    val navClusterRight = remember(client) {
        listOf(
            listOf(KeySpec("Home", Keys.Home), KeySpec("End", Keys.End)),
            listOf(KeySpec("PgUp", Keys.PageUp), KeySpec("PgDn", Keys.PageDown)),
        )
    }
    val quickRow1 = remember(client) {
        listOf(
            KeySpec("Copy", null) { client.chord(Keys.Ctrl, Keys.C) },
            KeySpec("Paste", null) { client.chord(Keys.Ctrl, Keys.V) },
            KeySpec("Undo", null) { client.chord(Keys.Ctrl, Keys.Z) },
            KeySpec("Del", Keys.Delete),
        )
    }
    val quickRow2 = remember(client) {
        listOf(
            KeySpec("All", null) { client.chord(Keys.Ctrl, Keys.A) },
            KeySpec("Find", null) { client.chord(Keys.Ctrl, Keys.F) },
            KeySpec("Switch", null) { client.chord(Keys.Alt, Keys.Tab) },
            KeySpec("Snip", null) { client.chord(Keys.Win, Keys.Shift, Keys.S) },
        )
    }
    val fnRows = remember { listOf(keyRow(0), keyRow(1), keyRow(2)) }
    val numRows = remember(client) {
        listOf(
            listOf(
                WeightedKey(numTextKey("/"), 1f),
                WeightedKey(numTextKey("*"), 1f),
                WeightedKey(numTextKey("-"), 1f),
                WeightedKey(numTextKey("+"), 1f),
            ),
            listOf(
                WeightedKey(numTextKey("7"), 1f),
                WeightedKey(numTextKey("8"), 1f),
                WeightedKey(numTextKey("9"), 1f),
                WeightedKey(KeySpec("⌫", Keys.Backspace, repeat = true), 1f),
            ),
            listOf(
                WeightedKey(numTextKey("4"), 1f),
                WeightedKey(numTextKey("5"), 1f),
                WeightedKey(numTextKey("6"), 1f),
                WeightedKey(numTextKey("="), 1f),
            ),
            listOf(
                WeightedKey(numTextKey("1"), 1f),
                WeightedKey(numTextKey("2"), 1f),
                WeightedKey(numTextKey("3"), 1f),
                WeightedKey(numTextKey("("), 1f),
            ),
            listOf(
                WeightedKey(numTextKey("0"), 2.05f),
                WeightedKey(numTextKey("."), 1f),
                WeightedKey(KeySpec("⏎", Keys.Enter), 1.05f, accentTint = true),
            ),
        )
    }

    when (layer) {
        KeyLayer.Nav -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                navPrimaryRow.forEach { wk ->
                    key(wk.spec.label) {
                        MatteKeycap(
                            spec = wk.spec,
                            onPress = { onPressSpec(wk.spec) },
                            accentTint = wk.accentTint,
                            height = 40.dp,
                            modifier = Modifier.weight(wk.weight),
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(
                    modifier = Modifier
                        .weight(1.38f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(AnoxColor.Raised.copy(alpha = 0.42f))
                        .padding(5.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Spacer(modifier = Modifier.weight(1f))
                        MatteKeycap(
                            spec = KeySpec("↑", Keys.Up, repeat = true),
                            onPress = { onPressSpec(KeySpec("↑", Keys.Up, repeat = true)) },
                            height = 38.dp,
                            radius = 10.dp,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(modifier = Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        MatteKeycap(
                            spec = KeySpec("←", Keys.Left, repeat = true),
                            onPress = { onPressSpec(KeySpec("←", Keys.Left, repeat = true)) },
                            height = 38.dp,
                            radius = 10.dp,
                            modifier = Modifier.weight(1f),
                        )
                        MatteKeycap(
                            spec = KeySpec("↓", Keys.Down, repeat = true),
                            onPress = { onPressSpec(KeySpec("↓", Keys.Down, repeat = true)) },
                            height = 38.dp,
                            radius = 10.dp,
                            modifier = Modifier.weight(1f),
                        )
                        MatteKeycap(
                            spec = KeySpec("→", Keys.Right, repeat = true),
                            onPress = { onPressSpec(KeySpec("→", Keys.Right, repeat = true)) },
                            height = 38.dp,
                            radius = 10.dp,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    navClusterRight.forEachIndexed { rIdx, pair ->
                        key(rIdx) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                pair.forEach { spec ->
                                    key(spec.label) {
                                        MatteKeycap(
                                            spec = spec,
                                            onPress = { onPressSpec(spec) },
                                            height = 42.dp,
                                            radius = 11.dp,
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                quickRow1.forEach { spec ->
                    key(spec.label) {
                        FlatShortcutChip(
                            spec = spec,
                            onPress = { onPressSpec(spec) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                quickRow2.forEach { spec ->
                    key(spec.label) {
                        FlatShortcutChip(
                            spec = spec,
                            onPress = { onPressSpec(spec) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }

        KeyLayer.Fn -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            fnRows.forEachIndexed { rIdx, specs ->
                key(rIdx) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        specs.forEach { spec ->
                            key(spec.label) {
                                MatteKeycap(
                                    spec = spec,
                                    onPress = { onPressSpec(spec) },
                                    height = 42.dp,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
            }
        }

        KeyLayer.Num -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            numRows.forEachIndexed { rIdx, row ->
                key(rIdx) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        row.forEach { wk ->
                            key(wk.spec.label) {
                                MatteKeycap(
                                    spec = wk.spec,
                                    onPress = { onPressSpec(wk.spec) },
                                    accentTint = wk.accentTint,
                                    height = 40.dp,
                                    modifier = Modifier.weight(wk.weight),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun keyRow(start: Int): List<KeySpec> = (0 until 4).map { offset ->
    val index = start * 4 + offset
    KeySpec("F${index + 1}", Keys.function(index))
}

private fun numTextKey(symbol: String): KeySpec =
    KeySpec(symbol, key = null, char = symbol.first())

private enum class KeyLayer(val label: String) {
    Nav("Nav"),
    Fn("Fn"),
    Num("Num"),
}

private data class WeightedKey(
    val spec: KeySpec,
    val weight: Float,
    val accentTint: Boolean = false,
)

@Composable
private fun RowScope.UnifiedModSegment(
    label: String,
    active: Boolean,
    haptics: Tactile,
    onClick: () -> Unit,
) {
    var pressed by remember { mutableStateOf(false) }
    val currentClick by rememberUpdatedState(onClick)
    Box(
        modifier = Modifier
            .weight(1f)
            .height(34.dp)
            .graphicsLayer {
                val s = if (pressed) 0.95f else 1f
                scaleX = s
                scaleY = s
            }
            .matteFill(
                fill = if (active) AnoxColor.Accent else Color.Transparent,
                radius = 11.dp,
            )
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    pressed = true
                    haptics.key()
                    currentClick()
                    try {
                        do {
                            val event = awaitPointerEvent()
                        } while (event.changes.any { it.pressed })
                    } finally {
                        pressed = false
                    }
                }
            }
            .semanticsRole(Role.Button),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
            ),
            color = if (active) {
                AnoxColor.OnAccent.takeIf { it != Color.Transparent && it != AnoxColor.Base } ?: Color.White
            } else {
                AnoxColor.TextPrimary
            },
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun WinModSegment(
    active: Boolean,
    held: Boolean,
    onPressStart: () -> Boolean,
    onLongHoldReached: () -> Unit,
    onRelease: (wasAlreadyLatched: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    var pressed by remember { mutableStateOf(false) }
    val startRef by rememberUpdatedState(onPressStart)
    val longRef by rememberUpdatedState(onLongHoldReached)
    val releaseRef by rememberUpdatedState(onRelease)

    Box(
        modifier = modifier
            .height(34.dp)
            .graphicsLayer {
                val s = if (pressed || held) 0.95f else 1f
                scaleX = s
                scaleY = s
            }
            .matteFill(
                fill = if (active) AnoxColor.Accent else Color.Transparent,
                radius = 11.dp,
            )
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    pressed = true
                    val wasAlreadyLatched = startRef()
                    var longFired = false
                    try {
                        while (true) {
                            val timeout = if (!wasAlreadyLatched && !longFired) 260L else 120L
                            val ev = withTimeoutOrNull(timeout) { awaitPointerEvent() }
                            if (ev == null) {
                                if (!wasAlreadyLatched && !longFired) {
                                    longFired = true
                                    longRef()
                                }
                            } else if (ev.changes.none { it.pressed }) {
                                break
                            }
                        }
                    } finally {
                        pressed = false
                        releaseRef(wasAlreadyLatched)
                    }
                }
            }
            .semanticsRole(Role.Button),
        contentAlignment = Alignment.Center,
    ) {
        WindowsLogoIcon(
            tint = if (active) {
                AnoxColor.OnAccent.takeIf { it != Color.Transparent && it != AnoxColor.Base } ?: Color.White
            } else {
                AnoxColor.TextPrimary
            },
            size = 15.dp,
        )
    }
}

@Composable
private fun MatteKeycap(
    spec: KeySpec,
    onPress: () -> Unit,
    modifier: Modifier = Modifier,
    accentTint: Boolean = false,
    height: Dp = 40.dp,
    radius: Dp = 11.dp,
) {
    var pressed by remember { mutableStateOf(false) }
    val currentPress by rememberUpdatedState(onPress)
    val fillColor = when {
        accentTint -> AnoxColor.Accent.copy(alpha = 0.22f)
        else -> AnoxColor.Overlay
    }
    val textColor = when {
        accentTint -> AnoxColor.Accent
        else -> AnoxColor.TextPrimary
    }

    Box(
        modifier = modifier
            .height(height)
            .graphicsLayer {
                val s = if (pressed) 0.95f else 1f
                scaleX = s
                scaleY = s
            }
            .matteFill(fill = fillColor, radius = radius)
            .pointerInput(spec.repeat) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    pressed = true
                    currentPress()
                    try {
                        if (!spec.repeat) {
                            do {
                                val event = awaitPointerEvent()
                            } while (event.changes.any { it.pressed })
                        } else {
                            var wait = FIRST_REPEAT_MS
                            while (true) {
                                val event = withTimeoutOrNull(wait) { awaitPointerEvent() }
                                if (event == null) {
                                    currentPress()
                                    wait = (wait * REPEAT_RAMP).toLong().coerceAtLeast(MIN_REPEAT_MS)
                                } else if (event.changes.none { it.pressed }) {
                                    break
                                }
                            }
                        }
                    } finally {
                        pressed = false
                    }
                }
            }
            .semanticsRole(Role.Button),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = spec.label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = if (accentTint) FontWeight.SemiBold else FontWeight.Medium,
            ),
            color = textColor,
            maxLines = 1,
        )
    }
}

@Composable
private fun FlatShortcutChip(
    spec: KeySpec,
    onPress: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var pressed by remember { mutableStateOf(false) }
    val currentPress by rememberUpdatedState(onPress)
    Box(
        modifier = modifier
            .height(34.dp)
            .graphicsLayer {
                val s = if (pressed) 0.95f else 1f
                scaleX = s
                scaleY = s
            }
            .matteFill(fill = AnoxColor.Overlay.copy(alpha = 0.65f), radius = 10.dp)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    pressed = true
                    currentPress()
                    try {
                        do {
                            val event = awaitPointerEvent()
                        } while (event.changes.any { it.pressed })
                    } finally {
                        pressed = false
                    }
                }
            }
            .semanticsRole(Role.Button),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = spec.label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
            color = AnoxColor.TextSecondary,
            maxLines = 1,
        )
    }
}

private fun Modifier.matteFill(
    fill: Color,
    radius: Dp,
): Modifier = if (fill == Color.Transparent) {
    this
} else {
    this.drawBehind {
        val r = radius.toPx()
        drawRoundRect(color = fill, cornerRadius = CornerRadius(r, r))
    }
}

private fun Modifier.semanticsRole(role: Role): Modifier =
    this.then(Modifier.semantics { this.role = role })

private data class KeySpec(
    val label: String,
    val key: AnoxClient.Key?,
    val repeat: Boolean = false,
    val char: Char? = null,
    val action: () -> Unit = {},
)

private data class Mods(
    val ctrl: Boolean = false,
    val alt: Boolean = false,
    val shift: Boolean = false,
    val win: Boolean = false,
) {
    val active: Boolean get() = ctrl || alt || shift || win

    fun with(mod: Mod): Mods = when (mod) {
        Mod.Ctrl -> copy(ctrl = !ctrl)
        Mod.Alt -> copy(alt = !alt)
        Mod.Shift -> copy(shift = !shift)
        Mod.Win -> copy(win = !win)
    }

    fun keys(): List<AnoxClient.Key> = buildList {
        if (ctrl) add(Keys.Ctrl)
        if (alt) add(Keys.Alt)
        if (shift) add(Keys.Shift)
        if (win) add(Keys.Win)
    }
}

private enum class Mod { Ctrl, Alt, Shift, Win }

private const val PREF_EXTRA_KEYS = "keys.show_extra"
private const val MAX_BUFFER = 512
private const val FIRST_REPEAT_MS = 420L
private const val MIN_REPEAT_MS = 55L
private const val REPEAT_RAMP = 0.62f
