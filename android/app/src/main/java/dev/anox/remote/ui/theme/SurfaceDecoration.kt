package dev.anox.remote.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.shadow.Shadow as ComposeShadow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp

/**
 * Semantic surface weight controlling frost opacity, Gaussian shadow depth, and specular shine intensity.
 */
enum class SurfaceRoleKind {
    /** In-flow cards, row groups, panels (frosted backdrop + 18–26% smoked Glass over live BG). */
    Content,
    /** Buttons, chips, toggles. */
    Control,
    /** Header pills, floating dock capsule, toasts (blurred chrome backdrop + deep Gaussian shadow + shine). */
    Floating,
    /** Modal sheets & dialogs (`88–94%` frosted Glass + Gaussian shadow so underlying text stays legible). */
    Modal,
    /** Input fields & text boxes. */
    Field,
}

/**
 * Applies the active [AnoxStyle] visual treatment cleanly:
 * - Real GPU Gaussian outer shadow (`Modifier.dropShadow`, `nested` suppresses stacked shadows).
 * - Live frosted backdrop sampling (`bgFrostedLayer` / `chromeFrostedLayer` from [LocalAnoxGlassBackdrop]) in `Glass` mode.
 * - Specular Glass Shine (diagonal lit fill, top sheen wash, radial corner specular arc,
 *   25%-peaked inner top glint line, two-lit-arc rim).
 */
