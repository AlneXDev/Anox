package dev.anox.remote.ui.clipboard

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.anox.remote.net.AnoxClient
import dev.anox.remote.ui.Tactile
import dev.anox.remote.ui.controls.AnoxButton
import dev.anox.remote.ui.controls.AnoxPillChip
import dev.anox.remote.ui.controls.AnoxSectionCard
import dev.anox.remote.ui.controls.AnoxSwitch
import dev.anox.remote.ui.controls.LocalAnoxToast
import dev.anox.remote.ui.controls.SectionLabel
import dev.anox.remote.ui.icons.DownloadFileIcon
import dev.anox.remote.ui.icons.FileIcon
import dev.anox.remote.ui.icons.ImageIcon
import dev.anox.remote.ui.icons.SettingsGearIcon
import dev.anox.remote.ui.icons.UploadFileIcon
import dev.anox.remote.ui.theme.AnoxColor
import dev.anox.remote.ui.theme.AnoxRadius
import dev.anox.remote.ui.theme.AnoxSize
import dev.anox.remote.ui.theme.AnoxSpace
import dev.anox.remote.ui.theme.LocalAnoxContentPadding
import dev.anox.remote.ui.theme.SurfaceRoleKind
import dev.anox.remote.ui.theme.TabularNumbers
import dev.anox.remote.ui.theme.anoxSurface
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Unified Clipboard & Two-Way File Transfer surface:
 * - Instant PC ⇄ Phone text composer & clipboard history
 * - Two-way file transfers (Send any file to PC `Downloads/Anox`, Pull copied Explorer files `CF_HDROP`)
 * - Live image clipboard preview, save-to-phone, and TTL privacy controls
 */
