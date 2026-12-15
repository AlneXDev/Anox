package dev.anox.remote.ui.onboarding

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import dev.anox.remote.ui.Tactile
import dev.anox.remote.ui.controls.AnoxPillChip
import dev.anox.remote.ui.controls.AnoxSwitch
import dev.anox.remote.ui.icons.AnoxLogoMark
import dev.anox.remote.ui.icons.BackArrowIcon
import dev.anox.remote.ui.icons.ClipSurfaceIcon
import dev.anox.remote.ui.icons.QrIcon
import dev.anox.remote.ui.icons.TouchpadSurfaceIcon
import dev.anox.remote.ui.icons.WifiIcon
import dev.anox.remote.ui.system.AppSettings
import dev.anox.remote.ui.theme.AnoxColor
import dev.anox.remote.ui.theme.AnoxMotion
import dev.anox.remote.ui.theme.AnoxPaletteTokens
import dev.anox.remote.ui.theme.AnoxRadius
import dev.anox.remote.ui.theme.AnoxSpace
import dev.anox.remote.ui.theme.AnoxStyle
import dev.anox.remote.ui.theme.AnoxThemePreviewCard
import dev.anox.remote.ui.theme.SurfaceRoleKind
import dev.anox.remote.ui.theme.SurfaceStyle
import dev.anox.remote.ui.theme.ThemeAccent
import dev.anox.remote.ui.theme.ThemeCatalog
import dev.anox.remote.ui.theme.ThemeMode
import dev.anox.remote.ui.theme.ThemePack
import dev.anox.remote.ui.theme.anoxSurface
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Editorial, atmospheric first-run onboarding walkthrough (`onboardingDone == false` or replayed
 * from System -> General).
 */
