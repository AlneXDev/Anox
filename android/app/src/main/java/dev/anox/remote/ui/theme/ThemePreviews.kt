package dev.anox.remote.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.anox.remote.ui.Tactile
import dev.anox.remote.ui.icons.TouchpadSurfaceIcon

/**
 * Non-interactive live preview card drawn in the active theme, style, corners, spacing, and text scale
 * with `"Preview"` header, accent chip, reply copy, and action pill.
 */
@Composable
fun AnoxAppearancePreview(
    ask: String,
    reply: String,
    action: String,
    modifier: Modifier = Modifier,
    label: String = "Preview",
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
            .padding(AnoxSpace.lg),
        verticalArrangement = Arrangement.spacedBy(AnoxSpace.sm),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = AnoxColor.TextTertiary,
                maxLines = 1,
            )
            Spacer(modifier = Modifier.weight(1f))
            Box(
                modifier = Modifier
                    .widthIn(max = 260.dp)
                    .clip(RoundedCornerShape(AnoxRadius.sm))
                    .background(AnoxColor.Accent.copy(alpha = 0.16f))
                    .padding(horizontal = AnoxSpace.md, vertical = AnoxSpace.xs),
            ) {
                Text(
                    text = ask,
                    style = MaterialTheme.typography.bodyMedium,
                    color = AnoxColor.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Text(
            text = reply,
            style = MaterialTheme.typography.bodyMedium,
            color = AnoxColor.TextPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        val btnBg = if (AnoxStyle.isPaper) AnoxColor.TextPrimary else AnoxColor.Accent
        val btnInk = if (AnoxStyle.isPaper) AnoxColor.Base else AnoxColor.OnAccent
        Box(
            modifier = Modifier
                .heightIn(min = 28.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(btnBg)
                .padding(horizontal = AnoxSpace.md, vertical = 5.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = action,
                style = MaterialTheme.typography.labelSmall,
                color = btnInk,
                maxLines = 1,
            )
        }
    }
}

/**
 * Live theme preview stage rendered strictly in [tokens], modeling Anox's real top telemetry pill,
 * optical trackpad surface with dual accent/partner mixer bars, LiveBackground shader canvas,
 * and floating bottom navigation dock. Used in Welcome Setup.
 */
@Composable
fun AnoxThemePreviewCard(
    tokens: AnoxPaletteTokens,
    packLabel: String,
    styleLabel: String,
    lookLabel: String,
    dark: Boolean,
    liveBackground: Boolean,
    liveStyle: LiveBackgroundStyle,
    liveIntensity: LiveIntensity,
    modifier: Modifier = Modifier,
) {
    val frameShape = RoundedCornerShape(24.dp)
    val panelAlpha = if (AnoxStyle.isGlass && liveBackground) {
        if (dark) 0.58f else 0.74f
    } else {
        1f
    }
    val panelBg = tokens.raised.copy(alpha = panelAlpha)
    val softAccentBg = tokens.accent.copy(alpha = if (dark) 0.16f else 0.12f)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(frameShape)
            .border(1.dp, tokens.hairline, frameShape),
    ) {
        if (liveBackground && !AnoxStyle.disablesLiveBackground) {
            LiveBackgroundThumbnail(
                look = liveStyle,
                tokens = tokens,
                dark = dark,
                intensity = liveIntensity.factor,
                modifier = Modifier.matchParentSize(),
            )
        } else {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(tokens.base)
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                tokens.accent.copy(alpha = if (dark) 0.13f else 0.08f),
                                Color.Transparent,
                            ),
                            radius = 640f,
                        ),
                    ),
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Top HUD telemetry pill + material tag
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier
                        .background(panelBg, CircleShape)
                        .border(0.75.dp, tokens.hairline, CircleShape)
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .background(tokens.success, CircleShape),
                    )
                    Text(
                        text = "Windows PC",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        color = tokens.textPrimary,
                        maxLines = 1,
                    )
                    Text(
                        text = "· 120 Hz",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = tokens.textSecondary,
                        maxLines = 1,
                    )
                }

                Box(
                    modifier = Modifier
                        .background(softAccentBg, CircleShape)
                        .border(0.75.dp, tokens.accent.copy(alpha = 0.28f), CircleShape)
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                ) {
                    Text(
                        text = "$packLabel · $styleLabel",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = tokens.accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // Miniature interactive optical trackpad + level bars
            val padShape = RoundedCornerShape(16.dp)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(84.dp)
                    .background(panelBg, padShape)
                    .border(0.75.dp, tokens.hairline, padShape)
                    .clip(padShape)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    val cols = 9
                    val rows = 3
                    for (c in 0 until cols) {
                        for (r in 0 until rows) {
                            drawCircle(
                                color = tokens.hairline.copy(alpha = 0.65f),
                                radius = 1.dp.toPx(),
                                center = Offset(
                                    x = w * ((c + 0.5f) / cols),
                                    y = h * ((r + 0.45f) / rows),
                                ),
                            )
                        }
                    }

                    val cursor = Offset(w * 0.62f, h * 0.42f)
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(tokens.accent.copy(alpha = 0.34f), Color.Transparent),
                            center = cursor,
                            radius = 28.dp.toPx(),
                        ),
                        radius = 28.dp.toPx(),
                        center = cursor,
                    )
                    drawCircle(
                        color = tokens.accent.copy(alpha = 0.45f),
                        radius = 11.dp.toPx(),
                        center = cursor,
                        style = Stroke(width = 1.dp.toPx()),
                    )
                    drawCircle(
                        color = tokens.textPrimary,
                        radius = 3.5.dp.toPx(),
                        center = cursor,
                    )
                }

                // Bottom-left icon + miniature mixer level preview
                Row(
                    modifier = Modifier.align(Alignment.BottomStart),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    TouchpadSurfaceIcon(tint = tokens.accent, size = 14.dp)
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Box(
                            modifier = Modifier
                                .width(56.dp)
                                .height(3.5.dp)
                                .clip(CircleShape)
                                .background(tokens.overlay),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(0.72f)
                                    .height(3.5.dp)
                                    .background(tokens.accent, CircleShape),
                            )
                        }
                        Box(
                            modifier = Modifier
                                .width(42.dp)
                                .height(3.dp)
                                .clip(CircleShape)
                                .background(tokens.overlay),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(0.55f)
                                    .height(3.dp)
                                    .background(tokens.partner, CircleShape),
                            )
                        }
                    }
                }

                // Bottom-right shader mode readout
                Text(
                    text = "Shader · $lookLabel",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = tokens.textSecondary,
                    modifier = Modifier.align(Alignment.BottomEnd),
                    maxLines = 1,
                )
            }

            // Miniature floating Anox navigation dock
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(panelBg, CircleShape)
                    .border(0.75.dp, tokens.hairline, CircleShape)
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                listOf("Pad", "Keys", "Game", "Screen").forEachIndexed { idx, tab ->
                    val selected = idx == 0
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(26.dp)
                            .background(
                                color = if (selected) tokens.accent else Color.Transparent,
                                shape = CircleShape,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = tab,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            ),
                            color = if (selected) tokens.onAccent else tokens.textSecondary,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Miniature theme option card showing swatch canvas, raised skeleton preview, accent bar,
 * partner dot, animated check badge, and selection ring.
 */
@Composable
fun AnoxThemeOptionCard(
    label: String,
    tokens: AnoxPaletteTokens,
    selected: Boolean,
    haptics: Tactile,
    modifier: Modifier = Modifier,
    previewHeightDp: Int = 72,
    onClick: () -> Unit,
) {
    val cardRadius = RoundedCornerShape(AnoxRadius.md)
    val ringWidth by animateDpAsState(
        targetValue = if (selected) 2.dp else 0.75.dp,
        animationSpec = tween(AnoxMotion.StateChangeMs.coerceAtLeast(100)),
        label = "theme-card-ring",
    )
    val ringColor by animateColorAsState(
        targetValue = if (selected) AnoxColor.Accent else tokens.hairline,
        animationSpec = tween(AnoxMotion.StateChangeMs.coerceAtLeast(100)),
        label = "theme-card-color",
    )

    Column(
        modifier = modifier
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {
                haptics.key()
                onClick()
            },
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(previewHeightDp.dp)
                .clip(cardRadius)
                .background(tokens.base)
                .border(ringWidth, ringColor, cardRadius)
                .padding(7.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                // Top-end user prompt pill (`accent.copy(alpha = 0.28f)`)
                Box(
                    modifier = Modifier
                        .align(Alignment.End)
                        .fillMaxWidth(0.50f)
                        .height(7.dp)
                        .background(tokens.accent.copy(alpha = 0.28f), CircleShape),
                )
                // Raised reply skeleton card (`surface1` + `text1` & `text2` bars)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .background(tokens.raised, RoundedCornerShape(7.dp))
                        .padding(horizontal = 7.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.82f)
                            .height(3.5.dp)
                            .background(tokens.textPrimary, CircleShape),
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.56f)
                            .height(3.5.dp)
                            .background(tokens.textSecondary, CircleShape),
                    )
                }
                // Footer action bar (`accent`) + `partner` dot + animated checkmark
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .width(26.dp)
                            .height(8.dp)
                            .background(tokens.accent, CircleShape),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .background(tokens.partner, CircleShape),
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    AnimatedCheckBadge(selected = selected, tint = AnoxColor.Accent, sizeDp = 12f)
                }
            }
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 11.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            ),
            color = if (selected) AnoxColor.Accent else AnoxColor.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 2.dp),
        )
    }
}

