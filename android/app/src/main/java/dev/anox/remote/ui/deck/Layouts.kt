package dev.anox.remote.ui.deck

import dev.anox.remote.net.AnoxClient
import dev.anox.remote.ui.keys.Keys
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** What one step of a deck cell does. The wire names match the host's tagged enum. */
enum class ActionKind(val wire: String) {
    Key("key"),
    Text("text"),
    Launch("launch"),
    Shell("shell"),
    Delay("delay"),
    Media("media"),
}

/**
 * One step. A cell is a list of these, so a single tap can be a shortcut, a phrase, or a
 * short macro with pauses between steps.
 */
data class DeckAction(
    val kind: ActionKind = ActionKind.Key,
    val keys: List<AnoxClient.Key> = emptyList(),
    val text: String = "",
    val path: String = "",
    val args: List<String> = emptyList(),
    val command: String = "",
    val ms: Int = 0,
    val mediaKey: String = "play_pause",
) {
    val summary: String
        get() = when (kind) {
            ActionKind.Key -> keys.joinToString("+") { keyName(it) }.ifEmpty { "KEY" }
            ActionKind.Text -> text.take(22).ifEmpty { "TEXT" }
            ActionKind.Launch -> path.substringAfterLast('\\').ifEmpty { "LAUNCH" }
            ActionKind.Shell -> command.take(22).ifEmpty { "SHELL" }
            ActionKind.Delay -> "${ms} MS"
            ActionKind.Media -> mediaKey.replace('_', ' ').uppercase()
        }

    fun toJson(): JSONObject = when (kind) {
        ActionKind.Key -> JSONObject()
            .put("kind", "key")
            .put(
                "keys",
                JSONArray().also { array ->
                    keys.take(8).forEach {
                        array.put(JSONObject().put("scancode", it.scancode).put("extended", it.extended))
                    }
                },
            )

        ActionKind.Text -> JSONObject().put("kind", "text").put("text", text.take(4096))
        ActionKind.Launch -> JSONObject()
            .put("kind", "launch")
            .put("path", path)
            .put("args", JSONArray(args.take(16)))

        ActionKind.Shell -> JSONObject().put("kind", "shell").put("command", command.take(1024))
        ActionKind.Delay -> JSONObject()
            .put("kind", "delay")
            .put("ms", ms.coerceIn(0, 30_000))
        ActionKind.Media -> JSONObject()
            .put("kind", "media")
            .put("key", mediaKey)
    }

    companion object {
        fun fromJson(json: JSONObject): DeckAction? = runCatching {
            when (json.optString("kind")) {
                "key" -> {
                    val array = json.optJSONArray("keys") ?: JSONArray()
                    val keys = (0 until array.length()).mapNotNull { index ->
                        val key = array.optJSONObject(index) ?: return@mapNotNull null
                        AnoxClient.Key(key.optInt("scancode"), key.optBoolean("extended"))
                    }
                    DeckAction(ActionKind.Key, keys = keys)
                }

                "text" -> DeckAction(ActionKind.Text, text = json.optString("text"))
                "launch" -> {
                    val array = json.optJSONArray("args") ?: JSONArray()
                    DeckAction(
                        ActionKind.Launch,
                        path = json.optString("path"),
                        args = (0 until array.length()).map { array.optString(it) },
                    )
                }

                "shell" -> DeckAction(ActionKind.Shell, command = json.optString("command"))
                "delay" -> DeckAction(ActionKind.Delay, ms = json.optInt("ms"))
                "media" -> DeckAction(ActionKind.Media, mediaKey = json.optString("key", "play_pause"))
                else -> null
            }
        }.getOrNull()
    }
}

data class DeckCell(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val subtitle: String = "",
    val accent: Boolean = false,
    val actions: List<DeckAction> = emptyList(),
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("title", title)
        .put("subtitle", subtitle)
        .put("accent", accent)
        .put(
            "actions",
            JSONArray().also { array -> actions.forEach { array.put(it.toJson()) } },
        )

    companion object {
        fun fromJson(json: JSONObject): DeckCell? = runCatching {
            val array = json.optJSONArray("actions") ?: JSONArray()
            DeckCell(
                id = json.optString("id").ifEmpty { UUID.randomUUID().toString() },
                title = json.optString("title"),
                subtitle = json.optString("subtitle"),
                accent = json.optBoolean("accent"),
                actions = (0 until array.length()).mapNotNull {
                    array.optJSONObject(it)?.let(DeckAction::fromJson)
                },
            )
        }.getOrNull()
    }
}

data class DeckPage(val name: String, val cells: List<DeckCell>) {
    fun toJson(): JSONObject = JSONObject()
        .put("name", name)
        .put("cells", JSONArray().also { array -> cells.forEach { array.put(it.toJson()) } })

