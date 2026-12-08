package dev.anox.remote.ui.keys

import dev.anox.remote.net.AnoxClient

/**
 * Set-1 scancodes, named once.
 *
 * Windows numbers keys by position, not by the letter printed on them. Sending scancodes
 * means a shortcut means the same thing on a Dvorak layout and reaches games that ignore
 * synthesized virtual-key input. The extended flag marks the `E0`-prefixed keys: arrows,
 * Insert/Delete/Home/End/PageUp/PageDown, right Ctrl/Alt, and Win.
 *
 * Everything the phone can press is an atomic chord. A key is never left down waiting for
 * a release that might not arrive, so no shortcut can leave a modifier stuck.
 */
object Keys {
    val Win = AnoxClient.Key(0x5B, extended = true)
    val Ctrl = AnoxClient.Key(0x1D, extended = false)
    val Alt = AnoxClient.Key(0x38, extended = false)
    val Shift = AnoxClient.Key(0x2A, extended = false)

    val Esc = AnoxClient.Key(0x01, extended = false)
    val Backspace = AnoxClient.Key(0x0E, extended = false)
    val Tab = AnoxClient.Key(0x0F, extended = false)
    val Enter = AnoxClient.Key(0x1C, extended = false)
    val Space = AnoxClient.Key(0x39, extended = false)
    val Delete = AnoxClient.Key(0x53, extended = true)
    val Insert = AnoxClient.Key(0x52, extended = true)

    val Home = AnoxClient.Key(0x47, extended = true)
    val End = AnoxClient.Key(0x4F, extended = true)
    val PageUp = AnoxClient.Key(0x49, extended = true)
    val PageDown = AnoxClient.Key(0x51, extended = true)

    val Up = AnoxClient.Key(0x48, extended = true)
    val Down = AnoxClient.Key(0x50, extended = true)
    val Left = AnoxClient.Key(0x4B, extended = true)
    val Right = AnoxClient.Key(0x4D, extended = true)

    val A = AnoxClient.Key(0x1E, extended = false)
    val C = AnoxClient.Key(0x2E, extended = false)
    val D = AnoxClient.Key(0x20, extended = false)
    val F = AnoxClient.Key(0x21, extended = false)
    val L = AnoxClient.Key(0x26, extended = false)
    val N = AnoxClient.Key(0x31, extended = false)
    val S = AnoxClient.Key(0x1F, extended = false)
    val T = AnoxClient.Key(0x14, extended = false)
    val V = AnoxClient.Key(0x2F, extended = false)
    val W = AnoxClient.Key(0x11, extended = false)
    val X = AnoxClient.Key(0x2D, extended = false)
    val Z = AnoxClient.Key(0x2C, extended = false)
    val Minus = AnoxClient.Key(0x0C, extended = false)
    val Equal = AnoxClient.Key(0x0D, extended = false)

    private val letters = charArrayOf(
        'A', 'B', 'C', 'D', 'E', 'F', 'G', 'H', 'I', 'J', 'K', 'L', 'M',
        'N', 'O', 'P', 'Q', 'R', 'S', 'T', 'U', 'V', 'W', 'X', 'Y', 'Z',
    )
    private val letterScancodes = intArrayOf(
        0x1E, 0x30, 0x2E, 0x20, 0x12, 0x21, 0x22, 0x23, 0x17, 0x24, 0x25, 0x26, 0x32,
        0x31, 0x18, 0x19, 0x10, 0x13, 0x1F, 0x14, 0x16, 0x2F, 0x11, 0x2D, 0x15, 0x2C,
    )
    // The same physical keys, but the symbols printed above the digits and punctuation.
    private val symbols = charArrayOf(
        '1', '2', '3', '4', '5', '6', '7', '8', '9', '0', '-', '=', '[', ']', '\\',
        ';', '\'', ',', '.', '/',
        '!', '@', '#', '$', '%', '^', '&', '*', '(', ')', '_', '+', '{', '}', '|',
        ':', '"', '<', '>', '?',
    )
    private val symbolScancodes = intArrayOf(
        0x02, 0x03, 0x04, 0x05, 0x06, 0x07, 0x08, 0x09, 0x0A, 0x0B, 0x0C, 0x0D,
        0x1A, 0x1B, 0x2B, 0x27, 0x28, 0x33, 0x34, 0x35,
        0x02, 0x03, 0x04, 0x05, 0x06, 0x07, 0x08, 0x09, 0x0A, 0x0B, 0x0C, 0x0D,
        0x1A, 0x1B, 0x2B, 0x27, 0x28, 0x33, 0x34, 0x35,
    )

    /**
     * A character the system IME just committed, as a physical key and whether Shift is
     * needed to produce it. This is what makes a sticky modifier apply to a letter typed on
     * Gboard: Ctrl + "c" becomes a Ctrl+C chord instead of a literal "c".
     *
     * Null for Chinese, emoji, and anything else with no single US-layout key. Those stay
     * on the Unicode text path, where modifiers do not apply.
     */
    fun typed(char: Char): Pair<AnoxClient.Key, Boolean>? {
        val upper = char.uppercaseChar()
        for (index in letters.indices) {
            if (upper == letters[index]) {
                return AnoxClient.Key(letterScancodes[index], false) to (char != upper)
            }
        }
        for (index in symbols.indices) {
            if (char == symbols[index]) {
                return AnoxClient.Key(symbolScancodes[index], false) to (index >= 20)
            }
        }
        return null
    }

    /** F1–F12, which are not contiguous: F11 and F12 sit after the navigation block. */
    private val functionKeys = listOf(
        0x3B, 0x3C, 0x3D, 0x3E, 0x3F, 0x40, 0x41, 0x42, 0x43, 0x44, 0x57, 0x58,
    )

    fun function(index: Int): AnoxClient.Key =
        AnoxClient.Key(functionKeys[index], extended = false)
}