/**
 * Miniature surface-school option card rendering each style's geometry and palette treatment.
 */
@Composable
fun AnoxStyleOptionCard(
    style: SurfaceStyle,
    pack: ThemePack,
    dark: Boolean,
    selected: Boolean,
    haptics: Tactile,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val cardRadius = RoundedCornerShape(AnoxRadius.md)
    val ringColor by animateColorAsState(
        targetValue = if (selected) AnoxColor.Accent else AnoxColor.Hairline,
        animationSpec = tween(AnoxMotion.StateChangeMs.coerceAtLeast(100)),
        label = "style-card-ring",
    )
    val context = LocalContext.current
    val sampleTokens = remember(pack, dark, style) {
        ThemeCatalog.resolve(
            pack = pack,
            accent = ThemeAccent.Match,
            dark = dark,
            oledBlack = false,
            style = style,
            context = context,
        )
    }
    Column(
        modifier = modifier
            .anoxSurface(
                fill = if (selected) AnoxColor.Accent.copy(alpha = 0.08f) else AnoxColor.Raised,
                borderColor = ringColor,
                radius = AnoxRadius.md,
                selected = selected,
                role = SurfaceRoleKind.Control,
            )
            .clip(cardRadius)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {
                haptics.key()
                onClick()
            }
            .padding(AnoxSpace.sm),
        verticalArrangement = Arrangement.spacedBy(AnoxSpace.sm),
    ) {
        if (style == SurfaceStyle.Signal) {
            SignalMiniatureStrip(tokens = sampleTokens, dark = dark)
        } else {
            StyleMiniatureStrip(style = style, tokens = sampleTokens, dark = dark)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = style.label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                ),
                color = if (selected) AnoxColor.Accent else AnoxColor.TextPrimary,
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
            AnimatedCheckBadge(selected = selected, tint = AnoxColor.Accent, sizeDp = 13f)
        }
    }
}