@Composable
fun Modifier.anoxSurface(
    fill: Color,
    borderColor: Color = AnoxColor.Hairline,
    radius: Dp = AnoxRadius.sm,
    pressed: Boolean = false,
    selected: Boolean = false,
    shadowColor: Color = AnoxColor.TextPrimary,
    allowShadow: Boolean = true,
    role: SurfaceRoleKind = SurfaceRoleKind.Control,
    nested: Boolean = LocalAnoxNested.current,
): Modifier {
    val style = AnoxStyle.surfaceStyle
    val shape = RoundedCornerShape(radius)
    val darkTheme = AnoxColor.Base.red * 0.21f + AnoxColor.Base.green * 0.72f + AnoxColor.Base.blue * 0.07f < 0.5f

    if (style == SurfaceStyle.Solid) {
        val subtleBorder = if (selected) borderColor else borderColor.copy(alpha = if (nested) 0.34f else 0.55f)
        val drawSolidShadow = allowShadow && !nested && !pressed &&
            (role == SurfaceRoleKind.Floating || role == SurfaceRoleKind.Modal)
        val solidBase = if (drawSolidShadow) {
            this.dropShadow(
                shape = shape,
                shadow = ComposeShadow(
                    radius = 22.dp,
                    color = Color.Black.copy(alpha = if (darkTheme) 0.42f else 0.14f),
                    spread = (-4).dp,
                    offset = DpOffset(0.dp, 8.dp),
                ),
            )
        } else {
            this
        }
        return solidBase.drawWithCache {
            val rPx = radius.toPx().coerceAtMost(minOf(size.width, size.height) * 0.5f)
            val cr = CornerRadius(rPx, rPx)
            val strokePx = if (selected) 1.dp.toPx() else 0.75.dp.toPx()
            onDrawBehind {
                if (fill.alpha > 0f) {
                    drawRoundRect(color = fill, cornerRadius = cr)
                }
                if (subtleBorder.alpha > 0f) {
                    drawRoundRect(
                        color = subtleBorder,
                        cornerRadius = cr,
                        style = Stroke(width = strokePx),
                    )
                }
            }
        }
    }

    val backdrop = LocalAnoxGlassBackdrop.current
    val canFrost = style == SurfaceStyle.Glass && backdrop != null && !nested
    val posAnchor = remember(canFrost) { FrostAnchor() }

    val glassPreset = AnoxStyle.glassLook
    val glassTintFactor = when (glassPreset) {
        GlassLookStyle.Glossy -> 1f
        GlassLookStyle.Clear -> 0.72f
        GlassLookStyle.Frosted -> 1.32f
    }
    val glassSpecScale = when (glassPreset) {
        GlassLookStyle.Glossy -> 1f
        GlassLookStyle.Clear -> 0.80f
        GlassLookStyle.Frosted -> 0.65f
    } * if (nested) 0.62f else 1f
    val glassGlintShare = when (glassPreset) {
        GlassLookStyle.Glossy, GlassLookStyle.Clear -> 0.75f
        GlassLookStyle.Frosted -> 0.60f
    }

    val targetFill = if (style == SurfaceStyle.Glass && fill.alpha > 0.04f) {
        val live = AnoxStyle.liveBackgroundActive
        val smoke = if (darkTheme) {
            lerp(AnoxColor.Base, Color.White, 0.06f)
        } else {
            lerp(AnoxColor.Raised, Color.White, 0.25f)
        }
        val baseAlpha = when (role) {
            SurfaceRoleKind.Modal -> if (darkTheme) 0.88f else 0.94f
            SurfaceRoleKind.Floating -> (if (darkTheme) 0.58f else 0.72f) * glassTintFactor
            SurfaceRoleKind.Content -> (if (live) (if (darkTheme) 0.20f else 0.26f) else (if (darkTheme) 0.46f else 0.60f)) * glassTintFactor
            SurfaceRoleKind.Field -> (if (live) (if (darkTheme) 0.18f else 0.24f) else (if (darkTheme) 0.42f else 0.56f)) * glassTintFactor
            SurfaceRoleKind.Control -> (if (live) (if (darkTheme) 0.22f else 0.28f) else (if (darkTheme) 0.48f else 0.62f)) * glassTintFactor
        }
        val lift = (if (selected) 0.14f else 0f) + (if (pressed) 0.08f else 0f)
        val targetAlpha = (baseAlpha + lift).coerceAtMost(0.92f)
        when {
            selected && fill.alpha > 0.90f && fill != AnoxColor.Raised && fill != AnoxColor.Overlay ->
                lerp(smoke, fill, if (darkTheme) 0.55f else 0.65f).copy(alpha = (targetAlpha + 0.16f).coerceAtMost(0.88f))
            selected ->
                lerp(smoke, AnoxColor.Accent, if (darkTheme) 0.24f else 0.16f).copy(alpha = targetAlpha)
            else ->
                smoke.copy(alpha = targetAlpha)
        }
    } else {
        fill
    }

    // 120 ms Glass press/state fade & 200 ms style fade matching `rememberSurfaceFade`
    val fadeMs = if (AnoxMotion.reducedMotion || AnoxStyle.motionLevel == MotionLevel.Off) {
        0
    } else if (style == SurfaceStyle.Glass) {
        120
    } else {
        80
    }
    val effectiveFill by animateColorAsState(
        targetValue = targetFill,
        animationSpec = tween(fadeMs, easing = AnoxMotion.Pulse),
        label = "surface-fill-fade",
    )

    val edgeWidth = when {
        style == SurfaceStyle.Soft && !selected -> 0.5.dp
        style == SurfaceStyle.Brutal -> if (nested) 1.5.dp else 2.dp
        style == SurfaceStyle.Signal -> 1.5.dp
        style == SurfaceStyle.Paper -> if (selected) 1.5.dp else 1.dp
        style == SurfaceStyle.Glass && selected -> 1.25.dp
        style == SurfaceStyle.Glass && nested && !selected -> 0.75.dp
        else -> 1.dp
    }
    val edgeColor = when {
        style == SurfaceStyle.Brutal -> if (selected) AnoxColor.Accent else AnoxColor.TextPrimary
        style == SurfaceStyle.Soft && !selected -> AnoxColor.TextPrimary.copy(alpha = if (nested) 0.06f else 0.09f)
        style == SurfaceStyle.Paper && !selected -> AnoxColor.TextPrimary.copy(alpha = 0.35f)
        else -> borderColor
    }

    val hardShadowDp = if (allowShadow && !nested && !pressed && !selected) {
        when (style) {
            SurfaceStyle.Brutal -> 3.dp
            SurfaceStyle.Signal -> 2.5.dp
            else -> 0.dp
        }
    } else {
        0.dp
    }

    val drawFloatingShadow = allowShadow && !nested && !pressed &&
        (role == SurfaceRoleKind.Floating || role == SurfaceRoleKind.Modal) &&
        (style == SurfaceStyle.Glass || style == SurfaceStyle.Soft)
    val drawContentShadow = allowShadow && !nested && !pressed && role == SurfaceRoleKind.Content &&
        (style == SurfaceStyle.Glass || style == SurfaceStyle.Soft)

    val gaussianShadow = when {
        drawFloatingShadow -> ComposeShadow(
            radius = 28.dp,
            color = Color.Black.copy(alpha = if (darkTheme) (if (style == SurfaceStyle.Glass) 0.44f else 0.26f) else 0.16f),
            spread = (-6).dp,
            offset = DpOffset(0.dp, 12.dp),
        )
        drawContentShadow -> ComposeShadow(
            radius = 20.dp,
            color = Color.Black.copy(alpha = if (darkTheme) (if (style == SurfaceStyle.Glass) 0.24f else 0.14f) else 0.09f),
            spread = (-6).dp,
            offset = DpOffset(0.dp, 7.dp),
        )
        else -> null
    }

    val positioned = if (canFrost) {
        this.onGloballyPositioned { coords ->
            if (coords.isAttached) {
                val p = coords.positionInRoot()
                posAnchor.x = p.x
                posAnchor.y = p.y
            }
        }
    } else {
        this
    }

    val shadowed = if (gaussianShadow != null) {
        positioned.dropShadow(shape = shape, shadow = gaussianShadow)
    } else {
        positioned
    }

    val ground = AnoxColor.Base
    val rimLightPaint = remember(canFrost, darkTheme, ground, glassSpecScale) {
        if (!canFrost || !darkTheme || glassSpecScale <= 0.01f) {
            null
        } else {
            val groundLuma = 0.2126f * ground.red + 0.7152f * ground.green + 0.0722f * ground.blue
            val gain = 1.65f
            val matrix = ColorMatrix(
                floatArrayOf(
                    0f, 0f, 0f, 0f, 255f,
                    0f, 0f, 0f, 0f, 255f,
                    0f, 0f, 0f, 0f, 255f,
                    gain * 0.2126f, gain * 0.7152f, gain * 0.0722f, 0f, -gain * groundLuma * 255f,
                ),
            )
            Paint().apply {
                alpha = 0.42f * glassSpecScale
                colorFilter = ColorFilter.colorMatrix(matrix)
                blendMode = BlendMode.Screen
            }
        }
    }

    return shadowed
        .then(
            if (pressed && (style == SurfaceStyle.Brutal || style == SurfaceStyle.Signal)) {
                Modifier.graphicsLayer {
                    val shift = if (style == SurfaceStyle.Brutal) 2.dp.toPx() else 1.5.dp.toPx()
                    if (style == SurfaceStyle.Brutal) translationX = shift
                    translationY = shift
                }
            } else if (pressed) {
                Modifier.graphicsLayer {
                    translationY = 0.75.dp.toPx()
                }
            } else {
                Modifier
            },
        )
        .drawWithCache {
            val rPx = radius.toPx().coerceAtMost(minOf(size.width, size.height) * 0.5f)
            val cr = CornerRadius(rPx, rPx)
            val outlinePath = Path().apply {
                addRoundRect(RoundRect(0f, 0f, size.width, size.height, cr))
            }
            val rimBandPx = 1.15.dp.toPx()
            val rimRingPath = if (rimLightPaint != null && size.width > rimBandPx * 4f && size.height > rimBandPx * 4f) {
                val innerR = (rPx - rimBandPx).coerceAtLeast(0f)
                val innerCr = CornerRadius(innerR, innerR)
                Path().apply {
                    fillType = PathFillType.EvenOdd
                    addRoundRect(RoundRect(0f, 0f, size.width, size.height, cr))
                    addRoundRect(
                        RoundRect(
                            rimBandPx,
                            rimBandPx,
                            size.width - rimBandPx,
                            size.height - rimBandPx,
                            innerCr,
                        ),
                    )
                }
            } else {
                null
            }

            val oneDp = 1.dp.toPx()
            val drawGlass = style == SurfaceStyle.Glass

            // 1) Diagonal lit fill (`fillStart` -> `fill` across 70%)
            val fillBrush = if (drawGlass && effectiveFill.alpha > 0f) {
                val lit = (if (darkTheme) 0.04f else 0.08f) * glassSpecScale
                val startColor = lerp(effectiveFill, Color.White, 0.08f).copy(
                    alpha = (effectiveFill.alpha + lit).coerceAtMost(0.95f),
                )
                Brush.linearGradient(
                    0f to startColor,
                    0.7f to effectiveFill,
                    start = Offset.Zero,
                    end = Offset(size.width, size.height),
                )
            } else {
                null
            }

            // 2) Top sheen wash (`sheenDepth = min(height * 0.30, 56dp)`)
            val sheenH = if (drawGlass) {
                minOf(size.height * 0.30f, 56.dp.toPx()).coerceAtLeast(rPx)
            } else {
                0f
            }
            val glassSheenBrush = if (drawGlass && !nested) {
                val a = (if (darkTheme) 0.11f else 0.26f) * glassSpecScale
                Brush.verticalGradient(
                    0f to Color.White.copy(alpha = a),
                    1f to Color.Transparent,
                    startY = 0f,
                    endY = sheenH.coerceAtLeast(1f),
                )
            } else {
                null
            }
            val softHighlightColor = Color.White.copy(alpha = if (darkTheme) 0.025f else 0.14f)

            // 3) Perimeter two-lit-arc rim + corner specular + 25%-peaked horizontal top glint ("Shine")
            val strokePx = edgeWidth.toPx()
            val strokeStyle = if (strokePx > 0f) Stroke(width = strokePx) else null
            val glassRimBrush = if (drawGlass) {
                if (selected) {
                    Brush.linearGradient(
                        0f to AnoxColor.Accent.copy(alpha = 0.88f),
                        0.55f to AnoxColor.Accent.copy(alpha = 0.34f),
                        1f to AnoxColor.Accent.copy(alpha = 0.65f),
                    )
                } else if (darkTheme) {
                    val startA = 0.24f * glassSpecScale
                    val restA = if (glassPreset == GlassLookStyle.Frosted) 0.12f * glassSpecScale else 0.09f * glassSpecScale
                    val endA = if (glassPreset == GlassLookStyle.Frosted) 0.07f * glassSpecScale else 0.28f * glassSpecScale
                    Brush.linearGradient(
                        0f to Color.White.copy(alpha = startA),
                        0.5f to Color.White.copy(alpha = restA),
                        1f to Color.White.copy(alpha = endA),
                    )
                } else {
                    Brush.linearGradient(
                        0f to Color.White.copy(alpha = 0.65f * glassSpecScale),
                        0.6f to Color.White.copy(alpha = 0.24f * glassSpecScale),
                        1f to Color.White.copy(alpha = 0.18f * glassSpecScale),
                    )
                }
            } else {
                null
            }

            val specularBase = if (role == SurfaceRoleKind.Floating || role == SurfaceRoleKind.Modal) {
                if (darkTheme) 0.85f else 0.96f
            } else {
                if (darkTheme) 0.56f else 0.72f
            }
            val specColor = Color.White.copy(alpha = specularBase * glassSpecScale)
            val specReach = minOf(120.dp.toPx(), size.width * 0.45f).coerceAtLeast(1f)
            val cornerSpecBrush = if (drawGlass && !selected && !nested) {
                Brush.radialGradient(
                    0f to specColor,
                    0.45f to specColor.copy(alpha = specColor.alpha * 0.55f),
                    1f to Color.Transparent,
                    center = Offset.Zero,
                    radius = specReach,
                )
            } else {
                null
            }

            // Inner horizontal Shine line (`GLINT_DROP_DP = 1.6dp` inside top edge, brightest at 25% from start)
            val glintY = 1.6.dp.toPx()
            val glintMargin = maxOf(rPx * 0.8f, strokePx * 4f)
            val glintX0 = glintMargin
            val glintX1 = size.width - glintMargin
            val drawGlint = drawGlass && !selected && !nested &&
                (glintX1 - glintX0) >= strokePx * 6f &&
                (glintY + strokePx) < size.height * 0.5f
            val glintBrush = if (drawGlint) {
                val glintColor = specColor.copy(alpha = specColor.alpha * glassGlintShare)
                Brush.horizontalGradient(
                    0f to Color.Transparent,
                    0.25f to glintColor,
                    1f to Color.Transparent,
                    startX = glintX0,
                    endX = glintX1,
                )
            } else {
                null
            }

            val signalShadowColor = edgeColor.copy(alpha = 0.7f)
            val hardOffPx = if (hardShadowDp > 0.dp) hardShadowDp.toPx() else 0f
            val cardBounds = Rect(0f, 0f, size.width, size.height)

            onDrawBehind {
                // Hard offset shadow (Brutal / Signal) clipped strictly outside face
                if (hardOffPx > 0f) {
                    clipPath(outlinePath, ClipOp.Difference) {
                        if (style == SurfaceStyle.Brutal) {
                            drawRoundRect(
                                color = shadowColor,
                                topLeft = Offset(hardOffPx, hardOffPx),
                                size = size,
                                cornerRadius = cr,
                            )
                        } else if (style == SurfaceStyle.Signal) {
                            drawRoundRect(
                                color = signalShadowColor,
                                topLeft = Offset(0f, hardOffPx),
                                size = size,
                                cornerRadius = cr,
                            )
                        }
                    }
                }

                // Real frosted GPU RenderEffect backdrop sampled cleanly at component root offset
                if (canFrost && backdrop != null && posAnchor.isValid) {
                    val useChrome = role == SurfaceRoleKind.Floating || role == SurfaceRoleKind.Modal
                    val frostLayer = if (useChrome) {
                        backdrop.chromeFrostedLayer ?: backdrop.bgFrostedLayer
                    } else {
                        backdrop.bgFrostedLayer
                    }
                    val origin = if (useChrome && backdrop.chromeFrostedLayer != null) {
                        backdrop.chromeOrigin
                    } else {
                        backdrop.bgOrigin
                    }
                    if (frostLayer != null) {
                        val relX = posAnchor.x - origin.x
                        val relY = posAnchor.y - origin.y
                        val invScale = 1f / FROST_SCALE
                        clipPath(outlinePath) {
                            scale(invScale, invScale, pivot = Offset.Zero) {
                                translate(-relX * FROST_SCALE, -relY * FROST_SCALE) {
                                    drawLayer(frostLayer)
                                }
                            }
                        }
                    }
                }

                if (fillBrush != null) {
                    drawRoundRect(brush = fillBrush, cornerRadius = cr)
                } else if (effectiveFill.alpha > 0f) {
                    drawRoundRect(color = effectiveFill, cornerRadius = cr)
                }

                if (glassSheenBrush != null) {
                    drawRoundRect(
                        brush = glassSheenBrush,
                        size = Size(size.width, minOf(sheenH, size.height)),
                        cornerRadius = cr,
                    )
                } else if (style == SurfaceStyle.Soft) {
                    drawRoundRect(
                        color = softHighlightColor,
                        size = Size(size.width, (size.height * 0.38f).coerceAtLeast(minOf(rPx, size.height))),
                        cornerRadius = cr,
                    )
                }

                if (glassRimBrush != null && strokeStyle != null) {
                    drawRoundRect(brush = glassRimBrush, cornerRadius = cr, style = strokeStyle)
                    if (cornerSpecBrush != null) {
                        drawRoundRect(brush = cornerSpecBrush, cornerRadius = cr, style = strokeStyle)
                    }
                    // Luma-reactive BackdropRimLight: brightens perimeter wherever bright aurora/items pass behind
                    if (rimRingPath != null && rimLightPaint != null && backdrop != null && posAnchor.isValid && AnoxStyle.liveBackgroundActive) {
                        val useChrome = role == SurfaceRoleKind.Floating || role == SurfaceRoleKind.Modal
                        val frostLayer = if (useChrome) {
                            backdrop.chromeFrostedLayer ?: backdrop.bgFrostedLayer
                        } else {
                            backdrop.bgFrostedLayer
                        }
                        val origin = if (useChrome && backdrop.chromeFrostedLayer != null) {
                            backdrop.chromeOrigin
                        } else {
                            backdrop.bgOrigin
                        }
                        if (frostLayer != null) {
                            val relX = posAnchor.x - origin.x
                            val relY = posAnchor.y - origin.y
                            val invScale = 1f / FROST_SCALE
                            clipPath(rimRingPath) {
                                drawContext.canvas.saveLayer(cardBounds, rimLightPaint)
                                scale(invScale, invScale, pivot = Offset.Zero) {
                                    translate(-relX * FROST_SCALE, -relY * FROST_SCALE) {
                                        drawLayer(frostLayer)
                                    }
                                }
                                drawContext.canvas.restore()
                            }
                        }
                    }
                } else if (strokeStyle != null && edgeColor.alpha > 0f) {
                    drawRoundRect(color = edgeColor, cornerRadius = cr, style = strokeStyle)
                }

                if (glintBrush != null) {
                    drawLine(
                        brush = glintBrush,
                        start = Offset(glintX0, glintY),
                        end = Offset(glintX1, glintY),
                        strokeWidth = oneDp,
                        cap = StrokeCap.Round,
                    )
                }
            }
        }
}
