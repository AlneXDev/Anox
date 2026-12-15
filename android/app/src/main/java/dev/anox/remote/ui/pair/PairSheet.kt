package dev.anox.remote.ui.pair

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.anox.remote.net.BluetoothHostDevice
import dev.anox.remote.net.BluetoothHosts
import dev.anox.remote.net.DiscoveredHost
import dev.anox.remote.net.AnoxClient
import dev.anox.remote.net.SavedHost
import dev.anox.remote.net.WakeOnLan
import dev.anox.remote.ui.Tactile
import dev.anox.remote.ui.controls.AnoxButton
import dev.anox.remote.ui.controls.AnoxInputField
import dev.anox.remote.ui.controls.AnoxPillChip
import dev.anox.remote.ui.controls.AnoxSwitch
import dev.anox.remote.ui.controls.SectionLabel
import dev.anox.remote.ui.icons.BluetoothIcon
import dev.anox.remote.ui.icons.LanIcon
import dev.anox.remote.ui.icons.QrIcon
import dev.anox.remote.ui.icons.TailscaleIcon
import dev.anox.remote.ui.icons.WifiIcon
import dev.anox.remote.ui.touchpad.ConnectionTransport
import dev.anox.remote.ui.touchpad.detectTransport
import dev.anox.remote.ui.theme.AnoxColor
import dev.anox.remote.ui.theme.AnoxRadius
import dev.anox.remote.ui.theme.AnoxSize
import dev.anox.remote.ui.theme.AnoxSpace
import dev.anox.remote.ui.theme.SurfaceRoleKind
import dev.anox.remote.ui.theme.TabularNumbers
import dev.anox.remote.ui.theme.anoxSurface
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Pairing and device-list overlay: discovered LAN hosts, saved trusted hosts with latency,
 * QR scanner with host-key pinning, and manual IP/code fallback. Zero stock Material chrome.
 */
