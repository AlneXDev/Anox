package dev.anox.remote.ui.web

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.anox.remote.net.AnoxClient
import dev.anox.remote.ui.Tactile
import dev.anox.remote.ui.controls.AnoxButton
import dev.anox.remote.ui.controls.AnoxGroupDivider
import dev.anox.remote.ui.controls.AnoxInputField
import dev.anox.remote.ui.controls.AnoxPillChip
import dev.anox.remote.ui.controls.AnoxRowGroup
import dev.anox.remote.ui.controls.AnoxSectionCard
import dev.anox.remote.ui.controls.LocalAnoxToast
import dev.anox.remote.ui.controls.SectionLabel
import dev.anox.remote.ui.icons.FullscreenIcon
import dev.anox.remote.ui.icons.WebBackIcon
import dev.anox.remote.ui.icons.WebCloseTabIcon
import dev.anox.remote.ui.icons.WebForwardIcon
import dev.anox.remote.ui.icons.WebHomeIcon
import dev.anox.remote.ui.icons.WebNewTabIcon
import dev.anox.remote.ui.icons.WebReloadIcon
import dev.anox.remote.ui.icons.ZoomInIcon
import dev.anox.remote.ui.icons.ZoomOutIcon
import dev.anox.remote.ui.keys.Keys
import dev.anox.remote.ui.theme.AnoxColor
import dev.anox.remote.ui.theme.AnoxMotion
import dev.anox.remote.ui.theme.AnoxRadius
import dev.anox.remote.ui.theme.AnoxSize
import dev.anox.remote.ui.theme.AnoxSpace
import dev.anox.remote.ui.theme.LocalAnoxContentPadding
import dev.anox.remote.ui.theme.SurfaceRoleKind
import dev.anox.remote.ui.theme.anoxSurface
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject

data class WebBookmark(val title: String, val url: String)

/**
 * Free local browser remote with navigation controls and device-local bookmarks (exportable
 * as JSON over clipboard — no account or cloud needed).
 */
