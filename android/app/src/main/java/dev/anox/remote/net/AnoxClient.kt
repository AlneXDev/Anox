package dev.anox.remote.net

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Log
import androidx.core.content.ContextCompat
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.thread
import kotlin.concurrent.withLock
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject

/**
 * The whole client-side link: control frames over TCP, sealed input over UDP.
 *
 * Threading is deliberately plain. Pairing, reading and pinging each own a thread; input is
 * enqueued by Compose and sealed/sent on one dedicated thread. That last part is not an
 * optimisation — Android's StrictMode forbids socket I/O on the UI thread, so sending from a
 * pointer handler crashes the app on first contact.
 */
class AnoxClient {

    sealed interface State {
        data object Idle : State
        data object Connecting : State
        data class Reconnecting(val attempt: Int, val hostName: String) : State
        data class Paired(
            val hostName: String,
            val host: String,
            val port: Int,
            val monitors: Int,
            val pin: String,
            val trustToken: String?,
            val macAddress: String? = null,
            val monitorList: List<MonitorInfo> = emptyList(),
        ) : State
        data class Failed(val message: String) : State
    }

    data class MonitorInfo(
        val x: Int,
        val y: Int,
        val width: Int,
        val height: Int,
        val primary: Boolean,
    )

    data class MediaSessionInfo(
        val id: String = "",
        val title: String,
        val artist: String,
        val app: String,
        val playing: Boolean,
        val canNext: Boolean,
        val canPrev: Boolean,
        val positionMs: Long = 0L,
        val durationMs: Long = 0L,
        val canSeek: Boolean = false,
    )

    data class AudioSession(
        val pid: Int,
        val name: String,
        val exe: String,
        val volume: Float,
        val muted: Boolean,
        val isMaster: Boolean,
    )

    data class DesktopApp(
        val name: String,
        val exe: String,
        val path: String,
        val pid: Int?,
        val running: Boolean,
        val background: Boolean = false,
        val focused: Boolean,
        val title: String? = null,
        val iconB64: String? = null,
    )

    data class FileTransferProgress(
        val id: String,
        val name: String,
        val outgoing: Boolean,
        val transferredBytes: Long,
        val totalBytes: Long,
        val done: Boolean = false,
        val ok: Boolean = true,
        val detail: String? = null,
        val localUri: String? = null,
    )

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()

    private val _latencyMs = MutableStateFlow<Float?>(null)
    val latencyMs: StateFlow<Float?> = _latencyMs.asStateFlow()

    /** Newest first. Host clips only; the phone's own clipboard is never read implicitly. */
    private val _clips = MutableStateFlow<List<String>>(emptyList())
    val clips: StateFlow<List<String>> = _clips.asStateFlow()

    /** Increments when the host confirms a clipboard write; the UI uses it for feedback. */
    private val _clipboardAcks = MutableStateFlow(0)
    val clipboardAcks: StateFlow<Int> = _clipboardAcks.asStateFlow()

    /** Result of a deck action sequence, correlated by the id the client assigned. */
    data class ActionAck(val id: Int, val ok: Boolean, val message: String?)

    private val _actionAcks = MutableStateFlow<ActionAck?>(null)
    val actionAcks: StateFlow<ActionAck?> = _actionAcks.asStateFlow()

    /** Foreground window on the PC, used by the deck to swap layouts. */
    data class ForegroundApp(val exe: String, val title: String)

    private val _foreground = MutableStateFlow<ForegroundApp?>(null)
    val foreground: StateFlow<ForegroundApp?> = _foreground.asStateFlow()

    private val _clipboardError = MutableStateFlow<String?>(null)
    val clipboardError: StateFlow<String?> = _clipboardError.asStateFlow()

    private val _mediaSession = MutableStateFlow<MediaSessionInfo?>(null)
    val mediaSession: StateFlow<MediaSessionInfo?> = _mediaSession.asStateFlow()

    private val _mediaSessions = MutableStateFlow<List<MediaSessionInfo>>(emptyList())
    val mediaSessions: StateFlow<List<MediaSessionInfo>> = _mediaSessions.asStateFlow()

    private val _audioSessions = MutableStateFlow<List<AudioSession>>(emptyList())
    val audioSessions: StateFlow<List<AudioSession>> = _audioSessions.asStateFlow()

    private val _apps = MutableStateFlow<List<DesktopApp>>(emptyList())
    val apps: StateFlow<List<DesktopApp>> = _apps.asStateFlow()

    private val _clipboardImage = MutableStateFlow<ByteArray?>(null)
    val clipboardImage: StateFlow<ByteArray?> = _clipboardImage.asStateFlow()

    private val _fileTransfers = MutableStateFlow<List<FileTransferProgress>>(emptyList())
    val fileTransfers: StateFlow<List<FileTransferProgress>> = _fileTransfers.asStateFlow()

    data class ScreenFrameData(
        val monitorIndex: Int,
        val width: Int,
        val height: Int,
        val seq: Long,
        val jpegBytes: ByteArray,
        val offset: Int = 0,
        val length: Int = jpegBytes.size,
    )

    private val _vigemAvailable = MutableStateFlow(false)
    val vigemAvailable: StateFlow<Boolean> = _vigemAvailable.asStateFlow()

    private val _screenFrame = MutableStateFlow<ScreenFrameData?>(null)
    val screenFrame: StateFlow<ScreenFrameData?> = _screenFrame.asStateFlow()

    private val _screenInputFocus = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val screenInputFocus: SharedFlow<Unit> = _screenInputFocus.asSharedFlow()

    private data class IncomingFileSink(
        val id: String,
        val name: String,
        val totalBytes: Long,
        var receivedBytes: Long,
        val stream: OutputStream,
        val uriString: String?,
        val commit: (() -> Unit)?,
        val abort: (() -> Unit)?,
    )

    private val incomingFiles = java.util.concurrent.ConcurrentHashMap<String, IncomingFileSink>()

    /**
     * Opt-in. Off by default: nothing the user copies on the PC is retained on the phone
     * until they say so. The host additionally withholds anything a password manager marks.
     */
    @Volatile
    var receiveClipboard: Boolean = false
        set(value) {
            field = value
            if (!value) _clips.value = emptyList()
        }

    @Volatile
    var autoReconnect: Boolean = true

    @Volatile
    var lastPhoneClip: String? = null

    @Volatile
    var suppressPhoneClipUntil: Long = 0L

    private data class PairParams(
        val host: String,
        val code: String,
        val port: Int,
        val deviceId: String?,
        val trustToken: String?,
        val expectedPin: String?,
        val remember: Boolean,
        val displayName: String,
    )

    @Volatile private var lastParams: PairParams? = null
    @Volatile private var manualDisconnect: Boolean = false
    @Volatile private var reconnectThread: Thread? = null
    @Volatile private var pairSeq: Int = 0
    private val pairLock = Any()