@Composable
fun WelcomeSetupScreen(
    appSettings: AppSettings,
    haptics: Tactile,
    onAppSettingsChange: (AppSettings) -> Unit,
    onFinish: (openPairing: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val systemDark = isSystemInDarkTheme()
    val effectiveDark = when (appSettings.themeMode) {
        ThemeMode.Dark -> true
        ThemeMode.Light -> false
        ThemeMode.System -> systemDark
    }
    var step by remember { mutableIntStateOf(0) }
    var showAllPacks by remember { mutableStateOf(false) }

    val requestedPerms = remember {
        buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(Manifest.permission.BLUETOOTH_CONNECT)
                add(Manifest.permission.BLUETOOTH_SCAN)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
    var permsGranted by remember {
        mutableStateOf(
            requestedPerms.all {
                ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
            },
        )
    }
    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { results ->
        permsGranted = requestedPerms.all { perm ->
            results[perm] == true ||
                ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
        }
    }

    val availablePacks = remember {
        ThemePack.entries.filter { pack ->
            pack != ThemePack.Dynamic || Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .systemBarsPadding(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxSize()
                .padding(horizontal = AnoxSpace.lg, vertical = AnoxSpace.md),
            verticalArrangement = Arrangement.spacedBy(AnoxSpace.md),
        ) {
        // Minimal symmetrical header bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(modifier = Modifier.width(72.dp), contentAlignment = Alignment.CenterStart) {
                if (step > 0) {
                    AnoxPillChip(
                        label = "Back",
                        active = false,
                        haptics = haptics,
                        leadingIcon = { tint -> BackArrowIcon(tint = tint) },
                        onClick = { step = (step - 1).coerceAtLeast(0) },
                    )
                }
            }

            Spacer(modifier = Modifier.weight(1f))

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (i in 0..2) {
                    val active = i == step
                    val passed = i < step
                    val width by animateDpAsState(
                        targetValue = if (active) 28.dp else 8.dp,
                        animationSpec = tween(AnoxMotion.StateChangeMs.coerceAtLeast(120)),
                        label = "welcome-step-dot",
                    )
                    Box(
                        modifier = Modifier
                            .size(width = width, height = 6.dp)
                            .background(
                                color = when {
                                    active -> AnoxColor.Accent
                                    passed -> AnoxColor.Accent.copy(alpha = 0.42f)
                                    else -> AnoxColor.TextTertiary.copy(alpha = 0.25f)
                                },
                                shape = CircleShape,
                            ),
                    )
                }
            }

            Spacer(modifier = Modifier.weight(1f))

            Box(modifier = Modifier.width(72.dp), contentAlignment = Alignment.CenterEnd) {
                Text(
                    text = "Skip",
                    style = MaterialTheme.typography.labelMedium,
                    color = AnoxColor.TextSecondary,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) {
                            haptics.key()
                            onFinish(false)
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }

        AnimatedContent(
            targetState = step,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clipToBounds(),
            transitionSpec = {
                val ms = AnoxMotion.PageMs.coerceAtLeast(160)
                val forward = targetState >= initialState
                val inOffset = if (forward) { it: Int -> it / 5 } else { it: Int -> -it / 5 }
                val outOffset = if (forward) { it: Int -> -it / 5 } else { it: Int -> it / 5 }
                (slideInHorizontally(tween(ms)) { inOffset(it) } + fadeIn(tween(ms)))
                    .togetherWith(slideOutHorizontally(tween(ms)) { outOffset(it) } + fadeOut(tween((ms * 0.7f).toInt())))
            },
            label = "welcome-step",
        ) { page ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(AnoxSpace.lg),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                when (page) {
                    0 -> WelcomeHeroStep()
                    1 -> WelcomeAppearanceStep(
                        appSettings = appSettings,
                        effectiveDark = effectiveDark,
                        availablePacks = availablePacks,
                        showAllPacks = showAllPacks,
                        haptics = haptics,
                        onToggleAllPacks = { showAllPacks = !showAllPacks },
                        onAppSettingsChange = onAppSettingsChange,
                    )
                    else -> WelcomePairStep(
                        requestedPerms = requestedPerms,
                        permsGranted = permsGranted,
                        haptics = haptics,
                        onRequestPerms = { permLauncher.launch(requestedPerms.toTypedArray()) },
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
            }
        }

        // Tactile full-pill footer CTA
        if (step < 2) {
            WelcomePillCta(
                label = if (step == 0) "Get Started" else "Continue",
                primary = true,
                haptics = haptics,
                onClick = { step++ },
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(AnoxSpace.sm)) {
                WelcomePillCta(
                    label = "Pair Windows PC",
                    primary = true,
                    haptics = haptics,
                    leadingIcon = { tint -> QrIcon(tint = tint) },
                    onClick = { onFinish(true) },
                )
                WelcomePillCta(
                    label = "Open Trackpad First",
                    primary = false,
                    haptics = haptics,
                    onClick = { onFinish(false) },
                )
            }
        }
        }
    }
}

@Composable
private fun WelcomeHeroStep() {
    Spacer(modifier = Modifier.height(6.dp))

    // Box-free floating emblem + editorial title
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        AnoxLogoMark(
            accent = AnoxColor.TextPrimary,
            partner = AnoxColor.TextSecondary,
            size = 64.dp,
        )

        Text(
            text = "WIRELESS PRECISION",
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 10.sp,
                letterSpacing = 2.8.sp,
                fontWeight = FontWeight.SemiBold,
            ),
            color = AnoxColor.Accent,
        )

        Text(
            text = "Anox",
            style = MaterialTheme.typography.displaySmall.copy(
                fontSize = 34.sp,
                letterSpacing = (-0.8).sp,
                fontWeight = FontWeight.SemiBold,
            ),
            color = AnoxColor.TextPrimary,
            textAlign = TextAlign.Center,
        )

        Text(
            text = "Your phone, crafted into a zero-latency trackpad, media mixer, and command deck for Windows.",
            style = MaterialTheme.typography.bodyMedium,
            color = AnoxColor.TextSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = AnoxSpace.sm),
        )
    }

    // Live ambient optical trackpad sculpture card
    OpticalPadPreviewCard()

    // Quiet single-surface architectural capability list (no noisy square icon boxes)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .anoxSurface(
                fill = AnoxColor.Raised,
                borderColor = AnoxColor.Hairline,
                radius = 22.dp,
                role = SurfaceRoleKind.Content,
            )
            .padding(horizontal = 18.dp, vertical = 6.dp),
    ) {
        MinimalCapabilityRow(
            icon = { TouchpadSurfaceIcon(tint = AnoxColor.Accent, size = 18.dp) },
            title = "120 Hz Optical Trackpad",
            subtitle = "Sub-frame acceleration, inertial scroll & multi-finger chords",
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(0.5.dp)
                .background(AnoxColor.Hairline),
        )
        MinimalCapabilityRow(
            icon = { WifiIcon(tint = AnoxColor.Success, size = 17.dp) },
            title = "Wi-Fi, LAN, Tailscale & Bluetooth",
            subtitle = "Sealed ECDH + AES-GCM session with one-tap auto reconnect",
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(0.5.dp)
                .background(AnoxColor.Hairline),
        )
        MinimalCapabilityRow(
            icon = { ClipSurfaceIcon(tint = AnoxColor.Partner, size = 17.dp) },
            title = "Media, Mixer, Browser & Clipboard",
            subtitle = "CoreAudio per-app sliders, tab switching & encrypted file inbox",
        )
    }
}