@Composable
fun PairSheet(
    initialHost: String,
    connectedHostName: String? = null,
    connectedHostAddress: String? = null,
    connectedLatencyMs: Float? = null,
    discovered: List<DiscoveredHost>,
    saved: List<SavedHost>,
    connecting: Boolean,
    error: String?,
    haptics: Tactile,
    onDismiss: () -> Unit,
    onDisconnect: () -> Unit = {},
    onPair: (
        host: String,
        port: Int,
        code: String,
        pin: String?,
        trustToken: String?,
        rememberDevice: Boolean,
        displayName: String?,
    ) -> Unit,
    onForgetSaved: (SavedHost) -> Unit,
) {
    var host by remember { mutableStateOf(initialHost) }
    var code by remember { mutableStateOf("") }
    var selectedPin by remember { mutableStateOf<String?>(null) }
    var selectedPort by remember { mutableStateOf(AnoxClient.DEFAULT_PORT) }
    var selectedName by remember { mutableStateOf<String?>(null) }
    var rememberDevice by remember { mutableStateOf(true) }
    var scanning by remember { mutableStateOf(false) }
    var wolNotice by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    var hasBtPerm by remember { mutableStateOf(BluetoothHosts.hasPermission(context)) }
    var bondedBt by remember { mutableStateOf(BluetoothHosts.bondedDevices(context)) }
    val btPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasBtPerm = granted
        if (granted) bondedBt = BluetoothHosts.bondedDevices(context)
    }
    LaunchedEffect(hasBtPerm) {
        if (hasBtPerm) bondedBt = BluetoothHosts.bondedDevices(context)
    }
    val scope = rememberCoroutineScope()

    BackHandler(onBack = onDismiss)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.54f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            )
            .systemBarsPadding()
            .displayCutoutPadding()
            .imePadding()
            .padding(AnoxSpace.lg),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 520.dp)
                .fillMaxWidth()
                .heightIn(max = 620.dp)
                .anoxSurface(
                    fill = AnoxColor.Raised,
                    borderColor = AnoxColor.Hairline,
                    radius = AnoxRadius.md,
                    role = SurfaceRoleKind.Modal,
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
                SectionLabel(if (scanning) "SCAN HOST QR" else "PAIR HOST")
                Spacer(modifier = Modifier.weight(1f))
                if (!scanning) {
                    AnoxPillChip(
                        label = "SCAN QR",
                        active = false,
                        accentWhenInactive = true,
                        haptics = haptics,
                        leadingIcon = { tint -> QrIcon(tint = tint) },
                        onClick = { scanning = true },
                    )
                }
            }

            if (scanning) {
                QrScannerView(
                    haptics = haptics,
                    onScanned = { payload ->
                        scanning = false
                        onPair(
                            payload.host,
                            payload.port,
                            payload.code,
                            payload.pin,
                            null,
                            rememberDevice,
                            payload.name,
                        )
                    },
                    onCancel = { scanning = false },
                )
                return@Column
            }

            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(AnoxSpace.md),
            ) {
                if (connectedHostAddress != null) {
                    val activeTransport = remember(connectedHostAddress, context) {
                        detectTransport(context, connectedHostAddress)
                    }
                    ActiveConnectionSection(
                        name = connectedHostName?.takeIf { it.isNotBlank() } ?: connectedHostAddress,
                        address = connectedHostAddress,
                        transport = activeTransport,
                        latencyMs = connectedLatencyMs,
                        haptics = haptics,
                        onDisconnect = onDisconnect,
                    )
                }

                if (discovered.isNotEmpty() || saved.isNotEmpty() || bondedBt.isNotEmpty() || !hasBtPerm) {
                    DeviceListSection(
                        discovered = discovered,
                        saved = saved,
                        bondedBt = bondedBt,
                        hasBtPerm = hasBtPerm,
                        onRequestBtPerm = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                btPermLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
                            }
                        },
                        haptics = haptics,
                        onSelectDiscovered = { item ->
                            val matchingSaved = saved.firstOrNull {
                                (item.pin != null && it.pin == item.pin) ||
                                    (it.host == item.host && it.port == item.port)
                            }
                            if (matchingSaved?.trustToken != null) {
                                onPair(
                                    item.host,
                                    item.port,
                                    "",
                                    item.pin ?: matchingSaved.pin,
                                    matchingSaved.trustToken,
                                    true,
                                    item.displayName,
                                )
                            } else {
                                host = item.host
                                selectedPort = item.port
                                selectedPin = item.pin
                                selectedName = item.displayName
                            }
                        },
                        onSelectBluetooth = { dev ->
                            val btHost = "bt://${dev.address}"
                            val matchingSaved = saved.firstOrNull { it.host.equals(btHost, ignoreCase = true) }
                            if (matchingSaved?.trustToken != null) {
                                onPair(
                                    btHost,
                                    AnoxClient.DEFAULT_PORT,
                                    "",
                                    matchingSaved.pin.takeIf { it.isNotBlank() },
                                    matchingSaved.trustToken,
                                    true,
                                    dev.name,
                                )
                            } else {
                                host = btHost
                                selectedPort = AnoxClient.DEFAULT_PORT
                                selectedPin = matchingSaved?.pin?.takeIf { it.isNotBlank() }
                                selectedName = dev.name
                            }
                        },
                        onSelectSaved = { item ->
                            val live = discovered.firstOrNull {
                                (it.pin != null && it.pin == item.pin) ||
                                    (it.host == item.host && it.port == item.port)
                            }
                            val targetHost = live?.host ?: item.host
                            val targetPort = live?.port ?: item.port
                            if (!item.trustToken.isNullOrBlank()) {
                                onPair(
                                    targetHost,
                                    targetPort,
                                    "",
                                    item.pin.ifBlank { live?.pin },
                                    item.trustToken,
                                    true,
                                    item.hostName,
                                )
                            } else {
                                host = targetHost
                                selectedPort = targetPort
                                selectedPin = item.pin.takeIf { it.isNotBlank() }
                                selectedName = item.hostName
                            }
                        },
                        onWakeSaved = { item ->
                            val mac = item.macAddress?.takeIf { it.isNotBlank() }
                            if (mac != null) {
                                scope.launch {
                                    val sent = withContext(Dispatchers.IO) {
                                        WakeOnLan.send(mac, item.host)
                                    }
                                    wolNotice = if (sent) {
                                        "Magic packet sent to ${item.hostName}"
                                    } else {
                                        "Wake-on-LAN failed"
                                    }
                                }
                            }
                        },
                        onForgetSaved = onForgetSaved,
                    )
                    if (wolNotice != null) {
                        Text(
                            text = wolNotice ?: "",
                            style = MaterialTheme.typography.labelSmall,
                            color = AnoxColor.Success,
                        )
                    }
                    Spacer(modifier = Modifier.height(AnoxSpace.xs))
                }

                SectionLabel("MANUAL ENTRY")

                AnoxInputField(
                    value = host,
                    onValueChange = {
                        host = it
                        selectedPin = null
                        selectedName = null
                        selectedPort = AnoxClient.DEFAULT_PORT
                    },
                    placeholder = "Address (e.g. 192.168.1.23)",
                    haptics = haptics,
                    enabled = !connecting,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.None,
                        imeAction = ImeAction.Next,
                    ),
                )

                AnoxInputField(
                    value = code,
                    onValueChange = { input -> code = input.uppercase().take(16) },
                    placeholder = "Pair code (e.g. K7F-2Q9)",
                    haptics = haptics,
                    enabled = !connecting,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Characters,
                        imeAction = ImeAction.Done,
                    ),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AnoxSpace.md),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "REMEMBER DEVICE",
                            style = MaterialTheme.typography.labelMedium,
                            color = AnoxColor.TextPrimary,
                        )
                        Text(
                            text = "Keep encrypted trust token for one-tap reconnect.",
                            style = MaterialTheme.typography.labelSmall,
                            color = AnoxColor.TextTertiary,
                        )
                    }
                    AnoxSwitch(
                        checked = rememberDevice,
                        onCheckedChange = { rememberDevice = it },
                        haptics = haptics,
                    )
                }

                if (error != null) {
                    Text(
                        text = error,
                        style = MaterialTheme.typography.labelMedium,
                        color = AnoxColor.Danger,
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(AnoxSpace.sm)) {
                AnoxButton(
                    label = "CLOSE",
                    onClick = onDismiss,
                    haptics = haptics,
                    primary = false,
                    modifier = Modifier.weight(1f),
                )
                AnoxButton(
                    label = if (connecting) "CONNECTING…" else "CONNECT",
                    onClick = {
                        onPair(
                            host,
                            selectedPort,
                            code,
                            selectedPin,
                            null,
                            rememberDevice,
                            selectedName,
                        )
                    },
                    haptics = haptics,
                    enabled = !connecting && host.isNotBlank() && code.length >= 6,
                    modifier = Modifier.weight(1.4f),
                )
            }
        }
    }
}