    companion object {
        fun fromJson(json: JSONObject): DeckPage? = runCatching {
            val array = json.optJSONArray("cells") ?: JSONArray()
            DeckPage(
                name = json.optString("name"),
                cells = (0 until array.length()).mapNotNull {
                    array.optJSONObject(it)?.let(DeckCell::fromJson)
                },
            )
        }.getOrNull()
    }
}

data class DeckLayout(val name: String, val pages: List<DeckPage>) {
    fun toJson(): JSONObject = JSONObject()
        .put("name", name)
        .put("pages", JSONArray().also { array -> pages.forEach { array.put(it.toJson()) } })

    companion object {
        fun fromJson(text: String): DeckLayout? = runCatching {
            val json = JSONObject(text)
            val array = json.optJSONArray("pages") ?: JSONArray()
            DeckLayout(
                name = json.optString("name").ifEmpty { "Deck" },
                pages = (0 until array.length()).mapNotNull {
                    array.optJSONObject(it)?.let(DeckPage::fromJson)
                }.ifEmpty { return@runCatching null },
            )
        }.getOrNull()
    }
}

/** Readable names for the scancodes that appear in presets and the key picker. */
fun keyName(key: AnoxClient.Key): String = when (key.scancode) {
    0x01 -> "ESC"
    0x0E -> "BKSP"
    0x0F -> "TAB"
    0x1C -> "ENTER"
    0x39 -> "SPACE"
    0x1D -> "CTRL"
    0x2A -> "SHIFT"
    0x38 -> "ALT"
    0x5B -> "WIN"
    in 0x3B..0x44 -> "F${key.scancode - 0x3A}"
    0x57 -> "F11"
    0x58 -> "F12"
    0x48 -> "UP"
    0x50 -> "DOWN"
    0x4B -> "LEFT"
    0x4D -> "RIGHT"
    0x47 -> "HOME"
    0x4F -> "END"
    0x49 -> "PGUP"
    0x51 -> "PGDN"
    0x53 -> "DEL"
    0x2E -> "C"
    0x2F -> "V"
    0x2D -> "X"
    0x1E -> "A"
    0x12 -> "E"
    0x13 -> "R"
    0x14 -> "T"
    0x16 -> "U"
    0x17 -> "I"
    0x11 -> "W"
    0x20 -> "D"
    0x26 -> "L"
    0x31 -> "N"
    0x32 -> "M"
    0x30 -> "B"
    0x10 -> "Q"
    0x25 -> "K"
    0x28 -> "'"
    0x35 -> "/"
    in 0x02..0x0B -> (key.scancode - 0x01).toString()
    else -> "0x${key.scancode.toString(16).uppercase()}"
}

/** Media keys the host accepts as one virtual-key chord. */
val MediaKeys = listOf(
    "play_pause", "next", "prev", "stop", "volume_up", "volume_down", "mute",
)

/** Foreground app → built-in layout. Matching the title as well as the exe catches browsers. */
object AppBindings {
    fun layoutFor(exe: String, title: String): String? {
        val text = "$exe $title".lowercase()
        return when {
            "discord" in text -> "DISCORD"
            "obs" in text -> "OBS"
            "vlc" in text -> "VLC"
            "spotify" in text -> "SPOTIFY"
            "code.exe" in text || "visual studio code" in text -> "VSCODE"
            "blender" in text -> "BLENDER"
            "powerpnt" in text || "powerpoint" in text || "keynote" in text || "google slides" in text || ("soffice" in text && "impress" in text) -> "SLIDES"
            else -> null
        }
    }

    fun preset(name: String): DeckLayout? = when (name) {
        "OBS" -> Presets.obs
        "VLC" -> Presets.vlc
        "DISCORD" -> Presets.discord
        "SPOTIFY" -> Presets.spotify
        "VSCODE" -> Presets.vscode
        "BLENDER" -> Presets.blender
        "SLIDES" -> Presets.slides
        else -> null
    }
}

/** Two ready-made decks so the editor has something to copy and a tap does something real. */
object Presets {
    private fun mediaCell(title: String, subtitle: String, key: String) = DeckCell(
        title = title,
        subtitle = subtitle,
        actions = listOf(DeckAction(ActionKind.Media, mediaKey = key)),
    )

    fun mediaPage() = DeckPage(
        "MEDIA",
        listOf(
            mediaCell("PLAY", "Play / pause", "play_pause"),
            mediaCell("NEXT", "Next track", "next"),
            mediaCell("PREV", "Previous", "prev"),
            mediaCell("STOP", "Stop", "stop"),
            mediaCell("VOL+", "Louder", "volume_up"),
            mediaCell("VOL-", "Quieter", "volume_down"),
            mediaCell("MUTE", "Toggle mute", "mute"),
        ),
    )
    private fun digit(char: Char): AnoxClient.Key = Keys.typed(char)!!.first
    private fun key(vararg keys: AnoxClient.Key) = listOf(DeckAction(ActionKind.Key, keys = keys.toList()))
    private fun cell(title: String, subtitle: String, vararg keys: AnoxClient.Key) = DeckCell(
        title = title,
        subtitle = subtitle,
        actions = key(*keys),
    )

