package com.monoplayer.domain

import java.text.Normalizer

data class LyricLine(val timeMs: Long, val text: String)

/** Разбор LRC, чистка названий и сравнение результатов поиска. Без зависимостей от Android. */
object TextTools {

    private val timeTag = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")
    private val offsetTag = Regex("""\[offset:\s*([+-]?\d+)]""", RegexOption.IGNORE_CASE)

    fun parseLrc(source: String): List<LyricLine> {
        val offset = offsetTag.find(source)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        val lines = mutableListOf<LyricLine>()

        source.lineSequence().forEach { raw ->
            var rest = raw.trim()
            val times = mutableListOf<Long>()
            while (true) {
                val tag = timeTag.find(rest)?.takeIf { it.range.first == 0 } ?: break
                val (minutes, seconds, fraction) = tag.destructured
                val millis = if (fraction.isEmpty()) 0L else fraction.padEnd(3, '0').toLong()
                times += minutes.toLong() * 60_000 + seconds.toLong() * 1_000 + millis
                rest = rest.substring(tag.range.last + 1).trimStart()
            }
            // Положительный offset по стандарту LRC показывает строки раньше.
            times.forEach { lines += LyricLine((it - offset).coerceAtLeast(0L), rest) }
        }

        return lines.sortedBy { it.timeMs }
    }

    /** Индекс звучащей строки или -1, если первая ещё не началась. */
    fun activeLine(lines: List<LyricLine>, positionMs: Long): Int {
        var low = 0
        var high = lines.lastIndex
        var found = -1
        while (low <= high) {
            val middle = (low + high) / 2
            if (lines[middle].timeMs <= positionMs) {
                found = middle
                low = middle + 1
            } else {
                high = middle - 1
            }
        }
        return found
    }

    private val junk = Regex(
        """[(\[][^)\]]*(official|video|audio|lyrics?|клип|hq|hd|320|kbps|\.(com|net|ru|org))[^)\]]*[)\]]""",
        RegexOption.IGNORE_CASE
    )

    fun cleanTitle(value: String): String =
        value.replace('_', ' ')
            .replace(junk, " ")
            .replace(Regex("""^\s*\d{1,3}\s*[.)]\s+|^\s*0\d\s*-?\s+"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .ifEmpty { value.trim() }

    /** "Исполнитель - Название.mp3" -> пара (исполнитель, название). */
    fun guessFromFileName(fileName: String): Pair<String?, String> {
        val base = cleanTitle(fileName.substringBeforeLast('.'))
        val parts = base.split(Regex("""\s+[-–—]\s+"""), limit = 2)
        return if (parts.size == 2 && parts.all { it.isNotBlank() }) {
            parts[0].trim() to parts[1].trim()
        } else {
            null to base
        }
    }

    private fun normalize(value: String): String =
        Normalizer.normalize(value.lowercase(), Normalizer.Form.NFKC)
            .replace('ё', 'е')
            .replace(Regex("""[(\[].*?[)\]]|\b(feat|ft)\b\.?.*"""), " ")
            .replace(Regex("""[^\p{L}\p{N}]+"""), " ")
            .trim()

    /** Совпадают ли названия или имена с точностью до регистра, скобок и "feat.". */
    fun similar(first: String, second: String): Boolean {
        val a = normalize(first)
        val b = normalize(second)
        if (a.isEmpty() || b.isEmpty()) return false
        return a == b || " $a ".contains(" $b ") || " $b ".contains(" $a ")
    }
}