@Composable
fun ClipboardSurface(
    client: AnoxClient,
    haptics: Tactile,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("anox", Context.MODE_PRIVATE) }
    val systemClipboard = remember {
        context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    }

    var text by remember { mutableStateOf("") }
    var receive by remember { mutableStateOf(prefs.getBoolean(PREF_RECEIVE, false)) }
    var sendToPc by remember { mutableStateOf(prefs.getBoolean(PREF_SEND, false)) }
    var imageTtlMinutes by remember { mutableIntStateOf(prefs.getInt(PREF_IMAGE_TTL_MIN, 5)) }
    var imageRemainingSec by remember { mutableIntStateOf(0) }
    var showSettings by remember { mutableStateOf(false) }
    var copiedToPhone by remember { mutableStateOf<String?>(null) }
    var pendingConfirmLabel by remember { mutableStateOf("Pasted") }
    var confirmation by remember { mutableStateOf<String?>(null) }
    var localNotice by remember { mutableStateOf<String?>(null) }
    var localError by remember { mutableStateOf<String?>(null) }
    var seenAcks by remember { mutableIntStateOf(client.clipboardAcks.value) }
    val scope = rememberCoroutineScope()
    val toast = LocalAnoxToast.current

    val clips by client.clips.collectAsState()
    val clipImageBytes by client.clipboardImage.collectAsState()
    val transfers by client.fileTransfers.collectAsState()
    val acks by client.clipboardAcks.collectAsState()
    val error by client.clipboardError.collectAsState()

    val clipImageBitmap by produceState<ImageBitmap?>(
        initialValue = null,
        key1 = clipImageBytes,
    ) {
        value = clipImageBytes?.let { bytes ->
            withContext(Dispatchers.Default) {
                runCatching {
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                    var sample = 1
                    while (maxOf(bounds.outWidth / sample, bounds.outHeight / sample) > 1080) {
                        sample *= 2
                    }
                    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)?.asImageBitmap()
                }.getOrNull()
            }
        }
    }

    val filePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) {
            localError = null
            client.sendFile(context, uri)
            haptics.click()
        }
    }

    val imagePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent(),
    ) { uri: Uri? ->
        if (uri != null) {
            localError = null
            scope.launch {
                val png = withContext(Dispatchers.IO) { encodeUriAsPng(context, uri) }
                if (png != null) {
                    pendingConfirmLabel = "Image sent"
                    client.pushClipboardImage(png)
                    haptics.click()
                } else {
                    localError = "Unable to encode image within 1.8 MB limit."
                    haptics.secondaryClick()
                }
            }
        }
    }

    LaunchedEffect(clipImageBytes, imageTtlMinutes) {
        if (clipImageBytes == null) {
            imageRemainingSec = 0
            return@LaunchedEffect
        }
        imageRemainingSec = imageTtlMinutes * 60
        while (imageRemainingSec > 0) {
            delay(1000)
            imageRemainingSec--
        }
        client.clearLocalClipboardImage()
    }

    LaunchedEffect(receive) {
        client.receiveClipboard = receive
        prefs.edit().putBoolean(PREF_RECEIVE, receive).apply()
        if (receive) client.requestClipboard()
    }

    LaunchedEffect(sendToPc) {
        prefs.edit().putBoolean(PREF_SEND, sendToPc).apply()
    }

    LaunchedEffect(acks) {
        if (acks == seenAcks) return@LaunchedEffect
        seenAcks = acks
        confirmation = pendingConfirmLabel
        toast?.show(pendingConfirmLabel)
        haptics.click()
        delay(CONFIRM_MS)
        confirmation = null
    }

    LaunchedEffect(copiedToPhone) {
        val marker = copiedToPhone ?: return@LaunchedEffect
        delay(CONFIRM_MS)
        if (copiedToPhone == marker) copiedToPhone = null
    }

    LaunchedEffect(localNotice) {
        if (localNotice != null) {
            delay(1800)
            localNotice = null
        }
    }

    val chromePadding = LocalAnoxContentPadding.current
    Box(modifier.fillMaxSize().imePadding()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = AnoxSpace.lg,
                end = AnoxSpace.lg,
                top = chromePadding.calculateTopPadding() + AnoxSpace.sm,
                bottom = chromePadding.calculateBottomPadding() + AnoxSpace.md,
            ),
            verticalArrangement = Arrangement.spacedBy(AnoxSpace.md),
        ) {
            item(key = "clip_top_bar") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AnoxSpace.sm),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        SectionLabel("Clipboard & files")
                        Text(
                            text = when {
                                receive && sendToPc -> "Two-way auto sync enabled"
                                receive -> "Auto-receiving PC clipboard"
                                sendToPc -> "Auto-sending Phone clipboard"
                                else -> "Manual send & pull · secrets withheld"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = AnoxColor.TextTertiary,
                        )
                    }
                    AnoxPillChip(
                        label = "Sync",
                        active = receive || sendToPc,
                        haptics = haptics,
                        leadingIcon = { tint -> SettingsGearIcon(tint = tint, size = 13.dp) },
                        onClick = { showSettings = true },
                    )
                }
            }

            item(key = "clip_text_card") {
                AnoxSectionCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Quick text",
                            style = MaterialTheme.typography.labelMedium,
                            color = AnoxColor.TextPrimary,
                            modifier = Modifier.weight(1f),
                        )
                        if (text.isNotEmpty()) {
                            Text(
                                text = "Clear",
                                style = MaterialTheme.typography.labelSmall,
                                color = AnoxColor.TextTertiary,
                                modifier = Modifier
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                    ) {
                                        text = ""
                                        haptics.key()
                                    }
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 92.dp, max = 160.dp)
                            .anoxSurface(
                                fill = AnoxColor.Overlay,
                                borderColor = AnoxColor.Hairline,
                                radius = AnoxRadius.sm,
                                role = SurfaceRoleKind.Field,
                                allowShadow = false,
                            )
                            .padding(AnoxSpace.md),
                    ) {
                        if (text.isEmpty()) {
                            Text(
                                text = "Write or paste text for your PC…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = AnoxColor.TextTertiary,
                            )
                        }
                        BasicTextField(
                            value = text,
                            onValueChange = { text = it },
                            modifier = Modifier.fillMaxWidth(),
                            textStyle = MaterialTheme.typography.bodyMedium.copy(color = AnoxColor.TextPrimary),
                            cursorBrush = SolidColor(AnoxColor.Accent),
                            maxLines = 7,
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(AnoxSpace.xs)) {
                        AnoxButton(
                            label = confirmation ?: "Paste to PC",
                            onClick = {
                                pendingConfirmLabel = "Pasted"
                                localError = null
                                client.pasteClipboard(text)
                            },
                            haptics = haptics,
                            enabled = text.isNotEmpty(),
                            modifier = Modifier.weight(1.3f),
                        )
                        AnoxButton(
                            label = "Copy",
                            onClick = {
                                pendingConfirmLabel = "Sent to PC"
                                localError = null
                                client.pushClipboard(text)
                                client.lastPhoneClip = text
                            },
                            haptics = haptics,
                            primary = false,
                            enabled = text.isNotEmpty(),
                            modifier = Modifier.weight(0.9f),
                        )
                        AnoxButton(
                            label = "Phone",
                            onClick = {
                                val loaded = readPhoneClipboard(context, systemClipboard)
                                if (loaded != null) {
                                    text = loaded
                                    client.lastPhoneClip = loaded
                                    haptics.key()
                                } else {
                                    localNotice = "Phone clipboard is empty"
                                }
                            },
                            haptics = haptics,
                            primary = false,
                            modifier = Modifier.weight(0.95f),
                        )
                    }
                }
            }

            item(key = "file_transfer_card") {
                AnoxSectionCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Files & media transfer",
                                style = MaterialTheme.typography.labelMedium,
                                color = AnoxColor.TextPrimary,
                            )
                            Text(
                                text = "Phone → PC Downloads/Anox · pull copied PC files",
                                style = MaterialTheme.typography.labelSmall,
                                color = AnoxColor.TextTertiary,
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(AnoxSpace.xs)) {
                        AnoxButton(
                            label = "Send file",
                            onClick = { filePicker.launch(arrayOf("*/*")) },
                            haptics = haptics,
                            leadingIcon = { tint -> UploadFileIcon(tint = tint, size = 15.dp) },
                            modifier = Modifier.weight(1f),
                        )
                        AnoxButton(
                            label = "Pull PC file",
                            onClick = {
                                localError = null
                                client.requestClipboardFiles()
                            },
                            haptics = haptics,
                            primary = false,
                            leadingIcon = { tint -> DownloadFileIcon(tint = tint, size = 15.dp) },
                            modifier = Modifier.weight(1f),
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(AnoxSpace.xs)) {
                        AnoxButton(
                            label = "Send image",
                            onClick = { imagePicker.launch("image/*") },
                            haptics = haptics,
                            primary = false,
                            leadingIcon = { tint -> ImageIcon(tint = tint, size = 15.dp) },
                            modifier = Modifier.weight(1f),
                        )
                        AnoxButton(
                            label = "Pull image",
                            onClick = {
                                localError = null
                                client.requestClipboardImage()
                            },
                            haptics = haptics,
                            primary = false,
                            leadingIcon = { tint -> DownloadFileIcon(tint = tint, size = 15.dp) },
                            modifier = Modifier.weight(1f),
                        )
                    }

                    val visibleError = localError ?: error
                    if (visibleError != null) {
                        Text(
                            text = visibleError,
                            style = MaterialTheme.typography.labelSmall,
                            color = AnoxColor.Danger,
                        )
                    }
                    if (localNotice != null) {
                        Text(
                            text = localNotice ?: "",
                            style = MaterialTheme.typography.labelSmall,
                            color = AnoxColor.Accent,
                        )
                    }

                    if (transfers.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(AnoxSpace.xs)) {
                            transfers.take(4).forEach { item ->
                                FileTransferRow(
                                    item = item,
                                    onOpen = { uriStr ->
                                        runCatching {
                                            val intent = Intent(Intent.ACTION_VIEW).apply {
                                                setDataAndType(Uri.parse(uriStr), "*/*")
                                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                            }
                                            context.startActivity(Intent.createChooser(intent, item.name))
                                        }
                                        haptics.key()
                                    },
                                )
                            }
                        }
                    }

                    val currentClipBitmap = clipImageBitmap
                    if (currentClipBitmap != null && clipImageBytes != null) {
                        Column(verticalArrangement = Arrangement.spacedBy(AnoxSpace.xs)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = "PC clipboard image",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AnoxColor.TextSecondary,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = if (imageRemainingSec > 0) "Expires ${imageRemainingSec}s" else "TTL ${imageTtlMinutes}m",
                                    style = MaterialTheme.typography.labelSmall.merge(TabularNumbers),
                                    color = AnoxColor.TextTertiary,
                                )
                            }
                            Image(
                                bitmap = currentClipBitmap,
                                contentDescription = "PC clipboard image",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 190.dp)
                                    .clip(RoundedCornerShape(AnoxRadius.sm))
                                    .background(AnoxColor.Overlay)
                                    .border(
                                        width = AnoxSize.Hairline,
                                        color = AnoxColor.Hairline,
                                        shape = RoundedCornerShape(AnoxRadius.sm),
                                    ),
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(AnoxSpace.xs)) {
                                AnoxButton(
                                    label = "Save to phone",
                                    onClick = {
                                        scope.launch {
                                            val ok = withContext(Dispatchers.IO) {
                                                saveImageToDownloads(context, clipImageBytes!!)
                                            }
                                            localNotice = if (ok) "Saved to Downloads/Anox" else "Save failed"
                                            haptics.click()
                                        }
                                    },
                                    haptics = haptics,
                                    primary = false,
                                    modifier = Modifier.weight(1f),
                                )
                                AnoxButton(
                                    label = "Clear",
                                    onClick = { client.clearLocalClipboardImage() },
                                    haptics = haptics,
                                    primary = false,
                                    modifier = Modifier.weight(0.8f),
                                )
                            }
                        }
                    }
                }
            }

            item(key = "clip_history_card") {
                AnoxSectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "PC clipboard history",
                            style = MaterialTheme.typography.labelMedium,
                            color = AnoxColor.TextPrimary,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "${clips.size}",
                            style = MaterialTheme.typography.labelSmall.merge(TabularNumbers),
                            color = AnoxColor.TextTertiary,
                        )
                    }

                    if (clips.isEmpty()) {
                        Text(
                            text = if (receive) {
                                "Nothing copied on the PC yet."
                            } else {
                                "Enable PC → Phone under Sync to keep PC copies here."
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = AnoxColor.TextTertiary,
                            modifier = Modifier.padding(vertical = AnoxSpace.xs),
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(AnoxSpace.xs)) {
                            clips.forEach { clip ->
                                ClipRow(
                                    text = clip,
                                    copied = copiedToPhone == clip,
                                    onClick = {
                                        client.lastPhoneClip = clip
                                        client.suppressPhoneClipUntil = SystemClock.elapsedRealtime() + 800L
                                        systemClipboard.setPrimaryClip(ClipData.newPlainText("Anox", clip))
                                        copiedToPhone = clip
                                        toast?.show("Copied to phone")
                                        haptics.click()
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }

        if (showSettings) {
            ClipSettingsSheet(
                receive = receive,
                sendToPc = sendToPc,
                imageTtlMinutes = imageTtlMinutes,
                haptics = haptics,
                onReceive = { receive = it },
                onSend = { sendToPc = it },
                onImageTtl = { minutes ->
                    imageTtlMinutes = minutes
                    prefs.edit().putInt(PREF_IMAGE_TTL_MIN, minutes).apply()
                },
                onDismiss = { showSettings = false },
            )
        }
    }
}

@Composable
private fun FileTransferRow(
    item: AnoxClient.FileTransferProgress,
    onOpen: (String) -> Unit,
) {
    val progress = if (item.totalBytes > 0L) {
        (item.transferredBytes.toFloat() / item.totalBytes.toFloat()).coerceIn(0f, 1f)
    } else if (item.done && item.ok) {
        1f
    } else {
        0f
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .anoxSurface(
                fill = AnoxColor.Overlay,
                borderColor = if (item.done && !item.ok) AnoxColor.Danger.copy(alpha = 0.6f) else AnoxColor.Hairline,
                radius = AnoxRadius.sm,
                role = SurfaceRoleKind.Control,
                allowShadow = false,
            )
            .padding(horizontal = AnoxSpace.md, vertical = AnoxSpace.sm),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AnoxSpace.sm),
        ) {
            if (item.outgoing) {
                UploadFileIcon(tint = AnoxColor.Accent, size = 15.dp)
            } else {
                DownloadFileIcon(tint = AnoxColor.Success, size = 15.dp)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.name,
                    style = MaterialTheme.typography.labelMedium,
                    color = AnoxColor.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val sub = when {
                    !item.done -> "${formatBytes(item.transferredBytes)} / ${formatBytes(item.totalBytes)}"
                    !item.ok -> item.detail ?: "Failed"
                    else -> "${formatBytes(item.totalBytes.coerceAtLeast(item.transferredBytes))} · ${item.detail ?: "Completed"}"
                }
                Text(
                    text = sub,
                    style = MaterialTheme.typography.labelSmall.merge(TabularNumbers),
                    color = when {
                        item.done && !item.ok -> AnoxColor.Danger
                        item.done -> AnoxColor.Success
                        else -> AnoxColor.TextTertiary
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (item.done && item.ok && !item.outgoing && item.localUri != null) {
                Text(
                    text = "Open",
                    style = MaterialTheme.typography.labelSmall,
                    color = AnoxColor.Accent,
                    modifier = Modifier
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { onOpen(item.localUri) }
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                )
            }
        }
        if (!item.done) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(AnoxColor.Hairline.copy(alpha = 0.5f)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress)
                        .fillMaxHeight()
                        .background(AnoxColor.Accent),
                )
            }
        }
    }
}

@Composable
private fun ClipSettingsSheet(
    receive: Boolean,
    sendToPc: Boolean,
    imageTtlMinutes: Int,
    haptics: Tactile,
    onReceive: (Boolean) -> Unit,
    onSend: (Boolean) -> Unit,
    onImageTtl: (Int) -> Unit,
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
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .anoxSurface(
                    fill = AnoxColor.Raised,
                    borderColor = AnoxColor.Hairline,
                    radius = AnoxRadius.md,
                    role = SurfaceRoleKind.Content,
                )
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                )
                .padding(AnoxSpace.lg),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(AnoxSpace.md)) {
                Text(
                    text = "Clipboard sync",
                    style = MaterialTheme.typography.titleMedium,
                    color = AnoxColor.TextPrimary,
                )

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "PC → Phone",
                            style = MaterialTheme.typography.labelMedium,
                            color = AnoxColor.TextPrimary,
                        )
                        Text(
                            text = "Keep recent text copies from PC. Password secrets stay on host.",
                            style = MaterialTheme.typography.labelSmall,
                            color = AnoxColor.TextTertiary,
                        )
                    }
                    AnoxSwitch(checked = receive, onCheckedChange = onReceive, haptics = haptics)
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Phone → PC",
                            style = MaterialTheme.typography.labelMedium,
                            color = AnoxColor.TextPrimary,
                        )
                        Text(
                            text = "Push new phone clipboard text to PC automatically.",
                            style = MaterialTheme.typography.labelSmall,
                            color = AnoxColor.TextTertiary,
                        )
                    }
                    AnoxSwitch(checked = sendToPc, onCheckedChange = onSend, haptics = haptics)
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AnoxSpace.xs),
                ) {
                    Text(
                        text = "Image TTL",
                        style = MaterialTheme.typography.labelMedium,
                        color = AnoxColor.TextPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    listOf(1, 5, 15).forEach { mins ->
                        AnoxPillChip(
                            label = "${mins}m",
                            active = imageTtlMinutes == mins,
                            haptics = haptics,
                            onClick = { onImageTtl(mins) },
                        )
                    }
                }

                AnoxButton(label = "Done", onClick = onDismiss, haptics = haptics, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun ClipRow(text: String, copied: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .anoxSurface(
                fill = AnoxColor.Overlay,
                borderColor = if (copied) AnoxColor.Success.copy(alpha = 0.6f) else AnoxColor.Hairline,
                radius = AnoxRadius.sm,
                role = SurfaceRoleKind.Control,
                allowShadow = false,
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = AnoxSpace.md, vertical = AnoxSpace.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AnoxSpace.md),
    ) {
        Text(
            text = text,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
            color = AnoxColor.TextPrimary,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = if (copied) "Copied" else "Copy",
            style = MaterialTheme.typography.labelSmall,
            color = if (copied) AnoxColor.Success else AnoxColor.Accent,
        )
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.0f KB", kb)
    val mb = kb / 1024.0
    return String.format(Locale.US, "%.1f MB", mb)
}

private fun readPhoneClipboard(context: Context, clipboard: ClipboardManager): String? {
    val clip = clipboard.primaryClip ?: return null
    if (clip.itemCount == 0) return null
    return clip.getItemAt(0).coerceToText(context)?.toString()?.takeIf { it.isNotEmpty() }
}

private fun saveImageToDownloads(context: Context, pngBytes: ByteArray): Boolean = runCatching {
    val fileName = "anox-clip-${System.currentTimeMillis()}.png"
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, fileName)
            put(MediaStore.Downloads.MIME_TYPE, "image/png")
            put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/Anox")
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return false
        resolver.openOutputStream(uri)?.use { it.write(pngBytes) } ?: return false
        true
    } else {
        val canWritePublic = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.WRITE_EXTERNAL_STORAGE,
        ) == PackageManager.PERMISSION_GRANTED
        @Suppress("DEPRECATION")
        val baseDir = if (canWritePublic) {
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        } else {
            context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
        }
        val dir = File(baseDir, "Anox")
        dir.mkdirs()
        FileOutputStream(File(dir, fileName)).use { it.write(pngBytes) }
        true
    }
}.getOrDefault(false)