@Composable
private fun StyleMiniatureStrip(
    style: SurfaceStyle,
    tokens: AnoxPaletteTokens,
    dark: Boolean,
) {
    val outerCorner = when (style) {
        SurfaceStyle.Solid, SurfaceStyle.Glass, SurfaceStyle.Soft -> 11.dp
        SurfaceStyle.Brutal -> 5.dp
        SurfaceStyle.Paper -> 1.dp
        SurfaceStyle.Signal -> 4.dp
    }
    val innerCorner = when (style) {
        SurfaceStyle.Solid, SurfaceStyle.Glass, SurfaceStyle.Soft -> 7.dp
        SurfaceStyle.Brutal -> 3.dp
        SurfaceStyle.Paper -> 1.dp
        SurfaceStyle.Signal -> 3.dp
    }
    val edgeWidth = when (style) {
        SurfaceStyle.Brutal -> 1.5.dp
        SurfaceStyle.Paper -> 1.dp
        else -> 0.75.dp
    }
    val edgeColor = when (style) {
        SurfaceStyle.Brutal -> tokens.textPrimary
        SurfaceStyle.Paper -> tokens.textPrimary.copy(alpha = 0.45f)
        SurfaceStyle.Glass -> Color.White.copy(alpha = if (dark) 0.28f else 0.72f)
        else -> tokens.hairline
    }
    val innerFill = when (style) {
        SurfaceStyle.Glass -> tokens.raised.copy(alpha = if (dark) 0.42f else 0.70f)
        SurfaceStyle.Paper -> tokens.base
        else -> tokens.raised
    }
    val brutalShadow = style == SurfaceStyle.Brutal

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(50.dp)
            .clip(RoundedCornerShape(outerCorner))
            .background(tokens.base)
            .border(0.5.dp, tokens.hairline, RoundedCornerShape(outerCorner))
            .padding(6.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (style == SurfaceStyle.Glass) {
            // Soft ambient spot behind the miniature Glass card so translucency visibly reads
            Canvas(modifier = Modifier.matchParentSize()) {
                drawCircle(
                    color = tokens.accent.copy(alpha = 0.28f),
                    radius = size.minDimension * 0.65f,
                    center = Offset(size.width * 0.25f, size.height * 0.35f),
                )
                drawCircle(
                    color = tokens.partner.copy(alpha = 0.22f),
                    radius = size.minDimension * 0.55f,
                    center = Offset(size.width * 0.80f, size.height * 0.72f),
                )
            }
        }
        Row(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (brutalShadow) {
                        Modifier.drawBehind {
                            val off = 2.dp.toPx()
                            val r = innerCorner.toPx()
                            drawRoundRect(
                                color = tokens.textPrimary,
                                topLeft = Offset(off, off),
                                size = size,
                                cornerRadius = CornerRadius(r, r),
                            )
                        }
                    } else {
                        Modifier
                    },
                )
                .background(innerFill, RoundedCornerShape(innerCorner))
                .border(edgeWidth, edgeColor, RoundedCornerShape(innerCorner))
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.75f)
                        .height(3.5.dp)
                        .background(tokens.textPrimary, CircleShape),
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.45f)
                        .height(3.5.dp)
                        .background(tokens.textSecondary, CircleShape),
                )
            }
            Box(
                modifier = Modifier
                    .width(16.dp)
                    .height(10.dp)
                    .background(
                        color = if (style == SurfaceStyle.Paper) tokens.textPrimary else tokens.accent,
                        shape = RoundedCornerShape(if (style == SurfaceStyle.Paper) 1.dp else 999.dp),
                    ),
            )
        }
    }
}