@Composable
fun WebSurface(
    client: AnoxClient,
    haptics: Tactile,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("anox", Context.MODE_PRIVATE) }
    var bookmarks by remember { mutableStateOf(loadBookmarks(prefs)) }
    var urlInput by remember { mutableStateOf("") }
    var titleInput by remember { mutableStateOf("") }
    var adding by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    val toast = LocalAnoxToast.current
    val actionSeq = remember { AtomicInteger(5000) }

    LaunchedEffect(notice) {
        if (notice != null) {
            delay(1300)
            notice = null
        }
    }

    fun persist(next: List<WebBookmark>) {
        bookmarks = next
        saveBookmarks(prefs, next)
    }

    fun navigate(raw: String, newTab: Boolean = false) {
        val target = raw.trim()
        if (target.isEmpty()) return
        val formatted = if ("://" in target || " " in target || !target.contains('.')) {
            target
        } else {
            "https://$target"
        }
        val actions = buildList {
            if (newTab) {
                add(keyAction(Keys.Ctrl, Keys.T))
                add(delayAction(90))
            } else {
                add(keyAction(Keys.Ctrl, Keys.L))
                add(delayAction(50))
            }
            add(JSONObject().put("kind", "text").put("text", formatted))
            add(delayAction(30))
            add(keyAction(Keys.Enter))
        }
        client.runActions(actionSeq.incrementAndGet(), actions)
        haptics.click()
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
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 600.dp)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(AnoxSpace.md),
        ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SectionLabel("Web remote", modifier = Modifier.weight(1f))
            AnoxPillChip(
                label = notice ?: if (adding) "Cancel" else "+ Bookmark",
                active = adding || notice != null,
                accentWhenInactive = true,
                haptics = haptics,
                onClick = { adding = !adding },
            )
        }

        AnoxSectionCard {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AnoxSpace.sm),
            ) {
                AnoxInputField(
                    value = urlInput,
                    onValueChange = { urlInput = it },
                    placeholder = "URL or search query",
                    haptics = haptics,
                    showSearchIcon = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { navigate(urlInput) }),
                    modifier = Modifier.weight(1f),
                )
                AnoxButton(
                    label = "Go",
                    onClick = { navigate(urlInput) },
                    haptics = haptics,
                    enabled = urlInput.isNotBlank(),
                )
            }

            if (adding) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AnoxSpace.sm),
                ) {
                    AnoxInputField(
                        value = titleInput,
                        onValueChange = { titleInput = it },
                        placeholder = "Bookmark title",
                        haptics = haptics,
                        modifier = Modifier.weight(1f),
                    )
                    AnoxButton(
                        label = "Save",
                        onClick = {
                            val url = urlInput.trim()
                            if (url.isNotEmpty()) {
                                val title = titleInput.trim().ifEmpty { url.substringAfter("://").substringBefore("/") }
                                persist(listOf(WebBookmark(title, url)) + bookmarks)
                                titleInput = ""
                                urlInput = ""
                                adding = false
                                toast?.show("Saved bookmark")
                            }
                        },
                        haptics = haptics,
                        enabled = urlInput.isNotBlank(),
                    )
                }
            }

            // Calm unified segmented bars instead of 9 individually framed squares
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(AnoxSize.ButtonHeight)
                    .clip(RoundedCornerShape(AnoxRadius.sm))
                    .background(AnoxColor.Overlay.copy(alpha = 0.55f))
                    .border(0.75.dp, AnoxColor.Hairline.copy(alpha = 0.55f), RoundedCornerShape(AnoxRadius.sm)),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WebSegmentButton("Back", Modifier.weight(1f), haptics, { client.chord(Keys.Alt, Keys.Left) }) {
                    WebBackIcon(tint = it, size = 18.dp)
                }
                Box(Modifier.width(1.dp).height(22.dp).background(AnoxColor.Hairline.copy(alpha = 0.65f)))
                WebSegmentButton("Forward", Modifier.weight(1f), haptics, { client.chord(Keys.Alt, Keys.Right) }) {
                    WebForwardIcon(tint = it, size = 18.dp)
                }
                Box(Modifier.width(1.dp).height(22.dp).background(AnoxColor.Hairline.copy(alpha = 0.65f)))
                WebSegmentButton("Reload", Modifier.weight(1f), haptics, {
                    client.chord(Keys.function(4))
                    toast?.show("Reloading page")
                }) {
                    WebReloadIcon(tint = it, size = 18.dp)
                }
                Box(Modifier.width(1.dp).height(22.dp).background(AnoxColor.Hairline.copy(alpha = 0.65f)))
                WebSegmentButton("Home", Modifier.weight(1f), haptics, { client.chord(Keys.Alt, Keys.Home) }) {
                    WebHomeIcon(tint = it, size = 18.dp)
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(AnoxSize.ButtonHeight)
                    .clip(RoundedCornerShape(AnoxRadius.sm))
                    .background(AnoxColor.Overlay.copy(alpha = 0.55f))
                    .border(0.75.dp, AnoxColor.Hairline.copy(alpha = 0.55f), RoundedCornerShape(AnoxRadius.sm)),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WebSegmentButton("New tab", Modifier.weight(1f), haptics, { client.chord(Keys.Ctrl, Keys.T) }) {
                    WebNewTabIcon(tint = it, size = 18.dp)
                }
                Box(Modifier.width(1.dp).height(22.dp).background(AnoxColor.Hairline.copy(alpha = 0.65f)))
                WebSegmentButton("Close tab", Modifier.weight(1f), haptics, { client.chord(Keys.Ctrl, Keys.W) }) {
                    WebCloseTabIcon(tint = it, size = 17.dp)
                }
                Box(Modifier.width(1.dp).height(22.dp).background(AnoxColor.Hairline.copy(alpha = 0.65f)))
                WebSegmentButton("Zoom out", Modifier.weight(1f), haptics, { client.chord(Keys.Ctrl, Keys.Minus) }) {
                    ZoomOutIcon(tint = it, size = 18.dp)
                }
                Box(Modifier.width(1.dp).height(22.dp).background(AnoxColor.Hairline.copy(alpha = 0.65f)))
                WebSegmentButton("Zoom in", Modifier.weight(1f), haptics, { client.chord(Keys.Ctrl, Keys.Equal) }) {
                    ZoomInIcon(tint = it, size = 18.dp)
                }
                Box(Modifier.width(1.dp).height(22.dp).background(AnoxColor.Hairline.copy(alpha = 0.65f)))
                WebSegmentButton("Fullscreen", Modifier.weight(1f), haptics, { client.chord(Keys.function(10)) }) {
                    FullscreenIcon(tint = it, size = 17.dp)
                }
            }
        }

        Spacer(modifier = Modifier.height(AnoxSpace.xs))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SectionLabel("Bookmarks", modifier = Modifier.weight(1f))
            Text(
                text = "EXPORT",
                style = MaterialTheme.typography.labelMedium,
                color = AnoxColor.TextSecondary,
                modifier = Modifier
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("Anox bookmarks", exportJson(bookmarks)))
                        haptics.click()
                        notice = "COPIED"
                        toast?.show("Bookmarks copied")
                    }
                    .padding(horizontal = AnoxSpace.sm, vertical = AnoxSpace.xs),
            )
            Text(
                text = "IMPORT",
                style = MaterialTheme.typography.labelMedium,
                color = AnoxColor.Accent,
                modifier = Modifier
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        val clip = cm.primaryClip
                        val raw = if (clip != null && clip.itemCount > 0) {
                            clip.getItemAt(0).coerceToText(context)?.toString()
                        } else {
                            null
                        }
                        val parsed = raw?.let(::importJson)
                        if (parsed != null) {
                            persist(parsed)
                            haptics.gesture()
                            notice = "IMPORTED"
                            toast?.show("Imported bookmarks")
                        }
                    }
                    .padding(start = AnoxSpace.xs, top = AnoxSpace.xs, bottom = AnoxSpace.xs),
            )
        }

        AnoxRowGroup {
            bookmarks.forEachIndexed { index, bm ->
                if (index > 0) {
                    AnoxGroupDivider(insetStart = AnoxSpace.lg)
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = AnoxSize.RowHeightTwo)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { navigate(bm.url, newTab = true) }
                        .padding(horizontal = AnoxSpace.lg, vertical = AnoxSpace.sm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AnoxSpace.sm),
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = bm.title,
                            style = MaterialTheme.typography.bodyLarge,
                            color = AnoxColor.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = bm.url,
                            style = MaterialTheme.typography.labelSmall,
                            color = AnoxColor.TextTertiary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = "Open",
                        style = MaterialTheme.typography.labelMedium,
                        color = AnoxColor.TextSecondary,
                        modifier = Modifier
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) { navigate(bm.url, newTab = false) }
                            .padding(horizontal = AnoxSpace.sm, vertical = AnoxSpace.xs),
                    )
                    Text(
                        text = "×",
                        style = MaterialTheme.typography.titleMedium,
                        color = AnoxColor.TextTertiary,
                        modifier = Modifier
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClickLabel = "Delete bookmark",
                            ) {
                                haptics.key()
                                persist(bookmarks.filterNot { it == bm })
                            }
                            .padding(horizontal = AnoxSpace.sm, vertical = AnoxSpace.sm),
                    )
                }
            }
        }
        }
    }
}