    @Volatile private var appContext: Context? = null
    @Volatile private var socket: Socket? = null
    @Volatile private var btSocket: BluetoothSocket? = null
    @Volatile private var btOutput: DataOutputStream? = null
    @Volatile private var udp: DatagramSocket? = null
    @Volatile private var remote: InetAddress? = null
    @Volatile private var inputPort: Int = 0
    @Volatile private var running: Boolean = false
    private val sessionId = AtomicInteger(0)
    private val failLock = Any()
    @Volatile private var packetCipher: PacketCipher? = null
    @Volatile private var prefix: ByteArray = ByteArray(4)
    private val streamWriteLock = Any()

    // The UI thread only appends to this queue. Everything involving sockets stays on the
    // sender thread, so the counter/sequence cannot race and no lock sits in the touch path.
    private val pending = ConcurrentLinkedQueue<ByteArray>()
    private val wakeLock = ReentrantLock()
    private val wakeCondition = wakeLock.newCondition()

    // Control frames (pings, key chords) share one writer thread. Two threads writing to the
    // same TCP stream would interleave a length prefix with another frame's body.
    private val control = ConcurrentLinkedQueue<JSONObject>()
    private val controlLock = ReentrantLock()
    private val controlCondition = controlLock.newCondition()

    private var sentPackets: Long = 0
    private var failedPackets: Long = 0

    /** Diagnostic only, read from logcat when something looks wrong. */
    val packetCounts: String get() = "sent=$sentPackets failed=$failedPackets"

    fun attachContext(context: Context) {
        appContext = context.applicationContext
    }

    fun pair(
        host: String,
        code: String,
        port: Int = DEFAULT_PORT,
        deviceId: String? = null,
        trustToken: String? = null,
        expectedPin: String? = null,
        remember: Boolean = true,
        displayName: String? = null,
    ) {
        val (cleanHost, resolvedPort) = parseHostPort(host.trim(), port)
        val cleanCode = code.trim().uppercase()
        val params = PairParams(
            host = cleanHost,
            code = cleanCode,
            port = resolvedPort,
            deviceId = deviceId,
            trustToken = trustToken,
            expectedPin = expectedPin?.trim()?.lowercase()?.takeIf { it.isNotEmpty() },
            remember = remember,
            displayName = displayName ?: cleanHost,
        )
        manualDisconnect = false
        reconnectThread?.interrupt()
        reconnectThread = null
        lastParams = params
        val seq = synchronized(pairLock) { ++pairSeq }
        thread(name = "anox-pair") {
            runCatching { doPair(params, seq) }
                .onFailure {
                    if (pairSeq == seq && !manualDisconnect) fail(it, allowReconnect = false)
                }
        }
    }

    fun disconnect() {
        manualDisconnect = true
        synchronized(pairLock) { ++pairSeq }
        reconnectThread?.interrupt()
        reconnectThread = null
        lastParams = null
        teardownSession()
        _state.value = State.Idle
        _latencyMs.value = null
        _clips.value = emptyList()
        _clipboardError.value = null
        _actionAcks.value = null
        _foreground.value = null
        _mediaSession.value = null
        _mediaSessions.value = emptyList()
        _audioSessions.value = emptyList()
        _apps.value = emptyList()
        _clipboardImage.value = null
    }

    private fun teardownSession() {
        running = false
        sessionId.incrementAndGet()
        wakeLock.withLock { wakeCondition.signalAll() }
        controlLock.withLock { controlCondition.signalAll() }
        closeQuietly()
    }

    // ---- input ------------------------------------------------------------------------

    enum class MouseButton(val wireId: Int) {
        Left(0),
        Right(1),
        Middle(2),
        Back(3),
        Forward(4),
    }

    enum class ZoomPhase(val wire: String) {
        Begin("begin"),
        Update("update"),
        End("end"),
    }

    enum class ZoomMode(val wire: String) {
        Auto("auto"),
        Touch("touch"),
        CtrlWheel("ctrl_wheel"),
    }

    fun move(dx: Float, dy: Float) {
        if (dx == 0f && dy == 0f) return
        val bytes = ByteArray(10)
        bytes[0] = 1
        bytes[1] = EV_POINTER
        putFloatLe(bytes, 2, dx)
        putFloatLe(bytes, 6, dy)
        enqueue(bytes)
    }

    fun buttonDown(button: MouseButton) {
        enqueue(buttonPayload(button.wireId, true))
    }

    fun buttonUp(button: MouseButton) {
        enqueue(buttonPayload(button.wireId, false))
    }

    fun clickButton(button: MouseButton) {
        enqueue(buttonPayload(button.wireId, true))
        enqueue(buttonPayload(button.wireId, false))
    }

    fun click() = clickButton(MouseButton.Left)

    fun rightClick() = clickButton(MouseButton.Right)

    /** Negative `notches` scrolls down, matching a mouse wheel. */
    fun scroll(notches: Float, horizontal: Float = 0f) {
        if (notches == 0f && horizontal == 0f) return
        val bytes = ByteArray(10)
        bytes[0] = 1
        bytes[1] = EV_WHEEL
        putFloatLe(bytes, 2, horizontal)
        putFloatLe(bytes, 6, notches)
        enqueue(bytes)
    }

    /** Sends a semantic pinch-zoom lifecycle frame over the reliable control channel. */
    fun zoom(phase: ZoomPhase, delta: Float = 0f, mode: ZoomMode = ZoomMode.Auto) {
        if (!running || !delta.isFinite()) return
        enqueueControl(
            JSONObject()
                .put("type", "zoom")
                .put("phase", phase.wire)
                .put("delta", delta.toDouble())
                .put("mode", mode.wire),
        )
    }

    private fun enqueue(payload: ByteArray) {
        if (!running) return
        pending.add(payload)
        wakeLock.withLock { wakeCondition.signal() }
    }

    // ---- control ----------------------------------------------------------------------

    /**
     * One key, by set-1 scancode. Defined here rather than in the UI so the touchpad only
     * has to name the gesture, not know how Windows numbers keys.
     */
    data class Key(val scancode: Int, val extended: Boolean)

    /**
     * Presses every key in order and releases them in reverse, atomically on the host.
     * This is how the three-finger gestures become real Windows actions (Task View,
     * virtual desktops) without a touchpad driver.
     */
    fun chord(vararg keys: Key) {
        if (keys.isEmpty() || !running) return
        val array = org.json.JSONArray()
        for (key in keys) {
            array.put(JSONObject().put("scancode", key.scancode).put("extended", key.extended))
        }
        enqueueControl(JSONObject().put("type", "key_chord").put("keys", array))
    }

    /** Deletes `count` characters before the PC caret, one atomic Backspace each. */
    fun backspace(count: Int) {
        repeat(count.coerceIn(0, MAX_BACKSPACES)) { chord(KEY_BACKSPACE) }
    }

