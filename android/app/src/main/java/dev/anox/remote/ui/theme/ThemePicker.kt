package dev.anox.remote.ui.theme

import android.content.Context
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.anox.remote.ui.Tactile
import dev.anox.remote.ui.controls.AnoxPillChip
import dev.anox.remote.ui.controls.AnoxSectionCard
import dev.anox.remote.ui.controls.AnoxSwitch
import dev.anox.remote.ui.controls.SectionLabel
import dev.anox.remote.ui.icons.AnoxLogoMark

enum class AppearanceGroupTab(val label: String) {
    Colours("Colours"),
    Style("Style"),
    Background("Background"),
    TextMotion("Text & motion"),
}

/**
 * Appearance Studio list items:
 * Live [AnoxThemePreviewCard] on top + 4 groups (`Colours`, `Style`, `Background`,
 * `Text & motion`), with miniature option previews.
 */
fun LazyListScope.themeAppearanceItems(
    context: Context,
    effectiveDark: Boolean,
    activeGroup: AppearanceGroupTab,
    onSelectGroup: (AppearanceGroupTab) -> Unit,
    showAllPacks: Boolean,
    onToggleShowAllPacks: () -> Unit,
    showAllLooks: Boolean,
    onToggleShowAllLooks: () -> Unit,
    themeMode: ThemeMode,
    themePack: ThemePack,
    themeAccent: ThemeAccent,
    oledBlack: Boolean,
    surfaceStyle: SurfaceStyle,
    glassLook: GlassLookStyle,
    cornerStyle: CornerStyle,
    density: UiDensity,
    liveBackground: Boolean,
    liveStyle: LiveBackgroundStyle,
    liveIntensity: LiveIntensity,
    textSize: AppTextSize,
    motionLevel: MotionLevel,
    launcherIcon: LauncherIconVariant,
    haptics: Tactile,
    onThemeModeChange: (ThemeMode) -> Unit,
    onThemePackChange: (ThemePack) -> Unit,
    onThemeAccentChange: (ThemeAccent) -> Unit,
    onOledBlackChange: (Boolean) -> Unit,
    onSurfaceStyleChange: (SurfaceStyle) -> Unit,
    onGlassLookChange: (GlassLookStyle) -> Unit,
    onCornerStyleChange: (CornerStyle) -> Unit,
    onDensityChange: (UiDensity) -> Unit,
    onLiveBackgroundChange: (Boolean) -> Unit,
    onLiveStyleChange: (LiveBackgroundStyle) -> Unit,
    onLiveIntensityChange: (LiveIntensity) -> Unit,
    onTextSizeChange: (AppTextSize) -> Unit,
    onMotionLevelChange: (MotionLevel) -> Unit,
    onLauncherIconChange: (LauncherIconVariant) -> Unit,
) {
    val availablePacks = ThemePack.entries.filter { pack ->
        pack != ThemePack.Dynamic || Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    }
    val displayedPacks = if (showAllPacks) {
        availablePacks
    } else {
        (ThemePack.featured + themePack).distinct().filter { it in availablePacks }
    }
    val packRows = displayedPacks.chunked(3)
    val styleRows = SurfaceStyle.entries.chunked(2)

    val allLookOptions: List<LiveBackgroundStyle?> = buildList {
        add(null) // Off
        if (showAllLooks) {
            addAll(LiveBackgroundStyle.entries)
        } else {
            val featured = if (!liveBackground) {
                LiveBackgroundStyle.featured
            } else {
                (LiveBackgroundStyle.featured + liveStyle).distinct()
            }
            addAll(featured)
        }
    }
    val lookRows = allLookOptions.chunked(3)
    val accentRows = ThemeAccent.studioSwatches.chunked(4)

    item(key = "appearance_live_preview") {
        Column(verticalArrangement = Arrangement.spacedBy(AnoxSpace.sm)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionLabel("Appearance")
                Spacer(modifier = Modifier.weight(1f))
                Text(
                    text = "${themePack.label} · ${surfaceStyle.label}",
                    style = MaterialTheme.typography.labelSmall,
                    color = AnoxColor.Accent,
                )
            }
            val liveEnabled = liveBackground &&
                !AnoxStyle.disablesLiveBackground &&
                !(effectiveDark && oledBlack)
            val activeTokens = remember(
                themePack,
                themeAccent,
                effectiveDark,
                oledBlack,
                surfaceStyle,
                context,
            ) {
                ThemeCatalog.resolve(
                    pack = themePack,
                    accent = themeAccent,
                    dark = effectiveDark,
                    oledBlack = oledBlack,
                    style = surfaceStyle,
                    context = context,
                )
            }
            AnoxThemePreviewCard(
                tokens = activeTokens,
                packLabel = "${themePack.label} · ${surfaceStyle.label}",
                styleLabel = surfaceStyle.label,
                lookLabel = if (liveEnabled) liveStyle.label else "Off",
                dark = effectiveDark,
                liveBackground = liveEnabled,
                liveStyle = liveStyle,
                liveIntensity = liveIntensity,
            )
            SegmentedChipRow(
                labels = AppearanceGroupTab.entries.map { it.label },
                selectedIndex = AppearanceGroupTab.entries.indexOf(activeGroup),
                haptics = haptics,
                onSelect = { idx -> onSelectGroup(AppearanceGroupTab.entries[idx]) },
            )
        }
    }

    when (activeGroup) {
        AppearanceGroupTab.Colours -> {
            item(key = "colours_mode") {
                Column(verticalArrangement = Arrangement.spacedBy(AnoxSpace.xs)) {
                    SectionLabel("Mode")
                    AnoxSectionCard {
                        SegmentedChipRow(
                            labels = ThemeMode.entries.map { it.label },
                            selectedIndex = ThemeMode.entries.indexOf(themeMode),
                            haptics = haptics,
                            nested = true,
                            onSelect = { idx -> onThemeModeChange(ThemeMode.entries[idx]) },
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 44.dp)
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                ) {
                                    haptics.key()
                                    onOledBlackChange(!oledBlack)
                                },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(AnoxSpace.md),
                        ) {
                            Text(
                                text = "True black OLED",
                                style = MaterialTheme.typography.labelMedium,
                                color = AnoxColor.TextPrimary,
                                modifier = Modifier.weight(1f),
                            )
                            AnoxSwitch(
                                checked = oledBlack,
                                onCheckedChange = onOledBlackChange,
                                haptics = haptics,
                            )
                        }
                    }
                }
            }

            item(key = "packs_hdr") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = AnoxSpace.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SectionLabel("Theme packs (${availablePacks.size})")
                    Spacer(modifier = Modifier.weight(1f))
                    AnoxPillChip(
                        label = if (showAllPacks) "Most used" else "See all ${availablePacks.size}",
                        active = showAllPacks,
                        accentWhenInactive = true,
                        haptics = haptics,
                        onClick = onToggleShowAllPacks,
                    )
                }
            }

            itemsIndexed(
                items = packRows,
                key = { idx, _ -> "pack_row_$idx" },
            ) { _, row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(AnoxSpace.sm),
                ) {
                    row.forEach { pack ->
                        val selected = pack == themePack
                        val previewTokens = remember(pack, themeAccent, effectiveDark, oledBlack, surfaceStyle) {
                            ThemeCatalog.resolve(
                                pack = pack,
                                accent = if (selected) themeAccent else ThemeAccent.Match,
                                dark = effectiveDark,
                                oledBlack = oledBlack,
                                style = surfaceStyle,
                                context = context,
                            )
                        }
                        AnoxThemeOptionCard(
                            label = pack.label,
                            tokens = previewTokens,
                            selected = selected,
                            haptics = haptics,
                            modifier = Modifier.weight(1f),
                            onClick = { onThemePackChange(pack) },
                        )
                    }
                    repeat(3 - row.size) { Spacer(modifier = Modifier.weight(1f)) }
                }
            }

            item(key = "accent_grid") {
                Column(verticalArrangement = Arrangement.spacedBy(AnoxSpace.sm)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SectionLabel("Accent")
                        Spacer(modifier = Modifier.weight(1f))
                        Text(
                            text = themeAccent.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = AnoxColor.Accent,
                        )
                    }
                    val packDefaultAccent = remember(themePack, effectiveDark, oledBlack, surfaceStyle) {
                        ThemeCatalog.resolve(
                            pack = themePack,
                            accent = ThemeAccent.Match,
                            dark = effectiveDark,
                            oledBlack = oledBlack,
                            style = surfaceStyle,
                            context = context,
                        ).accent
                    }
                    AnoxSectionCard {
                        accentRows.forEach { row ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(AnoxSpace.xs),
                            ) {
                                row.forEach { accent ->
                                    val selected = accent == themeAccent
                                    val dotColor = accent.colorFor(effectiveDark) ?: packDefaultAccent
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clickable(
                                                interactionSource = remember { MutableInteractionSource() },
                                                indication = null,
                                            ) {
                                                haptics.key()
                                                onThemeAccentChange(accent)
                                            }
                                            .padding(vertical = 4.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(34.dp)
                                                .then(
                                                    if (selected) {
                                                        Modifier
                                                            .border(2.dp, dotColor, CircleShape)
                                                            .padding(3.dp)
                                                    } else {
                                                        Modifier
                                                    },
                                                )
                                                .clip(CircleShape)
                                                .background(dotColor)
                                                .border(0.75.dp, AnoxColor.Hairline, CircleShape),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            if (selected) {
                                                val checkInk = if (dotColor.luminanceOrDark()) Color(0xFF121212) else Color.White
                                                AnimatedCheckBadge(selected = true, tint = checkInk, sizeDp = 13f)
                                            }
                                        }
                                        Text(
                                            text = if (accent == ThemeAccent.Match) "Match" else accent.label,
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontSize = 10.sp,
                                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                            ),
                                            color = if (selected) AnoxColor.Accent else AnoxColor.TextSecondary,
                                            textAlign = TextAlign.Center,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                repeat(4 - row.size) { Spacer(modifier = Modifier.weight(1f)) }
                            }
                        }
                    }
                }
            }

            item(key = "app_icon_grid") {
                val iconRows = remember { LauncherIconVariant.entries.chunked(5) }
                Column(verticalArrangement = Arrangement.spacedBy(AnoxSpace.sm)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SectionLabel("App icon")
                        Spacer(modifier = Modifier.weight(1f))
                        Text(
                            text = "${launcherIcon.label} · applies on exit",
                            style = MaterialTheme.typography.labelSmall,
                            color = AnoxColor.Accent,
                        )
                    }
                    AnoxSectionCard {
                        iconRows.forEach { row ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(AnoxSpace.xs),
                            ) {
                                row.forEach { variant ->
                                    val selected = variant == launcherIcon
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clickable(
                                                interactionSource = remember { MutableInteractionSource() },
                                                indication = null,
                                            ) {
                                                if (!selected) {
                                                    haptics.key()
                                                    onLauncherIconChange(variant)
                                                }
                                            }
                                            .padding(vertical = 4.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(42.dp)
                                                .then(
                                                    if (selected) {
                                                        Modifier
                                                            .border(2.dp, AnoxColor.Accent, RoundedCornerShape(13.dp))
                                                            .padding(3.dp)
                                                    } else {
                                                        Modifier
                                                    },
                                                )
                                                .clip(RoundedCornerShape(11.dp))
                                                .background(Color(0xFFF6F8FA))
                                                .border(0.75.dp, Color(0x26000000), RoundedCornerShape(11.dp)),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            AnoxLogoMark(
                                                accent = variant.startColor,
                                                partner = variant.endColor,
                                                size = 24.dp,
                                                liquid = false,
                                            )
                                        }
                                        Text(
                                            text = variant.label,
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontSize = 10.sp,
                                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                            ),
                                            color = if (selected) AnoxColor.Accent else AnoxColor.TextSecondary,
                                            textAlign = TextAlign.Center,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                repeat(5 - row.size) { Spacer(modifier = Modifier.weight(1f)) }
                            }
                        }
                    }
                }
            }
        }

        AppearanceGroupTab.Style -> {
            item(key = "style_hdr") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = AnoxSpace.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SectionLabel("Surface style")
                    Spacer(modifier = Modifier.weight(1f))
                    Text(
                        text = surfaceStyle.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = AnoxColor.Accent,
                    )
                }
            }

            itemsIndexed(
                items = styleRows,
                key = { idx, _ -> "style_row_$idx" },
            ) { _, row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(AnoxSpace.sm),
                ) {
                    row.forEach { style ->
                        AnoxStyleOptionCard(
                            style = style,
                            pack = themePack,
                            dark = effectiveDark,
                            selected = style == surfaceStyle,
                            haptics = haptics,
                            modifier = Modifier.weight(1f),
                            onClick = { onSurfaceStyleChange(style) },
                        )
                    }
                    repeat(2 - row.size) { Spacer(modifier = Modifier.weight(1f)) }
                }
            }

            if (surfaceStyle == SurfaceStyle.Glass) {
                item(key = "glass_look_row") {
                    Column(verticalArrangement = Arrangement.spacedBy(AnoxSpace.xs)) {
                        SectionLabel("Glass look")
                        SegmentedChipRow(
                            labels = GlassLookStyle.entries.map { it.label },
                            selectedIndex = GlassLookStyle.entries.indexOf(glassLook),
                            haptics = haptics,
                            onSelect = { idx -> onGlassLookChange(GlassLookStyle.entries[idx]) },
                        )
                    }
                }
            }

            item(key = "style_corners") {
                Column(verticalArrangement = Arrangement.spacedBy(AnoxSpace.xs)) {
                    SectionLabel("Corners")
                    SegmentedChipRow(
                        labels = CornerStyle.entries.map { it.label },
                        selectedIndex = CornerStyle.entries.indexOf(cornerStyle),
                        haptics = haptics,
                        onSelect = { idx -> onCornerStyleChange(CornerStyle.entries[idx]) },
                    )
                }
            }

            item(key = "style_spacing") {
                Column(verticalArrangement = Arrangement.spacedBy(AnoxSpace.xs)) {
                    SectionLabel("Spacing")
                    SegmentedChipRow(
                        labels = UiDensity.entries.map { it.label },
                        selectedIndex = UiDensity.entries.indexOf(density),
                        haptics = haptics,
                        onSelect = { idx -> onDensityChange(UiDensity.entries[idx]) },
                    )
                }
            }
        }

        AppearanceGroupTab.Background -> {
            item(key = "bg_live_toggle") {
                AnoxSectionCard {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 44.dp)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) {
                                haptics.key()
                                onLiveBackgroundChange(!liveBackground)
                            },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AnoxSpace.md),
                    ) {
                        Text(
                            text = "Live wallpaper",
                            style = MaterialTheme.typography.labelMedium,
                            color = AnoxColor.TextPrimary,
                            modifier = Modifier.weight(1f),
                        )
                        AnoxSwitch(
                            checked = liveBackground,
                            onCheckedChange = onLiveBackgroundChange,
                            haptics = haptics,
                        )
                    }
                }
            }

            item(key = "bg_looks_hdr") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = AnoxSpace.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SectionLabel("Background look (${LiveBackgroundStyle.entries.size})")
                    Spacer(modifier = Modifier.weight(1f))
                    AnoxPillChip(
                        label = if (showAllLooks) "Picks" else "See all ${LiveBackgroundStyle.entries.size}",
                        active = showAllLooks,
                        accentWhenInactive = true,
                        haptics = haptics,
                        onClick = onToggleShowAllLooks,
                    )
                }
            }

            val previewTokens = ThemeCatalog.resolve(
                pack = themePack,
                accent = themeAccent,
                dark = effectiveDark,
                oledBlack = oledBlack,
                style = surfaceStyle,
                context = context,
            )

            itemsIndexed(
                items = lookRows,
                key = { idx, row -> "look_row_${idx}_${row.first()?.id ?: "off"}" },
            ) { _, row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(AnoxSpace.sm),
                ) {
                    row.forEach { look ->
                        val selected = if (look == null) !liveBackground else (liveBackground && liveStyle == look)
                        AnoxLookOptionCard(
                            look = look,
                            label = look?.label ?: "Off",
                            tokens = previewTokens,
                            dark = effectiveDark,
                            selected = selected,
                            haptics = haptics,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                if (look == null) {
                                    onLiveBackgroundChange(false)
                                } else {
                                    if (!liveBackground) onLiveBackgroundChange(true)
                                    onLiveStyleChange(look)
                                }
                            },
                        )
                    }
                    repeat(3 - row.size) { Spacer(modifier = Modifier.weight(1f)) }
                }
            }

            if (liveBackground) {
                item(key = "bg_intensity") {
                    Column(verticalArrangement = Arrangement.spacedBy(AnoxSpace.xs)) {
                        SectionLabel("Intensity")
                        SegmentedChipRow(
                            labels = LiveIntensity.entries.map { it.label },
                            selectedIndex = LiveIntensity.entries.indexOf(liveIntensity),
                            haptics = haptics,
                            onSelect = { idx -> onLiveIntensityChange(LiveIntensity.entries[idx]) },
                        )
                    }
                }
            }
        }

        AppearanceGroupTab.TextMotion -> {
            item(key = "text_size_controls") {
                Column(verticalArrangement = Arrangement.spacedBy(AnoxSpace.xs)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SectionLabel("Text size")
                        Spacer(modifier = Modifier.weight(1f))
                        Text(
                            text = "${(textSize.factor * 100).toInt()}%",
                            style = MaterialTheme.typography.labelSmall.merge(TabularNumbers),
                            color = AnoxColor.Accent,
                        )
                    }
                    SegmentedChipRow(
                        labels = AppTextSize.entries.map { it.label },
                        selectedIndex = AppTextSize.entries.indexOf(textSize),
                        haptics = haptics,
                        onSelect = { idx -> onTextSizeChange(AppTextSize.entries[idx]) },
                    )
                }
            }

            item(key = "motion_controls") {
                Column(verticalArrangement = Arrangement.spacedBy(AnoxSpace.xs)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SectionLabel("Motion")
                        Spacer(modifier = Modifier.weight(1f))
                        Text(
                            text = motionLevel.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = AnoxColor.Accent,
                        )
                    }
                    SegmentedChipRow(
                        labels = MotionLevel.entries.map { it.label },
                        selectedIndex = MotionLevel.entries.indexOf(motionLevel),
                        haptics = haptics,
                        onSelect = { idx -> onMotionLevelChange(MotionLevel.entries[idx]) },
                    )
                }
            }
        }
    }
}