@Composable
private fun DeviceListSection(
    discovered: List<DiscoveredHost>,
    saved: List<SavedHost>,
    bondedBt: List<BluetoothHostDevice>,
    hasBtPerm: Boolean,
    onRequestBtPerm: () -> Unit,
    haptics: Tactile,
    onSelectDiscovered: (DiscoveredHost) -> Unit,
    onSelectBluetooth: (BluetoothHostDevice) -> Unit,
    onSelectSaved: (SavedHost) -> Unit,
    onWakeSaved: (SavedHost) -> Unit,
    onForgetSaved: (SavedHost) -> Unit,
) {
    val context = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(AnoxSpace.xs)) {
        SectionLabel("HOSTS")

        discovered.forEach { item ->
            val matchingSaved = saved.firstOrNull {
                (item.pin != null && it.pin == item.pin) ||
                    (it.host == item.host && it.port == item.port)
            }
            val trusted = matchingSaved?.trustToken?.isNotBlank() == true
            val rtt = item.latencyMs?.let { String.format(Locale.US, "%.0f ms", it) }
            val meta = listOfNotNull(
                item.host,
                rtt,
                if (trusted) "trusted" else "tap to fill",
            ).joinToString(" · ")
            HostRow(
                name = item.displayName,
                meta = meta,
                online = true,
                transport = detectTransport(context, item.host),
                actionLabel = if (trusted) "RECONNECT" else "SELECT",
                wakeAction = matchingSaved?.macAddress?.takeIf { it.isNotBlank() }?.let {
                    {
                        haptics.gesture()
                        onWakeSaved(matchingSaved)
                    }
                },
                trailingAction = matchingSaved?.let { savedEntry ->
                    "FORGET" to {
                        haptics.key()
                        onForgetSaved(savedEntry)
                    }
                },
                onClick = {
                    haptics.key()
                    onSelectDiscovered(item)
                },
            )
        }

        saved.filter { s ->
            discovered.none { d ->
                (d.pin != null && d.pin == s.pin) || (d.host == s.host && d.port == s.port)
            }
        }.forEach { item ->
            val rtt = item.lastLatencyMs?.let { String.format(Locale.US, "%.0f ms", it) }
            val meta = listOfNotNull(
                item.host,
                rtt,
                if (!item.trustToken.isNullOrBlank()) "saved" else null,
            ).joinToString(" · ")
            HostRow(
                name = item.hostName,
                meta = meta,
                online = false,
                transport = detectTransport(context, item.host).takeIf { it != ConnectionTransport.Offline },
                actionLabel = if (!item.trustToken.isNullOrBlank()) "RECONNECT" else "FILL",
                wakeAction = item.macAddress?.takeIf { it.isNotBlank() }?.let {
                    {
                        haptics.gesture()
                        onWakeSaved(item)
                    }
                },
                trailingAction = "FORGET" to {
                    haptics.key()
                    onForgetSaved(item)
                },
                onClick = {
                    haptics.key()
                    onSelectSaved(item)
                },
            )
        }

        if (!hasBtPerm) {
            Spacer(modifier = Modifier.height(AnoxSpace.xs))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) {
                        haptics.key()
                        onRequestBtPerm()
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "BLUETOOTH (OFFLINE)",
                    style = MaterialTheme.typography.labelMedium,
                    color = AnoxColor.TextSecondary,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "ALLOW BT",
                    style = MaterialTheme.typography.labelSmall,
                    color = AnoxColor.Accent,
                )
            }
        } else if (bondedBt.isNotEmpty()) {
            Spacer(modifier = Modifier.height(AnoxSpace.xs))
            SectionLabel("BLUETOOTH (OFFLINE)")
            bondedBt.forEach { dev ->
                val btHost = "bt://${dev.address}"
                val matchingSaved = saved.firstOrNull { it.host.equals(btHost, ignoreCase = true) }
                val trusted = matchingSaved?.trustToken?.isNotBlank() == true
                HostRow(
                    name = dev.name,
                    meta = listOf(dev.address, if (trusted) "trusted" else "tap to pair")
                        .joinToString(" · "),
                    online = true,
                    transport = ConnectionTransport.Bluetooth,
                    actionLabel = if (trusted) "RECONNECT" else "SELECT",
                    trailingAction = matchingSaved?.let { savedEntry ->
                        "FORGET" to {
                            haptics.key()
                            onForgetSaved(savedEntry)
                        }
                    },
                    onClick = {
                        haptics.key()
                        onSelectBluetooth(dev)
                    },
                )
            }
        }
    }
}