@Composable
private fun OpticalPadPreviewCard() {
    val reduced = AnoxMotion.reducedMotion
    val phase = if (reduced) {
        0.25f
    } else {
        val transition = rememberInfiniteTransition(label = "pad-orbit")
        val p by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(4200, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "pad-phase",
        )
        p
    }
    val accent = AnoxColor.Accent
    val hairline = AnoxColor.Hairline
    val primary = AnoxColor.TextPrimary

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(148.dp)
            .anoxSurface(
                fill = AnoxColor.Raised,
                borderColor = AnoxColor.Hairline,
                radius = 24.dp,
                role = SurfaceRoleKind.Floating,
            )
            .padding(16.dp),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            // Subtle optical sensor dot matrix
            val cols = 9
            val rows = 4
            for (c in 0 until cols) {
                for (r in 0 until rows) {
                    val gx = w * ((c + 0.5f) / cols)
                    val gy = h * ((r + 0.5f) / rows)
                    drawCircle(
                        color = hairline.copy(alpha = 0.55f),
                        radius = 1.2.dp.toPx(),
                        center = Offset(gx, gy),
                    )
                }
            }

            // Smooth Lissajous pointer glide
            val angle = phase * 2f * PI.toFloat()
            val px = w * (0.50f + 0.24f * cos(angle))
            val py = h * (0.50f + 0.22f * sin(angle * 2f))
            val pt = Offset(px, py)

            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(accent.copy(alpha = 0.36f), Color.Transparent),
                    center = pt,
                    radius = 34.dp.toPx(),
                ),
                radius = 34.dp.toPx(),
                center = pt,
            )
            drawCircle(
                color = accent.copy(alpha = 0.35f),
                radius = 14.dp.toPx(),
                center = pt,
                style = Stroke(width = 1.dp.toPx()),
            )
            drawCircle(
                color = primary,
                radius = 4.5.dp.toPx(),
                center = pt,
            )
        }

        // Subtle telemetry chips anchored quietly at top-left & bottom-right
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .clip(CircleShape)
                .background(AnoxColor.Overlay.copy(alpha = 0.72f))
                .padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .background(AnoxColor.Success, CircleShape),
            )
            Text(
                text = "120 Hz · AES-GCM",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = AnoxColor.TextSecondary,
            )
        }

        Text(
            text = "Touch · Scroll · Pinch",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = AnoxColor.TextTertiary,
            modifier = Modifier.align(Alignment.BottomEnd),
        )
    }
}