private fun Color.luminanceOrDark(): Boolean =
    (0.2126f * red + 0.7152f * green + 0.0722f * blue) > 0.48f

@Composable
private fun SegmentedChipRow(
    labels: List<String>,
    selectedIndex: Int,
    haptics: Tactile,
    onSelect: (Int) -> Unit,
    nested: Boolean = false,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (nested) {
                    Modifier.background(
                        color = AnoxColor.Overlay.copy(alpha = if (AnoxStyle.isGlass) 0.26f else 0.75f),
                        shape = RoundedCornerShape(AnoxRadius.sm),
                    )
                } else {
                    Modifier.anoxSurface(
                        fill = AnoxColor.Raised,
                        borderColor = AnoxColor.Hairline,
                        radius = AnoxRadius.md,
                        role = SurfaceRoleKind.Content,
                    )
                },
            )
            .padding(AnoxSpace.xs),
        horizontalArrangement = Arrangement.spacedBy(AnoxSpace.xs),
    ) {
        labels.forEachIndexed { idx, label ->
            val active = idx == selectedIndex
            val invert = active && AnoxStyle.isPaper
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(36.dp)
                    .background(
                        color = when {
                            invert -> AnoxColor.TextPrimary
                            active -> AnoxColor.Accent.copy(alpha = 0.16f)
                            else -> Color.Transparent
                        },
                        shape = RoundedCornerShape(AnoxRadius.sm),
                    )
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) {
                        if (!active) {
                            haptics.key()
                            onSelect(idx)
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                    color = when {
                        invert -> AnoxColor.Base
                        active -> AnoxColor.Accent
                        else -> AnoxColor.TextSecondary
                    },
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