@Composable
private fun ActiveConnectionSection(
    name: String,
    address: String,
    transport: ConnectionTransport,
    latencyMs: Float?,
    haptics: Tactile,
    onDisconnect: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .anoxSurface(
                fill = AnoxColor.Overlay.copy(alpha = 0.72f),
                borderColor = AnoxColor.Success.copy(alpha = 0.35f),
                radius = AnoxRadius.sm,
                role = SurfaceRoleKind.Content,
            )
            .padding(AnoxSpace.md),
        verticalArrangement = Arrangement.spacedBy(AnoxSpace.xs),
    ) {
        SectionLabel("ACTIVE SESSION")
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AnoxSpace.sm),
        ) {
            Box(
                modifier = Modifier
                    .size(AnoxSize.StatusDot)
                    .background(color = AnoxColor.Success, shape = CircleShape),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = name,
                    style = MaterialTheme.typography.labelMedium,
                    color = AnoxColor.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val meta = buildString {
                    append(address)
                    if (transport != ConnectionTransport.Offline) {
                        append(" · ")
                        append(transport.label)
                    }
                    if (latencyMs != null && latencyMs > 0f) {
                        append(" · ")
                        append(String.format(Locale.US, "%.0f ms", latencyMs))
                    }
                }
                Text(
                    text = meta,
                    style = MaterialTheme.typography.labelSmall.merge(TabularNumbers),
                    color = AnoxColor.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(AnoxColor.Danger.copy(alpha = 0.14f))
                    .border(
                        width = AnoxSize.Hairline,
                        color = AnoxColor.Danger.copy(alpha = 0.35f),
                        shape = CircleShape,
                    )
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) {
                        haptics.key()
                        onDisconnect()
                    }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text(
                    text = "DISCONNECT",
                    style = MaterialTheme.typography.labelSmall,
                    color = AnoxColor.Danger,
                )
            }
        }
    }
}