    val obs = DeckLayout(
        name = "OBS",
        pages = listOf(
            DeckPage(
                "SCENES",
                (1..9).map { cell("SCENE $it", "Switch scene", Keys.Ctrl, digit(('0'.code + it).toChar())) } +
                    listOf(
                        cell("STREAM", "Start / stop", Keys.Ctrl, Keys.function(8)),
                        cell("RECORD", "Start / stop", Keys.Ctrl, Keys.function(6)),
                        cell("REPLAY", "Save replay", Keys.Ctrl, Keys.function(9)),
                    ),
            ),
            DeckPage(
                "CONTROL",
                listOf(
                    cell("MUTE", "Mic", Keys.Ctrl, Keys.Shift, digit('9')),
                    cell("UNMUTE", "Mic", Keys.Ctrl, Keys.Shift, digit('0')),
                    cell("PAUSE", "Stream", Keys.Ctrl, digit('8')),
                    cell("SCENE+", "Next", Keys.Ctrl, Keys.Right),
                    cell("SCENE-", "Prev", Keys.Ctrl, Keys.Left),
                    DeckCell(
                        title = "CHAT",
                        subtitle = "Type greeting",
                        accent = true,
                        actions = listOf(DeckAction(ActionKind.Text, text = "Hello from Anox!")),
                    ),
                ),
            ),
        ),
    )

    /** Discord's desktop shortcuts plus a few one-tap messages, built around a voice channel. */
    val discord = DeckLayout(
        name = "DISCORD",
        pages = listOf(
            DeckPage(
                "VOICE",
                listOf(
                    cell("SWITCH", "Jump to server", Keys.Ctrl, Keys.typed('k')!!.first),
                    cell("MUTE", "Toggle mic", Keys.Ctrl, Keys.Shift, Keys.typed('m')!!.first),
                    cell("DEAFEN", "Toggle audio", Keys.Ctrl, Keys.Shift, Keys.typed('d')!!.first),
                    cell("UPLOAD", "Attach a file", Keys.Ctrl, Keys.Shift, Keys.typed('u')!!.first),
                    cell("SEND", "Send message", Keys.Enter),
                    cell("NEWLINE", "Composer line", Keys.Shift, Keys.Enter),
                    cell("EDIT", "Last message", Keys.Up),
                    cell("CLOSE", "Dismiss popout", Keys.Esc),
                ),
            ),
            DeckPage(
                "QUICK",
                listOf(
                    DeckCell(title = "ON MY WAY", accent = true, actions = listOf(DeckAction(ActionKind.Text, text = "on my way"))),
                    DeckCell(title = "BRB", actions = listOf(DeckAction(ActionKind.Text, text = "brb"))),
                    DeckCell(title = "AFK", actions = listOf(DeckAction(ActionKind.Text, text = "afk"))),
                    DeckCell(title = "OK", actions = listOf(DeckAction(ActionKind.Text, text = "ok"))),
                    DeckCell(title = "GG", actions = listOf(DeckAction(ActionKind.Text, text = "gg"))),
                    DeckCell(title = "👍", actions = listOf(DeckAction(ActionKind.Text, text = "👍"))),
                ),
            ),
        ),
    )

    val vlc = DeckLayout(
        name = "VLC",
        pages = listOf(
            DeckPage(
                "PLAYBACK",
                listOf(
                    cell("PLAY", "Pause / resume", Keys.Space),
                    cell("STOP", "Stop", Keys.S),
                    cell("NEXT", "Next item", Keys.typed('n')!!.first),
                    cell("PREV", "Previous", Keys.typed('p')!!.first),
                    cell("FULL", "Fullscreen", Keys.typed('f')!!.first),
                    cell("MUTE", "Mute", Keys.typed('m')!!.first),
                    cell("VOL+", "Louder", Keys.Ctrl, Keys.Up),
                    cell("VOL-", "Quieter", Keys.Ctrl, Keys.Down),
                    cell("FWD", "+10 s", Keys.Alt, Keys.Right),
                    cell("BACK", "-10 s", Keys.Alt, Keys.Left),
                    cell("SNAP", "Snapshot", Keys.Shift, Keys.typed('s')!!.first),
                    cell("RATE", "Cycle speed", Keys.typed('r')!!.first),
                ),
            ),
        ),
    )

