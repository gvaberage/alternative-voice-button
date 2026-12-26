package com.gvaberage.voicebutton

/** A recognized piece; [atPause] is false when speech had to be cut without waiting for a pause. */
data class Part(val text: String, val atPause: Boolean)

/** Puts the pieces together. The model sometimes drops the final period of a piece, so it is restored here. */
object Joiner {
    private const val END = ".!?…"
    private const val ANY = "$END,;:—-"

    /**
     * [finished] is false for the live preview: the last sentence is still being spoken.
     * With [names], sentences start with a small letter unless the first word is a name.
     */
    fun join(parts: List<Part>, finished: Boolean = true, names: Names? = null): String {
        val out = StringBuilder()
        var prevAtPause = true
        for (p in parts) {
            var text = p.text.trim().replace(Regex("(?<!\\.)\\.\\.$"), ".")
            if (text.isEmpty()) continue
            if (names != null) text = names.lowerStarts(text)
            if (out.isNotEmpty()) {
                if (out.last() !in ANY) {
                    if (prevAtPause) out.append('.')
                    else if (names == null) text = text.replaceFirstChar { it.lowercase() } // the middle of a sentence
                }
                out.append(' ')
            }
            out.append(text)
            prevAtPause = p.atPause
        }
        // Several sentences: finish the last one. A single phrase (a search, a name) stays as it is.
        if (finished && out.isNotEmpty() && out.last().isLetterOrDigit() && Regex("[$END]\\s").containsMatchIn(out)) out.append('.')
        // The model puts a period after every unfinished phrase; in the preview it would only blink.
        return if (finished) out.toString() else out.trimEnd('.').toString()
    }
}
