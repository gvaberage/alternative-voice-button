package com.gvaberage.voicebutton

import android.content.Context

/**
 * Makes sentences start with a small letter, except for names. Inside a sentence the model itself tells names
 * by a capital letter, but the first word is always capitalized, so that one is looked up in word lists.
 * The lists are built by tools/names.py: lowercase, with "е" for "ё".
 */
class Names(private val names: Set<String>, private val lookalikes: Set<String>) {

    fun lowerStarts(text: String): String {
        val out = StringBuilder(text)
        for (m in START.findAll(text)) {
            val word = m.groups[1]!!
            if (!isName(word.value, text.substring(word.range.last + 1))) {
                out.setCharAt(word.range.first, word.value[0].lowercaseChar())
            }
        }
        return out.toString()
    }

    /** [rest] is the text right after the word. */
    private fun isName(word: String, rest: String): Boolean {
        if (word[0] !in 'А'..'Я' && word[0] != 'Ё') return true // Latin: a brand, most likely
        if (word.drop(1).any { it.isUpperCase() }) return true // США, Санкт-Петербург
        if (word.length == 1) return word != "Я" && rest.startsWith(".") // an initial
        val w = word.lowercase().replace('ё', 'е')
        val next = rest.trimStart()
        if (w == "слава" && next.startsWith("бог", ignoreCase = true)) return false
        if (w in names || w.substringBefore('-') in names) return true // also "Маша-то"
        if (PLACE.matches(w) && rest.startsWith(" ") && next.firstOrNull()?.isUpperCase() == true) return true
        if (NEW_YEAR.containsMatchIn("$w $next")) return true
        return SURNAME.containsMatchIn(w) && w !in lookalikes
    }

    companion object {
        /** The first word of the text or of a sentence, past any quotes and dashes. */
        private val START = Regex("(?:^|[.!?…][»\"”)]*\\s)[\\s«\"“(—–-]*(\\p{Lu}[\\p{L}\\d]*(?:-[\\p{L}\\d]+)*)")
        /** Нижний Новгород, Северный Кипр, Красная Поляна. */
        private val PLACE = Regex(
            "(?:нижн|верхн|велик|нов|стар|север|южн|западн|восточн|красн|бел|черн|больш|мал)н?" +
                "(?:ый|ий|ой|ая|яя|ое|ее|ые|ие|ого|его|ому|ему|ым|им|ом|ем|ую|юю|ей|ых|их)"
        )
        private val NEW_YEAR = Regex("^нов(?:ый|ого|ому|ым|ом) год(?:а|у|ом)?(?!\\p{L})")
        /** Common words with the "ов" kind of ending are in the lookalikes list; the other endings are safe. */
        private val SURNAME = Regex("..(?:ов|ев|ин|ын)(?:а|у|ым|ой)?$|..(?:енко|[ое]вич|[ое]вн[аеуы])$")

        @Volatile private var loaded: Names? = null

        /** Takes a moment the first time, so not for the main thread. */
        fun get(context: Context): Names = loaded ?: synchronized(this) {
            loaded ?: Names(read(context, "names.txt"), read(context, "lookalikes.txt")).also { loaded = it }
        }

        private fun read(context: Context, file: String): Set<String> =
            context.assets.open(file).bufferedReader().useLines { it.toHashSet() }
    }
}