/** Exact `KitSignalSample` miniature strip from `KitSignalSlip.kt`. */
@Composable
private fun SignalMiniatureStrip(
    tokens: AnoxPaletteTokens,
    dark: Boolean,
) {
    val trackColor = if (dark) Color(0xFF8E8673) else Color(0xFF191815)
    val sidingColor = if (dark) Color(0xFF6A6353) else Color(0xFF6F6858)
    val headColor = if (dark) Color(0xFF000000) else Color(0xFF15140F)
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(50.dp)
            .clip(RoundedCornerShape(4.dp)),
    ) {
        drawRect(tokens.base)
        val trackX = 12.dp.toPx()
        val ys = listOf(size.height * 0.25f, size.height * 0.52f, size.height * 0.78f)
        drawLine(trackColor, Offset(trackX, 0f), Offset(trackX, ys[1]), 1.5.dp.toPx())
        var y = ys[1]
        while (y < size.height) {
            drawLine(
                sidingColor,
                Offset(trackX, y),
                Offset(trackX, minOf(y + 3.dp.toPx(), size.height)),
                1.dp.toPx(),
            )
            y += 6.dp.toPx()
        }
        ys.forEachIndexed { idx, at ->
            if (idx < 2) {
                drawCircle(headColor, 4.5.dp.toPx(), Offset(trackX, at))
                drawCircle(
                    if (idx == 0) tokens.attention else Color(0xFF3BE070),
                    2.dp.toPx(),
                    Offset(trackX, at),
                )
            } else {
                drawCircle(tokens.textSecondary, 3.dp.toPx(), Offset(trackX, at), style = Stroke(1.dp.toPx()))
            }
            drawLine(
                tokens.textPrimary,
                Offset(trackX + 10.dp.toPx(), at),
                Offset(size.width - (34 + idx * 6).dp.toPx(), at),
                2.5.dp.toPx(),
                StrokeCap.Round,
            )
        }
        drawRect(
            headColor,
            Offset(size.width - 24.dp.toPx(), ys[0] - 4.dp.toPx()),
            Size(18.dp.toPx(), 8.dp.toPx()),
        )
    }
}