@Composable
private fun WelcomeAppearanceStep(
    appSettings: AppSettings,
    effectiveDark: Boolean,
    availablePacks: List<ThemePack>,
    showAllPacks: Boolean,
    haptics: Tactile,
    onToggleAllPacks: () -> Unit,
    onAppSettingsChange: (AppSettings) -> Unit,
) {
    val context = LocalContext.current
    val activeTokens = remember(
        appSettings.themePack,
        appSettings.themeAccent,
        effectiveDark,
        appSettings.oledBlack,
        appSettings.surfaceStyle,
    ) {
        ThemeCatalog.resolve(
            pack = appSettings.themePack,
            accent = appSettings.themeAccent,
            dark = effectiveDark,
            oledBlack = appSettings.oledBlack,
            style = appSettings.surfaceStyle,
            context = context,
        )
    }

    val liveEnabled = appSettings.liveBackground &&
        !AnoxStyle.disablesLiveBackground &&
        !(effectiveDark && appSettings.oledBlack)

    val curatedPacks = remember(appSettings.themePack) {
        (listOf(
            ThemePack.Graphite,
            ThemePack.Anox,
            ThemePack.Forest,
            ThemePack.Ocean,
            ThemePack.Cobalt,
            ThemePack.Paper,
        ) + appSettings.themePack).distinct().take(6)
    }

    val styleOptions = remember(appSettings.surfaceStyle) {
        (listOf(
            SurfaceStyle.Glass,
            SurfaceStyle.Solid,
            SurfaceStyle.Soft,
            SurfaceStyle.Paper,
        ) + appSettings.surfaceStyle).distinct()
    }

    val materialNote = when (appSettings.surfaceStyle) {
        SurfaceStyle.Glass -> "Frosted depth"
        SurfaceStyle.Solid -> "Crisp matte"
        SurfaceStyle.Soft -> "Velvet lift"
        SurfaceStyle.Paper -> "Editorial ink"
        SurfaceStyle.Brutal -> "High contrast"
        SurfaceStyle.Signal -> "Laser edge"
    }

    val toneNote = when {
        appSettings.oledBlack -> "Pure OLED"
        appSettings.themeMode == ThemeMode.Dark -> "Midnight"
        appSettings.themeMode == ThemeMode.Light -> "Daylight"
        else -> "Follows system"
    }

    // Editorial header matching Step 0 & Step 2
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = "SURFACE STUDIO",
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 10.sp,
                letterSpacing = 2.6.sp,
                fontWeight = FontWeight.SemiBold,
            ),
            color = AnoxColor.Accent,
        )
        Text(
            text = "Craft your surface",
            style = MaterialTheme.typography.displaySmall.copy(
                fontSize = 28.sp,
                letterSpacing = (-0.6).sp,
                fontWeight = FontWeight.SemiBold,
            ),
            color = AnoxColor.TextPrimary,
            textAlign = TextAlign.Center,
        )
        Text(
            text = "Tone, material finish, and color update in real time.",
            style = MaterialTheme.typography.bodyMedium,
            color = AnoxColor.TextSecondary,
            textAlign = TextAlign.Center,
        )
    }

    // Live spatial Anox interface preview card
    AnoxThemePreviewCard(
        tokens = activeTokens,
        packLabel = appSettings.themePack.label,
        styleLabel = appSettings.surfaceStyle.label,
        lookLabel = if (liveEnabled) appSettings.liveStyle.label else "Off",
        dark = effectiveDark,
        liveBackground = liveEnabled,
        liveStyle = appSettings.liveStyle,
        liveIntensity = appSettings.liveIntensity,
    )

    // Unified architectural control deck (matches Step 0 container language)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .anoxSurface(
                fill = AnoxColor.Raised,
                borderColor = AnoxColor.Hairline,
                radius = 22.dp,
                role = SurfaceRoleKind.Content,
            )
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // 1. Tone (Dark / Light / System / OLED)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "TONE",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.sp,
                        letterSpacing = 1.6.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = AnoxColor.TextTertiary,
                )
                Text(
                    text = toneNote,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                    color = AnoxColor.TextSecondary,
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(AnoxColor.Overlay.copy(alpha = 0.65f), RoundedCornerShape(14.dp))
                    .border(0.5.dp, AnoxColor.Hairline, RoundedCornerShape(14.dp))
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                ThemeMode.entries.forEach { mode ->
                    val active = mode == appSettings.themeMode && !appSettings.oledBlack
                    WelcomeSegmentPill(
                        label = mode.label,
                        active = active,
                        haptics = haptics,
                        modifier = Modifier.weight(1f),
                    ) {
                        onAppSettingsChange(appSettings.copy(themeMode = mode, oledBlack = false))
                    }
                }
                WelcomeSegmentPill(
                    label = "OLED",
                    active = appSettings.oledBlack,
                    haptics = haptics,
                    toggleable = true,
                    modifier = Modifier.weight(0.9f),
                ) {
                    onAppSettingsChange(
                        appSettings.copy(
                            oledBlack = !appSettings.oledBlack,
                            themeMode = if (!appSettings.oledBlack) ThemeMode.Dark else appSettings.themeMode,
                        ),
                    )
                }
            }
        }

        StudioDeckDivider()

        // 2. Signature Palette (horizontally sculpted swatches + smooth expand-all drawer)
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "PALETTE",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.sp,
                        letterSpacing = 1.6.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = AnoxColor.TextTertiary,
                )
                Spacer(modifier = Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(AnoxColor.Accent.copy(alpha = 0.13f))
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = appSettings.themePack.label,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = AnoxColor.Accent,
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                Text(
                    text = if (showAllPacks) "Show curated" else "Explore ${availablePacks.size}",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = AnoxColor.Accent,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) {
                            haptics.key()
                            onToggleAllPacks()
                        }
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }

            if (!showAllPacks) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    curatedPacks.forEach { pack ->
                        val selected = pack == appSettings.themePack
                        val previewTokens = remember(
                            pack,
                            appSettings.themeAccent,
                            effectiveDark,
                            appSettings.oledBlack,
                            appSettings.surfaceStyle,
                        ) {
                            ThemeCatalog.resolve(
                                pack = pack,
                                accent = if (selected) appSettings.themeAccent else ThemeAccent.Match,
                                dark = effectiveDark,
                                oledBlack = appSettings.oledBlack,
                                style = appSettings.surfaceStyle,
                                context = context,
                            )
                        }
                        SurfaceSwatchPuck(
                            label = pack.label,
                            tokens = previewTokens,
                            selected = selected,
                            haptics = haptics,
                            modifier = Modifier.width(74.dp),
                            onClick = { onAppSettingsChange(appSettings.copy(themePack = pack)) },
                        )
                    }
                }
            } else {
                AnimatedVisibility(
                    visible = showAllPacks,
                    enter = fadeIn(tween(180)) + expandVertically(tween(200)),
                    exit = fadeOut(tween(140)) + shrinkVertically(tween(160)),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        availablePacks.chunked(4).forEach { row ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                row.forEach { pack ->
                                    val selected = pack == appSettings.themePack
                                    val previewTokens = remember(
                                        pack,
                                        appSettings.themeAccent,
                                        effectiveDark,
                                        appSettings.oledBlack,
                                        appSettings.surfaceStyle,
                                    ) {
                                        ThemeCatalog.resolve(
                                            pack = pack,
                                            accent = if (selected) appSettings.themeAccent else ThemeAccent.Match,
                                            dark = effectiveDark,
                                            oledBlack = appSettings.oledBlack,
                                            style = appSettings.surfaceStyle,
                                            context = context,
                                        )
                                    }
                                    SurfaceSwatchPuck(
                                        label = pack.label,
                                        tokens = previewTokens,
                                        selected = selected,
                                        haptics = haptics,
                                        modifier = Modifier.weight(1f),
                                        onClick = {
                                            onAppSettingsChange(appSettings.copy(themePack = pack))
                                        },
                                    )
                                }
                                repeat(4 - row.size) { Spacer(modifier = Modifier.weight(1f)) }
                            }
                        }
                    }
                }
            }
        }

        StudioDeckDivider()

        // 3. Material Finish
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "MATERIAL",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.sp,
                        letterSpacing = 1.6.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = AnoxColor.TextTertiary,
                )
                Text(
                    text = materialNote,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                    color = AnoxColor.TextSecondary,
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(AnoxColor.Overlay.copy(alpha = 0.65f), RoundedCornerShape(14.dp))
                    .border(0.5.dp, AnoxColor.Hairline, RoundedCornerShape(14.dp))
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                styleOptions.forEach { style ->
                    WelcomeSegmentPill(
                        label = style.label,
                        active = style == appSettings.surfaceStyle,
                        haptics = haptics,
                        modifier = Modifier.weight(1f),
                    ) {
                        onAppSettingsChange(appSettings.copy(surfaceStyle = style))
                    }
                }
            }
        }

        StudioDeckDivider()

        // 4. Ambient motion shader row inside the unified deck
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Ambient motion canvas",
                    style = MaterialTheme.typography.labelMedium,
                    color = AnoxColor.TextPrimary,
                )
                Text(
                    text = "Subtle live shader aura behind frosted glass",
                    style = MaterialTheme.typography.labelSmall,
                    color = AnoxColor.TextTertiary,
                )
            }
            AnoxSwitch(
                checked = appSettings.liveBackground,
                onCheckedChange = { enabled ->
                    onAppSettingsChange(appSettings.copy(liveBackground = enabled))
                },
                haptics = haptics,
            )
        }
    }
}

