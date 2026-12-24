package com.gvaberage.voicebutton

/**
 * Types the dictation into the field while it is still being spoken. The recognizer keeps correcting its
 * latest words, so each update replaces only the part that changed. Before touching anything it checks that
 * the text before the cursor is still what was typed here: the user's own text is never deleted.
 */
class LiveText(private val field: Field) {
    /** [before] is the text just before the cursor, [selected] is the current selection. */
    class Snapshot(val before: String, val selected: String)

    interface Field {
        /** Up to [length] characters before the cursor, or null if the field can't be read now. */
        fun read(length: Int): Snapshot?
        /** Deletes [delete] characters before the cursor and types [text] there (over the selection, if any). */
        fun replace(delete: Int, text: String)
    }

    /** What this dictation has put into the field, with the leading space if one was needed. */
    var typed = ""
        private set
    private var lead = ""
    private var replaced = ""

    /** Makes the field show [text]. Returns false, changing nothing, if that isn't safe or possible. */
    fun update(text: String): Boolean {
        if (typed.isEmpty()) {
            if (text.isEmpty()) return true
            val now = field.read(1) ?: return false
            val before = now.before.lastOrNull()
            lead = if (before == null || before.isWhitespace() || before in "([{«\"") "" else " "
            replaced = now.selected
            typed = lead + text
            field.replace(0, typed)
            return true
        }
        val wanted = lead + text
        if (wanted == typed) return true
        var keep = typed.commonPrefixWith(wanted).length // never splits a surrogate pair
        if (keep < lead.length) keep = lead.length
        if (!isMine(typed.length - keep + CHECK)) return false
        field.replace(typed.length - keep, wanted.substring(keep))
        typed = wanted
        return true
    }

    /** Removes everything typed here and puts back the selection it replaced. */
    fun undo(): Boolean {
        if (typed.isEmpty()) return true
        if (!isMine(typed.length)) return false
        field.replace(typed.length, replaced)
        typed = ""
        return true
    }

    private fun isMine(length: Int): Boolean {
        val expected = typed.takeLast(length)
        val now = field.read(expected.length) ?: return false
        return now.selected.isEmpty() && now.before == expected
    }

    private companion object { const val CHECK = 32 }
}
