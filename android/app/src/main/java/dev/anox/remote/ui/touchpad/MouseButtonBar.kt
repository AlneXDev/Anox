package dev.anox.remote.ui.touchpad

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.anox.remote.net.AnoxClient
import dev.anox.remote.net.AnoxClient.MouseButton
import dev.anox.remote.ui.Tactile
import dev.anox.remote.ui.theme.AnoxColor
import dev.anox.remote.ui.theme.AnoxMotion
import dev.anox.remote.ui.theme.AnoxRadius
import dev.anox.remote.ui.theme.AnoxSize
import dev.anox.remote.ui.theme.AnoxSpace
import dev.anox.remote.ui.theme.SurfaceRoleKind
import dev.anox.remote.ui.theme.anoxSurface

/**
 * Minimal unified mouse button bar anchored below the touchpad when toggled on.
 *
 * Designed as one hairline-bordered surface divided by 1 dp hairlines rather than a row of
 * boxed buttons. Hardware buttons (`‹`, `L`, middle, `R`, `›`) send real press/release events
 * so holding `L` while steering drags cleanly; the center scroll-lock icon toggles single-finger
 * inertial scrolling.
 */
@Composable
fun MouseButtonBar(
    client: AnoxClient,
    connected: Boolean,
    wheelLock: Boolean,
    onToggleWheelLock: () -> Unit,
    haptics: Tactile,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = AnoxSpace.lg, vertical = AnoxSpace.xs)
            .height(AnoxSize.ButtonHeight)
            .anoxSurface(
                fill = AnoxColor.Raised,
                borderColor = AnoxColor.Hairline,
                radius = AnoxRadius.md,
                role = SurfaceRoleKind.Content,
            )
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HoldSegment(
            button = MouseButton.Back,
            description = "Mouse back",
            connected = connected,
            client = client,
            onPressHaptic = haptics::key,
            modifier = Modifier.weight(0.75f),
        ) { tint ->
            ChevronIcon(left = true, tint = tint)
        }

        HairlineSplit()

        HoldSegment(
            button = MouseButton.Left,
            description = "Left click",
            connected = connected,
            client = client,
            onPressHaptic = haptics::click,
            modifier = Modifier.weight(1.45f),
        ) { tint ->
            Text(
                text = "L",
                style = MaterialTheme.typography.labelLarge,
                color = tint,
            )
        }

        HairlineSplit()

        HoldSegment(
            button = MouseButton.Middle,
            description = "Middle click",
            connected = connected,
            client = client,
            onPressHaptic = haptics::gesture,
            modifier = Modifier.weight(0.8f),
        ) { tint ->
            MiddleClickIcon(tint = tint)
        }

        HairlineSplit()

        ScrollLockSegment(
            active = wheelLock,
            onToggle = {
                haptics.gesture()
                onToggleWheelLock()
            },
            modifier = Modifier.weight(0.8f),
        )

        HairlineSplit()

        HoldSegment(
            button = MouseButton.Right,
            description = "Right click",
            connected = connected,
            client = client,
            onPressHaptic = haptics::secondaryClick,
            modifier = Modifier.weight(1.45f),
        ) { tint ->
            Text(
                text = "R",
                style = MaterialTheme.typography.labelLarge,
                color = tint,
            )
        }

        HairlineSplit()

        HoldSegment(
            button = MouseButton.Forward,
            description = "Mouse forward",
            connected = connected,
            client = client,
            onPressHaptic = haptics::key,
            modifier = Modifier.weight(0.75f),
        ) { tint ->
            ChevronIcon(left = false, tint = tint)
        }
    }
}

@Composable
private fun HairlineSplit() {
    Spacer(Modifier.width(1.dp).height(16.dp).background(AnoxColor.Hairline))
}

