package dev.anox.remote.ui.onboarding

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.anox.remote.ui.theme.AnoxColor
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val SmoothSettleEasing = CubicBezierEasing(0.16f, 1.0f, 0.30f, 1.0f)

/**
 * Translucent frosted-glass startup animation that inherits the user's active theme palette
 * and choreographs a silky 120fps handoff into the live app surface.
 */
@Composable
fun SplashOverlay(
    reducedMotion: Boolean,
    onRevealProgress: (Float) -> Unit,
    onFinished: () -> Unit,
) {
    val tokens = AnoxColor.active
    val isDark = tokens.base.luminance() < 0.5f

    val badgeScale = remember { Animatable(if (reducedMotion) 1f else 0.72f) }
    val badgeAlpha = remember { Animatable(if (reducedMotion) 1f else 0f) }
    val ribbonReveal = remember { Animatable(if (reducedMotion) 1f else 0f) }
    val wingReveal = remember { Animatable(if (reducedMotion) 1f else 0f) }
    val glintSweep = remember { Animatable(-0.6f) }
    val wordmarkAlpha = remember { Animatable(if (reducedMotion) 1f else 0f) }

    val logoExitProgress = remember { Animatable(0f) }
    val veilAlpha = remember { Animatable(1f) }

    LaunchedEffect(reducedMotion) {
        onRevealProgress(0f)
        if (reducedMotion) {
            delay(180)
            veilAlpha.animateTo(0f, tween(220, easing = LinearOutSlowInEasing)) {
                onRevealProgress(1f - value)
            }
            onRevealProgress(1f)
            onFinished()
            return@LaunchedEffect
        }

        coroutineScope {
            launch {
                badgeAlpha.animateTo(1f, tween(220, easing = LinearOutSlowInEasing))
            }
            launch {
                badgeScale.animateTo(
                    targetValue = 1f,
                    animationSpec = spring(
                        dampingRatio = 0.74f,
                        stiffness = Spring.StiffnessMediumLow,
                    ),
                )
            }
            launch {
                delay(110)
                ribbonReveal.animateTo(1f, tween(290, easing = FastOutSlowInEasing))
            }
            launch {
                delay(280)
                wingReveal.animateTo(1f, tween(240, easing = FastOutSlowInEasing))
            }
            launch {
                delay(280)
                glintSweep.animateTo(1.6f, tween(580, easing = FastOutSlowInEasing))
            }
            launch {
                delay(340)
                wordmarkAlpha.animateTo(1f, tween(320, easing = LinearOutSlowInEasing))
            }
        }

        delay(560)

        // Choreographed exit: mark glides softly up & fades just ahead of the translucent veil
        coroutineScope {
            launch {
                logoExitProgress.animateTo(1f, tween(340, easing = FastOutSlowInEasing))
            }
            launch {
                delay(70)
                veilAlpha.animateTo(0f, tween(520, easing = SmoothSettleEasing)) {
                    onRevealProgress(1f - value)
                }
            }
        }
        onRevealProgress(1f)
        onFinished()
    }

    val interaction = remember { MutableInteractionSource() }
    val frostTop = lerp(tokens.raised, if (isDark) Color.White else tokens.accent, 0.09f)
    val frostMid = tokens.base
    val frostBottom = lerp(tokens.base, tokens.accent, if (isDark) 0.16f else 0.09f)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                alpha = veilAlpha.value
            }
            .background(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        frostTop.copy(alpha = if (isDark) 0.76f else 0.84f),
                        frostMid.copy(alpha = if (isDark) 0.84f else 0.90f),
                        frostBottom.copy(alpha = if (isDark) 0.88f else 0.92f),
                    ),
                ),
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = {},
            ),
        contentAlignment = Alignment.Center,
    ) {
        val logoFade = 1f - logoExitProgress.value
        val logoLiftPx = logoExitProgress.value

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.graphicsLayer {
                alpha = logoFade
                translationY = -logoLiftPx * 14.dp.toPx()
                val exitScale = 1f + logoLiftPx * 0.04f
                scaleX = exitScale
                scaleY = exitScale
            },
        ) {
            Canvas(
                modifier = Modifier
                    .size(96.dp)
                    .graphicsLayer {
                        alpha = badgeAlpha.value
                        scaleX = badgeScale.value
                        scaleY = badgeScale.value
                    },
            ) {
                val w = size.width
                val h = size.height

                fun px(u: Float) = w * u
                fun py(v: Float) = h * v

                val primaryRibbon = Path().apply {
                    moveTo(px(0.245f), py(0.725f))
                    lineTo(px(0.460f), py(0.255f))
                    quadraticTo(px(0.500f), py(0.185f), px(0.540f), py(0.255f))
                    lineTo(px(0.632f), py(0.455f))
                    quadraticTo(px(0.646f), py(0.485f), px(0.614f), py(0.500f))
                    lineTo(px(0.515f), py(0.415f))
                    quadraticTo(px(0.495f), py(0.398f), px(0.478f), py(0.432f))
                    lineTo(px(0.365f), py(0.725f))
                    quadraticTo(px(0.355f), py(0.760f), px(0.305f), py(0.760f))
                    quadraticTo(px(0.235f), py(0.760f), px(0.245f), py(0.725f))
                    close()
                }

                val secondaryWing = Path().apply {
                    moveTo(px(0.578f), py(0.572f))
                    lineTo(px(0.654f), py(0.532f))
                    quadraticTo(px(0.678f), py(0.520f), px(0.692f), py(0.555f))
                    lineTo(px(0.755f), py(0.725f))
                    quadraticTo(px(0.765f), py(0.760f), px(0.695f), py(0.760f))
                    lineTo(px(0.642f), py(0.760f))
                    quadraticTo(px(0.625f), py(0.760f), px(0.614f), py(0.725f))
                    lineTo(px(0.568f), py(0.605f))
                    quadraticTo(px(0.556f), py(0.584f), px(0.578f), py(0.572f))
                    close()
                }

                val primaryTop = tokens.textPrimary
                val primaryEnd = lerp(tokens.textPrimary, tokens.textSecondary, 0.35f)
                val wingStart = lerp(tokens.textSecondary, tokens.accent, 0.25f)
                val wingEnd = tokens.textSecondary.copy(alpha = 0.72f)

                val rProgress = ribbonReveal.value
                if (rProgress > 0.01f) {
                    val clipTop = h * (0.80f * (1f - rProgress))
                    val ribbonShift = (1f - rProgress) * 6.dp.toPx()
                    clipRect(left = 0f, top = clipTop, right = w, bottom = h) {
                        withTransform({
                            translate(top = ribbonShift)
                        }) {
                            drawPath(
                                primaryRibbon,
                                brush = Brush.linearGradient(
                                    colors = listOf(primaryTop, primaryEnd),
                                    start = Offset(px(0.50f), py(0.20f)),
                                    end = Offset(px(0.30f), py(0.78f)),
                                ),
                                alpha = rProgress.coerceIn(0f, 1f),
                            )

                            val sweep = glintSweep.value
                            if (sweep in -0.55f..1.55f) {
                                clipPath(primaryRibbon) {
                                    drawRect(
                                        brush = Brush.linearGradient(
                                            colors = listOf(
                                                Color.Transparent,
                                                Color.White.copy(alpha = if (isDark) 0.65f else 0.85f),
                                                Color.Transparent,
                                            ),
                                            start = Offset(w * (sweep - 0.30f), 0f),
                                            end = Offset(w * (sweep + 0.12f), h),
                                        ),
                                    )
                                }
                            }
                        }
                    }
                }

                val wProgress = wingReveal.value
                if (wProgress > 0.01f) {
                    val shift = (1f - wProgress) * 5.dp.toPx()
                    withTransform({
                        translate(left = -shift, top = -shift)
                    }) {
                        drawPath(
                            secondaryWing,
                            brush = Brush.linearGradient(
                                colors = listOf(wingStart, wingEnd),
                                start = Offset(px(0.52f), py(0.55f)),
                                end = Offset(px(0.76f), py(0.78f)),
                            ),
                            alpha = wProgress.coerceIn(0f, 1f),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = "ANOX",
                color = tokens.textPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 6.sp,
                modifier = Modifier.graphicsLayer {
                    val t = wordmarkAlpha.value
                    alpha = t
                    translationY = (1f - t) * 8.dp.toPx()
                },
            )
        }
    }
}