/**
 * Renders the live shader/still backdrop preview inside a rounded frame behind skeleton lines,
 * or an `"Off"` pill when [look] is null.
 */
@Composable
fun AnoxLookOptionCard(
    look: LiveBackgroundStyle?,
    label: String,
    tokens: AnoxPaletteTokens,
    dark: Boolean,
    selected: Boolean,
    haptics: Tactile,
    modifier: Modifier = Modifier,
    previewHeightDp: Int = 78,
    onClick: () -> Unit,
) {
    val cardRadius = RoundedCornerShape(AnoxRadius.md)
    val ringWidth by animateDpAsState(
        targetValue = if (selected) 2.dp else 0.75.dp,
        animationSpec = tween(AnoxMotion.StateChangeMs.coerceAtLeast(100)),
        label = "look-card-ring",
    )
    val ringColor by animateColorAsState(
        targetValue = if (selected) AnoxColor.Accent else tokens.hairline,
        animationSpec = tween(AnoxMotion.StateChangeMs.coerceAtLeast(100)),
        label = "look-card-color",
    )

    Column(
        modifier = modifier
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {
                haptics.key()
                onClick()
            },
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(previewHeightDp.dp)
                .clip(cardRadius)
                .background(tokens.base)
                .border(ringWidth, ringColor, cardRadius),
        ) {
            if (look != null) {
                LiveBackgroundThumbnail(
                    look = look,
                    tokens = tokens,
                    dark = dark,
                    modifier = Modifier.matchParentSize(),
                )
                // MockLines over the live shader (`KitLiveLookPreview._MockLines`)
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(8.dp),
                    verticalArrangement = Arrangement.Center,
                ) {
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.CenterEnd,
                    ) {
                        Box(
                            modifier = Modifier
                                .background(tokens.overlay.copy(alpha = 0.85f), RoundedCornerShape(6.dp))
                                .padding(horizontal = 7.dp, vertical = 4.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(24.dp)
                                    .height(3.dp)
                                    .background(tokens.textSecondary, CircleShape),
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(7.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.74f)
                            .height(3.5.dp)
                            .background(tokens.textSecondary.copy(alpha = 0.85f), CircleShape),
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.52f)
                            .height(3.5.dp)
                            .background(tokens.textTertiary.copy(alpha = 0.85f), CircleShape),
                    )
                }
            } else {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .background(tokens.raised, RoundedCornerShape(999.dp))
                            .border(0.5.dp, tokens.hairline, RoundedCornerShape(999.dp))
                            .padding(horizontal = 10.dp, vertical = 3.dp),
                    ) {
                        Text(
                            text = "Off",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = tokens.textSecondary,
                        )
                    }
                }
            }
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp),
            ) {
                AnimatedCheckBadge(selected = selected, tint = AnoxColor.Accent, sizeDp = 13f)
            }
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 11.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            ),
            color = if (selected) AnoxColor.Accent else AnoxColor.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 2.dp),
        )
    }
}

@Composable
fun AnimatedCheckBadge(
    selected: Boolean,
    tint: Color,
    sizeDp: Float = 13f,
    modifier: Modifier = Modifier,
) {
    val alpha by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = tween(AnoxMotion.StateChangeMs.coerceAtLeast(100)),
        label = "check-alpha",
    )
    if (alpha > 0.01f) {
        Box(modifier = modifier.graphicsLayer { this.alpha = alpha }) {
            MiniCheckGlyph(tint = tint, sizeDp = sizeDp)
        }
    }
}

@Composable
private fun MiniCheckGlyph(tint: Color, sizeDp: Float) {
    Canvas(modifier = Modifier.size(sizeDp.dp)) {
        val stroke = (sizeDp * 0.16f).dp.toPx()
        val p1 = Offset(size.width * 0.18f, size.height * 0.54f)
        val p2 = Offset(size.width * 0.42f, size.height * 0.78f)
        val p3 = Offset(size.width * 0.84f, size.height * 0.24f)
        drawLine(tint, p1, p2, stroke, StrokeCap.Round)
        drawLine(tint, p2, p3, stroke, StrokeCap.Round)
    }
}