    /**
     * Types committed text into the PC. Call this with the result of an IME composition,
     * never its in-progress state.
     */
    fun insertText(text: String) {
        if (text.isEmpty() || !running) return
        enqueueControl(
            JSONObject()
                .put("type", "insert_text")
                .put("text", text.take(MAX_TEXT_CHARS)),
        )
    }

    /**
     * Runs a deck cell's action list on the host in order. All steps travel in one frame,
     * so a lost packet cannot leave a sequence half-finished; the host holds modifiers for
     * each chord and answers once with `action_ack`.
     */
    fun runActions(id: Int, actions: List<JSONObject>) {
        if (actions.isEmpty() || !running) return
        val array = org.json.JSONArray()
        actions.forEach { array.put(it) }
        enqueueControl(
            JSONObject()
                .put("type", "run_actions")
                .put("id", id)
                .put("actions", array),
        )
    }

    // ---- clipboard --------------------------------------------------------------------

    fun pushClipboard(text: String) {
        if (text.isEmpty() || !running) return
        _clipboardError.value = null
        enqueueControl(
            JSONObject()
                .put("type", "clipboard_push")
                .put("text", text.take(MAX_CLIPBOARD_CHARS)),
        )
    }

    /** Sets the PC clipboard and presses Ctrl+V there, atomically on the host. */
    fun pasteClipboard(text: String) {
        if (text.isEmpty() || !running) return
        _clipboardError.value = null
        enqueueControl(
            JSONObject()
                .put("type", "clipboard_paste")
                .put("text", text.take(MAX_CLIPBOARD_CHARS)),
        )
    }

    fun requestClipboard() {
        _clipboardError.value = null
        enqueueControl(JSONObject().put("type", "clipboard_request"))
    }

    fun requestClipboardImage() {
        _clipboardError.value = null
        enqueueControl(JSONObject().put("type", "clipboard_image_request"))
    }

    fun pushClipboardImage(pngBytes: ByteArray) {
        if (pngBytes.isEmpty() || !running) return
        _clipboardError.value = null
        enqueueControl(
            JSONObject()
                .put("type", "clipboard_image_push")
                .put("png_b64", AnoxCrypto.base64Encode(pngBytes)),
        )
    }

    fun clearLocalClipboardImage() {
        _clipboardImage.value = null
    }

    fun requestClipboardFiles() {
        if (!running) return
        _clipboardError.value = null
        enqueueControl(JSONObject().put("type", "clipboard_files_request"))
    }