@Composable
private fun HoldSegment(
    button: MouseButton,
    description: String,
    connected: Boolean,
    client: AnoxClient,
    onPressHaptic: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (Color) -> Unit,
) {
    var pressed by remember { mutableStateOf(false) }

    DisposableEffect(connected, button) {
        onDispose {
            if (pressed) {
                pressed = false
                if (connected) client.buttonUp(button)
            }
        }
    }

    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.96f else 1f,
        animationSpec = tween(AnoxMotion.PressMs),
        label = "segment-scale",
    )
    val bg by animateColorAsState(
        targetValue = if (pressed) AnoxColor.Accent.copy(alpha = 0.14f) else Color.Transparent,
        animationSpec = tween(AnoxMotion.PressMs),
        label = "segment-bg",
    )
    val tint by animateColorAsState(
        targetValue = if (pressed) AnoxColor.Accent else AnoxColor.TextSecondary,
        animationSpec = tween(AnoxMotion.PressMs),
        label = "segment-tint",
    )

    Box(
        modifier = modifier
            .fillMaxHeight()
            .semantics {
                contentDescription = description
                role = Role.Button
            }
            .background(bg)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .pointerInput(button, connected) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    pressed = true
                    onPressHaptic()
                    if (connected) client.buttonDown(button)
                    waitForUpOrCancellation()
                    if (pressed) {
                        pressed = false
                        if (connected) client.buttonUp(button)
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        content(tint)
    }
}

@Composable
private fun ScrollLockSegment(
    active: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bg by animateColorAsState(
        targetValue = if (active) AnoxColor.Accent.copy(alpha = 0.16f) else Color.Transparent,
        animationSpec = tween(AnoxMotion.StateChangeMs),
        label = "scroll-lock-bg",
    )
    val tint by animateColorAsState(
        targetValue = if (active) AnoxColor.Accent else AnoxColor.TextTertiary,
        animationSpec = tween(AnoxMotion.StateChangeMs),
        label = "scroll-lock-tint",
    )

    Box(
        modifier = modifier
            .fillMaxHeight()
            .semantics {
                contentDescription = if (active) "Disable scroll lock" else "Enable scroll lock"
                role = Role.Switch
            }
            .background(bg)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onToggle,
            ),
        contentAlignment = Alignment.Center,
    ) {
        ScrollLockIcon(tint = tint)
    }
}

@Composable
private fun ChevronIcon(left: Boolean, tint: Color) {
    Canvas(modifier = Modifier.size(14.dp)) {
        val stroke = 1.5.dp.toPx()
        val cx = size.width / 2f
        val cy = size.height / 2f
        val dx = size.width * 0.18f
        val dy = size.height * 0.28f
        val path = Path().apply {
            if (left) {
                moveTo(cx + dx, cy - dy)
                lineTo(cx - dx, cy)
                lineTo(cx + dx, cy + dy)
            } else {
                moveTo(cx - dx, cy - dy)
                lineTo(cx + dx, cy)
                lineTo(cx - dx, cy + dy)
            }
        }
        drawPath(
            path = path,
            color = tint,
            style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

@Composable
private fun MiddleClickIcon(tint: Color) {
    Canvas(modifier = Modifier.size(14.dp)) {
        drawCircle(
            color = tint,
            radius = size.minDimension * 0.22f,
            style = Stroke(width = 1.5.dp.toPx()),
        )
    }
}

@Composable
private fun ScrollLockIcon(tint: Color) {
    Canvas(modifier = Modifier.size(14.dp)) {
        val stroke = 1.5.dp.toPx()
        val cx = size.width / 2f
        val top = size.height * 0.16f
        val bot = size.height * 0.84f
        val wingX = size.width * 0.24f
        val wingY = size.height * 0.20f

        val path = Path().apply {
            // Up chevron
            moveTo(cx - wingX, top + wingY)
            lineTo(cx, top)
            lineTo(cx + wingX, top + wingY)
            // Center vertical track
            moveTo(cx, top + wingY * 0.4f)
            lineTo(cx, bot - wingY * 0.4f)
            // Down chevron
            moveTo(cx - wingX, bot - wingY)
            lineTo(cx, bot)
            lineTo(cx + wingX, bot - wingY)
        }
        drawPath(
            path = path,
            color = tint,
            style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        // Small center tick to read as a locked scroll axis
        drawLine(
            color = tint,
            start = Offset(cx - wingX * 0.65f, size.height / 2f),
            end = Offset(cx + wingX * 0.65f, size.height / 2f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
    }
}
