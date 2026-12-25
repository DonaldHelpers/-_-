package com.monoplayer

import com.monoplayer.domain.LyricLine
import com.monoplayer.domain.TextTools
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TextToolsTest {
    @Test
    fun parsesLrcWithRepeatedTagsAndOffset() {
        val lines = TextTools.parseLrc("[ar:X]\n[offset:500]\n[00:10.5][00:01.00] a\n[01:02.345]b")
        assertEquals(
            listOf(LyricLine(500, "a"), LyricLine(10_000, "a"), LyricLine(61_845, "b")),
            lines
        )
    }

    @Test
    fun findsActiveLine() {
        val lines = listOf(LyricLine(1000, "a"), LyricLine(2000, "b"))
        assertEquals(-1, TextTools.activeLine(lines, 999))
        assertEquals(0, TextTools.activeLine(lines, 1999))
        assertEquals(1, TextTools.activeLine(lines, 9000))
    }

    @Test
    fun guessesArtistFromFileName() {
        assertEquals("Кино" to "Кукушка", TextTools.guessFromFileName("01. Кино - Кукушка (Official Video).mp3"))
        assertEquals(null to "99 Luftballons", TextTools.guessFromFileName("99 Luftballons.mp3"))
    }

    @Test
    fun comparesNames() {
        assertTrue(TextTools.similar("Ёлка", "елка"))
        assertTrue(TextTools.similar("Stay (feat. X)", "Stay"))
        assertFalse(TextTools.similar("Stay", "Stayin Alive"))
    }
}