@Composable
private fun HostRow(
    name: String,
    meta: String,
    online: Boolean,
    actionLabel: String,
    transport: ConnectionTransport? = null,
    wakeAction: (() -> Unit)? = null,
    trailingAction: Pair<String, () -> Unit>? = null,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(vertical = AnoxSpace.sm),
    ) {
        // Name + transport get the full row width. The actions move to their own line so a
        // label like "Tailscale" can never be squeezed into a one-character-wide column.
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AnoxSpace.sm),
        ) {
            Box(
                modifier = Modifier
                    .size(AnoxSize.StatusDot)
                    .background(
                        color = if (online) AnoxColor.Success else AnoxColor.TextTertiary,
                        shape = CircleShape,
                    ),
            )
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AnoxSpace.xs),
                ) {
                    Text(
                        text = name,
                        style = MaterialTheme.typography.labelMedium,
                        color = AnoxColor.TextPrimary,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (transport != null && transport != ConnectionTransport.Offline) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(AnoxSpace.xs))
                                .background(AnoxColor.Overlay)
                                .border(
                                    width = AnoxSize.Hairline,
                                    color = AnoxColor.Hairline,
                                    shape = RoundedCornerShape(AnoxSpace.xs),
                                )
                                .padding(horizontal = 5.dp, vertical = 1.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            when (transport) {
                                ConnectionTransport.Bluetooth -> BluetoothIcon(tint = AnoxColor.Accent, size = 10.dp)
                                ConnectionTransport.Tailscale -> TailscaleIcon(tint = AnoxColor.Accent, size = 10.dp)
                                ConnectionTransport.WiFi -> WifiIcon(tint = AnoxColor.Success, size = 10.dp)
                                ConnectionTransport.Lan -> LanIcon(tint = AnoxColor.Success, size = 10.dp)
                                ConnectionTransport.Offline -> Unit
                            }
                            Text(
                                text = transport.label,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, lineHeight = 11.sp),
                                color = AnoxColor.TextSecondary,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
                Text(
                    text = meta,
                    style = MaterialTheme.typography.labelSmall.merge(TabularNumbers),
                    color = AnoxColor.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = AnoxSize.StatusDot + AnoxSpace.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AnoxSpace.xs),
        ) {
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(AnoxColor.Accent.copy(alpha = 0.14f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onClick,
                    )
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Text(
                    text = actionLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = AnoxColor.Accent,
                )
            }
            if (wakeAction != null) {
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(AnoxColor.Overlay.copy(alpha = 0.72f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = wakeAction,
                        )
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = "WAKE",
                        style = MaterialTheme.typography.labelSmall,
                        color = AnoxColor.TextPrimary,
                    )
                }
            }
            if (trailingAction != null) {
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(AnoxColor.Danger.copy(alpha = 0.12f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = trailingAction.second,
                        )
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = trailingAction.first,
                        style = MaterialTheme.typography.labelSmall,
                        color = AnoxColor.Danger,
                    )
                }
            }
        }
    }
}
