package dev.anox.remote.ui.touchpad

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.anox.remote.ui.Tactile
import dev.anox.remote.ui.controls.AnoxButton
import dev.anox.remote.ui.controls.AnoxSwitch
import dev.anox.remote.ui.controls.SectionLabel
import dev.anox.remote.ui.theme.AnoxColor
import dev.anox.remote.ui.theme.AnoxRadius
import dev.anox.remote.ui.theme.AnoxSpace
import dev.anox.remote.ui.theme.SurfaceRoleKind
import dev.anox.remote.ui.theme.TabularNumbers
import dev.anox.remote.ui.theme.anoxSurface
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Decluttered touchpad settings and gesture map sheet: grouped subtle cards, single-line toggles,
 * compact inline steppers, and scannable tap-to-cycle gesture bindings.
 */
@Composable
fun TouchpadSettingsSheet(
    config: TouchpadConfig,
    haptics: Tactile,
    onChange: (TouchpadConfig) -> Unit,
    onDismiss: () -> Unit,
) {
    BackHandler(onBack = onDismiss)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.72f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            )
            .padding(AnoxSpace.lg),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 580.dp)
                .anoxSurface(
                    fill = AnoxColor.Raised,
                    borderColor = AnoxColor.Hairline,
                    radius = 22.dp,
                    role = SurfaceRoleKind.Content,
                )
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                )
                .padding(AnoxSpace.lg),
            verticalArrangement = Arrangement.spacedBy(AnoxSpace.md),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Touchpad & gestures",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = AnoxColor.TextPrimary,
                )
                Spacer(modifier = Modifier.weight(1f))
                Text(
                    text = "Reset",
                    style = MaterialTheme.typography.labelSmall,
                    color = AnoxColor.Accent,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) {
                            haptics.gesture()
                            onChange(TouchpadConfig())
                        }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(AnoxSpace.md),
            ) {
                SettingsGroup("Tracking & feel") {
                    CompactToggleRow("Palm rejection", config.palmRejection, haptics) {
                        onChange(config.copy(palmRejection = it))
                    }
                    CompactToggleRow("Natural scroll", config.naturalScroll, haptics) {
                        onChange(config.copy(naturalScroll = it))
                    }
                    CompactToggleRow("Pointer acceleration", config.pointerAcceleration, haptics) {
                        onChange(config.copy(pointerAcceleration = it))
                    }
                    CompactToggleRow("Per-app precision", config.perAppProfile, haptics) {
                        onChange(config.copy(perAppProfile = it))
                    }
                    SpeedStepperRow(
                        title = "Cursor speed",
                        value = config.pointerSpeed,
                        haptics = haptics,
                        onStep = { delta ->
                            val next = ((config.pointerSpeed + delta) * 10f).roundToInt() / 10f
                            onChange(
                                config.copy(
                                    pointerSpeed = next.coerceIn(
                                        TouchpadConfig.MIN_SPEED,
                                        TouchpadConfig.MAX_SPEED,
                                    ),
                                ),
                            )
                        },
                    )
                    SpeedStepperRow(
                        title = "Scroll speed",
                        value = config.scrollSpeed,
                        haptics = haptics,
                        onStep = { delta ->
                            val next = ((config.scrollSpeed + delta) * 10f).roundToInt() / 10f
                            onChange(
                                config.copy(
                                    scrollSpeed = next.coerceIn(
                                        TouchpadConfig.MIN_SPEED,
                                        TouchpadConfig.MAX_SPEED,
                                    ),
                                ),
                            )
                        },
                    )
                }

                SettingsGroup("Gestures & controls") {
                    CompactToggleRow("Double-tap & drag", config.doubleTapDrag, haptics) {
                        onChange(config.copy(doubleTapDrag = it))
                    }
                    CompactToggleRow("One-hand scroll rail", config.oneHandSlider, haptics) {
                        onChange(config.copy(oneHandSlider = it))
                    }
                    CompactToggleRow("Mouse button bar", config.showButtonBar, haptics) {
                        onChange(config.copy(showButtonBar = it))
                    }
                    LongPressThresholdRow(
                        thresholdMs = config.longPressMs,
                        haptics = haptics,
                        onStep = { delta ->
                            val stepped = ((config.longPressMs + delta) / 10) * 10
                            onChange(
                                config.copy(
                                    longPressMs = stepped.coerceIn(
                                        TouchpadConfig.MIN_LONG_PRESS_MS,
                                        TouchpadConfig.MAX_LONG_PRESS_MS,
                                    ),
                                ),
                            )
                        },
                    )
                    PinchModeRow(
                        selected = config.pinchMode,
                        haptics = haptics,
                        onSelect = { onChange(config.copy(pinchMode = it)) },
                    )
                }

                SettingsGroup("Gesture map · tap to cycle") {
                    GestureSlot.entries.forEach { slot ->
                        val current = config.actionFor(slot)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 38.dp)
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                ) {
                                    haptics.key()
                                    onChange(config.withGesture(slot, slot.next(current)))
                                },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = slot.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = AnoxColor.TextPrimary,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = current.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (current == GestureAction.None) AnoxColor.TextTertiary else AnoxColor.Accent,
                            )
                        }
                    }
                }
            }

            AnoxButton(
                label = "Done",
                onClick = onDismiss,
                haptics = haptics,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun SettingsGroup(
    label: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(AnoxSpace.xs)) {
        SectionLabel(label)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(AnoxRadius.md))
                .background(AnoxColor.Overlay.copy(alpha = 0.65f))
                .padding(horizontal = AnoxSpace.md, vertical = AnoxSpace.sm),
            verticalArrangement = Arrangement.spacedBy(AnoxSpace.sm),
            content = content,
        )
    }
}