@Composable
private fun WebSegmentButton(
    description: String,
    modifier: Modifier,
    haptics: Tactile,
    onClick: () -> Unit,
    icon: @Composable (Color) -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.92f else 1f,
        animationSpec = tween(AnoxMotion.PressMs, easing = AnoxMotion.Pulse),
        label = "web-seg-scale",
    )
    val bg by animateColorAsState(
        targetValue = if (pressed) AnoxColor.Accent.copy(alpha = 0.16f) else Color.Transparent,
        animationSpec = tween(AnoxMotion.PressMs, easing = AnoxMotion.Pulse),
        label = "web-seg-bg",
    )
    val tint = if (pressed) AnoxColor.Accent else AnoxColor.TextPrimary

    Box(
        modifier = modifier
            .fillMaxHeight()
            .background(bg)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .semantics {
                this.contentDescription = description
                this.role = Role.Button
            }
            .clickable(
                interactionSource = interaction,
                indication = null,
            ) {
                haptics.key()
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        icon(tint)
    }
}

private fun keyAction(vararg keys: AnoxClient.Key): JSONObject {
    val array = JSONArray()
    keys.forEach {
        array.put(JSONObject().put("scancode", it.scancode).put("extended", it.extended))
    }
    return JSONObject().put("kind", "key").put("keys", array)
}

private fun delayAction(ms: Int): JSONObject =
    JSONObject().put("kind", "delay").put("ms", ms)

private const val PREF_BOOKMARKS = "web.bookmarks"

private val defaultBookmarks = listOf(
    WebBookmark("YouTube", "https://youtube.com"),
    WebBookmark("GitHub", "https://github.com"),
    WebBookmark("Twitch", "https://twitch.tv"),
    WebBookmark("Reddit", "https://reddit.com"),
)

private fun loadBookmarks(prefs: android.content.SharedPreferences): List<WebBookmark> =
    prefs.getString(PREF_BOOKMARKS, null)?.let(::importJson) ?: defaultBookmarks

private fun saveBookmarks(prefs: android.content.SharedPreferences, list: List<WebBookmark>) {
    prefs.edit().putString(PREF_BOOKMARKS, exportJson(list)).apply()
}

private fun exportJson(list: List<WebBookmark>): String = JSONArray().apply {
    list.forEach {
        put(JSONObject().put("title", it.title).put("url", it.url))
    }
}.toString()

private fun importJson(raw: String): List<WebBookmark>? = runCatching {
    val arr = JSONArray(raw)
    buildList(arr.length()) {
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val url = o.optString("url").trim()
            if (url.isNotEmpty()) {
                add(WebBookmark(o.optString("title", url), url))
            }
        }
    }
}.getOrNull()