@Composable
private fun StudioDeckDivider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(0.5.dp)
            .background(AnoxColor.Hairline),
    )
}

@Composable
private fun SurfaceSwatchPuck(
    label: String,
    tokens: AnoxPaletteTokens,
    selected: Boolean,
    haptics: Tactile,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val cardShape = RoundedCornerShape(15.dp)
    val bgColor by animateColorAsState(
        targetValue = if (selected) {
            AnoxColor.Accent.copy(alpha = 0.14f)
        } else {
            AnoxColor.Overlay.copy(alpha = 0.42f)
        },
        animationSpec = tween(AnoxMotion.StateChangeMs.coerceAtLeast(100)),
        label = "swatch-bg",
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) AnoxColor.Accent else AnoxColor.Hairline,
        animationSpec = tween(AnoxMotion.StateChangeMs.coerceAtLeast(100)),
        label = "swatch-border",
    )

    Column(
        modifier = modifier
            .clip(cardShape)
            .background(bgColor, cardShape)
            .border(if (selected) 1.4.dp else 0.75.dp, borderColor, cardShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {
                haptics.key()
                onClick()
            }
            .padding(horizontal = 6.dp, vertical = 9.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        // Dual-tone color gem: base ground, surface card slice, primary accent & partner orb
        Canvas(modifier = Modifier.size(30.dp)) {
            val r = size.minDimension / 2f
            val c = Offset(size.width / 2f, size.height / 2f)
            drawCircle(color = tokens.base, radius = r, center = c)
            drawArc(
                color = tokens.raised,
                startAngle = -45f,
                sweepAngle = 180f,
                useCenter = true,
                topLeft = Offset.Zero,
                size = size,
            )
            drawCircle(
                color = tokens.accent,
                radius = r * 0.44f,
                center = Offset(c.x - r * 0.14f, c.y + r * 0.12f),
            )
            drawCircle(
                color = tokens.partner,
                radius = r * 0.21f,
                center = Offset(c.x + r * 0.34f, c.y - r * 0.24f),
            )
            drawCircle(
                color = tokens.hairline.copy(alpha = 0.9f),
                radius = r - 0.5.dp.toPx(),
                center = c,
                style = Stroke(width = 1.dp.toPx()),
            )
        }

        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 10.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            ),
            color = if (selected) AnoxColor.Accent else AnoxColor.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun WelcomePairStep(
    requestedPerms: List<String>,
    permsGranted: Boolean,
    haptics: Tactile,
    onRequestPerms: () -> Unit,
) {
    Spacer(modifier = Modifier.height(6.dp))

    EncryptedBridgeCard()

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = "Ready for Windows",
            style = MaterialTheme.typography.displaySmall.copy(
                fontSize = 30.sp,
                letterSpacing = (-0.6).sp,
                fontWeight = FontWeight.SemiBold,
            ),
            color = AnoxColor.TextPrimary,
            textAlign = TextAlign.Center,
        )
        Text(
            text = "Open Anox on your Windows PC, then connect instantly via QR scan, Wi-Fi discovery, Tailscale, or Bluetooth.",
            style = MaterialTheme.typography.bodyMedium,
            color = AnoxColor.TextSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = AnoxSpace.sm),
        )
    }

    if (requestedPerms.isNotEmpty()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .anoxSurface(
                    fill = AnoxColor.Raised,
                    borderColor = if (permsGranted) AnoxColor.Success.copy(alpha = 0.4f) else AnoxColor.Hairline,
                    radius = 20.dp,
                    role = SurfaceRoleKind.Content,
                )
                .padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AnoxSpace.md),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = "Bluetooth & Lockscreen Keepalive",
                    style = MaterialTheme.typography.labelMedium,
                    color = AnoxColor.TextPrimary,
                )
                Text(
                    text = if (permsGranted) {
                        "Ready — offline Bluetooth & background controls enabled."
                    } else {
                        "Optional: allow Bluetooth & notifications for offline fallback."
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (permsGranted) AnoxColor.Success else AnoxColor.TextTertiary,
                )
            }
            if (!permsGranted) {
                AnoxPillChip(
                    label = "Allow",
                    active = true,
                    haptics = haptics,
                    onClick = onRequestPerms,
                )
            }
        }
    }
}

