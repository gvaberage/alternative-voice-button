package com.gvaberage.voicebutton

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveTextTest {
    /** A field with the cursor (or selection) between [start] and [end]. */
    private class Fake(var text: String, var start: Int = text.length, var end: Int = start) : LiveText.Field {
        var deleted = 0
        var readable = true
        override fun read(length: Int) =
            if (readable) LiveText.Snapshot(text.substring(maxOf(0, start - length), start), text.substring(start, end)) else null
        override fun replace(delete: Int, text: String) {
            deleted += delete
            this.text = this.text.substring(0, start - delete) + text + this.text.substring(end)
            start = start - delete + text.length
            end = start
        }
    }

    @Test fun growsAndCorrectsOnlyTheTail() {
        val f = Fake("Привет.")
        val live = LiveText(f)
        for (t in listOf("Сего", "Сегодня я проверю", "Сегодня я проверяю запись", "Сегодня я проверяю запись.")) assertTrue(live.update(t))
        assertEquals("Привет. Сегодня я проверяю запись.", f.text)
        assertEquals(1, f.deleted) // only the "ю" of "проверю"
    }

    @Test fun insertsInTheMiddle() {
        val f = Fake("начало  конец", 7)
        val live = LiveText(f)
        live.update("сер"); live.update("середина")
        assertEquals("начало середина конец", f.text)
    }

    @Test fun leavesUserEditsAlone() {
        val f = Fake("")
        val live = LiveText(f)
        live.update("раз два")
        f.replace(0, " моё")
        assertFalse(live.update("раз три"))
        assertFalse(live.undo())
        assertEquals("раз два моё", f.text)
    }

    @Test fun stopsWhenTheMessageWasSent() {
        val f = Fake("")
        val live = LiveText(f)
        live.update("раз два")
        f.text = ""; f.start = 0; f.end = 0
        assertFalse(live.update("раз два три"))
        assertEquals("", f.text)
    }

    @Test fun cancelRestoresSelection() {
        val f = Fake("старый текст тут", 7, 12)
        val live = LiveText(f)
        live.update("новый"); live.update("новое слово")
        assertEquals("старый новое слово тут", f.text)
        assertTrue(live.undo())
        assertEquals("старый текст тут", f.text)
    }

    @Test fun unreadableFieldIsNotTouched() {
        val f = Fake("abc").apply { readable = false }
        assertFalse(LiveText(f).update("раз"))
        assertEquals("abc", f.text)
    }
}
