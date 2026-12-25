package com.monoplayer

import com.monoplayer.domain.LyricLine
import com.monoplayer.domain.Release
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
    fun repairsCyrillicTagsAndJunk() {
        val broken = String("Кино".toByteArray(charset("windows-1251")), Charsets.ISO_8859_1)
        assertEquals("Кино", TextTools.fixEncoding(broken))
        assertEquals("Beyoncé", TextTools.fixEncoding("Beyoncé"))
        assertEquals("Кино" to "Группа крови", TextTools.searchNames(null, "Кино - Группа крови (muzofond.fm)"))
        assertEquals("Queen" to "Under Pressure", TextTools.searchNames("Queen, David Bowie", "Under Pressure"))
    }

    @Test
    fun countsDownBeforeFirstLine() {
        val lines = listOf(LyricLine(0, ""), LyricLine(10_000, "a"))
        assertEquals(null, TextTools.countdown(lines, 6_999))
        assertEquals(3, TextTools.countdown(lines, 7_000))
        assertEquals(1, TextTools.countdown(lines, 9_500))
        assertEquals(null, TextTools.countdown(lines, 10_000))
    }

    @Test
    fun estimatesTimings() {
        val lines = TextTools.estimateLines("a\n\nbb\nccc", 100_000)
        assertEquals(listOf("a", "bb", "ccc"), lines.map { it.text })
        assertEquals(10_000, lines.first().timeMs)
        assertTrue(lines.zipWithNext().all { it.first.timeMs < it.second.timeMs })
        assertTrue(lines.last().timeMs < 95_000)
    }

    @Test
    fun offersOnlyNewerRelease() {
        assertEquals(12, Release.newer("v12", "u", "", 11)?.version)
        assertEquals(null, Release.newer("v11", "u", "", 11))
        assertEquals(null, Release.newer("v12", null, "", 11))
        assertEquals(null, Release.newer("latest", "u", "", 1))
    }

    @Test
    fun comparesNames() {
        assertTrue(TextTools.similar("Ёлка", "елка"))
        assertTrue(TextTools.similar("Stay (feat. X)", "Stay"))
        assertFalse(TextTools.similar("Stay", "Stayin Alive"))
    }
}