@Composable
private fun EncryptedBridgeCard() {
    val reduced = AnoxMotion.reducedMotion
    val pulseT = if (reduced) {
        0.5f
    } else {
        val transition = rememberInfiniteTransition(label = "bridge-pulse")
        val v by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(2200, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "bridge-t",
        )
        v
    }
    val accent = AnoxColor.Accent
    val success = AnoxColor.Success
    val textPrimary = AnoxColor.TextPrimary
    val hairline = AnoxColor.Hairline

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(148.dp)
            .anoxSurface(
                fill = AnoxColor.Raised,
                borderColor = AnoxColor.Hairline,
                radius = 24.dp,
                role = SurfaceRoleKind.Floating,
            )
            .padding(20.dp),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val cy = h * 0.50f
            val phoneCenter = Offset(w * 0.22f, cy)
            val pcCenter = Offset(w * 0.78f, cy)

            // Dashed encrypted link line
            val linkStart = Offset(phoneCenter.x + 26.dp.toPx(), cy)
            val linkEnd = Offset(pcCenter.x - 34.dp.toPx(), cy)
            drawLine(
                color = hairline.copy(alpha = 0.9f),
                start = linkStart,
                end = linkEnd,
                strokeWidth = 1.5.dp.toPx(),
                cap = StrokeCap.Round,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 10f), -pulseT * 40f),
            )

            // Traveling luminous packet along link
            val pktX = linkStart.x + (linkEnd.x - linkStart.x) * pulseT
            drawCircle(
                color = success,
                radius = 4.dp.toPx(),
                center = Offset(pktX, cy),
            )

            // Phone silhouette
            val phoneSize = Size(30.dp.toPx(), 52.dp.toPx())
            drawRoundRect(
                color = accent.copy(alpha = 0.14f),
                topLeft = Offset(phoneCenter.x - phoneSize.width / 2f, cy - phoneSize.height / 2f),
                size = phoneSize,
                cornerRadius = CornerRadius(8.dp.toPx(), 8.dp.toPx()),
            )
            drawRoundRect(
                color = textPrimary,
                topLeft = Offset(phoneCenter.x - phoneSize.width / 2f, cy - phoneSize.height / 2f),
                size = phoneSize,
                cornerRadius = CornerRadius(8.dp.toPx(), 8.dp.toPx()),
                style = Stroke(width = 1.6.dp.toPx()),
            )

            // Windows PC monitor silhouette
            val pcSize = Size(58.dp.toPx(), 40.dp.toPx())
            val pcTopLeft = Offset(pcCenter.x - pcSize.width / 2f, cy - pcSize.height / 2f - 4.dp.toPx())
            drawRoundRect(
                color = accent.copy(alpha = 0.14f),
                topLeft = pcTopLeft,
                size = pcSize,
                cornerRadius = CornerRadius(7.dp.toPx(), 7.dp.toPx()),
            )
            drawRoundRect(
                color = textPrimary,
                topLeft = pcTopLeft,
                size = pcSize,
                cornerRadius = CornerRadius(7.dp.toPx(), 7.dp.toPx()),
                style = Stroke(width = 1.6.dp.toPx()),
            )
            // Monitor stand
            drawLine(
                color = textPrimary,
                start = Offset(pcCenter.x - 12.dp.toPx(), pcTopLeft.y + pcSize.height + 6.dp.toPx()),
                end = Offset(pcCenter.x + 12.dp.toPx(), pcTopLeft.y + pcSize.height + 6.dp.toPx()),
                strokeWidth = 1.6.dp.toPx(),
                cap = StrokeCap.Round,
            )
        }
    }
}

