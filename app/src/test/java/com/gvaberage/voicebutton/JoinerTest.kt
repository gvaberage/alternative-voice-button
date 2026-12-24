package com.gvaberage.voicebutton

import org.junit.Assert.assertEquals
import org.junit.Test

class JoinerTest {
    private fun join(vararg p: Pair<String, Boolean>) = Joiner.join(p.map { Part(it.first, it.second) })

    @Test fun periodAtPause() =
        assertEquals("Клиент не оплатил. Поэтому ждём.", join("Клиент не оплатил" to true, "Поэтому ждём." to true))
    @Test fun noPeriodInsideSentence() =
        assertEquals("Я пошёл в магазин", join("Я пошёл" to false, "В магазин" to true))
    @Test fun keepsComma() = assertEquals("Да, конечно", join("Да," to true, "конечно" to true))
    @Test fun shortPhraseUntouched() = assertEquals("погода в Ларнаке", join("погода в Ларнаке" to true))
    @Test fun finishesLastSentence() = assertEquals("Привет. Как дела.", join("Привет. Как дела" to true))
    @Test fun doublePeriodAndEmpty() = assertEquals("Раз. Два.", join("Раз.." to true, " " to true, "Два." to true))
    @Test fun empty() = assertEquals("", join("" to true))
}

class PreviewAndBlobTest {
    @Test fun previewDoesNotFinishSentence() =
        assertEquals("Привет. Как", Joiner.join(listOf(Part("Привет. Как.", true)), finished = false))

    @Test fun blobStaysInsideItsWindowAndOutsideTheButton() {
        for (layer in 0..1) for (a in 0..10) for (p in 0..400) for (i in 0 until Blob.POINTS) {
            val r = Blob.radius((2 * Math.PI * i / Blob.POINTS).toFloat(), a / 10f, p / 10f, layer)
            assert(r in 1f..Blob.MAX_RADIUS) { "r=$r amp=${a / 10f} layer=$layer" }
        }
    }
}
