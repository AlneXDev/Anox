package dev.anox.remote.ui.keyboard

/**
 * Turns two committed IME strings into the edit the PC has to perform.
 *
 * The phone field is a compose strip, not a copy of the PC's document: the user types with
 * the system keyboard (Chinese, emoji, autocorrect) and only committed text is diffed
 * against what was already sent. A common prefix and suffix keep an edit to the characters
 * that actually changed, so autocorrect replacing one word deletes one word instead of
 * retyping the paragraph.
 */
data class TextEdit(val backspaces: Int, val insert: String) {
    val isEmpty: Boolean get() = backspaces == 0 && insert.isEmpty()
}

object TextSync {

    fun diff(previous: String, next: String): TextEdit {
        if (previous == next) return TextEdit(0, "")

        // Compare code points, not UTF-16 units: an emoji is one character to the user even
        // though it is two `Char`s, and one Backspace deletes it on Windows.
        val before = previous.codePoints().toArray()
        val after = next.codePoints().toArray()
        val shortest = minOf(before.size, after.size)

        var prefix = 0
        while (prefix < shortest && before[prefix] == after[prefix]) {
            prefix++
        }

        var suffix = 0
        while (suffix < shortest - prefix &&
            before[before.size - 1 - suffix] == after[after.size - 1 - suffix]
        ) {
            suffix++
        }

        val removed = before.size - prefix - suffix
        val addedLength = after.size - prefix - suffix
        val inserted = if (addedLength > 0) String(after, prefix, addedLength) else ""
        return TextEdit(removed, inserted)
    }
}