@Composable
private fun WelcomePillCta(
    label: String,
    primary: Boolean,
    haptics: Tactile,
    leadingIcon: (@Composable (Color) -> Unit)? = null,
    onClick: () -> Unit,
) {
    val fill = if (primary) AnoxColor.Accent else AnoxColor.Raised
    val fg = if (primary) AnoxColor.OnAccent else AnoxColor.TextPrimary
    val border = if (primary) Color.Transparent else AnoxColor.Hairline

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .anoxSurface(
                fill = fill,
                borderColor = border,
                radius = 999.dp,
                selected = primary,
                role = if (primary) SurfaceRoleKind.Floating else SurfaceRoleKind.Control,
            )
            .clip(CircleShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {
                haptics.key()
                onClick()
            },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (leadingIcon != null) {
            leadingIcon(fg)
            Spacer(modifier = Modifier.width(8.dp))
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.2.sp,
            ),
            color = fg,
        )
    }
}

@Composable
private fun WelcomeSegmentPill(
    label: String,
    active: Boolean,
    haptics: Tactile,
    modifier: Modifier = Modifier,
    toggleable: Boolean = false,
    onClick: () -> Unit,
) {
    val invert = active && AnoxStyle.isPaper
    val bgColor by animateColorAsState(
        targetValue = when {
            invert -> AnoxColor.TextPrimary
            active -> AnoxColor.Accent.copy(alpha = 0.22f)
            else -> Color.Transparent
        },
        animationSpec = tween(AnoxMotion.StateChangeMs.coerceAtLeast(100)),
        label = "welcome-seg-bg",
    )
    val textColor by animateColorAsState(
        targetValue = when {
            invert -> AnoxColor.Base
            active -> AnoxColor.Accent
            else -> AnoxColor.TextSecondary
        },
        animationSpec = tween(AnoxMotion.StateChangeMs.coerceAtLeast(100)),
        label = "welcome-seg-fg",
    )
    Box(
        modifier = modifier
            .height(34.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(color = bgColor, shape = RoundedCornerShape(11.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {
                if (!active || toggleable) {
                    haptics.key()
                    onClick()
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 10.sp,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
            ),
            color = textColor,
            maxLines = 1,
        )
    }
}

@Composable
private fun MinimalCapabilityRow(
    icon: @Composable () -> Unit,
    title: String,
    subtitle: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            modifier = Modifier.size(28.dp),
            contentAlignment = Alignment.Center,
        ) {
            icon()
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                color = AnoxColor.TextPrimary,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = AnoxColor.TextTertiary,
            )
        }
    }
}
