package com.monoplayer

import com.monoplayer.domain.EqChain
import com.monoplayer.domain.EqSettings
import com.monoplayer.domain.Search
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sin

class SearchTest {

    private fun found(query: String, title: String, artist: String) =
        assertTrue("$query -> $artist $title", Search.matches(query, title, artist))

    @Test
    fun cyrillicQueryFindsLatinTracks() {
        found("квин", "Bohemian Rhapsody", "Queen")
        found("богемиан рапсоди", "Bohemian Rhapsody", "Queen")
        found("викенд", "Blinding Lights", "The Weeknd")
        found("уикенд", "Blinding Lights", "The Weeknd")
        found("блайндинг лайтс", "Blinding Lights", "The Weeknd")
        found("эминем", "Lose Yourself", "Eminem")
        found("майкл джексон", "Billie Jean", "Michael Jackson")
        found("билли айлиш", "bad guy", "Billie Eilish")
        found("имэджин драгонс", "Believer", "Imagine Dragons")
    }

    @Test
    fun latinQueryFindsCyrillicTracks() {
        found("kino", "Группа крови", "Кино")
        found("gruppa krovi", "Группа крови", "Кино")
    }

    @Test
    fun plainSearchStillWorks() {
        found("кров", "Группа крови", "Кино")
        found("кино группа", "Группа крови", "Кино")
        found("", "Что угодно", "Кто угодно")
        assertFalse(Search.matches("кот", "Кит", "Море"))
        assertFalse(Search.matches("металлика", "Blinding Lights", "The Weeknd"))
    }

    @Test
    fun equalizerBoostsAndNeverClips() {
        fun peak(settings: EqSettings, frequency: Int): Float {
            val chain = EqChain(settings, 44100, 1)
            var top = 0f
            for (i in 0 until 44100) {
                val out = chain.process(0.25f * sin(2 * PI * frequency * i / 44100).toFloat(), 0)
                if (i > 22050) top = max(top, abs(out))
            }
            return top
        }
        val bass = EqSettings(true, EqSettings.PRESETS[1].second)
        assertTrue(peak(bass, 62) > peak(bass, 8000) * 1.5f)
        val loud = EqSettings(true, List(10) { 12f }, 12f)
        assertTrue(peak(loud, 62) <= 1f)
    }
}