@Composable
private fun CompactToggleRow(
    title: String,
    checked: Boolean,
    haptics: Tactile,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 34.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AnoxSpace.md),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            color = AnoxColor.TextPrimary,
            modifier = Modifier.weight(1f),
        )
        AnoxSwitch(checked = checked, onCheckedChange = onCheckedChange, haptics = haptics)
    }
}

@Composable
private fun SpeedStepperRow(
    title: String,
    value: Float,
    haptics: Tactile,
    onStep: (Float) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 36.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            color = AnoxColor.TextPrimary,
            modifier = Modifier.weight(1f),
        )
        CompactStepPill(
            label = "−",
            enabled = value > TouchpadConfig.MIN_SPEED + 0.01f,
            onClick = {
                haptics.key()
                onStep(-0.1f)
            },
        )
        Text(
            text = String.format(Locale.US, "%.1f×", value),
            style = MaterialTheme.typography.labelMedium.merge(TabularNumbers),
            color = AnoxColor.TextPrimary,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        CompactStepPill(
            label = "+",
            enabled = value < TouchpadConfig.MAX_SPEED - 0.01f,
            onClick = {
                haptics.key()
                onStep(0.1f)
            },
        )
    }
}

@Composable
private fun LongPressThresholdRow(
    thresholdMs: Int,
    haptics: Tactile,
    onStep: (Int) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 36.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = "Hold delay",
            style = MaterialTheme.typography.labelMedium,
            color = AnoxColor.TextPrimary,
            modifier = Modifier.weight(1f),
        )
        CompactStepPill(
            label = "−",
            enabled = thresholdMs > TouchpadConfig.MIN_LONG_PRESS_MS,
            onClick = {
                haptics.key()
                onStep(-TouchpadConfig.LONG_PRESS_STEP_MS)
            },
        )
        Text(
            text = "$thresholdMs ms",
            style = MaterialTheme.typography.labelSmall.merge(TabularNumbers),
            color = AnoxColor.TextSecondary,
            modifier = Modifier.padding(horizontal = 2.dp),
        )
        CompactStepPill(
            label = "+",
            enabled = thresholdMs < TouchpadConfig.MAX_LONG_PRESS_MS,
            onClick = {
                haptics.key()
                onStep(TouchpadConfig.LONG_PRESS_STEP_MS)
            },
        )
    }
}

@Composable
private fun CompactStepPill(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(32.dp)
            .clip(CircleShape)
            .background(AnoxColor.Raised.copy(alpha = 0.75f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = enabled,
                onClick = onClick,
            ),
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
private fun PinchModeRow(
    selected: PinchMode,
    haptics: Tactile,
    onSelect: (PinchMode) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AnoxSpace.sm),
    ) {
        Text(
            text = "Pinch zoom",
            style = MaterialTheme.typography.labelMedium,
            color = AnoxColor.TextPrimary,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.weight(1f),
        )
        Row(
            modifier = Modifier
                .clip(CircleShape)
                .background(AnoxColor.Raised.copy(alpha = 0.75f))
                .padding(2.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            PinchMode.entries.forEach { mode ->
                val active = mode == selected
                Box(
                    modifier = Modifier
                        .height(28.dp)
                        .clip(CircleShape)
                        .background(if (active) AnoxColor.Accent.copy(alpha = 0.20f) else Color.Transparent)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) {
                            if (!active) {
                                haptics.key()
                                onSelect(mode)
                            }
                        }
                        .padding(horizontal = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = mode.label,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                        color = if (active) AnoxColor.Accent else AnoxColor.TextSecondary,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
