package com.badnotes.ink.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TextMatchTest {
    @Test fun exactRanges() {
        val r = TextMatch.exact("Note and a note", "note")
        assertEquals(2, r.size)
        assertEquals(0..3, r[0])
        assertEquals(11..14, r[1])
    }

    @Test fun handwritingAllowsOneMisreadLetter() {
        val m = TextMatch.handwriting("the photosynthesis cycle", "photosynthasis")
        assertEquals(1, m.size)
        assertEquals(listOf(4..17), m[0])
        assertTrue(TextMatch.handwriting("the cat", "cut").isEmpty()) // short words must be exact
    }

    @Test fun hindiWordsKeepTheirMatras() {
        val w = TextMatch.wordsOf("भारत की राजधानी")
        assertEquals(3, w.size)
        assertEquals(listOf(listOf(8..14)), TextMatch.handwriting("भारत की राजधानी", "राजधानी"))
    }

    @Test fun flattenMapsBackToTheOriginal() {
        val f = TextMatch.flatten("one\r\n  two")
        assertEquals("one two", f.text)
        assertEquals(7, f.from[4])
    }

    @Test fun junkWordsDropped() {
        assertEquals("hello world", TextMatch.dropJunkWords("hello \\ world _"))
    }
}
