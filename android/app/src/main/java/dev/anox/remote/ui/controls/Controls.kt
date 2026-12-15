package dev.anox.remote.ui.controls

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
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
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.anox.remote.ui.Tactile
import dev.anox.remote.ui.icons.ClearIcon
import dev.anox.remote.ui.icons.SearchIcon
import dev.anox.remote.ui.theme.GlassLookStyle
import dev.anox.remote.ui.theme.AnoxColor
import dev.anox.remote.ui.theme.AnoxMotion
import dev.anox.remote.ui.theme.AnoxRadius
import dev.anox.remote.ui.theme.AnoxSize
import dev.anox.remote.ui.theme.AnoxSpace
import dev.anox.remote.ui.theme.AnoxStyle
import dev.anox.remote.ui.theme.LocalAnoxNested
import dev.anox.remote.ui.theme.ProvideAnoxNested
import dev.anox.remote.ui.theme.SurfaceRoleKind
import dev.anox.remote.ui.theme.SurfaceStyle
import dev.anox.remote.ui.theme.anoxSurface

/**
 * Primary action button using Anox's `Pulse` deceleration curve ([AnoxMotion]),
 * animated `AccentPressed` fill on primary, `Overlay` tint on secondary press, and `labelLarge` CTA type.
 */
@Composable
fun AnoxButton(
    label: String,
    onClick: () -> Unit,
    haptics: Tactile,
    modifier: Modifier = Modifier,
    primary: Boolean = true,
    enabled: Boolean = true,
    leadingIcon: (@Composable (Color) -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = tween(AnoxMotion.PressMs, easing = AnoxMotion.Pulse),
        label = "button-press",
    )
    val paperInvert = primary && enabled && AnoxStyle.isPaper
    val background by animateColorAsState(
        targetValue = when {
            !enabled -> AnoxColor.Overlay
            paperInvert && pressed -> AnoxColor.TextSecondary
            paperInvert -> AnoxColor.TextPrimary
            primary && pressed -> AnoxColor.AccentPressed
            primary -> AnoxColor.Accent
            pressed -> AnoxColor.Overlay
            else -> AnoxColor.Raised
        },
        animationSpec = tween(AnoxMotion.PressMs, easing = AnoxMotion.Pulse),
        label = "button-bg",
    )
    val content = when {
        !enabled -> AnoxColor.TextTertiary
        paperInvert -> AnoxColor.Base
        primary -> AnoxColor.OnAccent
        else -> AnoxColor.TextPrimary
    }
    val edge = when {
        !enabled -> AnoxColor.Hairline.copy(alpha = 0.5f)
        primary -> AnoxColor.Accent
        else -> AnoxColor.Hairline
    }

    Row(
        modifier = modifier
            .height(AnoxSize.ButtonHeight)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .then(
                when {
                    primary && enabled && AnoxColor.IsFluidGradient -> {
                        val end = lerp(AnoxColor.Accent, AnoxColor.Partner, 0.78f)
                        val startCol = if (pressed) lerp(AnoxColor.Accent, Color.Black, 0.16f) else AnoxColor.Accent
                        val endCol = if (pressed) lerp(end, Color.Black, 0.16f) else end
                        Modifier.background(
                            brush = Brush.linearGradient(listOf(startCol, endCol)),
                            shape = RoundedCornerShape(AnoxRadius.sm),
                        )
                    }
                    primary && enabled && AnoxStyle.isGlass -> {
                        // OnAccent is chosen for an opaque fill, even over a live backdrop.
                        Modifier.background(background, RoundedCornerShape(AnoxRadius.sm))
                    }
                    else -> {
                        Modifier.anoxSurface(
                            fill = background,
                            borderColor = edge,
                            radius = AnoxRadius.sm,
                            pressed = pressed,
                            selected = primary && !AnoxStyle.isBrutal && !AnoxStyle.isSignal,
                        )
                    }
                },
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Button,
            ) {
                haptics.key()
                onClick()
            }
            .padding(horizontal = AnoxSpace.lg),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (leadingIcon != null) {
            leadingIcon(content)
            Spacer(modifier = Modifier.width(AnoxSpace.sm))
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = content,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun ToolbarAction(
    label: String,
    active: Boolean,
    description: String? = null,
    leadingIcon: (@Composable (Color) -> Unit)? = null,
    onClick: () -> Unit,
) {
    val tint = if (active) AnoxColor.Accent else AnoxColor.TextSecondary
    val rim = if (active) AnoxColor.Accent.copy(alpha = 0.50f) else AnoxColor.Hairline.copy(alpha = 0.65f)
    Row(
        modifier = Modifier
            .height(34.dp)
            .clip(RoundedCornerShape(AnoxRadius.sm))
            .background(if (active) AnoxColor.Accent.copy(alpha = 0.14f) else AnoxColor.Raised)
            .border(0.75.dp, rim, RoundedCornerShape(AnoxRadius.sm))
            .semantics { if (description != null) contentDescription = description }
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        leadingIcon?.invoke(tint)
        if (label.isNotEmpty()) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = tint, maxLines = 1)
        }
    }
}

@Composable
internal fun <T> ToolbarModes(
    modes: List<T>,
    selected: T,
    label: (T) -> String,
    modifier: Modifier = Modifier,
    onSelect: (T) -> Unit,
) {
    Row(
        modifier = modifier
            .background(AnoxColor.Raised, RoundedCornerShape(AnoxRadius.sm))
            .border(0.75.dp, AnoxColor.Hairline.copy(alpha = 0.65f), RoundedCornerShape(AnoxRadius.sm))
            .padding(3.dp)
            .horizontalScroll(rememberScrollState())
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        modes.forEach { mode ->
            val active = selected == mode
            Box(
                modifier = Modifier
                    .height(28.dp)
                    .clip(RoundedCornerShape((AnoxRadius.sm - 3.dp).coerceAtLeast(0.dp)))
                    .background(if (active) AnoxColor.Accent.copy(alpha = 0.15f) else Color.Transparent)
                    .selectable(selected = active, role = Role.Tab) { if (!active) onSelect(mode) }
                    .padding(horizontal = 9.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label(mode),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (active) AnoxColor.Accent else AnoxColor.TextSecondary,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * Compact hairline-bordered action pill for surface headers and contextual toggles.
 * Suppresses stacked shadows automatically when inside a panel (`LocalAnoxNested`).
 */
@Composable
fun AnoxPillChip(
    label: String,
    active: Boolean,
    haptics: Tactile,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    accentWhenInactive: Boolean = false,
    danger: Boolean = false,
    floating: Boolean = false,
    leadingIcon: (@Composable (Color) -> Unit)? = null,
) {
    val nested = LocalAnoxNested.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.96f else 1f,
        animationSpec = tween(AnoxMotion.PressMs, easing = AnoxMotion.Pulse),
        label = "pill-press",
    )
    val activeTint = if (danger) AnoxColor.Danger else AnoxColor.Accent
    val paperInvert = active && !danger && AnoxStyle.isPaper
    val bg = when {
        paperInvert -> AnoxColor.TextPrimary
        active -> activeTint.copy(alpha = 0.16f)
        pressed -> AnoxColor.Hairline.copy(alpha = 0.5f)
        else -> AnoxColor.Overlay
    }
    val borderColor = if (paperInvert) {
        AnoxColor.TextPrimary
    } else if (active) {
        activeTint.copy(alpha = 0.65f)
    } else {
        AnoxColor.Hairline
    }
    val textColor = when {
        paperInvert -> AnoxColor.Base
        active -> activeTint
        accentWhenInactive -> AnoxColor.Accent
        else -> AnoxColor.TextSecondary
    }

    Row(
        modifier = modifier
            .heightIn(min = 34.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .anoxSurface(
                fill = bg,
                borderColor = borderColor,
                radius = 999.dp,
                pressed = pressed,
                selected = active,
                allowShadow = floating && !nested,
                role = if (floating && !nested) SurfaceRoleKind.Floating else SurfaceRoleKind.Control,
                nested = nested,
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
            ) {
                haptics.key()
                onClick()
            }
            .padding(horizontal = AnoxSpace.md, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AnoxSpace.xs),
    ) {
        if (leadingIcon != null) {
            leadingIcon(textColor)
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = textColor,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Focus-reactive search / input strip with leading glyph and instant clear button.
 */
@Composable
fun AnoxInputField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    haptics: Tactile,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    showSearchIcon: Boolean = false,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    var focused by remember { mutableStateOf(false) }
    val borderColor by animateColorAsState(
        targetValue = if (focused) AnoxColor.Accent else AnoxColor.Hairline,
        animationSpec = tween(AnoxMotion.StateChangeMs, easing = AnoxMotion.Pulse),
        label = "input-focus",
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(AnoxSize.FieldHeight)
            .anoxSurface(
                fill = AnoxColor.Overlay,
                borderColor = borderColor,
                radius = AnoxRadius.sm,
                selected = focused,
                allowShadow = false,
                role = SurfaceRoleKind.Field,
            )
            .padding(horizontal = AnoxSpace.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AnoxSpace.sm),
    ) {
        if (showSearchIcon) {
            SearchIcon(tint = if (focused) AnoxColor.Accent else AnoxColor.TextTertiary)
        }
        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (value.isEmpty()) {
                Text(
                    text = placeholder,
                    style = MaterialTheme.typography.bodyMedium,
                    color = AnoxColor.TextTertiary,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                enabled = enabled,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = AnoxColor.TextPrimary),
                cursorBrush = SolidColor(AnoxColor.Accent),
                keyboardOptions = keyboardOptions,
                keyboardActions = keyboardActions,
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { focused = it.isFocused },
            )
        }
        if (value.isNotEmpty() && enabled) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClickLabel = "Clear input",
                    ) {
                        haptics.key()
                        onValueChange("")
                    },
                contentAlignment = Alignment.Center,
            ) {
                ClearIcon(tint = AnoxColor.TextTertiary)
            }
        }
    }
}

/**
 * Style-aware toggle (`52 x 32 dp`):
 * - In `Solid`: crisp 2 dp outline when off, thumb grows `16 dp -> 24 dp` as it slides.
 * - In `Glass` / `Soft` / `Brutal` / `Paper` / `Signal`: both track and `24 dp` circular thumb
 *   are styled consistently via `anoxSurface(nested = true)` with `Pulse` easing.
 */
@Composable
fun AnoxSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    haptics: Tactile,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val style = AnoxStyle.surfaceStyle
    val ownSolid = style == SurfaceStyle.Solid
    val trackW = AnoxSize.ToggleWidth
    val trackH = AnoxSize.ToggleHeight
    val onThumbSize = AnoxSize.ToggleKnob

    val trackTarget = when {
        !enabled -> AnoxColor.TextTertiary.copy(alpha = 0.28f)
        checked -> AnoxColor.Accent
        else -> AnoxColor.Overlay
    }
    val thumbTarget = when {
        !enabled -> if (checked) AnoxColor.TextSecondary else AnoxColor.TextTertiary
        checked -> AnoxColor.OnAccent
        else -> AnoxColor.TextSecondary
    }
    val trackColor by animateColorAsState(
        targetValue = trackTarget,
        animationSpec = tween(AnoxMotion.StateChangeMs, easing = AnoxMotion.Pulse),
        label = "switch-track",
    )
    val thumbColor by animateColorAsState(
        targetValue = thumbTarget,
        animationSpec = tween(AnoxMotion.StateChangeMs, easing = AnoxMotion.Pulse),
        label = "switch-thumb-color",
    )
    val thumbSize by animateDpAsState(
        targetValue = if (ownSolid && !checked) (trackH / 2) else onThumbSize,
        animationSpec = tween(AnoxMotion.StateChangeMs, easing = AnoxMotion.Pulse),
        label = "switch-thumb-size",
    )
    val thumbCenterX by animateDpAsState(
        targetValue = if (checked) trackW - (trackH / 2) else (trackH / 2),
        animationSpec = tween(AnoxMotion.StateChangeMs, easing = AnoxMotion.Pulse),
        label = "switch-thumb-x",
    )
    val outlineTarget = if (!checked) AnoxColor.Hairline else Color.Transparent
    val outlineColor by animateColorAsState(
        targetValue = outlineTarget,
        animationSpec = tween(AnoxMotion.StateChangeMs, easing = AnoxMotion.Pulse),
        label = "switch-outline",
    )

    val trackModifier = if (ownSolid) {
        Modifier
            .size(width = trackW, height = trackH)
            .clip(CircleShape)
            .background(trackColor)
            .then(
                if (outlineColor.alpha > 0f) {
                    Modifier.border(width = 1.75.dp, color = outlineColor, shape = CircleShape)
                } else {
                    Modifier
                },
            )
    } else {
        Modifier
            .size(width = trackW, height = trackH)
            .anoxSurface(
                fill = trackColor,
                borderColor = if (checked) AnoxColor.Accent else AnoxColor.Hairline,
                radius = 999.dp,
                selected = checked,
                allowShadow = false,
                nested = true,
            )
    }

    Box(
        modifier = modifier
            .heightIn(min = AnoxSize.MinTouchTarget)
            .width(trackW)
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onValueChange = {
                    haptics.key()
                    onCheckedChange(it)
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(modifier = trackModifier) {
            Box(
                modifier = Modifier
                    .offset(x = thumbCenterX - (thumbSize / 2), y = (trackH - thumbSize) / 2)
                    .size(thumbSize)
                    .then(
                        if (ownSolid) {
                            Modifier.background(thumbColor, CircleShape)
                        } else {
                            Modifier.anoxSurface(
                                fill = thumbColor,
                                borderColor = Color.White.copy(alpha = if (checked) 0.45f else 0.16f),
                                radius = 999.dp,
                                selected = false,
                                allowShadow = false,
                                nested = true,
                            )
                        },
                    ),
            )
        }
    }
}

/**
 * Calm section caption (`KitSectionLabel`) with optional trailing meta text (`12.5 sp` secondary,
 * uppercased under Brutal/Paper engraved styles).
 */
@Composable
fun SectionLabel(
    text: String,
    modifier: Modifier = Modifier,
    trailing: String? = null,
    trailingColor: Color = AnoxColor.Accent,
) {
    val shown = if (AnoxStyle.monoLabels) text.uppercase() else text
    if (trailing.isNullOrBlank()) {
        Text(
            text = shown,
            modifier = modifier,
            style = MaterialTheme.typography.labelMedium,
            color = AnoxColor.TextSecondary,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    } else {
        Row(
            modifier = modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AnoxSpace.sm),
        ) {
            Text(
                text = shown,
                modifier = Modifier.weight(1f, fill = false),
                style = MaterialTheme.typography.labelMedium,
                color = AnoxColor.TextSecondary,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.weight(0.001f))
            Text(
                text = if (AnoxStyle.monoLabels) trailing.uppercase() else trailing,
                style = MaterialTheme.typography.labelMedium,
                color = trailingColor,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Inset 1 px hairline separator (`KitRowGroup` / `HairlineColumn` pattern). */
@Composable
fun AnoxGroupDivider(
    insetStart: Dp = 0.dp,
    insetEnd: Dp = 0.dp,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = insetStart, end = insetEnd)
            .height(1.dp)
            .background(AnoxColor.Hairline.copy(alpha = if (AnoxStyle.isGlass) 0.55f else 0.78f)),
    )
}

/**
 * Grouped settings/control card:
 * puts related rows inside one softly-shadowed surface container with automatic `ProvideAnoxNested(true)`
 * so child controls never double-stack shadows or heavy glass rims.
 */
@Composable
fun AnoxSectionCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val glassExtra = if (AnoxStyle.isGlass) 2.dp else 0.dp
    Column(
        modifier = modifier
            .fillMaxWidth()
            .anoxSurface(
                fill = AnoxColor.Raised,
                borderColor = AnoxColor.Hairline,
                radius = AnoxRadius.md,
                role = SurfaceRoleKind.Content,
            )
            .padding(horizontal = AnoxSpace.lg + glassExtra, vertical = AnoxSpace.md + glassExtra),
        verticalArrangement = Arrangement.spacedBy(AnoxSpace.md),
    ) {
        ProvideAnoxNested(true) {
            content()
        }
    }
}

/**
 * Flat borderless list container:
 * one outer surface frame with zero internal padding overhead so rows run edge-to-edge cleanly
 * separated by [AnoxGroupDivider] hairlines.
 */
@Composable
fun AnoxRowGroup(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .anoxSurface(
                fill = AnoxColor.Raised,
                borderColor = AnoxColor.Hairline,
                radius = AnoxRadius.md,
                role = SurfaceRoleKind.Content,
            )
            .clip(RoundedCornerShape(AnoxRadius.md)),
    ) {
        ProvideAnoxNested(true) {
            content()
        }
    }
}

/**
 * One virtualized row slice of a grouped panel (`KitPaneCell` pattern) for long `LazyColumn`s:
 * paints only the side edges (plus top/bottom arcs at the group caps) and inset hairline so 60+ rows
 * scroll at 120 Hz without eagerly laying out offscreen items.
 */
@Composable
fun AnoxGroupedLazySlice(
    isFirst: Boolean,
    isLast: Boolean,
    insetStart: Dp = AnoxSpace.lg,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val radius = AnoxRadius.md
    val shape = RoundedCornerShape(
        topStart = if (isFirst) radius else 0.dp,
        topEnd = if (isFirst) radius else 0.dp,
        bottomStart = if (isLast) radius else 0.dp,
        bottomEnd = if (isLast) radius else 0.dp,
    )
    val darkTheme = AnoxColor.Base.red * 0.21f + AnoxColor.Base.green * 0.72f + AnoxColor.Base.blue * 0.07f < 0.5f
    val isGlass = AnoxStyle.isGlass
    val glassFactor = when (AnoxStyle.glassLook) {
        GlassLookStyle.Glossy -> 1f
        GlassLookStyle.Clear -> 0.72f
        GlassLookStyle.Frosted -> 1.32f
    }
    val sliceFill = if (isGlass) {
        val smoke = if (darkTheme) lerp(AnoxColor.Base, Color.White, 0.06f) else lerp(AnoxColor.Raised, Color.White, 0.25f)
        val a = (if (AnoxStyle.liveBackgroundActive) (if (darkTheme) 0.20f else 0.26f) else (if (darkTheme) 0.46f else 0.60f)) * glassFactor
        smoke.copy(alpha = a.coerceAtMost(0.92f))
    } else {
        AnoxColor.Raised
    }
    val rimColor = if (isGlass) {
        Color.White.copy(alpha = if (darkTheme) 0.14f else 0.36f)
    } else if (AnoxStyle.isBrutal) {
        AnoxColor.TextPrimary
    } else {
        AnoxColor.Hairline.copy(alpha = 0.55f)
    }
    val rimWidth = if (AnoxStyle.isBrutal) 2.dp else 0.85.dp

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(sliceFill, shape)
            .drawBehind {
                val stroke = rimWidth.toPx()
                val half = stroke * 0.5f
                val rPx = radius.toPx()
                // Top edge / corner arcs
                if (isFirst) {
                    drawLine(rimColor, Offset(rPx, half), Offset(size.width - rPx, half), stroke)
                }
                // Left & right side edges matching outer container
                val yTop = if (isFirst) rPx else 0f
                val yBot = if (isLast) size.height - rPx else size.height
                drawLine(rimColor, Offset(half, yTop), Offset(half, yBot), stroke)
                drawLine(rimColor, Offset(size.width - half, yTop), Offset(size.width - half, yBot), stroke)
                if (isLast) {
                    drawLine(rimColor, Offset(rPx, size.height - half), Offset(size.width - rPx, size.height - half), stroke)
                }
            },
    ) {
        if (!isFirst) {
            AnoxGroupDivider(insetStart = insetStart)
        }
        ProvideAnoxNested(true) {
            content()
        }
    }
}