    fun sendFile(context: Context, uri: Uri) {
        val transferGen = sessionId.get()
        if (!running) {
            _clipboardError.value = "Pair to a PC first."
            return
        }
        _clipboardError.value = null
        val transferId = "up-${SystemClock.elapsedRealtimeNanos()}"
        thread(name = "anox-file-tx") {
            var fileName = "file"
            var fileSize = -1L
            runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeIdx = c.getColumnIndex(OpenableColumns.SIZE)
                        if (nameIdx >= 0 && !c.isNull(nameIdx)) fileName = sanitizeFileName(c.getString(nameIdx), "file")
                        if (sizeIdx >= 0 && !c.isNull(sizeIdx)) fileSize = c.getLong(sizeIdx)
                    }
                }
            }
            if (fileSize > MAX_TRANSFER_BYTES) {
                _clipboardError.value = "File exceeds ${MAX_TRANSFER_BYTES / (1024 * 1024)} MB transfer limit."
                return@thread
            }
            val totalKnown = if (fileSize >= 0L) fileSize else 0L
            upsertTransfer(
                FileTransferProgress(
                    id = transferId,
                    name = fileName,
                    outgoing = true,
                    transferredBytes = 0L,
                    totalBytes = totalKnown,
                ),
            )
            var sent = 0L
            try {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    enqueueControl(
                        JSONObject()
                            .put("type", "file_transfer_start")
                            .put("id", transferId)
                            .put("name", fileName)
                            .put("size", totalKnown),
                    )
                    val buf = ByteArray(192 * 1024)
                    while (running && sessionId.get() == transferGen) {
                        var waitSteps = 0
                        while (running && sessionId.get() == transferGen && control.size > 12 && waitSteps < 500) {
                            Thread.sleep(10)
                            waitSteps++
                        }
                        if (!running || sessionId.get() != transferGen) {
                            error("Disconnected during file transfer")
                        }
                        val n = input.read(buf)
                        if (n <= 0) break
                        sent += n
                        if (sent > MAX_TRANSFER_BYTES) {
                            error("file exceeds transfer limit")
                        }
                        val b64 = AnoxCrypto.base64Encode(if (n == buf.size) buf else buf.copyOf(n))
                        enqueueControl(
                            JSONObject()
                                .put("type", "file_transfer_chunk")
                                .put("id", transferId)
                                .put("data_b64", b64),
                        )
                        upsertTransfer(
                            FileTransferProgress(
                                id = transferId,
                                name = fileName,
                                outgoing = true,
                                transferredBytes = sent,
                                totalBytes = maxOf(totalKnown, sent),
                            ),
                        )
                    }
                    if (!running || sessionId.get() != transferGen) {
                        error("Disconnected during file transfer")
                    }
                    enqueueControl(
                        JSONObject()
                            .put("type", "file_transfer_end")
                            .put("id", transferId),
                    )
                } ?: error("Cannot open selected file")
            } catch (e: Exception) {
                upsertTransfer(
                    FileTransferProgress(
                        id = transferId,
                        name = fileName,
                        outgoing = true,
                        transferredBytes = sent,
                        totalBytes = totalKnown,
                        done = true,
                        ok = false,
                        detail = e.message ?: "Send failed",
                    ),
                )
            }
        }
    }

    private fun sanitizeFileName(raw: String?, fallback: String): String {
        val base = raw?.replace('\\', '/')?.substringAfterLast('/')?.trim().orEmpty()
        val clean = base.replace(Regex("[\\u0000-\\u001F]"), "_")
        return if (clean.isEmpty() || clean == "." || clean == "..") fallback else clean.take(180)
    }

    private fun upsertTransfer(item: FileTransferProgress) {
        _fileTransfers.update { existing ->
            val current = existing.toMutableList()
            val idx = current.indexOfFirst { it.id == item.id }
            if (idx >= 0) {
                current[idx] = item
            } else {
                current.add(0, item)
            }
            current.take(10)
        }
    }

    private fun openIncomingDownload(fileName: String, totalBytes: Long, transferId: String): IncomingFileSink {
        val ctx = appContext ?: error("missing context")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/Anox")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = ctx.contentResolver
            val itemUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: error("cannot create download entry")
            val stream = resolver.openOutputStream(itemUri) ?: run {
                runCatching { resolver.delete(itemUri, null, null) }
                error("cannot open download stream")
            }
            return IncomingFileSink(
                id = transferId,
                name = fileName,
                totalBytes = totalBytes,
                receivedBytes = 0L,
                stream = stream,
                uriString = itemUri.toString(),
                commit = {
                    val finishValues = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
                    runCatching { resolver.update(itemUri, finishValues, null, null) }
                },
                abort = {
                    runCatching { resolver.delete(itemUri, null, null) }
                },
            )
        } else {
            val canWritePublic = ContextCompat.checkSelfPermission(
                ctx,
                Manifest.permission.WRITE_EXTERNAL_STORAGE,
            ) == PackageManager.PERMISSION_GRANTED
            @Suppress("DEPRECATION")
            val baseDir = if (canWritePublic) {
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            } else {
                ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: ctx.filesDir
            }
            val dir = File(baseDir, "Anox")
            dir.mkdirs()
            val out = File(dir, fileName)
            return IncomingFileSink(
                id = transferId,
                name = fileName,
                totalBytes = totalBytes,
                receivedBytes = 0L,
                stream = FileOutputStream(out),
                uriString = Uri.fromFile(out).toString(),
                commit = null,
                abort = { out.delete() },
            )
        }
    }

    // ---- media, audio, apps, monitors, power ------------------------------------------

    fun requestMediaSession(sessionId: String? = null) {
        val obj = JSONObject().put("type", "media_session_request")
        if (!sessionId.isNullOrBlank()) obj.put("session_id", sessionId)
        enqueueControl(obj)
    }

    fun mediaTransport(command: String, sessionId: String? = null) {
        val obj = JSONObject().put("type", "media_transport").put("command", command)
        if (!sessionId.isNullOrBlank()) obj.put("session_id", sessionId)
        enqueueControl(obj)
    }

    fun seekMedia(positionMs: Long, sessionId: String? = null) {
        val obj = JSONObject()
            .put("type", "media_seek")
            .put("position_ms", positionMs.coerceAtLeast(0L))
        if (!sessionId.isNullOrBlank()) obj.put("session_id", sessionId)
        enqueueControl(obj)
    }

    fun requestAudioSessions() {
        enqueueControl(JSONObject().put("type", "audio_list_request"))
    }

    fun setAudioVolume(pid: Int, volume: Float) {
        if (!running || !volume.isFinite()) return
        enqueueControl(
            JSONObject()
                .put("type", "audio_set_volume")
                .put("pid", pid)
                .put("volume", volume.coerceIn(0f, 1f).toDouble()),
        )
    }

    fun setAudioMute(pid: Int, muted: Boolean) {
        enqueueControl(
            JSONObject()
                .put("type", "audio_set_mute")
                .put("pid", pid)
                .put("muted", muted),
        )
    }

    fun requestApps() {
        enqueueControl(JSONObject().put("type", "app_list_request"))
    }

    fun focusApp(pid: Int) {
        enqueueControl(JSONObject().put("type", "app_action").put("action", "focus").put("pid", pid))
    }

    fun maximizeApp(pid: Int) {
        enqueueControl(JSONObject().put("type", "app_action").put("action", "maximize").put("pid", pid))
    }

    fun closeApp(pid: Int) {
        enqueueControl(JSONObject().put("type", "app_action").put("action", "close").put("pid", pid))
    }

    fun endApp(pid: Int) {
        enqueueControl(JSONObject().put("type", "app_action").put("action", "end").put("pid", pid))
    }

    fun launchApp(path: String) {
        enqueueControl(JSONObject().put("type", "app_action").put("action", "launch").put("path", path))
    }

    fun jumpCursor(x: Int, y: Int) {
        enqueueControl(JSONObject().put("type", "monitor_jump").put("x", x).put("y", y))
    }

    fun setEdgeWrap(enabled: Boolean) {
        enqueueControl(JSONObject().put("type", "set_edge_wrap").put("enabled", enabled))
    }

    fun powerAction(action: String) {
        enqueueControl(JSONObject().put("type", "power_action").put("action", action))
    }

    fun sendGamepadState(
        mode: String,
        buttons: Int,
        lx: Float,
        ly: Float,
        rx: Float,
        ry: Float,
        lt: Float,
        rt: Float,
    ) {
        if (!running) return
        enqueueControl(
            JSONObject()
                .put("type", "gamepad_state")
                .put("mode", mode)
                .put("buttons", buttons)
                .put("lx", lx.coerceIn(-1f, 1f).toDouble())
                .put("ly", ly.coerceIn(-1f, 1f).toDouble())
                .put("rx", rx.coerceIn(-1f, 1f).toDouble())
                .put("ry", ry.coerceIn(-1f, 1f).toDouble())
                .put("lt", lt.coerceIn(0f, 1f).toDouble())
                .put("rt", rt.coerceIn(0f, 1f).toDouble()),
        )
    }

    fun releaseGamepad() {
        enqueueControl(JSONObject().put("type", "gamepad_release"))
    }

    fun startScreenStream(
        monitorIndex: Int = 0,
        maxWidth: Int = 1280,
        quality: Int = 78,
        fps: Int = 30,
    ) {
        _screenFrame.value = null
        enqueueControl(
            JSONObject()
                .put("type", "screen_stream_start")
                .put("monitor_index", monitorIndex.coerceAtLeast(0))
                .put("max_width", maxWidth.coerceIn(480, 1920))
                .put("quality", quality.coerceIn(35, 92))
                .put("fps", fps.coerceIn(4, 60)),
        )
    }

    fun stopScreenStream() {
        _screenFrame.value = null
        enqueueControl(JSONObject().put("type", "screen_stream_stop"))
    }

    fun sendScreenTouch(monitorIndex: Int, normX: Float, normY: Float, action: String) {
        if (!running) return
        enqueueControl(
            JSONObject()
                .put("type", "screen_touch")
                .put("monitor_index", monitorIndex.coerceAtLeast(0))
                .put("norm_x", normX.coerceIn(0f, 1f).toDouble())
                .put("norm_y", normY.coerceIn(0f, 1f).toDouble())
                .put("action", action),
        )
    }

    private fun enqueueControl(frame: JSONObject) {
        if (!running) return
        control.add(frame)
        controlLock.withLock { controlCondition.signal() }
    }

    // ---- internals --------------------------------------------------------------------

    private fun doPair(params: PairParams, expectedSeq: Int? = null) {
        synchronized(pairLock) {
            if (manualDisconnect || (expectedSeq != null && pairSeq != expectedSeq)) return
            teardownSession()
            if (_state.value !is State.Reconnecting) {
                _state.value = State.Connecting
            }

            val btAddress = params.host.takeIf { it.startsWith("bt://", ignoreCase = true) }?.substring(5)?.trim()
            val address: InetAddress?
            val tcp: Socket?
            var localBt: BluetoothSocket? = null
            var localTcp: Socket? = null
            val input: DataInputStream
            val output: DataOutputStream
            try {
                if (btAddress != null) {
                    val bt = openBluetoothSocket(btAddress)
                    localBt = bt
                    btSocket = bt
                    address = null
                    tcp = null
                    input = DataInputStream(bt.inputStream)
                    output = DataOutputStream(bt.outputStream)
                } else {
                    val addr = InetAddress.getByName(params.host)
                    val sock = Socket()
                    localTcp = sock
                    sock.tcpNoDelay = true
                    sock.connect(InetSocketAddress(addr, params.port), 5000)
                    sock.soTimeout = 6000
                    socket = sock
                    address = addr
                    tcp = sock
                    input = DataInputStream(BufferedInputStream(sock.getInputStream(), 64 * 1024))
                    output = DataOutputStream(BufferedOutputStream(sock.getOutputStream(), 16 * 1024))
                }

                val keys = AnoxCrypto.generateKeyPair()

                writeFrame(
                    output,
                    JSONObject()
                        .put("type", "hello")
                        .put("device_name", Build.MODEL ?: "android")
                        .put("app_version", "0.1.0")
                        .put("protocol", PROTOCOL_VERSION),
                )
                val hello = readFrame(input)
                if (hello.optString("type") != "hello_ack") error("host did not answer hello")

                val pairReq = JSONObject()
                    .put("type", "pair_request")
                    .put("code", params.code)
                    .put("pubkey", AnoxCrypto.base64Encode(AnoxCrypto.encodePublic(keys.public)))
                    .put("remember", params.remember)
                if (!params.deviceId.isNullOrBlank()) pairReq.put("device_id", params.deviceId)
                if (!params.trustToken.isNullOrBlank()) pairReq.put("trust_token", params.trustToken)
                writeFrame(output, pairReq)

                val reply = readFrame(input)
                when (reply.optString("type")) {
                    "pair_ok" -> {
                        if (manualDisconnect || (expectedSeq != null && pairSeq != expectedSeq)) {
                            teardownSession()
                            return
                        }
                        val salt = AnoxCrypto.base64Decode(reply.getString("salt"))
                        val hostKeyBytes = AnoxCrypto.base64Decode(reply.getString("host_pubkey"))
                        val actualPin = AnoxCrypto.sha256Hex(hostKeyBytes)
                        if (params.expectedPin != null && params.expectedPin != actualPin) {
                            teardownSession()
                            error("host key fingerprint mismatch — connection refused")
                        }

                        val hostPublic = AnoxCrypto.parsePublic(hostKeyBytes)
                        val session = AnoxCrypto.deriveKeys(keys.private, hostPublic, salt)

                        prefix = ByteBuffer.allocate(4).putInt(reply.getInt("nonce_prefix")).array()
                        packetCipher = PacketCipher(session.toHost, prefix)
                        if (btSocket != null) {
                            remote = null
                            inputPort = 0
                            udp = null
                            btOutput = output
                        } else {
                            remote = address
                            inputPort = reply.getInt("input_port")
                            udp = DatagramSocket()
                            btOutput = null
                        }

                        tcp?.soTimeout = 0
                        running = true
                        val generation = sessionId.get()
                        startSender(generation)
                        startReader(generation, input)
                        startControl(generation, output)
                        startPinger(generation)

                        val hostName = reply.optString("host_name", params.host)
                        val token = if (reply.isNull("trust_token")) null else reply.optString("trust_token")
                        val mac = if (reply.isNull("mac_address")) null else reply.optString("mac_address")
                        _vigemAvailable.value = reply.optBoolean("vigem_available", false)
                        if (token != null) {
                            lastParams = params.copy(
                                trustToken = token,
                                expectedPin = actualPin,
                                displayName = hostName,
                            )
                        } else {
                            lastParams = params.copy(expectedPin = actualPin, displayName = hostName)
                        }

                        _state.value = State.Paired(
                            hostName = hostName,
                            host = params.host,
                            port = params.port,
                            monitors = reply.optInt("monitors", 0),
                            pin = actualPin,
                            trustToken = token,
                            macAddress = mac,
                            monitorList = parseMonitors(reply.optJSONArray("monitor_list")),
                        )
                    }

                    "pair_error" -> {
                        teardownSession()
                        _state.value = State.Failed(reply.optString("message", "pairing refused"))
                    }

                    else -> error("host sent an unexpected pairing reply")
                }
            } catch (t: Throwable) {
                runCatching { localTcp?.close() }
                runCatching { localBt?.close() }
                closeQuietly()
                throw t
            }
        }
    }

    private fun startSender(generation: Int) {
        thread(name = "anox-input") {
            // An uncaught exception on a background thread kills the whole process, so the
            // sender fails the session instead of taking the app with it.
            try {
                runSender(generation)
            } catch (error: Exception) {
                Log.e(TAG, "input sender stopped", error)
                if (sessionId.get() == generation) fail(error, expectedGen = generation)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun openBluetoothSocket(btAddress: String): BluetoothSocket {
        val ctx = appContext ?: error("bluetooth requires app context")
        if (!BluetoothHosts.hasPermission(ctx)) error("bluetooth permission required")
        val adapter = ctx.getSystemService(BluetoothManager::class.java)?.adapter
            ?: error("bluetooth adapter unavailable")
        if (!adapter.isEnabled) error("turn on bluetooth first")
        val device = adapter.getRemoteDevice(btAddress)
        val bt = device.createRfcommSocketToServiceRecord(BT_SERVICE_UUID)
        runCatching { adapter.cancelDiscovery() }
        try {
            bt.connect()
        } catch (t: Throwable) {
            runCatching { bt.close() }
            throw t
        }
        return bt
    }

    private fun runSender(generation: Int) {
        val cipher = packetCipher ?: return
        val btOut = btOutput
        val socket = udp
        val address = remote
        if (btOut == null && (socket == null || address == null)) return
        val port = inputPort
        val prefixBytes = prefix

        var counter = 0L
        var sequence = 0
        val headerBytes = ByteArray(20).apply {
            this[0] = 'G'.code.toByte()
            this[1] = 'R'.code.toByte()
            this[2] = 1
            this[3] = 1
            prefixBytes.copyInto(this, 16)
        }
        val batch = ArrayList<ByteArray>(8)

        while (running && sessionId.get() == generation) {
            val first = pending.poll()
            if (first == null) {
                wakeLock.withLock {
                    if (running && sessionId.get() == generation && pending.isEmpty()) {
                        wakeCondition.await(100, TimeUnit.MILLISECONDS)
                    }
                }
                continue
            }

            var eventCount = first[0].toInt() and 0xff
            var bodyBytes = first.size - 1
            batch.clear()
            batch.add(first)
            while (eventCount < MAX_EVENTS_PER_PACKET) {
                val next = pending.poll() ?: break
                val added = next[0].toInt() and 0xff
                if (eventCount + added > MAX_EVENTS_PER_PACKET) {
                    pending.add(next)
                    break
                }
                eventCount += added
                bodyBytes += next.size - 1
                batch.add(next)
            }

            val payload = ByteArray(1 + bodyBytes)
            payload[0] = eventCount.toByte()
            var offset = 1
            for (part in batch) {
                part.copyInto(payload, offset, 1, part.size)
                offset += part.size - 1
            }

            val current = counter++
            putIntBe(headerBytes, 4, sequence++)
            putLongBe(headerBytes, 8, current)

            val sealed = runCatching { cipher.seal(current, headerBytes, payload) }
                .onFailure { Log.w(TAG, "sealing failed", it) }
                .getOrNull() ?: continue

            val packet = ByteArray(20 + sealed.size)
            headerBytes.copyInto(packet, 0)
            sealed.copyInto(packet, 20)

            try {
                if (btOut != null) {
                    synchronized(streamWriteLock) {
                        btOut.writeInt(packet.size)
                        btOut.write(packet)
                        btOut.flush()
                    }
                } else {
                    socket!!.send(DatagramPacket(packet, packet.size, address, port))
                }
                sentPackets++
            } catch (error: IOException) {
                failedPackets++
                if (failedPackets == 1L || failedPackets % 120L == 0L) {
                    Log.w(TAG, "send failed ($failedPackets so far)", error)
                }
            }
        }
    }

    private fun startReader(generation: Int, input: DataInputStream) {
        thread(name = "anox-reader") {
            try {
                while (running && sessionId.get() == generation) {
                    val body = readRawBody(input)
                    if (body.size > 10 && body[0] == 0x02.toByte()) {
                        val monIdx = body[1].toInt() and 0xFF
                        val w = ((body[2].toInt() and 0xFF) shl 8) or (body[3].toInt() and 0xFF)
                        val h = ((body[4].toInt() and 0xFF) shl 8) or (body[5].toInt() and 0xFF)
                        val seq = ((body[6].toLong() and 0xFFL) shl 24) or
                            ((body[7].toLong() and 0xFFL) shl 16) or
                            ((body[8].toLong() and 0xFFL) shl 8) or
                            (body[9].toLong() and 0xFFL)
                        _screenFrame.value = ScreenFrameData(
                            monitorIndex = monIdx,
                            width = w,
                            height = h,
                            seq = seq,
                            jpegBytes = body,
                            offset = 10,
                            length = body.size - 10,
                        )
                        continue
                    }
                    val frame = JSONObject(String(body, Charsets.UTF_8))
                    when (frame.optString("type")) {
                        "pong" -> {
                            val sentMicros = frame.optLong("ts_us")
                            val nowMicros = SystemClock.elapsedRealtimeNanos() / 1000
                            if (sentMicros in 1..nowMicros) {
                                _latencyMs.value = (nowMicros - sentMicros) / 1000f
                            }
                        }

                        "clipboard_sync" -> {
                            // A null text is the host saying "nothing shareable": empty,
                            // unavailable, or withheld by a password manager.
                            val text = if (frame.isNull("text")) null else frame.optString("text")
                            if (!text.isNullOrEmpty() && receiveClipboard) {
                                _clips.value = (listOf(text) + _clips.value.filter { it != text })
                                    .take(MAX_CLIPS)
                            }
                        }

                        "clipboard_ack" -> {
                            _clipboardAcks.value = _clipboardAcks.value + 1
                        }

                        "foreground_app" -> {
                            _foreground.value = ForegroundApp(
                                exe = frame.optString("exe"),
                                title = frame.optString("title"),
                            )
                        }

                        "action_ack" -> {
                            _actionAcks.value = ActionAck(
                                id = frame.optInt("id"),
                                ok = frame.optBoolean("ok"),
                                message = if (frame.isNull("message")) null else frame.optString("message"),
                            )
                        }

                        "error" -> {
                            _clipboardError.value = frame.optString("message")
                        }

                        "media_session" -> {
                            val selectedId = if (frame.isNull("session_id")) "" else frame.optString("session_id")
                            val arr = frame.optJSONArray("sessions")
                            val list = if (arr == null) emptyList() else buildList(arr.length()) {
                                for (i in 0 until arr.length()) {
                                    val o = arr.optJSONObject(i) ?: continue
                                    add(
                                        MediaSessionInfo(
                                            id = o.optString("id"),
                                            title = o.optString("title"),
                                            artist = o.optString("artist"),
                                            app = o.optString("app"),
                                            playing = o.optBoolean("playing"),
                                            canNext = o.optBoolean("can_next"),
                                            canPrev = o.optBoolean("can_prev"),
                                            positionMs = o.optLong("position_ms", 0L),
                                            durationMs = o.optLong("duration_ms", 0L),
                                            canSeek = o.optBoolean("can_seek", false),
                                        ),
                                    )
                                }
                            }
                            _mediaSessions.value = list
                            _mediaSession.value = MediaSessionInfo(
                                id = selectedId,
                                title = frame.optString("title"),
                                artist = frame.optString("artist"),
                                app = frame.optString("app"),
                                playing = frame.optBoolean("playing"),
                                canNext = frame.optBoolean("can_next"),
                                canPrev = frame.optBoolean("can_prev"),
                                positionMs = frame.optLong("position_ms", 0L),
                                durationMs = frame.optLong("duration_ms", 0L),
                                canSeek = frame.optBoolean("can_seek", false),
                            )
                        }

                        "audio_sessions" -> {
                            val arr = frame.optJSONArray("sessions")
                            val list = if (arr == null) emptyList() else buildList(arr.length()) {
                                for (i in 0 until arr.length()) {
                                    val o = arr.optJSONObject(i) ?: continue
                                    add(
                                        AudioSession(
                                            pid = o.optInt("pid"),
                                            name = o.optString("name"),
                                            exe = o.optString("exe"),
                                            volume = o.optDouble("volume", 1.0).toFloat(),
                                            muted = o.optBoolean("muted"),
                                            isMaster = o.optBoolean("is_master"),
                                        ),
                                    )
                                }
                            }
                            _audioSessions.value = list
                        }

                        "app_list" -> {
                            val arr = frame.optJSONArray("apps")
                            val list = if (arr == null) emptyList() else buildList(arr.length()) {
                                for (i in 0 until arr.length()) {
                                    val o = arr.optJSONObject(i) ?: continue
                                    add(
                                        DesktopApp(
                                            name = o.optString("name"),
                                            exe = o.optString("exe"),
                                            path = o.optString("path"),
                                            pid = if (o.isNull("pid")) null else o.optInt("pid"),
                                            running = o.optBoolean("running"),
                                            background = o.optBoolean("background", false),
                                            focused = o.optBoolean("focused"),
                                            title = if (o.isNull("title")) null else o.optString("title").takeIf { it.isNotBlank() },
                                            iconB64 = if (o.isNull("icon_b64")) null else o.optString("icon_b64").takeIf { it.isNotBlank() },
                                        ),
                                    )
                                }
                            }
                            _apps.value = list
                        }

                        "clipboard_image_sync" -> {
                            val b64 = if (frame.isNull("png_b64")) null else frame.optString("png_b64")
                            _clipboardImage.value = b64?.takeIf { it.isNotEmpty() }?.let {
                                runCatching { AnoxCrypto.base64Decode(it) }.getOrNull()
                            }
                        }

                        "screen_input_focus" -> {
                            if (frame.optBoolean("editable", false)) {
                                _screenInputFocus.tryEmit(Unit)
                            }
                        }

                        "file_transfer_ack" -> {
                            val id = frame.optString("id")
                            val ok = frame.optBoolean("ok", false)
                            val savedPath = if (frame.isNull("saved_path")) null else frame.optString("saved_path")
                            val msg = if (frame.isNull("message")) null else frame.optString("message")
                            val existing = _fileTransfers.value.firstOrNull { it.id == id }
                            if (existing != null) {
                                upsertTransfer(
                                    existing.copy(
                                        done = true,
                                        ok = ok,
                                        detail = if (ok) savedPath ?: "Saved to PC Downloads/Anox" else (msg ?: "Transfer failed"),
                                    ),
                                )
                            }
                            if (!ok && msg != null) _clipboardError.value = msg
                        }

                        "file_offer" -> {
                            val id = frame.optString("id").trim()
                            val name = sanitizeFileName(frame.optString("name", "pc-file"), "pc-file")
                            val total = frame.optLong("size", 0L).coerceAtLeast(0L)
                            if (id.isEmpty()) continue
                            if (total > MAX_TRANSFER_BYTES) {
                                _clipboardError.value = "Incoming file exceeds transfer limit."
                                continue
                            }
                            if (incomingFiles.size >= 4 && !incomingFiles.containsKey(id)) {
                                _clipboardError.value = "Too many concurrent transfers."
                                continue
                            }
                            incomingFiles.remove(id)?.let { old ->
                                runCatching { old.stream.close() }
                                old.abort?.invoke()
                            }
                            runCatching {
                                val sink = openIncomingDownload(name, total, id)
                                incomingFiles[id] = sink
                                upsertTransfer(
                                    FileTransferProgress(
                                        id = id,
                                        name = name,
                                        outgoing = false,
                                        transferredBytes = 0L,
                                        totalBytes = total,
                                        localUri = sink.uriString,
                                    ),
                                )
                            }.onFailure { err ->
                                _clipboardError.value = err.message ?: "Failed to save incoming file"
                            }
                        }

                        "file_chunk" -> {
                            val id = frame.optString("id")
                            val sink = incomingFiles[id]
                            if (sink != null) {
                                runCatching {
                                    val bytes = AnoxCrypto.base64Decode(frame.optString("data_b64"))
                                    if (sink.receivedBytes + bytes.size > MAX_TRANSFER_BYTES) {
                                        error("Incoming file exceeds transfer limit")
                                    }
                                    sink.stream.write(bytes)
                                    sink.receivedBytes += bytes.size
                                    upsertTransfer(
                                        FileTransferProgress(
                                            id = id,
                                            name = sink.name,
                                            outgoing = false,
                                            transferredBytes = sink.receivedBytes,
                                            totalBytes = maxOf(sink.totalBytes, sink.receivedBytes),
                                            localUri = sink.uriString,
                                        ),
                                    )
                                }.onFailure { err ->
                                    incomingFiles.remove(id)
                                    runCatching { sink.stream.close() }
                                    sink.abort?.invoke()
                                    upsertTransfer(
                                        FileTransferProgress(
                                            id = id,
                                            name = sink.name,
                                            outgoing = false,
                                            transferredBytes = sink.receivedBytes,
                                            totalBytes = sink.totalBytes,
                                            done = true,
                                            ok = false,
                                            detail = err.message ?: "Write error",
                                        ),
                                    )
                                }
                            }
                        }

                        "file_end" -> {
                            val id = frame.optString("id")
                            val remoteOk = frame.optBoolean("ok", true)
                            val msg = if (frame.isNull("message")) null else frame.optString("message")
                            val sink = incomingFiles.remove(id)
                            if (sink != null) {
                                val closeRes = runCatching {
                                    sink.stream.flush()
                                    sink.stream.close()
                                }
                                val finalOk = remoteOk && closeRes.isSuccess
                                if (finalOk) {
                                    sink.commit?.invoke()
                                } else {
                                    sink.abort?.invoke()
                                }
                                upsertTransfer(
                                    FileTransferProgress(
                                        id = id,
                                        name = sink.name,
                                        outgoing = false,
                                        transferredBytes = sink.receivedBytes,
                                        totalBytes = maxOf(sink.totalBytes, sink.receivedBytes),
                                        done = true,
                                        ok = finalOk,
                                        detail = if (finalOk) {
                                            "Saved to Downloads/Anox"
                                        } else {
                                            msg ?: closeRes.exceptionOrNull()?.message ?: "Failed"
                                        },
                                        localUri = if (finalOk) sink.uriString else null,
                                    ),
                                )
                            }
                        }

                        "screen_frame" -> {
                            val b64 = frame.optString("jpeg_b64")
                            if (b64.isNotEmpty()) {
                                val bytes = runCatching { AnoxCrypto.base64Decode(b64) }.getOrNull()
                                if (bytes != null && bytes.isNotEmpty()) {
                                    _screenFrame.value = ScreenFrameData(
                                        monitorIndex = frame.optInt("monitor_index", 0),
                                        width = frame.optInt("width", 0),
                                        height = frame.optInt("height", 0),
                                        seq = frame.optLong("seq", 0L),
                                        jpegBytes = bytes,
                                    )
                                }
                            }
                        }
                    }
                }
            } catch (_: Exception) {
                if (running && sessionId.get() == generation) {
                    fail(IllegalStateException("connection lost"), expectedGen = generation)
                }
            }
        }
    }

    private fun startControl(generation: Int, output: DataOutputStream) {
        thread(name = "anox-control") {
            try {
                while (running && sessionId.get() == generation) {
                    val frame = control.poll()
                    if (frame == null) {
                        controlLock.withLock {
                            if (running && sessionId.get() == generation && control.isEmpty()) {
                                controlCondition.await(500, TimeUnit.MILLISECONDS)
                            }
                        }
                        continue
                    }
                    writeFrame(output, frame)
                }
            } catch (error: Exception) {
                Log.e(TAG, "control writer stopped", error)
                if (sessionId.get() == generation) fail(error, expectedGen = generation)
            }
        }
    }

    private fun startPinger(generation: Int) {
        thread(name = "anox-ping") {
            try {
                while (running && sessionId.get() == generation) {
                    val now = SystemClock.elapsedRealtimeNanos() / 1000
                    enqueueControl(JSONObject().put("type", "ping").put("ts_us", now))
                    Thread.sleep(1000)
                }
            } catch (_: Exception) {
                // Reader reports the disconnect; nothing to do here.
            }
        }
    }

    private fun buttonPayload(button: Int, pressed: Boolean): ByteArray =
        byteArrayOf(1, EV_BUTTON, button.toByte(), if (pressed) 1 else 0)

    private fun fail(
        error: Throwable,
        allowReconnect: Boolean = true,
        expectedGen: Int? = null,
    ) {
        val params: PairParams?
        val expectedSeq: Int
        synchronized(failLock) {
            if (expectedGen != null && sessionId.get() != expectedGen) return
            teardownSession()
            _latencyMs.value = null
            _clips.value = emptyList()
            _mediaSession.value = null
            _mediaSessions.value = emptyList()
            _audioSessions.value = emptyList()
            _apps.value = emptyList()
            _clipboardImage.value = null
            _screenFrame.value = null
            _vigemAvailable.value = false
            params = lastParams
            expectedSeq = pairSeq
            if (
                allowReconnect &&
                autoReconnect &&
                !manualDisconnect &&
                params != null &&
                !params.trustToken.isNullOrBlank()
            ) {
                scheduleReconnect(params, expectedSeq)
                return
            }
            _state.value = State.Failed(error.message ?: "connection failed")
        }
    }

    private fun scheduleReconnect(params: PairParams, expectedSeq: Int) {
        val backoffMs = longArrayOf(1000L, 2000L, 4000L, 8000L, 15_000L)
        val worker = thread(name = "anox-reconnect") {
            for ((index, delayMs) in backoffMs.withIndex()) {
                if (manualDisconnect || !autoReconnect || pairSeq != expectedSeq) return@thread
                _state.value = State.Reconnecting(attempt = index + 1, hostName = params.displayName)
                try {
                    Thread.sleep(delayMs)
                } catch (_: InterruptedException) {
                    return@thread
                }
                if (manualDisconnect || !autoReconnect || pairSeq != expectedSeq) return@thread
                val ok = runCatching { doPair(params, expectedSeq) }.isSuccess
                if (ok) return@thread
            }
            if (!manualDisconnect && pairSeq == expectedSeq) {
                _state.value = State.Failed("connection lost")
            }
        }
        reconnectThread = worker
    }

    private fun closeQuietly() {
        pending.clear()
        control.clear()
        val pendingDownloads = incomingFiles.values.toList()
        incomingFiles.clear()
        pendingDownloads.forEach { sink ->
            runCatching { sink.stream.close() }
            sink.abort?.invoke()
            upsertTransfer(
                FileTransferProgress(
                    id = sink.id,
                    name = sink.name,
                    outgoing = false,
                    transferredBytes = sink.receivedBytes,
                    totalBytes = sink.totalBytes,
                    done = true,
                    ok = false,
                    detail = "Cancelled",
                ),
            )
        }
        runCatching { socket?.close() }
        runCatching { btSocket?.close() }
        runCatching { udp?.close() }
        socket = null
        btSocket = null
        btOutput = null
        udp = null
        packetCipher = null
        remote = null
    }

    private fun writeFrame(output: DataOutputStream, frame: JSONObject) {
        val body = frame.toString().toByteArray(Charsets.UTF_8)
        synchronized(streamWriteLock) {
            output.writeInt(body.size)
            output.write(body)
            output.flush()
        }
    }

    private fun readRawBody(input: DataInputStream): ByteArray {
        val length = input.readInt()
        require(length in 1..MAX_FRAME_BYTES) { "bad frame length $length" }
        val body = ByteArray(length)
        input.readFully(body)
        return body
    }

    private fun readFrame(input: DataInputStream): JSONObject =
        JSONObject(String(readRawBody(input), Charsets.UTF_8))

    companion object {
        private const val TAG = "AnoxClient"
        const val DEFAULT_PORT = 47632
        const val PROTOCOL_VERSION = 6
        private val BT_SERVICE_UUID: UUID = UUID.fromString("e87f3d50-4a12-4c9b-9c3f-7a5af8000001")
        private const val MAX_FRAME_BYTES = 8 * 1024 * 1024
        private const val MAX_TRANSFER_BYTES = 128L * 1024L * 1024L
        private const val MAX_EVENTS_PER_PACKET = 64
        private const val MAX_TEXT_CHARS = 64 * 1024
        private const val MAX_CLIPBOARD_CHARS = 64 * 1024
        private const val MAX_CLIPS = 12
        private const val MAX_BACKSPACES = 256
        private val KEY_BACKSPACE = Key(0x0E, extended = false)
        private const val EV_POINTER: Byte = 0x01
        private const val EV_BUTTON: Byte = 0x02
        private const val EV_WHEEL: Byte = 0x03

        private fun parseHostPort(raw: String, fallbackPort: Int): Pair<String, Int> {
            if (raw.startsWith("bt://", ignoreCase = true)) {
                return raw to fallbackPort
            }
            val colon = raw.lastIndexOf(':')
            if (colon > 0 && raw.indexOf(':') == colon) {
                val hostPart = raw.substring(0, colon).trim()
                val portPart = raw.substring(colon + 1).trim().toIntOrNull()
                if (hostPart.isNotEmpty() && portPart != null && portPart in 1..65535) {
                    return hostPart to portPart
                }
            }
            return raw to fallbackPort
        }

        private fun putFloatLe(out: ByteArray, offset: Int, value: Float) {
            val bits = java.lang.Float.floatToRawIntBits(value)
            out[offset] = bits.toByte()
            out[offset + 1] = (bits ushr 8).toByte()
            out[offset + 2] = (bits ushr 16).toByte()
            out[offset + 3] = (bits ushr 24).toByte()
        }

        private fun putIntBe(out: ByteArray, offset: Int, value: Int) {
            out[offset] = (value ushr 24).toByte()
            out[offset + 1] = (value ushr 16).toByte()
            out[offset + 2] = (value ushr 8).toByte()
            out[offset + 3] = value.toByte()
        }

        private fun putLongBe(out: ByteArray, offset: Int, value: Long) {
            out[offset] = (value ushr 56).toByte()
            out[offset + 1] = (value ushr 48).toByte()
            out[offset + 2] = (value ushr 40).toByte()
            out[offset + 3] = (value ushr 32).toByte()
            out[offset + 4] = (value ushr 24).toByte()
            out[offset + 5] = (value ushr 16).toByte()
            out[offset + 6] = (value ushr 8).toByte()
            out[offset + 7] = value.toByte()
        }

        private fun parseMonitors(arr: org.json.JSONArray?): List<MonitorInfo> {
            if (arr == null) return emptyList()
            return buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        MonitorInfo(
                            x = o.optInt("x"),
                            y = o.optInt("y"),
                            width = o.optInt("width"),
                            height = o.optInt("height"),
                            primary = o.optBoolean("primary"),
                        ),
                    )
                }
            }
        }
    }
}