    val spotify = DeckLayout(
        name = "SPOTIFY",
        pages = listOf(
            DeckPage(
                "PLAYBACK",
                listOf(
                    mediaCell("PLAY", "Play / pause", "play_pause"),
                    mediaCell("NEXT", "Next track", "next"),
                    mediaCell("PREV", "Previous", "prev"),
                    cell("SHUFFLE", "Toggle shuffle", Keys.Ctrl, Keys.typed('s')!!.first),
                    cell("REPEAT", "Cycle repeat", Keys.Ctrl, Keys.typed('r')!!.first),
                    cell("LIKE", "Save track", Keys.Alt, Keys.Shift, Keys.typed('b')!!.first),
                    cell("VOL+", "Volume up", Keys.Ctrl, Keys.Up),
                    cell("VOL-", "Volume down", Keys.Ctrl, Keys.Down),
                    cell("SEARCH", "Focus search", Keys.Ctrl, Keys.L),
                ),
            ),
        ),
    )

    val vscode = DeckLayout(
        name = "VSCODE",
        pages = listOf(
            DeckPage(
                "EDITOR",
                listOf(
                    cell("PALETTE", "Command palette", Keys.Ctrl, Keys.Shift, Keys.typed('p')!!.first),
                    cell("OPEN", "Quick open", Keys.Ctrl, Keys.typed('p')!!.first),
                    cell("SAVE", "Save file", Keys.Ctrl, Keys.S),
                    cell("TERM", "Toggle terminal", Keys.Ctrl, Keys.Shift, Keys.typed('c')!!.first),
                    cell("RUN", "Start debugging", Keys.function(4)),
                    cell("STOP", "Stop debug", Keys.Shift, Keys.function(4)),
                    cell("FORMAT", "Format doc", Keys.Shift, Keys.Alt, Keys.typed('f')!!.first),
                    cell("COMMENT", "Toggle line", Keys.Ctrl, Keys.typed('/')!!.first),
                    cell("FIND", "Find in files", Keys.Ctrl, Keys.Shift, Keys.typed('f')!!.first),
                ),
            ),
        ),
    )

    val blender = DeckLayout(
        name = "BLENDER",
        pages = listOf(
            DeckPage(
                "VIEWPORT",
                listOf(
                    cell("PLAY", "Animation", Keys.Space),
                    cell("RENDER", "Render frame", Keys.function(11)),
                    cell("CAMERA", "Active camera", Keys.typed('0')!!.first),
                    cell("FRAME", "Frame selected", Keys.typed('.')!!.first),
                    cell("WIRE", "Toggle X-ray", Keys.Alt, Keys.Z),
                    cell("HIDE", "Hide selected", Keys.typed('h')!!.first),
                    cell("UNHIDE", "Reveal hidden", Keys.Alt, Keys.typed('h')!!.first),
                    cell("UNDO", "Undo", Keys.Ctrl, Keys.Z),
                    cell("REDO", "Redo", Keys.Ctrl, Keys.Shift, Keys.Z),
                ),
            ),
        ),
    )

    val slides = DeckLayout(
        name = "SLIDES",
        pages = listOf(
            DeckPage(
                "PRESENT",
                listOf(
                    cell("NEXT", "Next slide", Keys.Right),
                    cell("PREV", "Prev slide", Keys.Left),
                    cell("START", "From start (F5)", Keys.function(4)),
                    cell("CUR", "Current slide", Keys.Shift, Keys.function(4)),
                    cell("BLACK", "Black screen", Keys.typed('b')!!.first),
                    cell("WHITE", "White screen", Keys.typed('w')!!.first),
                    cell("LASER", "Laser pointer", Keys.Ctrl, Keys.L),
                    cell("ZOOM+", "Zoom slide", Keys.Ctrl, Keys.Equal),
                    cell("END", "Exit show", Keys.Esc),
                ),
            ),
        ),
    )
}

/** KeyPicker choices; intentionally a short list, everything else can be imported. */
val PickerKeys: List<Pair<String, AnoxClient.Key>> = listOf(
    "ESC" to Keys.Esc,
    "TAB" to Keys.Tab,
    "ENTER" to Keys.Enter,
    "SPACE" to Keys.Space,
    "CTRL" to Keys.Ctrl,
    "SHIFT" to Keys.Shift,
    "ALT" to Keys.Alt,
    "WIN" to Keys.Win,
    "LEFT" to Keys.Left,
    "RIGHT" to Keys.Right,
    "UP" to Keys.Up,
    "DOWN" to Keys.Down,
    "HOME" to Keys.Home,
    "END" to Keys.End,
    "PGUP" to Keys.PageUp,
    "PGDN" to Keys.PageDown,
    "DEL" to Keys.Delete,
) + (1..12).map { "F$it" to Keys.function(it - 1) } +
    ('a'..'z').map { it.uppercaseChar().toString() to Keys.typed(it)!!.first } +
    ('0'..'9').map { it.toString() to Keys.typed(it)!!.first }