private fun encodeUriAsPng(context: Context, uri: Uri): ByteArray? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

    var sampleSize = 1
    while (maxOf(bounds.outWidth / sampleSize, bounds.outHeight / sampleSize) > 2048) {
        sampleSize *= 2
    }
    val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
    val decoded = context.contentResolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, decodeOpts)
    } ?: return null

    val out = ByteArrayOutputStream()
    for (maxDim in intArrayOf(1440, 1080, 800, 560)) {
        val scale = minOf(1f, maxDim.toFloat() / maxOf(decoded.width, decoded.height))
        val scaled = if (scale < 1f) {
            Bitmap.createScaledBitmap(
                decoded,
                (decoded.width * scale).toInt().coerceAtLeast(1),
                (decoded.height * scale).toInt().coerceAtLeast(1),
                true,
            )
        } else {
            decoded
        }
        out.reset()
        scaled.compress(Bitmap.CompressFormat.PNG, 100, out)
        if (scaled !== decoded) scaled.recycle()
        if (out.size() <= 1_800_000) {
            decoded.recycle()
            return out.toByteArray()
        }
    }
    decoded.recycle()
    null
}.getOrNull()

private const val PREF_RECEIVE = "clipboard.receive"
private const val PREF_SEND = "clipboard.send"
private const val PREF_IMAGE_TTL_MIN = "clipboard.image_ttl_min"
private const val CONFIRM_MS = 1200L
